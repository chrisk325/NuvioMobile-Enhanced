package com.nuvio.app.features.shorts

import co.touchlab.kermit.Logger
import com.nuvio.app.features.aiometadata.AioMetadataIntegration
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.time.Clock

/**
 * The Shorts feed: titles like the ones the profile watches, that it hasn't watched yet.
 *
 * Seeds come from Continue Watching, the watched history the trackers sync, the library and the
 * titles liked in Shorts. Each seed's "more like this" (Trakt, Simkl or TMDB, whichever the details
 * screen uses) adds to a pool of candidates. A candidate several seeds point at scores higher, and
 * so does one in the genres the profile watches most. Anything watched, in progress or already in
 * the library is left out. Full metadata comes from the metadata addons, AIOMetadata first when
 * it's on, and is fetched a few cards ahead of the one on screen.
 */
object ShortsRepository {
    private val log = Logger.withTag("ShortsRepository")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val likesSerializer = ListSerializer(StoredShortsLike.serializer())

    private val _uiState = MutableStateFlow(ShortsUiState())
    val uiState: StateFlow<ShortsUiState> = _uiState.asStateFlow()

    private var loadedProfileId: Int? = null
    private var likes: List<StoredShortsLike> = emptyList()

    private val feedLock = Mutex()
    private var feedJob: Job? = null
    private var feedGeneration = 0L
    private val pendingSeeds = ArrayDeque<Seed>()
    private val usedSeedKeys = mutableSetOf<String>()
    private val pool = mutableMapOf<String, Candidate>()
    private val genreAffinity = mutableMapOf<String, Double>()
    private val shownKeys = mutableSetOf<String>()
    private var usedPopularFallback = false

    private val enrichingKeys = mutableSetOf<String>()
    private var settledIndex = 0

    fun ensureLoaded() {
        val profileId = ProfileRepository.activeProfileId
        if (loadedProfileId == profileId) return
        loadedProfileId = profileId
        likes = decodeLikes(ShortsStorage.loadLikesBlob())
        feedGeneration++
        feedJob?.cancel()
        feedJob = null
        enrichingKeys.clear()
        _uiState.value = ShortsUiState(
            isNavigationEnabled = ShortsStorage.loadNavigationEnabled() ?: true,
            likedKeys = likes.mapTo(linkedSetOf()) { shortsKey(it.type, it.id) },
        )
        ShortsStorage.publishNavigationVisibility(_uiState.value.isNavigationEnabled)
    }

    fun setNavigationEnabled(enabled: Boolean) {
        ensureLoaded()
        if (_uiState.value.isNavigationEnabled == enabled) return
        ShortsStorage.saveNavigationEnabled(enabled)
        _uiState.update { it.copy(isNavigationEnabled = enabled) }
        ShortsStorage.publishNavigationVisibility(enabled)
    }

    /** Starts the feed the first time Shorts opens; later calls keep the feed as it is. */
    fun start() {
        ensureLoaded()
        val state = _uiState.value
        if (state.hasLoaded || state.isLoading) return
        refresh()
    }

    /** Builds a new feed from the current history. */
    fun refresh() {
        ensureLoaded()
        val generation = ++feedGeneration
        feedJob?.cancel()
        enrichingKeys.clear()
        settledIndex = 0
        _uiState.update {
            it.copy(items = emptyList(), isLoading = true, isLoadingMore = false, hasLoaded = false)
        }
        feedJob = scope.launch {
            feedLock.withLock {
                pendingSeeds.clear()
                usedSeedKeys.clear()
                pool.clear()
                genreAffinity.clear()
                shownKeys.clear()
                usedPopularFallback = false
                pendingSeeds.addAll(collectSeeds())
            }
            runCatching { fillFeed(generation, target = InitialBatchSize) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    log.w { "Shorts feed failed: ${error.message}" }
                }
            if (generation == feedGeneration) {
                _uiState.update { it.copy(isLoading = false, hasLoaded = true) }
            }
        }
    }

