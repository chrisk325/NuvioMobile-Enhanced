package com.nuvio.app.features.usenet

import com.nuvio.app.features.debrid.DebridTemplateBytes
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.parseRuntimeMinutes
import com.nuvio.app.features.player.skip.SimklIdResolver
import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamBadge
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamProxyHeaders
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.tmdb.TmdbService
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The TMDB lookups a search makes; tests replace them. */
internal interface UsenetMetadataSource {
    /** [details], a series', give its names and years; a movie's are looked up here. */
    suspend fun title(imdbId: String?, tmdbId: String?, videoId: String, series: Boolean,
        details: UsenetSeriesDetails? = null, lookupIds: Boolean = true): UsenetTitleMetadata

    /** A series' TMDB id and details, read once for its metadata and its seasons' episode counts. */
    suspend fun series(tmdbId: String?, videoId: String): UsenetSeriesDetails?
}

internal object TmdbUsenetMetadataSource : UsenetMetadataSource {
    override suspend fun title(imdbId: String?, tmdbId: String?, videoId: String, series: Boolean,
        details: UsenetSeriesDetails?, lookupIds: Boolean) =
        UsenetMetadata.title(imdbId, tmdbId, videoId, series, details, lookupIds)

    override suspend fun series(tmdbId: String?, videoId: String) = UsenetMetadata.series(tmdbId, videoId)
}

/** The metas and Simkl mapping that give an anime catalog's ids their IMDb equivalent; tests replace them. */
internal interface UsenetCatalogSource {
    /** The meta the details page holds under [id]; nothing is fetched. */
    suspend fun heldMeta(type: String, id: String): MetaDetails?

    /** The meta of [id] from the addons that serve it. */
    suspend fun fetchedMeta(type: String, id: String): MetaDetails?

    /** Simkl's ids for an anime catalog's [source] id; null when Simkl is not set up or does not know it. */
    suspend fun simklIds(source: String, id: String): SimklIdResolver.ResolvedIds?

    suspend fun simklEpisodes(simklId: Long, type: String): List<SimklIdResolver.EpisodeMapping>

    /** The IMDb id of TVDB's series [tvdbId], as TMDB finds it; null when unknown. */
    suspend fun tvdbImdbId(tvdbId: Int): String? = null
}

/** The app's metas and Simkl mapping, whose caches are kept on the main thread. */
internal object AppUsenetCatalogSource : UsenetCatalogSource {
    override suspend fun heldMeta(type: String, id: String) =
        withContext(Dispatchers.Main) { MetaDetailsRepository.peek(type, id) }

    override suspend fun fetchedMeta(type: String, id: String) =
        withContext(Dispatchers.Main) { MetaDetailsRepository.fetch(type, id) }

    override suspend fun simklIds(source: String, id: String) =
        withContext(Dispatchers.Main) { SimklIdResolver.resolveIds(source, id) }

    override suspend fun simklEpisodes(simklId: Long, type: String) =
        withContext(Dispatchers.Main) { SimklIdResolver.getEpisodeMapping(simklId, type) }

    override suspend fun tvdbImdbId(tvdbId: Int) = TmdbService.tvdbToImdb(tvdbId)
}

/** The wording of results and failures, as format patterns; English where no translation is loaded. */
internal data class UsenetLabels(
    val indexerPaused: String = "%1\$s: indexer limit reached, paused until %2\$s.",
    val indexerFailed: String = "%1\$s: indexer search failed. Check the API URL, key and limits.",
    val sizeSeasonShare: String = "%1\$s whole season (~%2\$s per episode)",
    val sizePackShare: String = "%1\$s whole pack (~%2\$s per episode)",
    val sizeSeason: String = "%1\$s (whole season)",
    val sizePack: String = "%1\$s (whole pack)",
)

/** The source id of the Torznab group among the addon groups. */
const val TORZNAB_GROUP_ID = "builtin:torznab"

/** A Torznab search's releases, best first; [failures] are messages for the indexers that failed. */
internal class TorrentSearch(val releases: List<UsenetRelease>, val series: Boolean,
    val seasonEpisodes: Map<Int, Int>?, val failures: List<String>, val text: UsenetLabels)

/** A value one search's coroutines share: set by one, read by the others. */
private class Shared<T>(@Volatile var value: T)

/** How a listed release, and its upload's other episodes, last went. */
private class ListedOutcome(val failed: Boolean, val played: Boolean, val sibling: SiblingOutcome?)

