package com.nuvio.app.features.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.touchlab.kermit.Logger
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.heldWhileScrolling
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.servers.ServerItemRef
import com.nuvio.app.features.tracking.TrackingListStatus
import com.nuvio.app.features.watched.watchedItemKeys
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.buildContinueWatchingEpisodeSubtitle
import com.nuvio.app.features.watchprogress.nextUpDismissKey
import com.nuvio.app.features.watchprogress.parseReleaseDateToEpochMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val UPCOMING_HOUR_MS = 3_600_000L
private const val UPCOMING_RECHECK_MS = 12 * UPCOMING_HOUR_MS
private const val UPCOMING_FAILURE_RETRY_MS = 15 * 60_000L
private const val UPCOMING_START_DELAY_MS = 5_000L
private const val UPCOMING_ADDON_WAIT_MS = 15_000L
private const val UPCOMING_FETCH_BATCH = 4
private const val UPCOMING_MAX_RELEASES = 12

/** Raised when titles looked up by an older version are missing something; those are looked up again. */
private const val UPCOMING_LOOKUP_VERSION = 2

private val UpcomingYearPattern = Regex("\\d{4}")
private val UpcomingSeriesTypes = setOf("series", "tv", "show", "tvshow", "anime")

/** An unreleased episode of a library show, or an unreleased library movie (without season and episode). */
@Serializable
internal data class LibraryUpcomingRelease(
    val videoId: String,
    val released: String,
    val season: Int? = null,
    val episode: Int? = null,
    val title: String? = null,
    val thumbnail: String? = null,
    val overview: String? = null,
)

/** A library title and what is still to be released of it, soonest first; empty when nothing is announced. */
@Serializable
internal data class LibraryUpcomingTitle(
    val contentId: String,
    val contentType: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val landscapePoster: String? = null,
    val logo: String? = null,
    val releases: List<LibraryUpcomingRelease> = emptyList(),
    val checkedAtEpochMs: Long,
    val lookupVersion: Int = 0,
)

private fun LibraryItem.isUpcomingSeries(): Boolean = type.trim().lowercase() in UpcomingSeriesTypes

private fun LibraryItem.isUpcomingMovie(): Boolean = type.trim().equals("movie", ignoreCase = true)

/** Library titles that may have something to be released, whether or not any of them was ever watched. */
internal fun libraryUpcomingCandidates(
    items: List<LibraryItem>,
    watchedKeys: Set<String>,
    currentYear: Int?,
    isDropped: (String) -> Boolean,
): List<LibraryItem> = items
    .filter { item ->
        item.id.isNotBlank() &&
            !ServerItemRef.isServerId(item.id) &&
            item.status != TrackingListStatus.DROPPED &&
            item.listKeys.none { key -> key.endsWith(":status:dropped") }
    }
    .filter { item ->
        when {
            item.isUpcomingSeries() -> true
            item.isUpcomingMovie() -> {
                val year = item.releaseInfo?.let { info -> UpcomingYearPattern.find(info)?.value?.toIntOrNull() }
                (year == null || currentYear == null || year >= currentYear - 1) &&
                    watchedItemKeys(item.type, item.id).none { key -> key in watchedKeys }
            }
            else -> false
        }
    }
    .distinctBy { item -> item.id }
    .filterNot { item -> isDropped(item.id) }
    .sortedByDescending { item -> item.savedAtEpochMs }