    /** Called when a card settles on screen: fetches the next cards' metadata and grows the feed near its end. */
    fun onPageSettled(index: Int) {
        settledIndex = index
        val items = _uiState.value.items
        for (offset in -1..PrefetchAhead) {
            items.getOrNull(index + offset)?.let { enrich(it) }
        }
        if (index >= items.size - LoadMoreThreshold) loadMore()
    }

    fun toggleLike(item: ShortsItem) {
        ensureLoaded()
        val preview = item.preview
        val key = item.key
        val liked = key in _uiState.value.likedKeys
        likes = if (liked) {
            likes.filterNot { shortsKey(it.type, it.id) == key }
        } else {
            listOf(
                StoredShortsLike(
                    type = normalizeShortsType(preview.type),
                    id = preview.id,
                    name = preview.name,
                    poster = preview.poster,
                    likedAtEpochMs = Clock.System.now().toEpochMilliseconds(),
                ),
            ) + likes.take(MaxStoredLikes - 1)
        }
        ShortsStorage.saveLikesBlob(json.encodeToString(likesSerializer, likes))
        _uiState.update { state ->
            state.copy(likedKeys = if (liked) state.likedKeys - key else state.likedKeys + key)
        }
        if (!liked) {
            // A like steers what comes next: its own "more like this" goes to the front of the queue.
            scope.launch {
                feedLock.withLock {
                    if (key !in usedSeedKeys) {
                        pendingSeeds.addFirst(
                            Seed(
                                type = normalizeShortsType(preview.type),
                                id = preview.id,
                                name = preview.name,
                                weight = LikeWeight,
                                reason = ShortsReasonKind.Liked,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun loadMore() {
        val state = _uiState.value
        if (state.isLoading || state.isLoadingMore) return
        val generation = feedGeneration
        _uiState.update { it.copy(isLoadingMore = true) }
        feedJob = scope.launch {
            runCatching { fillFeed(generation, target = state.items.size + MoreBatchSize) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    log.w { "Shorts load more failed: ${error.message}" }
                }
            if (generation == feedGeneration) _uiState.update { it.copy(isLoadingMore = false) }
        }
    }

    /** Takes seeds until the feed holds [target] items or nothing is left to try. */
    private suspend fun fillFeed(generation: Long, target: Int) {
        while (generation == feedGeneration && _uiState.value.items.size < target) {
            val emitted = feedLock.withLock { emitFromPool(generation, BatchEmitSize) }
            if (emitted > 0 && _uiState.value.items.size >= target) return

            val seeds = feedLock.withLock {
                if (pendingSeeds.isEmpty()) refillSeedsFromFeed()
                buildList {
                    while (size < SeedsPerRound && pendingSeeds.isNotEmpty()) {
                        val seed = pendingSeeds.removeFirst()
                        if (usedSeedKeys.add(seed.key)) add(seed)
                    }
                }
            }
            if (seeds.isEmpty()) {
                val pooled = feedLock.withLock { emitFromPool(generation, Int.MAX_VALUE) }
                if (pooled == 0) {
                    val added = feedLock.withLock { addPopularFallback(generation) }
                    if (added == 0) return
                }
                continue
            }

            val results = kotlinx.coroutines.coroutineScope {
                seeds.map { seed -> async { seed to relatedFor(seed) } }.awaitAll()
            }
            if (generation != feedGeneration) return
            feedLock.withLock {
                results.forEach { (seed, related) -> addToPool(seed, related) }
            }
        }
    }

    private suspend fun relatedFor(seed: Seed): RelatedResult? {
        val meta = withTimeoutOrNull(SeedTimeoutMs) {
            runCatching { MetaDetailsRepository.fetch(seed.type, seed.id) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
                ?.let { base ->
                    runCatching { MetaDetailsRepository.withPreferredMoreLikeThis(base, seed.id, seed.type) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrDefault(base)
                }
        } ?: return null
        return RelatedResult(genres = meta.genres, related = meta.moreLikeThis)
    }

    private fun addToPool(seed: Seed, result: RelatedResult?) {
        result ?: return
        result.genres.forEach { genre ->
            val normalized = genre.trim().lowercase()
            if (normalized.isNotEmpty()) genreAffinity[normalized] = (genreAffinity[normalized] ?: 0.0) + seed.weight
        }
        result.related.forEachIndexed { rank, preview ->
            val type = normalizeShortsType(preview.type)
            if (type != "movie" && type != "series") return@forEachIndexed
            val key = shortsKey(type, preview.id)
            if (key in shownKeys || key in usedSeedKeys) return@forEachIndexed
            val contribution = seed.weight * (1.0 - rank * RankDecay).coerceAtLeast(MinRankFactor)
            val existing = pool[key]
            pool[key] = if (existing == null) {
                Candidate(
                    key = key,
                    preview = preview.copy(type = type),
                    score = contribution,
                    bestContribution = contribution,
                    reason = seed.toReason(),
                    jitter = Random.nextDouble(0.0, JitterRange),
                )
            } else {
                existing.copy(
                    score = existing.score + contribution * OverlapBonus,
                    bestContribution = maxOf(existing.bestContribution, contribution),
                    reason = if (contribution > existing.bestContribution) seed.toReason() else existing.reason,
                )
            }
        }
    }

    /** Moves the best [count] candidates that are still unwatched into the feed. */
    private fun emitFromPool(generation: Long, count: Int): Int {
        if (pool.isEmpty() || generation != feedGeneration) return 0
        val maxGenre = genreAffinity.values.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
        val ranked = pool.values
            .sortedByDescending { candidate -> candidate.rank(maxGenre) }
        val exclusions = Exclusions()
        val picked = mutableListOf<ShortsItem>()
        for (candidate in ranked) {
            if (picked.size >= count) break
            pool.remove(candidate.key)
            if (exclusions.excludes(candidate.preview)) continue
            shownKeys += candidate.key
            picked += ShortsItem(candidate.key, candidate.preview, candidate.reason)
        }
        if (picked.isEmpty()) return 0
        _uiState.update { state -> state.copy(items = state.items + picked) }
        return picked.size
    }

    private fun Candidate.rank(maxGenre: Double): Double {
        val genreScore = preview.genres.sumOf { genre -> genreAffinity[genre.trim().lowercase()] ?: 0.0 } /
            maxGenre / preview.genres.size.coerceAtLeast(1)
        val rating = preview.imdbRating?.toDoubleOrNull()?.coerceIn(0.0, 10.0) ?: 6.0
        return score + genreScore * GenreWeight + (rating - 6.0) * RatingWeight + jitter
    }

    /** When the queue runs dry, the feed's own best picks become the next seeds. */
    private fun refillSeedsFromFeed() {
        val items = _uiState.value.items
        val liked = _uiState.value.likedKeys
        items.asReversed()
            .sortedByDescending { it.key in liked }
            .take(SeedsPerRound * 2)
            .forEach { item ->
                if (item.key !in usedSeedKeys) {
                    pendingSeeds.addLast(
                        Seed(
                            type = item.preview.type,
                            id = item.preview.id,
                            name = item.preview.name,
                            weight = if (item.key in liked) LikeWeight else ChainWeight,
                            reason = if (item.key in liked) ShortsReasonKind.Liked else item.reason.kind,
                            sourceTitle = if (item.key in liked) null else item.reason.sourceTitle,
                        ),
                    )
                }
            }
    }

    /** With no history at all, the home catalogs' titles start the feed. */
    private fun addPopularFallback(generation: Long): Int {
        if (usedPopularFallback || generation != feedGeneration) return 0
        usedPopularFallback = true
        val home = HomeRepository.uiState.value
        val previews = (home.heroItems + home.sections.flatMap { it.items.take(12) })
            .distinctBy { shortsKey(it.type, it.id) }
        previews.forEachIndexed { index, preview ->
            val type = normalizeShortsType(preview.type)
            if (type != "movie" && type != "series") return@forEachIndexed
            val key = shortsKey(type, preview.id)
            if (key in shownKeys || key in pool) return@forEachIndexed
            pool[key] = Candidate(
                key = key,
                preview = preview.copy(type = type),
                score = PopularWeight - index * 0.01,
                bestContribution = 0.0,
                reason = ShortsReason(ShortsReasonKind.Popular),
                jitter = Random.nextDouble(0.0, JitterRange),
            )
        }
        return emitFromPool(generation, BatchEmitSize)
    }

    /** What the feed leaves out: anything watched (even one episode), in progress or already in the library. */
    private class Exclusions {
        private val watchedIds = WatchedRepository.uiState.value.items.mapTo(hashSetOf()) { it.id }
        private val progressIds = WatchProgressRepository.uiState.value.entries.mapTo(hashSetOf()) { it.parentMetaId }

        fun excludes(preview: MetaPreview): Boolean {
            val type = preview.type
            return listOfNotNull(preview.id, preview.metadataId).distinct().any { id ->
                id in watchedIds ||
                    id in progressIds ||
                    WatchedRepository.isWatched(id = id, type = type) ||
                    WatchedRepository.isFullyWatchedSeries(id = id, type = type) ||
                    LibraryRepository.isSaved(id, type)
            }
        }
    }

    private fun collectSeeds(): List<Seed> {
        WatchedRepository.ensureLoaded()
        WatchProgressRepository.ensureLoaded()
        LibraryRepository.ensureLoaded()
        val seeds = linkedMapOf<String, Seed>()
        fun offer(seed: Seed) {
            val type = normalizeShortsType(seed.type)
            if (type != "movie" && type != "series") return
            val normalized = seed.copy(type = type)
            val existing = seeds[normalized.key]
            seeds[normalized.key] = when {
                existing == null -> normalized
                // A title in several places (watched and liked, say) is a stronger signal.
                normalized.weight > existing.weight -> normalized.copy(weight = normalized.weight + SourceOverlapBonus)
                else -> existing.copy(weight = existing.weight + SourceOverlapBonus)
            }
        }

        likes.take(MaxLikeSeeds).forEachIndexed { index, like ->
            offer(Seed(like.type, like.id, like.name, LikeWeight - index * 0.1, ShortsReasonKind.Liked))
        }
        WatchProgressRepository.uiState.value.entries
            .sortedByDescending { it.lastUpdatedEpochMs }
            .distinctBy { it.parentMetaId }
            .take(MaxProgressSeeds)
            .forEachIndexed { index, entry ->
                offer(
                    Seed(
                        type = entry.parentMetaType,
                        id = entry.parentMetaId,
                        name = entry.title,
                        weight = ProgressWeight - index * 0.08,
                        reason = ShortsReasonKind.Watched,
                    ),
                )
            }
        WatchedRepository.uiState.value.items
            .sortedByDescending { it.markedAtEpochMs }
            .distinctBy { shortsKey(it.type, it.id) }
            .take(MaxWatchedSeeds)
            .forEachIndexed { index, item ->
                offer(
                    Seed(
                        type = item.type,
                        id = item.id,
                        name = item.name,
                        weight = WatchedWeight - index * 0.05,
                        reason = ShortsReasonKind.Watched,
                    ),
                )
            }
        LibraryRepository.uiState.value.items
            .take(MaxLibrarySeeds)
            .forEach { item ->
                offer(Seed(item.type, item.id, item.name, LibraryWeight, ShortsReasonKind.Watched))
            }

        // The strongest seeds go first, with a little shuffle so each refresh feels new.
        return seeds.values
            .map { it to it.weight.coerceAtLeast(0.2) + Random.nextDouble(0.0, SeedShuffle) }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    private fun enrich(item: ShortsItem) {
        val key = item.key
        if (key in _uiState.value.metaByKey || !enrichingKeys.add(key)) return
        val generation = feedGeneration
        scope.launch {
            val preview = item.preview
            val meta = withTimeoutOrNull(EnrichTimeoutMs) {
                runCatching { MetaDetailsRepository.fetch(preview.type, preview.id) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            }
            val withArtwork = meta?.let { fillArtwork(it) }
            if (generation != feedGeneration) return@launch
            // A failed fetch isn't retried this session: the card keeps the preview's details.
            if (withArtwork == null) return@launch
            // A "more like this" id can be a TMDB one while the trackers know the IMDb id: check again now that it's known.
            val watchedByImdb = withArtwork.imdbId?.let { imdbId ->
                imdbId != preview.id && (
                    WatchedRepository.isWatched(id = imdbId, type = preview.type) ||
                        WatchedRepository.isFullyWatchedSeries(id = imdbId, type = preview.type)
                    )
            } == true
            _uiState.update { state ->
                val index = state.items.indexOfFirst { it.key == key }
                if (watchedByImdb && index > settledIndex) {
                    state.copy(items = state.items.filterNot { it.key == key })
                } else {
                    state.copy(metaByKey = state.metaByKey + (key to withArtwork))
                }
            }
        }
    }

    private suspend fun fillArtwork(meta: MetaDetails): MetaDetails {
        if (!meta.background.isNullOrBlank() && !meta.logo.isNullOrBlank()) return meta
        val artwork = runCatching { AioMetadataIntegration.artwork(meta.type, meta.id) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
            ?: return meta
        return meta.copy(
            background = meta.background?.takeIf { it.isNotBlank() } ?: artwork.background ?: artwork.landscapePoster,
            logo = meta.logo?.takeIf { it.isNotBlank() } ?: artwork.logo,
            poster = meta.poster?.takeIf { it.isNotBlank() } ?: artwork.poster,
        )
    }

    private fun decodeLikes(blob: String?): List<StoredShortsLike> {
        if (blob.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(likesSerializer, blob) }.getOrDefault(emptyList())
    }

    private data class Seed(
        val type: String,
        val id: String,
        val name: String,
        val weight: Double,
        val reason: ShortsReasonKind,
        val sourceTitle: String? = null,
    ) {
        val key: String get() = shortsKey(type, id)

        /** A chained seed keeps the title that started its chain, so the card still says why it's there. */
        fun toReason(): ShortsReason = ShortsReason(reason, sourceTitle ?: name)
    }

    private data class RelatedResult(
        val genres: List<String>,
        val related: List<MetaPreview>,
    )

    private data class Candidate(
        val key: String,
        val preview: MetaPreview,
        val score: Double,
        val bestContribution: Double,
        val reason: ShortsReason,
        val jitter: Double,
    )

    private const val InitialBatchSize = 8
    private const val MoreBatchSize = 10
    private const val BatchEmitSize = 8
    private const val SeedsPerRound = 3
    private const val PrefetchAhead = 3
    private const val LoadMoreThreshold = 5
    private const val MaxStoredLikes = 200
    private const val MaxLikeSeeds = 12
    private const val MaxProgressSeeds = 15
    private const val MaxWatchedSeeds = 25
    private const val MaxLibrarySeeds = 10

    private const val LikeWeight = 4.0
    private const val ProgressWeight = 3.0
    private const val WatchedWeight = 2.5
    private const val LibraryWeight = 1.2
    private const val ChainWeight = 1.0
    private const val PopularWeight = 1.0
    private const val SourceOverlapBonus = 0.5
    private const val OverlapBonus = 1.25
    private const val RankDecay = 0.04
    private const val MinRankFactor = 0.3
    private const val GenreWeight = 1.5
    private const val RatingWeight = 0.25
    private const val JitterRange = 0.6
    private const val SeedShuffle = 0.8

    private const val SeedTimeoutMs = 20_000L
    private const val EnrichTimeoutMs = 25_000L
}
