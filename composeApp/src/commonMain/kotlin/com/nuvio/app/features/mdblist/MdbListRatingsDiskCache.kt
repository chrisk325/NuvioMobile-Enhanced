package com.nuvio.app.features.mdblist

import com.nuvio.app.core.storage.AppFileCache
import com.nuvio.app.features.details.MetaExternalRating
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock

/**
 * Ratings already fetched, kept between launches so the hero and details screens can show them at once
 * instead of waiting on MDBList. Ratings are public data, so entries are shared by every credential.
 */
internal interface MdbListRatingsDiskCache {
    /** The stored ratings and the time they were fetched, or null when the item was never stored. */
    fun read(mediaType: String, imdbId: String): Pair<Long, List<MetaExternalRating>>?
    fun write(entries: Map<Pair<String, String>, List<MetaExternalRating>>)
}

@Serializable
private data class StoredRating(val s: String, val v: Double, val c: Boolean = false, val u: String? = null)

@Serializable
private data class StoredEntry(val at: Long, val r: List<StoredRating>)

@Serializable
private data class StoredPayload(val version: Int = 1, val entries: Map<String, StoredEntry> = emptyMap())

internal object MdbListRatingsFileCache : MdbListRatingsDiskCache {
    private const val PATH = "mdblist/ratings.json"
    private const val MAX_ENTRIES = 3_000
    private const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    private const val SAVE_DELAY_MS = 1_500L

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = SynchronizedObject()
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var entries: LinkedHashMap<String, StoredEntry>? = null
    private var saveJob: Job? = null

    override fun read(mediaType: String, imdbId: String): Pair<Long, List<MetaExternalRating>>? =
        synchronized(lock) {
            loaded()[key(mediaType, imdbId)]?.let { entry ->
                entry.at to entry.r.map { MetaExternalRating(it.s, it.v, it.c, it.u) }
            }
        }

    override fun write(entries: Map<Pair<String, String>, List<MetaExternalRating>>) {
        if (entries.isEmpty()) return
        val now = Clock.System.now().toEpochMilliseconds()
        synchronized(lock) {
            val map = loaded()
            entries.forEach { (id, ratings) ->
                val key = key(id.first, id.second)
                map.remove(key)
                map[key] = StoredEntry(now, ratings.map { StoredRating(it.source, it.value, it.isCertified, it.link) })
            }
            while (map.size > MAX_ENTRIES) map.remove(map.keys.first())
            scheduleSave()
        }
    }

    private fun loaded(): LinkedHashMap<String, StoredEntry> = entries ?: run {
        val now = Clock.System.now().toEpochMilliseconds()
        val stored = runCatching {
            AppFileCache.read(PATH)?.takeIf(String::isNotBlank)?.let { json.decodeFromString<StoredPayload>(it) }
        }.getOrNull()
        LinkedHashMap(
            stored?.entries.orEmpty()
                .filterValues { now - it.at in 0..MAX_AGE_MS }
                .entries.sortedBy { it.value.at }
                .associate { it.key to it.value },
        ).also { entries = it }
    }

    private fun scheduleSave() {
        if (saveJob?.isActive == true) return
        saveJob = saveScope.launch {
            delay(SAVE_DELAY_MS)
            val snapshot = synchronized(lock) {
                saveJob = null
                StoredPayload(entries = LinkedHashMap(loaded()))
            }
            runCatching { AppFileCache.write(PATH, json.encodeToString(StoredPayload.serializer(), snapshot)) }
        }
    }

    private fun key(mediaType: String, imdbId: String) = "$mediaType:$imdbId"
}