/** What is still to be released of [item], soonest first. */
internal fun upcomingReleasesOf(item: LibraryItem, meta: MetaDetails, nowEpochMs: Long): List<LibraryUpcomingRelease> {
    fun isAhead(released: String?): Boolean =
        parseReleaseDateToEpochMs(released)?.let { epochMs -> epochMs > nowEpochMs } == true

    if (item.isUpcomingMovie()) {
        val released = listOf(meta.releaseDate, item.releaseInfo)
            .firstOrNull { value -> parseReleaseDateToEpochMs(value) != null }
            ?.takeIf(::isAhead)
            ?: return emptyList()
        return listOf(LibraryUpcomingRelease(videoId = meta.defaultVideoId ?: item.id, released = released))
    }

    // Providers repeat the title's background for an episode without a picture of its own.
    fun MetaVideo.ownThumbnail(): String? = listOf(addonThumbnail, thumbnail)
        .firstOrNull { url -> !url.isNullOrBlank() && url != meta.background }

    fun listedEpisode(season: Int, episode: Int): MetaVideo? =
        meta.videos.firstOrNull { video -> video.season == season && video.episode == episode }

    val episodes = meta.videos.mapNotNull { video ->
        val season = video.season?.takeIf { it > 0 } ?: return@mapNotNull null
        val episode = video.episode ?: return@mapNotNull null
        val released = video.released?.takeIf(::isAhead) ?: return@mapNotNull null
        LibraryUpcomingRelease(
            videoId = video.id,
            released = released,
            season = season,
            episode = episode,
            title = video.title.takeIf(String::isNotBlank),
            thumbnail = video.ownThumbnail(),
            overview = video.overview,
        )
    }
    if (episodes.isNotEmpty()) {
        return episodes
            .sortedWith(
                compareBy(
                    { parseReleaseDateToEpochMs(it.released) },
                    { it.season },
                    { it.episode },
                ),
            )
            .take(UPCOMING_MAX_RELEASES)
    }
    meta.nextEpisodeToAir?.takeIf { next -> next.season > 0 && isAhead(next.airDate) }?.let { next ->
        // The addon may list the episode without its date.
        val listed = listedEpisode(next.season, next.episode)
        return listOf(
            LibraryUpcomingRelease(
                videoId = "${item.id}:${next.season}:${next.episode}",
                released = next.airDate,
                season = next.season,
                episode = next.episode,
                title = next.title,
                thumbnail = listed?.ownThumbnail(),
                overview = listed?.overview,
            ),
        )
    }
    // An announced show without an episode list yet: its first air date is its first episode's.
    val firstAired = meta.releaseDate?.takeIf(::isAhead) ?: return emptyList()
    return listOf(
        LibraryUpcomingRelease(
            videoId = "${item.id}:1:1",
            released = firstAired,
            season = 1,
            episode = 1,
            thumbnail = listedEpisode(1, 1)?.ownThumbnail(),
        ),
    )
}

private fun LibraryUpcomingTitle.toUpcomingItem(release: LibraryUpcomingRelease) = ContinueWatchingItem(
    parentMetaId = contentId,
    parentMetaType = contentType,
    videoId = release.videoId,
    title = name,
    subtitle = buildContinueWatchingEpisodeSubtitle(
        seasonNumber = release.season,
        episodeNumber = release.episode,
        episodeTitle = release.title,
    ),
    imageUrl = release.thumbnail ?: background ?: poster,
    logo = logo,
    poster = poster,
    background = background,
    landscapePoster = landscapePoster,
    seasonNumber = release.season,
    episodeNumber = release.episode,
    episodeTitle = release.title,
    episodeThumbnail = release.thumbnail,
    pauseDescription = release.overview,
    released = release.released,
    isNextUp = true,
    resumePositionMs = 0L,
    durationMs = 0L,
    progressFraction = 0f,
)

/** One card per library title for the next thing to be released of it. */
internal fun libraryUpcomingItems(
    titles: List<LibraryUpcomingTitle>,
    dismissedNextUpKeys: Set<String>,
    hiddenContentIds: Set<String>,
    nowEpochMs: Long,
): List<ContinueWatchingItem> = titles.mapNotNull { title ->
    if (title.contentId in hiddenContentIds) return@mapNotNull null
    if (nextUpDismissKey(title.contentId, null, null) in dismissedNextUpKeys) return@mapNotNull null
    title.releases
        .firstOrNull { release -> (parseReleaseDateToEpochMs(release.released) ?: 0L) > nowEpochMs }
        ?.let(title::toUpcomingItem)
}

/**
 * Adds [libraryItems] to the Upcoming row, soonest first. A show in the other rows still gets its upcoming episode
 * here, unless it is shuffled; a title already in the row, or a movie in another row, isn't repeated.
 */
