package com.nuvio.app.features.mdblist

import co.touchlab.kermit.Logger
import com.nuvio.app.features.details.MetaExternalRating
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.time.Clock

internal class MdbListRatingsRepository(
    private val client: MdbListRatingsClient,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val diskCache: MdbListRatingsDiskCache? = null,
    private val nowEpochMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private data class RequestKey(
        val mediaType: String,
        val imdbId: String,
        val credential: MdbListRatingsCredential,
    )

    private val log = Logger.withTag("MdbListRatings")
    private val lock = SynchronizedObject()
    private val cache = mutableMapOf<RequestKey, List<MetaExternalRating>>()
    private val inFlight = mutableMapOf<RequestKey, CompletableDeferred<List<MetaExternalRating>>>()
    private val pending = mutableMapOf<RequestKey, CompletableDeferred<List<MetaExternalRating>>>()
    private var batchScheduled = false

    suspend fun getRatings(
        mediaType: String,
        imdbId: String,
        credential: MdbListRatingsCredential,
        providers: List<String>,
    ): List<MetaExternalRating> {
        if (providers.isEmpty()) return emptyList()
        client.checkCredential(credential)
        val key = RequestKey(mediaType, imdbId, credential)
        synchronized(lock) { cache[key] }?.let { return selectRatings(it, providers) }
        // Ratings saved on an earlier launch show at once; old ones are refreshed in the background.
        diskCache?.read(mediaType, imdbId)?.let { (fetchedAt, stored) ->
            val stale = nowEpochMs() - fetchedAt !in 0..DISK_FRESH_MS
            synchronized(lock) {
                if (cache[key] == null) {
                    cache[key] = stored
                    if (stale) enqueue(key)
                }
            }
            return selectRatings(stored, providers)
        }
        val deferred = synchronized(lock) {
            cache[key]?.let { return selectRatings(it, providers) }
            enqueue(key)
        }
        val ratings = deferred.await()
        client.checkCredential(credential)
        return selectRatings(ratings, providers)
    }

    /** Must be called while holding [lock]. */
    private fun enqueue(key: RequestKey): CompletableDeferred<List<MetaExternalRating>> =
        inFlight[key] ?: CompletableDeferred<List<MetaExternalRating>>().also { created ->
            inFlight[key] = created
            pending[key] = created
            if (!batchScheduled) {
                batchScheduled = true
                scope.launch {
                    delay(BATCH_WINDOW_MS)
                    flushPending()
                }
            }
        }

    fun clearCache() {
        synchronized(lock) {
            cache.clear()
            pending.clear()
            inFlight.values.forEach { it.cancel() }
            inFlight.clear()
        }
    }

    private suspend fun flushPending() {
        val requests = synchronized(lock) {
            batchScheduled = false
            pending.toList().also { pending.clear() }
        }
        // Several smaller requests side by side finish sooner than one large one on a slow connection.
        val chunks = requests.groupBy { (key, _) -> key.mediaType to key.credential }.values.flatMap { group ->
            val size = ((group.size + PARALLEL_REQUESTS - 1) / PARALLEL_REQUESTS).coerceIn(MIN_BATCH_SIZE, MAX_BATCH_SIZE)
            group.chunked(size)
        }
        val permits = Semaphore(PARALLEL_REQUESTS)
        coroutineScope {
            chunks.forEach { chunk -> launch { permits.withPermit { fetchBatch(chunk) } } }
        }
    }

    private suspend fun fetchBatch(requests: List<Pair<RequestKey, CompletableDeferred<List<MetaExternalRating>>>>) {
        val batch = synchronized(lock) { requests.filter { (key, deferred) -> inFlight[key] === deferred } }
        val first = batch.firstOrNull()?.first ?: return
        try {
            client.checkCredential(first.credential)
            val ratings = if (batch.size == 1) {
                mapOf(first.imdbId to parseMdbListRatings(client.getMedia(first.mediaType, first.imdbId, first.credential)))
            } else {
                parseMdbListRatingsBatch(client.getMediaBatch(first.mediaType, batch.map { it.first.imdbId }, first.credential))
            }
            client.checkCredential(first.credential)
            val stored = synchronized(lock) {
                batch.mapNotNull { (key, deferred) ->
                    if (inFlight[key] === deferred) {
                        val result = ratings[key.imdbId].orEmpty()
                        cache[key] = result
                        inFlight.remove(key)
                        deferred.complete(result)
                        (key.mediaType to key.imdbId) to result
                    } else {
                        null
                    }
                }.toMap()
            }
            diskCache?.write(stored)
        } catch (error: Throwable) {
            if (error !is CancellationException) log.w { "MDBList ratings request failed for ${batch.size} items" }
            synchronized(lock) {
                batch.forEach { (key, deferred) ->
                    if (inFlight[key] === deferred) inFlight.remove(key)
                    if (error is CancellationException) deferred.completeExceptionally(error)
                    else deferred.complete(emptyList())
                }
            }
        }
    }

    private fun selectRatings(ratings: List<MetaExternalRating>, providers: List<String>): List<MetaExternalRating> =
        providers.mapNotNull { provider -> ratings.firstOrNull { it.source == provider } }

    private companion object {
        const val MAX_BATCH_SIZE = 200
        const val MIN_BATCH_SIZE = 5
        const val PARALLEL_REQUESTS = 4
        const val BATCH_WINDOW_MS = 50L
        const val DISK_FRESH_MS = 24L * 60 * 60 * 1000
    }
}
