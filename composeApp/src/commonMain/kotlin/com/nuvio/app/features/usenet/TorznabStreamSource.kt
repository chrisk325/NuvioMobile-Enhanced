package com.nuvio.app.features.usenet

import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.supports
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.LocalDebridAvailabilityService
import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamDebridCacheState
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** The streams a Torznab search lists, and messages for the indexers that failed. */
data class TorznabSearchResult(val streams: List<StreamItem>, val failures: List<String>)

/**
 * Torznab searches: torrents from Jackett, Prowlarr or any Torznab indexer, played through the
 * debrid service chosen in Integrations (TorBox or Premiumize). Each release becomes a torrent
 * stream that the debrid service is asked about in one batch; uncached ones are hidden unless the
 * user chose to see them. Playing one goes the way an addon's torrent does, through the debrid resolver.
 */
internal class TorznabSearcher(private val service: BuiltInUsenetService, private val client: NewznabClient) {
    suspend fun search(config: UsenetSourceConfiguration, type: String, videoId: String, season: Int?,
        episode: Int?, contentId: String?): TorznabSearchResult? {
        val torznab = config.torznab
        if (!torznab.ready || !torrentDebridReady()) return null
        val search = service.torrentReleases(config, type, videoId, season, episode, contentId) ?: return null
        val candidates = search.releases.take(MAX_CANDIDATES)
        // Releases that gave only a .torrent link cost a request each: only the best few are read.
        val readable = candidates.filter { it.infoHash == null }.take(MAX_HASH_READS).map { it.nzbUrl }.toSet()
        val permits = Semaphore(HASH_READS_AT_ONCE)
        val hashed = coroutineScope {
            candidates.map { release ->
                async {
                    when {
                        release.infoHash != null -> release
                        release.nzbUrl !in readable -> null
                        else -> permits.withPermit {
                            withTimeoutOrNull(HASH_READ_TIMEOUT_MS) { client.torrentInfoHash(release.nzbUrl) }
                        }?.let { release.copy(infoHash = it) }
                    }
                }
            }.awaitAll()
        }.filterNotNull().distinctBy { it.infoHash }
        val streams = hashed.mapNotNull { service.torrentStream(it, config, search) }
        if (streams.isEmpty()) return TorznabSearchResult(emptyList(), search.failures)
        val group = AddonStreamGroup(TorznabConfiguration.GROUP_NAME, TORZNAB_GROUP_ID, streams)
        val checked = LocalDebridAvailabilityService.annotateCachedAvailability(listOf(group), setOf(TORZNAB_GROUP_ID))
            .first().streams
        val listed = if (torznab.onlyCached) {
            // An unanswered cache check keeps its streams: hiding everything would hide the outage.
            checked.filter { it.debridCacheStatus?.state != StreamDebridCacheState.NOT_CACHED }
        } else {
            // Cached first, which play at once, each part in the ranked order.
            checked.sortedBy { if (it.debridCacheStatus?.state == StreamDebridCacheState.NOT_CACHED) 1 else 0 }
        }
        return TorznabSearchResult(listed.take(torznab.resultLimit), search.failures)
    }

    private companion object {
        const val MAX_CANDIDATES = 200
        const val MAX_HASH_READS = 40
        const val HASH_READS_AT_ONCE = 6
        const val HASH_READ_TIMEOUT_MS = 8_000L
    }
}

/** Whether Integrations has a debrid service that plays torrents: without one Torznab is not searched. */
internal fun torrentDebridReady(): Boolean {
    val settings = DebridSettingsRepository.snapshot()
    return settings.canResolvePlayableLinks && settings.activeResolverCredential?.provider
        ?.supports(DebridProviderCapability.LocalTorrentResolve) == true
}

/** The Torznab search as one source of a stream search: one group, delivered once. */
internal class TorznabStreamSource(
    private val config: UsenetSourceConfiguration,
    private val type: String,
    private val videoId: String,
    private val season: Int?,
    private val episode: Int?,
    private val contentId: String? = null,
) {
    val addonId: String get() = TORZNAB_GROUP_ID
    val addonName: String get() = TorznabConfiguration.GROUP_NAME

    /** Changes with any Torznab setting, so a held search for an older setup is not reused. */
    val configurationKey: String get() = config.torznab.hashCode().toString(16)

    fun loadingGroup(): AddonStreamGroup =
        AddonStreamGroup(addonName = addonName, addonId = addonId, streams = emptyList(), isLoading = true)

    /** Never throws: a failed search is the group, empty, with the first failure. */
    suspend fun load(): AddonStreamGroup {
        val result = try {
            UsenetPlatform.searchTorznab(config, type, videoId, season, episode, contentId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return AddonStreamGroup(addonName, addonId, result?.streams.orEmpty(), isLoading = false,
            error = result?.failures?.firstOrNull()?.takeIf { result.streams.isEmpty() })
    }

    companion object {
        /** The search for this title, or null when Torznab is off, has no debrid service, or cannot search it. */
        fun create(type: String, videoId: String, season: Int?, episode: Int?, contentId: String? = null): TorznabStreamSource? {
            if (!UsenetRepository.isSupported) return null
            val config = UsenetRepository.sources()
            if (!config.torznab.ready || !torrentDebridReady()) return null
            if (!UsenetStreamSource.canSearch(type, videoId, season, episode)) return null
            return TorznabStreamSource(config, type, videoId, season, episode, contentId)
        }
    }
}