internal fun mergeLibraryUpcomingItems(
    upcomingItems: List<ContinueWatchingItem>,
    otherItems: List<ContinueWatchingItem>,
    libraryItems: List<ContinueWatchingItem>,
): List<ContinueWatchingItem> {
    if (libraryItems.isEmpty()) return upcomingItems
    val shownIds = upcomingItems.mapTo(mutableSetOf()) { it.parentMetaId }
    otherItems.forEach { item ->
        if (item.shufflePlayback || item.seasonNumber == null) shownIds += item.parentMetaId
    }
    val added = libraryItems.filter { item -> shownIds.add(item.parentMetaId) }
    if (added.isEmpty()) return upcomingItems
    return (upcomingItems + added).sortedBy { item -> parseReleaseDateToEpochMs(item.released) ?: Long.MAX_VALUE }
}

/** Looks up what is still to be released of library titles, and remembers it across launches. */
internal object LibraryUpcomingRepository {
    private val log = Logger.withTag("LibraryUpcoming")
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _titles = MutableStateFlow<Map<String, LibraryUpcomingTitle>>(emptyMap())
    val titles: StateFlow<Map<String, LibraryUpcomingTitle>> = _titles.asStateFlow()

    private var loadedProfileId: Int? = null
    private var job: Job? = null
    private var jobItems: List<LibraryItem> = emptyList()
    private val failedAtEpochMs = mutableMapOf<String, Long>()

    /** Checks the [candidates] that are due. Call on the main thread. */
    fun refresh(profileId: Int, candidates: List<LibraryItem>) {
        if (loadedProfileId != profileId) {
            job?.cancel()
            job = null
            jobItems = emptyList()
            failedAtEpochMs.clear()
            _titles.value = load()
            loadedProfileId = profileId
        }
        if (candidates.isEmpty()) return
        if (job?.isActive == true && jobItems == candidates) return
        job?.cancel()
        jobItems = candidates
        job = scope.launch {
            delay(UPCOMING_START_DELAY_MS)
            withTimeoutOrNull(UPCOMING_ADDON_WAIT_MS) {
                AddonRepository.uiState.first { state -> !state.addons.hasPendingEnabledManifests() }
            }
            check(profileId, candidates)
        }
    }

    /** Forgets everything found for [profileId], and looks it up again. Call on the main thread. */
    fun clear(profileId: Int) {
        val candidates = if (loadedProfileId == profileId) jobItems else emptyList()
        job?.cancel()
        job = null
        jobItems = emptyList()
        failedAtEpochMs.clear()
        LibraryUpcomingStorage.savePayload("")
        _titles.value = emptyMap()
        loadedProfileId = profileId
        refresh(profileId, candidates)
    }

    private suspend fun check(profileId: Int, candidates: List<LibraryItem>) {
        val now = WatchProgressClock.nowEpochMs()
        val candidateIds = candidates.mapTo(mutableSetOf()) { it.id }
        val due = candidates.filter { item ->
            val checked = _titles.value[item.id]
            val failedAt = failedAtEpochMs[item.id]
            (checked == null || checked.lookupVersion != UPCOMING_LOOKUP_VERSION ||
                now - checked.checkedAtEpochMs >= UPCOMING_RECHECK_MS) &&
                (failedAt == null || now - failedAt >= UPCOMING_FAILURE_RETRY_MS)
        }
        due.chunked(UPCOMING_FETCH_BATCH).forEach { batch ->
            val results = coroutineScope {
                batch.map { item ->
                    async { item to lookUp(item, isRecheck = item.id in _titles.value) }
                }.awaitAll()
            }
            if (ProfileRepository.activeProfileId != profileId) return
            results.forEach { (item, title) ->
                if (title == null) failedAtEpochMs[item.id] = now else failedAtEpochMs.remove(item.id)
            }
            val found = results.mapNotNull { (_, title) -> title }
            if (found.isEmpty()) return@forEach
            _titles.value = _titles.value.filterKeys { it in candidateIds } + found.associateBy { it.contentId }
        }
        if (due.isEmpty() || ProfileRepository.activeProfileId != profileId) return
        val payload = withContext(Dispatchers.Default) { json.encodeToString(_titles.value.values.toList()) }
        if (ProfileRepository.activeProfileId == profileId) LibraryUpcomingStorage.savePayload(payload)
    }