internal class BuiltInUsenetService(
    private val client: NewznabClient,
    private val metadata: UsenetMetadataSource = TmdbUsenetMetadataSource,
    private val unplayable: UnplayableReleases? = null,
    private val labels: suspend () -> UsenetLabels = { UsenetLabels() },
    /** Counts each indexer's searches; null in unit tests that do not look. */
    private val stats: UsenetSourceStats? = null,
    /** The metas and Simkl mapping that give an anime catalog's ids their IMDb equivalent; null in unit tests without them. */
    private val catalog: UsenetCatalogSource? = null,
    /** Whether results show the size badge; unit tests keep the size in the details. */
    private val sizeBadges: suspend () -> Boolean = { false },
    /** RemuxDB's probes of a title's releases, by IMDb id, season and episode; none in unit tests. */
    private val remuxDb: suspend (imdbId: String, season: Int?, episode: Int?) -> List<RemuxDbVersion> = { _, _, _ -> emptyList() },
) {
    /** [contentId] is the title's own id, its meta's, when known. */
    fun search(config: UsenetSourceConfiguration, type: String, videoId: String,
        season: Int?, episode: Int?, groupName: String = BUILT_IN_USENET_GROUP_NAME,
        groupId: String = BUILT_IN_USENET_GROUP_ID, contentId: String? = null): Flow<UsenetSearchUpdate> = flow {
        if (!config.ready) return@flow
        val series = builtInUsenetSeries(type) ?: return@flow
        val text = labels()
        val (idSeason, idEpisode) = episodeNumbers(videoId)
        val baseImdb = videoId.substringBefore(':').takeIf { it.matches(Regex("tt\\d+")) }
        val baseTmdb = videoId.removePrefix("tmdb:").substringBefore(':')
            .takeIf { it.toIntOrNull() != null }
        // Indexers do not know an anime catalog's ids: the title, its meta or Simkl give the IMDb id and numbering.
        val equivalent = if (baseImdb == null && baseTmdb == null) {
            catalogImdbEquivalent(type, videoId, series, season, episode, contentId)
        } else null
        // An anime catalog's episode id holds no season: kitsu:46474:5 is its show's fifth episode.
        val absolute = if (series) absoluteAnimeEpisodeNumber(videoId) else null
        val resolvedSeason = equivalent?.season ?: season ?: (if (absolute != null) 1 else idSeason)
        val resolvedEpisode = equivalent?.episode ?: episode ?: absolute ?: idEpisode
        usenetLog("UsenetSearch", "$type $videoId (title $contentId): searched as " +
            (if (series) "S${resolvedSeason}E$resolvedEpisode" else "a movie") + ", IMDb ${baseImdb ?: equivalent?.imdbId}")
        // The episode as searched, which picks its file in a pack, when it differs from the player's.
        val searched = if (equivalent?.season != null && equivalent.episode != null) equivalent.season to equivalent.episode else null
        // TMDB finds the show by its IMDb id when the video id is a catalog's own.
        val lookupId = equivalent?.imdbId ?: videoId
        val request = UsenetSearchRequest(baseImdb ?: equivalent?.imdbId, baseTmdb, season = resolvedSeason,
            episode = resolvedEpisode, series = series)
        if (series && (resolvedSeason == null || resolvedSeason < 0 || resolvedEpisode == null || resolvedEpisode < 1)) return@flow
        // Read once, when a result first has a size to give a bitrate for.
        var runtimeRead = false
        var runtime: Int? = null
        suspend fun runtime(): Int? {
            if (!runtimeRead) {
                runtime = heldRuntime(type, listOfNotNull(contentId, baseImdb, baseTmdb?.let { "tmdb:$it" }), videoId,
                    season ?: idSeason, episode ?: idEpisode)
                runtimeRead = true
            }
            return runtime
        }
        // An "original" language rule needs the title's original language on each release.
        val needsOriginal = config.audioRules.needsOriginal(UsenetCriterion.AUDIO_LANGUAGE in config.effectivePriority) ||
            config.subtitleRules.needsOriginal(UsenetCriterion.SUBTITLE_LANGUAGE in config.effectivePriority)
        // Indexers that only search by title need no IMDb or TVDB id.
        val lookupIds = config.indexers.any { it.enabled && it.searchMode != UsenetSearchMode.FORCED_QUERY }
        val profile = config.ranking.profile()
        val sizeBadge = try { sizeBadges() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { false }
        coroutineScope {
            // A failed child would cancel this scope; keep lookup failures per indexer.
            // A series' TMDB id and details, asked for once: its metadata and its seasons' episode counts
            // read them. Null when its TMDB id could not be looked up.
            val seriesLookup = if (!series) null else async {
                try { metadata.series(request.tmdbId, lookupId) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            }
            // Results are checked against the title's names and year, asked for alongside the indexers.
            val titleLookup = async {
                try {
                    val details = seriesLookup?.await()
                    metadata.title(request.imdbId, request.tmdbId, lookupId, series, details, lookupIds).let { found ->
                        request.copy(imdbId = found.imdbId, tmdbId = found.tmdbId, tvdbId = found.tvdbId,
                            title = found.title, originalTitle = found.originalTitle,
                            otherTitles = found.otherTitles, year = found.year,
                            seasonYear = details?.seasonYear(request.season), lastYear = found.lastYear,
                            countries = found.countries, votes = found.votes,
                            originalLanguage = found.originalLanguage,
                            namesakes = found.title?.let { title -> namesakes(found.sameTitleSeries, title, found.tmdbId) })
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            }
            // Only a title search needs the catalog fallback: when TMDB gave no title, the title's meta
            // names it. Shared across indexers, including retries.
            val titleSearch = async(start = CoroutineStart.LAZY) {
                val details = titleLookup.await()
                if (!details?.title.isNullOrBlank()) return@async details
                // A catalog can number anime by absolute episode or by cour. Use its mapped show's title.
                // Its own title only when nothing gave the mapped show's: a search with nothing to look for finds nothing.
                val ids = if (series && animeMetaId(videoId, series) != null) {
                    listOfNotNull(equivalent?.imdbId).ifEmpty { listOfNotNull(contentId, animeMetaId(videoId, series)).distinct() }
                } else listOfNotNull(contentId, request.imdbId, baseTmdb?.let { "tmdb:$it" }, baseTmdb,
                        animeMetaId(videoId, series = false).takeUnless { series }, videoId.takeUnless { series }).distinct()
                val meta = ids.firstNotNullOfOrNull { heldMeta(type, it) }
                    ?: ids.firstOrNull()?.let { fetchedMeta(type, it) } ?: return@async null
                val title = meta.name.takeIf { it.isNotBlank() } ?: return@async null
                (details ?: request).copy(title = title,
                    year = details?.year ?: meta.releaseInfo?.take(4)?.toIntOrNull())
            }
            // A series' metadata, once it came within a few seconds: it tells the series' releases from
            // another series' of its name. Like the episode counts, the list never waits for it, and is
            // arranged again when it comes.
            val seriesFacts = Shared<UsenetSearchRequest?>(null)
            val factsLookup = if (!series) null else launch {
                withTimeoutOrNull(ID_CHECK_WAIT_MS) { titleLookup.await() }?.let { seriesFacts.value = it }
            }
            val releases = mutableListOf<UsenetRelease>()
            // What RemuxDB probed of this title's releases, asked for alongside the indexers. The list
            // never waits for it; it is arranged again when it comes, its releases told by their files.
            val remuxVersions = Shared<List<RemuxDbVersion>?>(null)
            val remuxLookup = request.imdbId?.let { imdb ->
                val (remuxSeason, remuxEpisode) = if (series) resolvedSeason to resolvedEpisode else null to null
                launch {
                    remuxVersions.value = try { remuxDb(imdb, remuxSeason, remuxEpisode) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { emptyList() }
                }
            }
            val remuxMatched = HashMap<String, UsenetRelease>()
            fun remuxKnown() = remuxVersions.value?.isNotEmpty() == true
            // The releases, each with its file's probe when RemuxDB has one.
            fun current(): List<UsenetRelease> {
                val versions = remuxVersions.value?.takeIf { it.isNotEmpty() } ?: return releases
                return releases.map { release ->
                    remuxMatched.getOrPut(release.indexerId + "|" + release.nzbUrl) {
                        RemuxDb.match(versions, release.nzbUrl)?.let { release.withRemuxDb(it.probe) } ?: release
                    }
                }
            }
            val servers = config.servers()
            // Each season's episode count lets season packs be filtered and sorted by their size per
            // episode. The show's seasons are read once the first pack shows up, and the list never
            // waits for them.
            val seasonEpisodes = Shared<Map<Int, Int>?>(null)
            val seasonLookup = if (seriesLookup == null) null else launch(start = CoroutineStart.LAZY) {
                val counts = withTimeoutOrNull(SEASON_LOOKUP_TIMEOUT_MS) { seriesLookup.await()?.episodeCounts }
                seasonEpisodes.value = counts
            }
            // A series' releases its names leave to it, once its metadata is known.
            fun ofSeries(found: List<UsenetRelease>): List<UsenetRelease> = seriesFacts.value?.let {
                NewznabProtocol.withoutNamesakeReleases(it, NewznabProtocol.seriesResultsOf(it, found))
            } ?: found
            fun seasonCounts(): Map<Int, Int>? = seasonEpisodes.value
            fun posted(release: UsenetRelease) = release.publishedAt.takeIf { it > 0 }
            // Each release's outcome is looked up once per list, by nzbUrl.
            fun outcomes(): Map<String, ListedOutcome> = releases.associate {
                val known = unplayable?.outcome(it.nzbUrl, it.title, it.size, servers, posted(it)) ?: ReleaseOutcome()
                it.nzbUrl to ListedOutcome(known.failed, known.played, unplayable?.sibling(it.title, servers, posted(it)))
            }
            // Releases that already failed for good with these providers go last, still selectable;
            // ones that played recently go first when chosen.
            fun arranged(outcomes: Map<String, ListedOutcome>): List<UsenetRelease> {
                val ranks = outcomes.mapValues { (_, it) ->
                    outcomeRank(it.failed || it.sibling?.blank == true, it.played, config.availableFirst)
                }
                // Across indexers: one indexer's release named with a newer series' year tells another's bare names apart.
                val ofSeries = ofSeries(current())
                // An indexer searched both by ID and by title finds some releases twice: kept once.
                val searchedTwice = config.indexers.filter { it.searchMode == UsenetSearchMode.BOTH }.map { it.id }.toSet()
                val matches = if (config.hideDuplicates || searchedTwice.isEmpty()) ofSeries
                    else ofSeries.groupBy { it.indexerId }.flatMap { (id, copies) ->
                        if (id in searchedTwice) {
                            NewznabProtocol.withoutDuplicates(copies, config, seasonEpisodes = seasonCounts(), series = series)
                        } else copies
                    }
                val listed = if (config.hideDuplicates) {
                    NewznabProtocol.withoutDuplicates(matches, config, seasonEpisodes = seasonCounts(), series = series)
                } else {
                    matches
                }
                return NewznabProtocol.arrange(listed, config, seasonEpisodes = seasonCounts(), series = series) {
                    ranks[it.nzbUrl] ?: 1
                }
            }
            val enabled = config.indexers.filter { it.enabled }
            // Every indexer is searched at once unless the user chose priority fallback: then equal
            // priorities are searched together and lower ones only when nothing playable was found.
            val tiers = if (config.indexerFallback) enabled.groupBy { it.priority }.entries.sortedBy { it.key }.map { it.value } else listOf(enabled)
            for (tier in tiers) {
                val results = Channel<Pair<UsenetIndexer, Result<List<UsenetRelease>>>>(Channel.UNLIMITED)
                val jobs = tier.map { indexer ->
                    launch {
                        val result = try {
                            val caps = client.capabilities(indexer)
                            // A series' results, found by ID or by title, are checked as found when its
                            // metadata is already known, so that results of another series alone are
                            // asked again by title; a movie's title results were checked by the search,
                            // which had its year.
                            val found = searchIndexer(indexer, request, caps, config.indexerResults(indexer),
                                titleLookup, titleSearch) { releases ->
                                seriesChecked(indexer, releases, titleSearch.takeIf { it.isCompleted }?.await()
                                    ?: seriesFacts.value ?: titleLookup.takeIf { it.isCompleted }?.await())
                            }
                            val original = if (needsOriginal) titleLookup.await()?.originalLanguage else null
                            Result.success(if (original == null) found else found.map { it.copy(originalLanguage = original) })
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { Result.failure(e) }
                        countSearch(indexer, if (series) ContentKind.SHOW else ContentKind.MOVIE, result)
                        results.send(indexer to result)
                    }
                }
                launch { jobs.joinAll(); results.close() }
                val tierStarted = usenetNowMs()
                fun log(message: String) = usenetLog("UsenetSearch", "${usenetNowMs() - tierStarted}ms $message")
                suspend fun show(loading: Boolean) {
                    val outcomes = outcomes()
                    val arranged = arranged(outcomes)
                    log("show ${arranged.size} results")
                    val minutes = if (arranged.any { it.size > 0 }) runtime() else null
                    val streams = arranged.mapIndexed { rank, release ->
                        val outcome = outcomes.getValue(release.nzbUrl)
                        release.toStream(config, series, groupName, groupId, text, outcome.failed, outcome.played,
                            pack = series && release.packSeasons.isNotEmpty(), seasonEpisodes = seasonCounts(),
                            sibling = outcome.sibling, searched = searched, runtimeMinutes = minutes,
                            profile = profile, sizeBadge = sizeBadge, rank = rank)
                    }
                    // A group per result label, the indexer's name by default; one when the user named the source.
                    val groups = streams.groupBy { it.addonId }.map { (id, listed) ->
                        AddonStreamGroup(listed.first().addonName, id, listed, isLoading = loading)
                    }.ifEmpty { listOf(AddonStreamGroup(groupName, groupId, emptyList(), isLoading = loading)) }
                    emit(UsenetSearchUpdate(groups = groups))
                }
                // The list appears whole once every indexer answered, unless one is slow: after a short
                // wait it shows what came and fills in from there. Progressive results show each answer.
                val wait = if (config.progressiveResults) null else async { delay(COMPLETE_RESULTS_WAIT_MS) }
                var waiting = wait != null
                var lookupShown = false
                var factsShown = false
                var remuxShown = false
                // Whether the series' metadata, now known, takes releases off the list.
                fun factsChangeList() = ofSeries(releases).size != releases.size
                while (true) {
                    val event = select<Any> {
                        results.onReceiveCatching { it }
                        if (waiting) wait?.onAwait { WAIT_OVER }
                        // Arranged again once the episode count came, if the list is already shown.
                        if (!lookupShown && seasonLookup?.isActive == true) seasonLookup.onJoin { SEASON_COUNTED }
                        // And once the series' metadata came, if it takes releases off the shown list.
                        if (!factsShown && factsLookup?.isActive == true) factsLookup.onJoin { SERIES_KNOWN }
                        // And once RemuxDB answered, if it knows any release's file.
                        if (!remuxShown && remuxLookup?.isActive == true) remuxLookup.onJoin { REMUX_KNOWN }
                    }
                    if (event === WAIT_OVER) {
                        log("wait over")
                        waiting = false
                        show(loading = true)
                        continue
                    }
                    if (event === SEASON_COUNTED) {
                        lookupShown = true
                        if (!waiting && seasonEpisodes.value != null) show(loading = true)
                        continue
                    }
                    if (event === REMUX_KNOWN) {
                        remuxShown = true
                        if (!waiting && remuxKnown() && releases.isNotEmpty()) show(loading = true)
                        continue
                    }
                    if (event === SERIES_KNOWN) {
                        factsShown = true
                        if (!waiting && factsChangeList()) show(loading = true)
                        continue
                    }
                    @Suppress("UNCHECKED_CAST")
                    val received = event as ChannelResult<Pair<UsenetIndexer, Result<List<UsenetRelease>>>>
                    val (indexer, result) = received.getOrNull() ?: break
                    log("${indexer.name} answered: ${result.getOrNull()?.size ?: "failed"}")
                    if (result.isFailure) {
                        // Never display raw exception messages: network/parser errors can contain keys.
                        val cooldown = result.exceptionOrNull() as? IndexerCooldownException
                        emit(UsenetSearchUpdate(failure = if (cooldown != null) {
                            usenetFormat(text.indexerPaused, indexer.name, usenetClockTime(cooldown.until))
                        } else {
                            usenetFormat(text.indexerFailed, indexer.name)
                        }))
                    } else {
                        releases += result.getOrThrow().map { it.copy(indexerId = indexer.id, indexerName = indexer.name) }
                        if (releases.any { it.packSeasons.isNotEmpty() }) seasonLookup?.start()
                        if (!waiting) show(loading = true)
                    }
                }
                wait?.cancel()
                // Every indexer answered before the episode count or the series' metadata: the list is
                // shown, and arranged again when they come within their few seconds.
                val countPending = !lookupShown && seasonLookup?.isActive == true
                val factsPending = !factsShown && factsLookup?.isActive == true
                // And RemuxDB's probes, within their two seconds.
                val remuxPending = !remuxShown && remuxLookup?.isActive == true && releases.isNotEmpty()
                if (countPending || factsPending || remuxPending) {
                    show(loading = true)
                    if (countPending) seasonLookup?.join()
                    if (factsPending) factsLookup?.join()
                    if (remuxPending) remuxLookup?.join()
                }
                val last = tier === tiers.last()
                val found = arranged(outcomes()).isNotEmpty()
                show(loading = !last && !found)
                // A lower priority is searched only when this one listed nothing; after the last, nothing is.
                if (last || found) break
            }
            titleSearch.cancel()
            titleLookup.cancel()
            seriesLookup?.cancel()
            factsLookup?.cancel()
            seasonLookup?.cancel()
            remuxLookup?.cancel()
        }
    }

    /**
     * Searches [indexer] as its search mode says: by ID when it can (the title's own, or the ones
     * [metadata] gives), else by title; both with [UsenetSearchMode.BOTH]. A search that found
     * nothing asks again, as [askAgain] does.
     */
    private suspend fun searchIndexer(indexer: UsenetIndexer, request: UsenetSearchRequest, caps: NewznabCapabilities,
        limit: Int, metadata: Deferred<UsenetSearchRequest?>, titleMetadata: Deferred<UsenetSearchRequest?>,
        seriesCheck: suspend (List<UsenetRelease>) -> List<UsenetRelease>): List<UsenetRelease> {
        val mode = indexer.searchMode
        fun supportsId(candidate: UsenetSearchRequest) =
            NewznabProtocol.searchUrl(indexer, candidate, caps)?.let(NewznabProtocol::isIdSearch) == true
        val idRequest = when {
            mode == UsenetSearchMode.FORCED_QUERY -> null
            supportsId(request) -> request
            else -> metadata.await()?.takeIf(::supportsId)
        }
        val check = seriesCheck.takeIf { request.series }
        suspend fun retry() = askAgain(indexer, idRequest != null, caps, limit, check) { titleMetadata.await() }.orEmpty()
        val found = try {
            val releases = if (idRequest != null) {
                client.search(indexer, idRequest, caps, limit)
            } else {
                // Without the title TMDB or the catalog gives, such an indexer cannot be asked at all:
                // that is a failure to show, not a search that found nothing.
                val title = titleMetadata.await()?.takeIf { !it.title.isNullOrBlank() } ?: error("Metadata unavailable")
                searchByTitle(indexer, title, caps, limit) ?: error("Metadata unavailable")
            }
            when {
                check != null -> check(releases)
                idRequest != null -> confirmed(indexer, releases) { metadata.await() }
                else -> releases
            }
        } catch (e: CancellationException) { throw e }
        catch (e: IndexerCooldownException) { throw e }
        catch (e: NewznabAuthException) { throw e }
        catch (e: Exception) {
            if (mode != UsenetSearchMode.BOTH || idRequest == null) throw e
            return retry().ifEmpty { throw e }
        }
        if (found.isEmpty()) return retry()
        if (mode != UsenetSearchMode.BOTH || idRequest == null) return found
        return try { found + retry() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { found }
    }

    /** [metadata]'s title results that its names, year and ids leave to it; null when the indexer cannot search by title. */
    private suspend fun searchByTitle(indexer: UsenetIndexer, metadata: UsenetSearchRequest,
        caps: NewznabCapabilities, limit: Int): List<UsenetRelease>? {
        val query = metadata.copy(imdbId = null, tmdbId = null, tvdbId = null)
        if (NewznabProtocol.searchUrl(indexer, query, caps) == null) return null
        val found = client.search(indexer, query, caps, limit)
        return NewznabProtocol.filterQueryResults(metadata, found, indexer.rejectConflictingIds, indexer.strictTitleMatching)
    }

    /**
     * Asks again when a search found nothing: by title after an ID search (some indexers have thin
     * ID coverage), then by the original title, under which foreign releases are often posted.
     * Each attempt is made only when the ones before it found nothing, after [check]. Null when none found anything.
     */
    private suspend fun askAgain(indexer: UsenetIndexer, searchedById: Boolean, caps: NewznabCapabilities,
        results: Int, check: (suspend (List<UsenetRelease>) -> List<UsenetRelease>)? = null,
        metadata: suspend () -> UsenetSearchRequest?): List<UsenetRelease>? {
        val byTitle = metadata()?.takeIf { !it.title.isNullOrBlank() } ?: return null
        val attempts = listOfNotNull(
            byTitle.takeIf { searchedById },
            // Indexers search Latin text; an original title in another script would find nothing.
            byTitle.originalTitle?.takeIf { NewznabProtocol.hasLatinLetter(it) }
                ?.let { byTitle.copy(title = it, originalTitle = byTitle.title) },
        )
        for (attempt in attempts) {
            val found = try { searchByTitle(indexer, attempt, caps, results)?.let { check?.invoke(it) ?: it } ?: continue }
            catch (e: CancellationException) { throw e }
            catch (e: IndexerCooldownException) { throw e }
            // The first search succeeded; a failed later attempt only means nothing more was found.
            catch (_: Exception) { continue }
            if (found.isNotEmpty()) return found
        }
        return null
    }

    /**
     * A series' releases that their names leave to it rather than to another series of its name,
     * when its metadata, [series], is known; otherwise all of them.
     */
    private fun seriesChecked(indexer: UsenetIndexer, releases: List<UsenetRelease>,
        series: UsenetSearchRequest?): List<UsenetRelease> {
        if (releases.isEmpty() || series == null) return releases
        return NewznabProtocol.seriesResultsOf(series, releases).also { kept ->
            if (kept.size < releases.size) runCatching {
                usenetLog("UsenetSearch", "${indexer.name}: ${releases.size - kept.size} results of another series")
            }
        }
    }

    /**
     * The other series of [title] among those TMDB found by it ([found]), its own TMDB [id] left out;
     * null when TMDB did not answer.
     */
    private fun namesakes(found: List<UsenetTitledSeries>?, title: String, id: String?): List<UsenetNamesake>? =
        found?.filter {
            it.tmdbId != id && (NewznabProtocol.sameName(it.name, title) || NewznabProtocol.sameName(it.originalName, title))
        }?.map { UsenetNamesake(it.year, it.countries, it.votes) }

    /**
     * A movie's ID results that its names and year confirm, once its metadata comes within
     * [ID_CHECK_WAIT_MS] of the indexer's answer; without it, the indexer's tags are trusted.
     */
    private suspend fun confirmed(indexer: UsenetIndexer, releases: List<UsenetRelease>,
        metadata: suspend () -> UsenetSearchRequest?): List<UsenetRelease> {
        if (releases.isEmpty()) return releases
        val movie = withTimeoutOrNull(ID_CHECK_WAIT_MS) { metadata() } ?: return releases
        return NewznabProtocol.idResultsOf(movie, releases).also { kept ->
            if (kept.size < releases.size) runCatching {
                usenetLog("UsenetSearch", "${indexer.name}: ${releases.size - kept.size} ID results of another film")
            }
        }
    }

    /**
     * [searched] is the season and episode the release was searched by, when they differ from the
     * episode's own. [runtimeMinutes], the movie's or episode's, gives the bitrate; [profile], the
     * ranking profile, the release's quality tier. With [sizeBadge], the size badge results show, a
     * single video's size is left out of the details: the badge shows the same.
     */
    private fun UsenetRelease.toStream(config: UsenetSourceConfiguration, series: Boolean, groupName: String,
        groupId: String, text: UsenetLabels, failed: Boolean = false, played: Boolean = false, pack: Boolean = false,
        seasonEpisodes: Map<Int, Int>? = null, sibling: SiblingOutcome? = null, searched: Pair<Int, Int>? = null,
        runtimeMinutes: Int? = null, profile: StreamRankingProfile? = null, sizeBadge: Boolean = false,
        rank: Int = 0): StreamItem {
        // The result's label, the indexer's name by default, names its group; the source's own name,
        // when the user gave one, names a single group.
        val custom = config.customAddonName.trim()
        val label = if (custom.isNotEmpty()) custom
            else formatUsenetAddonName(config.addonNameFormat, indexerName, indexerMetadata).ifBlank { groupName }
        fun gb(bytes: Long) = usenetDecimal(bytes / (1024.0 * 1024 * 1024), 2) + " GB"
        // A pack's size is its seasons', not the episode's that plays: with their episode counts, the
        // size badge shows an episode's share and the details keep the whole size.
        val episodeShare = episodeSize(seasonEpisodes).takeIf { pack && it != size }
        val season = packSeasons.size == 1
        val sizeLabel = if (size <= 0) null else when {
            !pack -> gb(size).takeUnless { sizeBadge }
            episodeShare != null && season -> usenetFormat(text.sizeSeasonShare, gb(size), gb(episodeShare))
            episodeShare != null -> usenetFormat(text.sizePackShare, gb(size), gb(episodeShare))
            season -> usenetFormat(text.sizeSeason, gb(size))
            else -> usenetFormat(text.sizePack, gb(size))
        }
        val age = if (publishedAt > 0) "${((usenetNowMs() - publishedAt) / 86400000).coerceAtLeast(0)}d" else null
        // A pack's bitrate is its episode share's, an estimate; unknown until its episodes are counted.
        val bitrate = (if (pack) episodeShare else size)?.takeIf { it > 0 }?.let { bytes ->
            val minutes = runtimeMinutes?.takeIf { it > 0 } ?: return@let null
            val mbps = bytes * 8.0 / (minutes * 60) / 1_000_000
            // Whole megabits from 10 on, so the details stay short.
            if (mbps < 0.1 || mbps > MAX_LISTED_MBPS) null
            else (if (pack) "~" else "") + usenetDecimal(mbps, if (mbps < 10) 1 else 0) + " Mbps"
        }
        val facts = rankingFacts
        val named = this.labels
        val pixels = facts.resolution.takeIf { it > 0 } ?: resolution
        val resolutionLabel = when {
            pixels >= 2160 -> "4K"
            pixels > 0 -> "${pixels}p"
            else -> null
        }
        // The name describes the video; the details, its audio, languages and listing. The release
        // group is part of the release name; when that is hidden, the group ends the details.
        val video = listOfNotNull(resolutionLabel, named.service, UsenetReleaseLabels.quality(facts.quality))
            .joinToString(" ").ifEmpty { null }
        val tier = profile?.tierOf(facts)?.takeIf { it >= 0 }?.let { "T${it + 1}" }
        val name = listOfNotNull(video, UsenetReleaseLabels.visual(facts.visual), UsenetReleaseLabels.codec(facts.codec), tier)
            .joinToString(" • ").ifEmpty { "Usenet" }
        val details = listOfNotNull(named.audio, UsenetReleaseLabels.languages(named.languages), sizeLabel, bitrate, age,
            indexerName.takeIf { it.isNotBlank() }, named.group.takeIf { !config.showReleaseNames })
            .joinToString(" • ")
        var description = listOfNotNull(title.takeIf { config.showReleaseNames }, details.ifEmpty { null }).joinToString("\n")
        var shownName = name
        if (config.customFormat) {
            val values = linkedMapOf<String, Any?>(
                "stream.title" to title,
                "stream.filename" to title,
                "stream.resolution" to resolutionLabel,
                "stream.quality" to UsenetReleaseLabels.quality(facts.quality),
                "stream.service" to named.service,
                "stream.network" to named.service,
                "stream.visual" to UsenetReleaseLabels.visual(facts.visual),
                "stream.visualTags" to UsenetReleaseLabels.visual(facts.visual)?.split(' ').orEmpty(),
                "stream.encode" to UsenetReleaseLabels.codec(facts.codec),
                "stream.tier" to tier,
                "stream.audio" to named.audio,
                "stream.audioTags" to listOfNotNull(named.audio),
                "stream.languages" to named.languages,
                "stream.size" to (episodeShare ?: size).takeIf { it > 0 }?.let(::DebridTemplateBytes),
                "stream.packSize" to size.takeIf { pack && it > 0 }?.let(::DebridTemplateBytes),
                "stream.sizeLabel" to (if (size <= 0) null else sizeLabel ?: gb(size)),
                "stream.bitrate" to bitrate,
                "stream.age" to age,
                "stream.ageDays" to publishedAt.takeIf { it > 0 }
                    ?.let { ((usenetNowMs() - it) / 86400000).coerceAtLeast(0) },
                "stream.indexer" to indexerName.takeIf { it.isNotBlank() },
                "stream.releaseGroup" to named.group,
                "stream.seasonPack" to pack,
                "stream.available" to (played && !failed),
                "stream.unavailable" to failed,
                "stream.type" to "Usenet",
                "service.name" to "Usenet",
                "service.shortName" to "NZB",
                "addon.name" to label,
                "default.name" to name,
                "default.description" to description,
            )
            UsenetStreamFormat.name(config.nameTemplate, values)?.let { shownName = it }
            UsenetStreamFormat.description(config.descriptionTemplate, values)?.let { description = it }
        }
        return StreamItem(
            name = shownName,
            title = title,
            description = description,
            sourceName = label,
            addonName = label,
            addonId = if (custom.isNotEmpty() || label == groupName) groupId else builtInUsenetGroupId(label),
            // The size badge, as other sources show it, and the upload's binge group.
            behaviorHints = usenetHints(bingeGroup(title, series), (episodeShare ?: size).takeIf { it > 0 },
                config.indexers.find { it.id == indexerId }?.downloadUserAgent),
            badges = listOfNotNull(
                UNAVAILABLE_BADGE.takeIf { failed },
                AVAILABLE_BADGE.takeIf { played && !failed },
                sibling?.takeIf { !failed && !played }?.let(::siblingBadge),
                SEASON_PACK_BADGE.takeIf { pack },
                blurayLabel?.let { label(it, BLURAY_COLOR) },
            ),
            nzbUrl = nzbUrl,
            nzbServers = config.servers(),
            publishedAt = publishedAt.takeIf { it > 0 },
            usenetSeason = searched?.first,
            usenetEpisode = searched?.second,
            builtInUsenetRank = rank,
        )
    }

    /**
     * [videoId] on IMDb when it is an anime catalog's id, from the first that says:
     * 1. the title's own IMDb id ([contentId]), with the episode's numbering;
     * 2. the IMDb id and numbering its meta gives, from the meta the details page holds or, when it
     *    is no longer held, from the catalog's addon;
     * 3. Simkl's mapping: the IMDb id (the meta's first) and the episode's TVDB numbering.
     * Null for any other id, or when none says: the catalog's own numbers would name another episode.
     */
    private suspend fun catalogImdbEquivalent(type: String, videoId: String, series: Boolean,
        season: Int?, episode: Int?, contentId: String?): ImdbEquivalent? {
        // A film can be played by an id of its own catalog's that is not an anime one: its meta's id says.
        val metaId = animeMetaId(videoId, series)
            ?: contentId?.takeUnless { series }?.let { animeMetaId(it, series = false) }
            ?: return otherCatalogEquivalent(type, videoId, series, season, episode, contentId)
        val held = contentId?.let { id -> heldMeta(type, id) }
        val equivalent = contentImdbEquivalent(contentId, held?.videos?.firstOrNull { it.id == videoId.trim() },
            series, season, episode)
            ?: run {
                val meta = held ?: heldMeta(type, metaId) ?: fetchedMeta(type, metaId)
                meta?.let { imdbEquivalent(it, videoId, series) } ?: simklEquivalent(if (series) videoId else metaId, series,
                    metaImdb = meta?.let { m -> m.videos.firstOrNull { it.id == videoId.trim() }?.imdbId ?: m.imdbId })
            }
        usenetLog("UsenetSearch", "$videoId on IMDb: ${equivalent ?: "unknown"}")
        return equivalent
    }

    /**
     * [videoId] on IMDb when it is neither an IMDb, TMDB nor anime catalog id (tvdb:81797:1:5, a
     * catalog's own): its TVDB id, the title's IMDb id ([contentId]) or the IMDb id its meta gives,
     * with the episode's IMDb numbering or else its own, which such catalogs number by season.
     */
    private suspend fun otherCatalogEquivalent(type: String, videoId: String, series: Boolean,
        season: Int?, episode: Int?, contentId: String?): ImdbEquivalent? {
        val (idSeason, idEpisode) = episodeNumbers(videoId)
        val ownSeason = season ?: idSeason
        val ownEpisode = episode ?: idEpisode
        val meta = contentId?.let { heldMeta(type, it) ?: fetchedMeta(type, it) }
        val video = meta?.videos?.firstOrNull { it.id == videoId.trim() }
        val equivalent = contentImdbEquivalent(contentId, video, series, ownSeason, ownEpisode)
            ?: meta?.let { m ->
                val imdb = listOf(video?.imdbId, m.imdbId).firstNotNullOfOrNull { imdbIdOf(it) } ?: return@let null
                contentImdbEquivalent(imdb, video, series, video?.season ?: ownSeason, video?.episode ?: ownEpisode)
            }
            ?: tvdbIdOf(videoId, contentId)?.let { tvdb ->
                val imdb = try { catalog?.tvdbImdbId(tvdb) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { null }
                contentImdbEquivalent(imdb, video, series, ownSeason, ownEpisode)
            }
        usenetLog("UsenetSearch", "$videoId on IMDb: ${equivalent ?: "unknown"}")
        return equivalent
    }

    /**
     * The movie's or episode's runtime in minutes, from the meta the details page holds under one of
     * [ids]; null when none is held or it gives none. Nothing is fetched for it.
     */
    private suspend fun heldRuntime(type: String, ids: List<String>, videoId: String, season: Int?, episode: Int?): Int? = try {
        ids.distinct().firstNotNullOfOrNull { heldMeta(type, it) }?.let { meta ->
            val video = meta.videos.firstOrNull { it.id == videoId.trim() }
                ?: meta.videos.firstOrNull { season != null && it.season == season && it.episode == episode }
            video?.runtime?.takeIf { it > 0 } ?: parseRuntimeMinutes(meta.runtime)?.takeIf { it > 0 }
        }
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { null }

    private suspend fun heldMeta(type: String, id: String): MetaDetails? = try {
        catalog?.heldMeta(type, id)
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { null }

    private suspend fun fetchedMeta(type: String, id: String): MetaDetails? {
        val catalog = catalog ?: return null
        return try {
            withTimeoutOrNull(META_LOOKUP_TIMEOUT_MS) { catalog.fetchedMeta(type, id) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }

    /**
     * [videoId] on IMDb as Simkl maps its anime catalog id: [metaImdb], or Simkl's IMDb id, and for an
     * episode the TVDB season and episode Simkl gives the catalog's episode number. Null when Simkl
     * is not set up, does not know the id, or does not map the episode.
     */
    private suspend fun simklEquivalent(videoId: String, series: Boolean, metaImdb: String?): ImdbEquivalent? {
        val catalog = catalog ?: return null
        val parts = videoId.trim().split(':')
        val source = parts.getOrNull(0)?.lowercase() ?: return null
        val id = parts.getOrNull(1)?.takeIf { it.toLongOrNull() != null } ?: return null
        return try {
            withTimeoutOrNull(SIMKL_LOOKUP_TIMEOUT_MS) {
                val ids = catalog.simklIds(source, id) ?: return@withTimeoutOrNull null
                val imdb = listOf(metaImdb, ids.imdb).firstNotNullOfOrNull { candidate ->
                    candidate?.trim()?.takeIf { it.matches(Regex("tt\\d+")) }
                } ?: return@withTimeoutOrNull null
                if (!series) return@withTimeoutOrNull ImdbEquivalent(imdb, null, null)
                val number = absoluteAnimeEpisodeNumber(videoId) ?: return@withTimeoutOrNull null
                catalog.simklEpisodes(ids.simklId, ids.type).firstOrNull { it.animeEpisode == number }
                    ?.let { ImdbEquivalent(imdb, it.tvdbSeason, it.tvdbEpisode) }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }

    /**
     * Searches [config]'s Torznab indexers, all at once, the way Usenet indexers are searched: by ID,
     * then by title, with the same title, year and episode checks. Releases are arranged by the
     * Usenet filters and ranking, unlimited: which of them the debrid service has cached decides
     * which are listed. Null when Torznab is off or [videoId] names nothing to search for.
     */
    suspend fun torrentReleases(config: UsenetSourceConfiguration, type: String, videoId: String,
        season: Int?, episode: Int?, contentId: String? = null): TorrentSearch? {
        val torznab = config.torznab
        if (!torznab.ready) return null
        val series = builtInUsenetSeries(type) ?: return null
        val text = labels()
        val (idSeason, idEpisode) = episodeNumbers(videoId)
        val baseImdb = videoId.substringBefore(':').takeIf { it.matches(Regex("tt\\d+")) }
        val baseTmdb = videoId.removePrefix("tmdb:").substringBefore(':').takeIf { it.toIntOrNull() != null }
        val equivalent = if (baseImdb == null && baseTmdb == null) {
            catalogImdbEquivalent(type, videoId, series, season, episode, contentId)
        } else null
        val absolute = if (series) absoluteAnimeEpisodeNumber(videoId) else null
        val resolvedSeason = equivalent?.season ?: season ?: (if (absolute != null) 1 else idSeason)
        val resolvedEpisode = equivalent?.episode ?: episode ?: absolute ?: idEpisode
        val lookupId = equivalent?.imdbId ?: videoId
        val request = UsenetSearchRequest(baseImdb ?: equivalent?.imdbId, baseTmdb, season = resolvedSeason,
            episode = resolvedEpisode, series = series)
        if (series && (resolvedSeason == null || resolvedSeason < 0 || resolvedEpisode == null || resolvedEpisode < 1)) return null
        val lookupIds = torznab.indexers.any { it.enabled && it.searchMode != UsenetSearchMode.FORCED_QUERY }
        val arrangeConfig = config.copy(indexers = torznab.indexers, maxResults = UsenetSourceConfiguration.UNLIMITED_RESULTS,
            hideDuplicates = false, indexerFallback = false, enabled = true)
        return coroutineScope {
            val seriesLookup = if (!series) null else async {
                try { metadata.series(request.tmdbId, lookupId) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            }
            val titleLookup = async {
                try {
                    val details = seriesLookup?.await()
                    metadata.title(request.imdbId, request.tmdbId, lookupId, series, details, lookupIds).let { found ->
                        request.copy(imdbId = found.imdbId, tmdbId = found.tmdbId, tvdbId = found.tvdbId,
                            title = found.title, originalTitle = found.originalTitle,
                            otherTitles = found.otherTitles, year = found.year,
                            seasonYear = details?.seasonYear(request.season), lastYear = found.lastYear,
                            countries = found.countries, votes = found.votes,
                            originalLanguage = found.originalLanguage,
                            namesakes = found.title?.let { title -> namesakes(found.sameTitleSeries, title, found.tmdbId) })
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            }
            val titleSearch = async(start = CoroutineStart.LAZY) {
                val details = titleLookup.await()
                if (!details?.title.isNullOrBlank()) return@async details
                // Its own title only when nothing gave the mapped show's: a search with nothing to look for finds nothing.
                val ids = if (series && animeMetaId(videoId, series) != null) {
                    listOfNotNull(equivalent?.imdbId).ifEmpty { listOfNotNull(contentId, animeMetaId(videoId, series)).distinct() }
                } else listOfNotNull(contentId, request.imdbId, baseTmdb?.let { "tmdb:$it" }, baseTmdb,
                        animeMetaId(videoId, series = false).takeUnless { series }, videoId.takeUnless { series }).distinct()
                val meta = ids.firstNotNullOfOrNull { heldMeta(type, it) }
                    ?: ids.firstOrNull()?.let { fetchedMeta(type, it) } ?: return@async null
                val title = meta.name.takeIf { it.isNotBlank() } ?: return@async null
                (details ?: request).copy(title = title,
                    year = details?.year ?: meta.releaseInfo?.take(4)?.toIntOrNull())
            }
            val answers = torznab.indexers.filter { it.enabled }.map { indexer ->
                async {
                    indexer to try {
                        val caps = client.capabilities(indexer)
                        Result.success(searchIndexer(indexer, request, caps, arrangeConfig.indexerResults(indexer),
                            titleLookup, titleSearch) { releases ->
                            seriesChecked(indexer, releases, titleSearch.takeIf { it.isCompleted }?.await()
                                ?: titleLookup.takeIf { it.isCompleted }?.await())
                        })
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { Result.failure(e) }
                }
            }.awaitAll()
            // Never display raw exception messages: network/parser errors can contain keys.
            val failures = answers.mapNotNull { (indexer, result) ->
                val error = result.exceptionOrNull() ?: return@mapNotNull null
                val cooldown = error as? IndexerCooldownException
                if (cooldown != null) usenetFormat(text.indexerPaused, indexer.name, usenetClockTime(cooldown.until))
                else usenetFormat(text.indexerFailed, indexer.name)
            }
            val found = answers.flatMap { (indexer, result) ->
                result.getOrNull().orEmpty().map { it.copy(indexerId = indexer.id, indexerName = indexer.name) }
            }
            val facts = if (series && found.isNotEmpty()) withTimeoutOrNull(ID_CHECK_WAIT_MS) { titleLookup.await() } else null
            val matched = facts?.let { NewznabProtocol.withoutNamesakeReleases(it, NewznabProtocol.seriesResultsOf(it, found)) } ?: found
            val seasonEpisodes = if (!series || matched.none { it.packSeasons.isNotEmpty() }) null
                else withTimeoutOrNull(SEASON_LOOKUP_TIMEOUT_MS) { seriesLookup?.await()?.episodeCounts }
            titleSearch.cancel()
            titleLookup.cancel()
            seriesLookup?.cancel()
            TorrentSearch(NewznabProtocol.arrange(matched, arrangeConfig, seasonEpisodes = seasonEpisodes, series = series),
                series, seasonEpisodes, failures, text)
        }
    }

    /** A Torznab [release] as a torrent stream, which the debrid service in Integrations plays. */
    fun torrentStream(release: UsenetRelease, config: UsenetSourceConfiguration, search: TorrentSearch): StreamItem? {
        val hash = release.infoHash ?: return null
        fun gb(bytes: Long) = usenetDecimal(bytes / (1024.0 * 1024 * 1024), 2) + " GB"
        val pack = search.series && release.packSeasons.isNotEmpty()
        val episodeShare = release.episodeSize(search.seasonEpisodes).takeIf { pack && it != release.size }
        val sizeLabel = if (release.size <= 0) null else when {
            !pack -> gb(release.size)
            episodeShare != null -> usenetFormat(search.text.sizePackShare, gb(release.size), gb(episodeShare))
            else -> usenetFormat(search.text.sizePack, gb(release.size))
        }
        val facts = release.rankingFacts
        val named = release.labels
        val pixels = facts.resolution.takeIf { it > 0 } ?: release.resolution
        val resolutionLabel = when {
            pixels >= 2160 -> "4K"
            pixels > 0 -> "${pixels}p"
            else -> null
        }
        val video = listOfNotNull(resolutionLabel, named.service, UsenetReleaseLabels.quality(facts.quality))
            .joinToString(" ").ifEmpty { null }
        val name = listOfNotNull(video, UsenetReleaseLabels.visual(facts.visual), UsenetReleaseLabels.codec(facts.codec))
            .joinToString(" • ").ifEmpty { "Torrent" }
        val details = listOfNotNull(named.audio, UsenetReleaseLabels.languages(named.languages), sizeLabel,
            release.seeders?.let { "\uD83D\uDC64 $it" }, release.indexerName.takeIf { it.isNotBlank() },
            named.group.takeIf { !config.showReleaseNames }).joinToString(" • ")
        return StreamItem(
            name = name,
            title = release.title,
            description = listOfNotNull(release.title.takeIf { config.showReleaseNames }, details.ifEmpty { null }).joinToString("\n"),
            infoHash = hash,
            sources = TorznabProtocol.magnetTrackers(release.magnetUri).map { "tracker:$it" },
            sourceName = TorznabConfiguration.GROUP_NAME,
            addonName = TorznabConfiguration.GROUP_NAME,
            addonId = TORZNAB_GROUP_ID,
            behaviorHints = StreamBehaviorHints(bingeGroup = bingeGroup(release.title, search.series),
                videoSize = (episodeShare ?: release.size).takeIf { it > 0 }),
            badges = listOfNotNull(SEASON_PACK_BADGE.takeIf { pack }),
            publishedAt = release.publishedAt.takeIf { it > 0 },
        )
    }

    /** One search of [indexer] in its statistics; its releases count for it once downloaded or played. */
    private fun countSearch(indexer: UsenetIndexer, kind: ContentKind, result: Result<List<UsenetRelease>>) {
        val stats = stats ?: return
        result.onSuccess { found ->
            stats.indexerSearch(indexer.id, kind, SearchOutcome.ANSWERED, found.size)
            stats.remember(found.map { it.nzbUrl }, indexer.id, kind)
        }.onFailure {
            stats.indexerSearch(indexer.id, kind, if (it is IndexerCooldownException) SearchOutcome.PAUSED else SearchOutcome.FAILED)
        }
    }

    companion object {
        private val WAIT_OVER = Any()
        private val SEASON_COUNTED = Any()
        private val SERIES_KNOWN = Any()
        private val REMUX_KNOWN = Any()
        /** How long a search may use for a season's episode count; the list never waits for it. */
        private const val SEASON_LOOKUP_TIMEOUT_MS = 3_000L
        /** How long a search of an anime catalog's id waits for its meta when the details page no longer holds it. */
        private const val META_LOOKUP_TIMEOUT_MS = 5_000L
        /** How long a search of an anime catalog's id waits for Simkl's mapping when its meta gives none. */
        private const val SIMKL_LOOKUP_TIMEOUT_MS = 5_000L
        /**
         * How long a movie's ID results wait for its metadata before they are listed unchecked, and
         * how long a series' list may change once its metadata comes.
         */
        private const val ID_CHECK_WAIT_MS = 3_000L
        /** How long a search waits for every indexer before it shows what came. */
        const val COMPLETE_RESULTS_WAIT_MS = 5_000L
        private const val BLURAY_COLOR = "#0B5ED7"
        /** Above a UHD disc's peak: such a bitrate comes from a runtime that is not this release's. */
        private const val MAX_LISTED_MBPS = 150.0

        /**
         * One upload's episodes share a binge group, so the next episode plays from the same upload
         * when binge groups are preferred: its title without the episode's number and name. A
         * season pack is its own group. A movie's release is its own group too, so reusing the
         * binge group opens the same release again.
         */
        fun bingeGroup(title: String?, series: Boolean = true): String? {
            val name = title?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            if (!series) return "$BINGE_PREFIX|$name"
            val upload = NewznabProtocol.episodeTemplate(name)?.first
                ?: name.takeIf { NewznabProtocol.packSeasons(it).isNotEmpty() } ?: return null
            return "$BINGE_PREFIX|$upload"
        }

        private const val BINGE_PREFIX = "Built-in Usenet"

        /**
         * [downloadAgent] is the listing indexer's own NZB download User-Agent. It travels like an
         * addon's request header, so the engine downloads the NZB with it instead of the global one.
         */
        internal fun usenetHints(bingeGroup: String?, size: Long?, downloadAgent: String? = null): StreamBehaviorHints {
            val headers = downloadAgent?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { StreamProxyHeaders(request = mapOf(USER_AGENT to it)) }
            return StreamBehaviorHints(bingeGroup = bingeGroup, videoSize = size, proxyHeaders = headers)
        }

        /**
         * A release played before, to open again without a search. Reuse Last Link keeps the
         * release, never the engine's session link, which ends with its session. The providers
         * and the indexer key are today's, so no credential is kept with it, and its binge group
         * is its upload's. Null when the sources are not ready or the link's indexer is gone.
         */
        fun restoredStream(
            nzbUrl: String,
            name: String,
            title: String?,
            size: Long?,
            publishedAt: Long?,
            config: UsenetSourceConfiguration,
            series: Boolean,
            groupName: String = BUILT_IN_USENET_GROUP_NAME,
            groupId: String = BUILT_IN_USENET_GROUP_ID,
        ): StreamItem? {
            if (!config.ready) return null
            val servers = config.servers().ifEmpty { return null }
            val download = UsenetKeptLinks.withApiKeys(nzbUrl, config) ?: return null
            // Listed under its indexer's group, as a search would list it.
            val custom = config.customAddonName.trim()
            val indexer = UsenetKeptLinks.indexerOf(nzbUrl, config)
            val indexerName = indexer?.name
            val label = if (custom.isNotEmpty()) custom else indexerName
                ?.let { formatUsenetAddonName(config.addonNameFormat, it, UsenetIndexerMetadata()).ifBlank { null } }
                ?: groupName
            return StreamItem(
                name = name,
                title = title,
                description = title,
                sourceName = label,
                addonName = label,
                addonId = if (custom.isNotEmpty() || label == groupName) groupId else builtInUsenetGroupId(label),
                behaviorHints = usenetHints(bingeGroup(title, series), size?.takeIf { it > 0 }, indexer?.downloadUserAgent),
                nzbUrl = download,
                nzbServers = servers,
                publishedAt = publishedAt,
                builtInUsenetRank = 0,
            )
        }

        private fun label(name: String, color: String) =
            StreamBadge(name = name, tagColor = color, textColor = "#FFFFFF", tagStyle = USENET_BADGE_STYLE_LABEL)

        private val UNAVAILABLE_BADGE = label(USENET_BADGE_UNAVAILABLE, "#6C757D")
        private val AVAILABLE_BADGE = label(USENET_BADGE_AVAILABLE, "#198754")
        private val SEASON_PACK_BADGE = label(USENET_BADGE_SEASON_PACK, "#6F42C1")
        private const val SIBLING_FAILED_COLOR = "#FD7E14"
        private const val SIBLING_PLAYED_COLOR = "#0AA2C0"

        fun siblingBadge(outcome: SiblingOutcome): StreamBadge =
            label("E${outcome.episode.twoDigits()} ${if (outcome.failed) "FAILED" else "PLAYED"}",
                if (outcome.failed) SIBLING_FAILED_COLOR else SIBLING_PLAYED_COLOR)

        /** Available releases first when chosen, unplayable ones last; the sort applies within each. */
        private fun outcomeRank(failed: Boolean, available: Boolean, availableFirst: Boolean) = when {
            failed -> 2
            available && availableFirst -> 0
            else -> 1
        }

        /**
         * Labels results already listed, cached or shown, by how their releases last went, and orders
         * the built-in releases as a fresh search would, across their groups: unplayable releases
         * last, available ones first when [availableFirst]. An untried release says how its upload's
         * other episode went; one whose other episode was blank goes last too. Each release keeps
         * its group; other groups and streams are unchanged.
         */
        fun arrangeOutcomes(groups: List<AddonStreamGroup>, unplayable: (StreamItem) -> Boolean,
            available: (StreamItem) -> Boolean = { false }, availableFirst: Boolean = false,
            sibling: (StreamItem) -> SiblingOutcome? = { null }): List<AddonStreamGroup> {
            fun arranges(group: AddonStreamGroup, stream: StreamItem) = isBuiltInUsenetGroup(group.addonId) && stream.isUsenet
            // In the search's order, each with the index of its group; unranked ones keep theirs, after.
            val listed = groups.withIndex().flatMap { (index, group) ->
                group.streams.filter { arranges(group, it) }.map { index to it }
            }.sortedBy { it.second.builtInUsenetRank ?: Int.MAX_VALUE }
            if (listed.isEmpty()) return groups
            // The ranks they hold, given out again in their new order: arranging some of the groups
            // keeps their places among the others'.
            val slots = listed.mapNotNull { it.second.builtInUsenetRank }.iterator()
            val ranked = listed.map { (index, stream) ->
                val failed = unplayable(stream)
                val good = !failed && available(stream)
                val other = if (failed || good) null else sibling(stream)
                val others = stream.badges.filterNot {
                    it.name == USENET_BADGE_UNAVAILABLE || it.name == USENET_BADGE_AVAILABLE ||
                        USENET_SIBLING_BADGE.matches(it.name)
                }
                val badges = when {
                    failed -> listOf(UNAVAILABLE_BADGE) + others
                    good -> listOf(AVAILABLE_BADGE) + others
                    other != null -> listOf(siblingBadge(other)) + others
                    else -> others
                }
                Triple(index, if (badges == stream.badges) stream else stream.copy(badges = badges),
                    outcomeRank(failed || other?.blank == true, good, availableFirst))
            }.sortedBy { it.third }.map { (index, stream, _) ->
                val rank = if (stream.builtInUsenetRank == null) null else slots.next()
                index to if (stream.builtInUsenetRank == rank) stream else stream.copy(builtInUsenetRank = rank)
            }.groupBy({ it.first }, { it.second })
            return groups.mapIndexed { index, group ->
                val replacements = ranked[index]?.iterator() ?: return@mapIndexed group
                val streams = group.streams.map { if (arranges(group, it)) replacements.next() else it }
                if (streams == group.streams) group else group.copy(streams = streams)
            }
        }
    }
}