    private suspend fun lookUp(item: LibraryItem, isRecheck: Boolean): LibraryUpcomingTitle? {
        val meta = try {
            MetaDetailsRepository.fetch(item.type, item.id, cacheResult = false, useCache = !isRecheck)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.w(error) { "Upcoming lookup failed for ${item.id}" }
            null
        } ?: return null
        val now = WatchProgressClock.nowEpochMs()
        val releases = withContext(Dispatchers.Default) { upcomingReleasesOf(item, meta, now) }
        val title = LibraryUpcomingTitle(
            contentId = item.id,
            contentType = item.type,
            name = item.name.ifBlank { meta.name },
            checkedAtEpochMs = now,
            lookupVersion = UPCOMING_LOOKUP_VERSION,
        )
        if (releases.isEmpty()) return title
        return title.copy(
            poster = item.poster ?: meta.poster,
            background = item.banner ?: meta.background,
            landscapePoster = item.landscapePoster ?: meta.landscapePoster,
            logo = item.logo ?: meta.logo,
            releases = releases,
        )
    }

    private fun load(): Map<String, LibraryUpcomingTitle> {
        val payload = LibraryUpcomingStorage.loadPayload()?.takeIf(String::isNotBlank) ?: return emptyMap()
        return runCatching { json.decodeFromString<List<LibraryUpcomingTitle>>(payload) }
            .getOrDefault(emptyList())
            .associateBy { it.contentId }
    }
}

/** The library's upcoming releases for Home; empty while [enabled] is false. */
@Composable
internal fun rememberLibraryUpcomingItems(
    profileId: Int,
    enabled: Boolean,
    watchedKeys: Set<String>,
    dismissedNextUpKeys: Set<String>,
    hiddenContentIds: Set<String>,
    isScrolling: () -> Boolean,
): List<ContinueWatchingItem> {
    val libraryState by remember {
        LibraryRepository.ensureLoaded()
        LibraryRepository.uiState
    }.collectAsStateWithLifecycle()
    // Titles are looked up in batches, and each batch recomposes Home.
    val titles by remember(isScrolling) {
        LibraryUpcomingRepository.titles.heldWhileScrolling(isScrolling) { shown, _ -> shown == null }
    }.collectAsStateWithLifecycle(initialValue = LibraryUpcomingRepository.titles.value)
    val candidates = remember(enabled, libraryState.items, watchedKeys, hiddenContentIds) {
        if (!enabled) {
            emptyList()
        } else {
            libraryUpcomingCandidates(
                items = libraryState.items,
                watchedKeys = watchedKeys,
                currentYear = CurrentDateProvider.todayIsoDate().take(4).toIntOrNull(),
                isDropped = WatchProgressRepository::isDroppedShow,
            )
        }
    }
    ScreenActivityEffect(profileId, candidates) { active ->
        if (active) LibraryUpcomingRepository.refresh(profileId, candidates)
    }

    // Moves on to the next episode once the one shown is released.
    var nowEpochMs by remember { mutableStateOf(WatchProgressClock.nowEpochMs()) }
    ScreenActivityEffect(titles) { active ->
        while (active) {
            val now = WatchProgressClock.nowEpochMs()
            nowEpochMs = now
            val next = titles.values
                .flatMap { it.releases }
                .mapNotNull { parseReleaseDateToEpochMs(it.released) }
                .filter { it > now }
                .minOrNull()
                ?: break
            delay((next - now + 1_000L).coerceAtMost(UPCOMING_HOUR_MS))
        }
    }

    return remember(candidates, titles, dismissedNextUpKeys, hiddenContentIds, nowEpochMs) {
        libraryUpcomingItems(
            titles = candidates.mapNotNull { item -> titles[item.id] },
            dismissedNextUpKeys = dismissedNextUpKeys,
            hiddenContentIds = hiddenContentIds,
            nowEpochMs = nowEpochMs,
        )
    }
}
