package com.nuvio.app.features.usenet

import kotlin.time.TimeSource
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.io.IOException

/** Requests to an indexer are paused until [until] because it reported a limit. */
internal class IndexerCooldownException(val until: Long) : IllegalStateException("Indexer limit reached")

/** The indexer answered with an HTTP error status and no Newznab error that says more. */
internal class IndexerHttpException(val code: Int) : IllegalStateException("Indexer HTTP $code")

/**
 * True when the indexer refused the search itself (Newznab 200-203, or an HTTP 4xx), which asking
 * again would not change. Not a timeout, an unreachable indexer, a server error or a cooldown, which
 * may pass; nor an authentication failure, 408 or 429.
 */
internal fun isSearchRejection(e: Exception): Boolean = e is NewznabUnsupportedSearchException ||
    (e is IndexerHttpException && e.code in 400..499 && e.code !in setOf(401, 403, 408, 429))

/** How indexer requests leave the device. */
internal sealed interface IndexerRoute {
    data object Direct : IndexerRoute
    data class Via(val proxy: IndexerProxy) : IndexerRoute
    /** A proxy is set but could not be read: no request is sent. */
    data object Unavailable : IndexerRoute

    companion object {
        fun of(settings: UsenetConfiguration): IndexerRoute = when {
            settings.proxyUnreadable -> Unavailable
            else -> settings.proxy?.let(::Via) ?: Direct
        }
    }
}

/** The indexer proxy could not be used. Requests never fall back to a direct connection. */
internal class IndexerProxyException(message: String) : IOException(message)

/** An indexer's answer: its status, its headers by name (any case) and its body, at most [MAX_INDEXER_XML_BYTES]. */
internal class IndexerResponse(val code: Int, val header: (String) -> String?, val body: String)

/**
 * Sends an indexer request the way [route] says, with no URL logging, breadcrumbs or response
 * cache: API keys are in query strings. Throws [IOException] when the indexer cannot be reached,
 * [IndexerProxyException] when the proxy cannot be used.
 */
internal fun interface IndexerTransport {
    /**
     * [timeoutSeconds] is the indexer's own bound on the whole request, null for the default
     * ([UsenetIndexer.DEFAULT_TIMEOUT_SECONDS]). Reading may wait as long, so a slow first byte is
     * not cut short by the default read timeout.
     */
    suspend fun get(url: UsenetHttpUrl, agent: String, timeoutSeconds: Int?): IndexerResponse

    /**
     * One request for a Torznab .torrent link that does not follow redirects, so a redirect to a
     * magnet can be read; its body at most [MAX_TORRENT_BYTES]. Null where the platform has none.
     */
    suspend fun getTorrent(url: UsenetHttpUrl, agent: String): TorrentAnswer? = null
}

/** A .torrent link's answer: its status, its Location header, and its body when it succeeded. */
internal class TorrentAnswer(val code: Int, val location: String?, val body: ByteArray?)

internal const val MAX_TORRENT_BYTES = 8L * 1024 * 1024
private const val MAX_TORRENT_REDIRECTS = 5

/** The platform's indexer transport: OkHttp on Android, URLSession on iOS. */
internal expect fun indexerTransport(route: () -> IndexerRoute): IndexerTransport

internal const val MAX_INDEXER_XML_BYTES = 4L * 1024 * 1024

internal class NewznabClient(
    storage: NewznabStateStorage,
    /** Counts every request; null in unit tests that do not look. */
    private val stats: UsenetSourceStats? = null,
    /** The global User-Agent of the next request; settings can change it at any time. An indexer's own comes first. */
    private val agent: () -> String = { NUVIO_USER_AGENT },
    /** Where the next request goes; settings can change it at any time. */
    private val route: () -> IndexerRoute = { IndexerRoute.Direct },
    private val transport: IndexerTransport = indexerTransport(route),
) {
    private val states = NewznabIndexerStates(storage, ::now)
    private val seasonsLock = SynchronizedObject()
    private val seasons = UsenetLruMap<String, Pair<Long, List<UsenetRelease>>>(MAX_SEASONS)

    /** Caps cost an API hit on most indexers and rarely change; [live] skips the cache and any cooldown. */
    suspend fun capabilities(indexer: UsenetIndexer, live: Boolean = false): NewznabCapabilities {
        val cached = states.get(indexer)?.takeIf { it.caps != null }
        // Capabilities saved before their server metadata was read are read again, once.
        if (!live && cached?.caps?.server != null && now() - cached.capsFetchedAt < CAPS_TTL_MS) return cached.caps
        val caps = try {
            request(indexer, NewznabProtocol.apiUrl(indexer, "caps"), live, parse = NewznabProtocol::capabilities)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            // An expired copy still describes the indexer better than failing the search.
            if (!live && cached != null) return cached.caps!! else throw e
        }
        states.update(indexer) { it.copy(caps = caps, capsFetchedAt = now()) }
        return caps
    }

    /**
     * Reads up to [results] items of each search, or every page when zero. An episode is always searched on its own: a
     * long-running series has more releases per season than a search reads, which are its newest
     * uploads, of any episode. The season search adds what an episode search never returns, the
     * season packs, and the episode's numbered releases that an indexer filed without the episode.
     * It runs alongside the episode's, which its pages would otherwise hold up.
     */
    suspend fun search(indexer: UsenetIndexer, request: UsenetSearchRequest, caps: NewznabCapabilities,
        results: Int = UsenetSourceConfiguration.DEFAULT_INDEXER_RESULTS): List<UsenetRelease> = coroutineScope {
        val season = async {
            try {
                Result.success(seasonReleases(indexer, request, caps, results).orEmpty()
                    .filter { NewznabProtocol.matches(it, request, idSearch = true, requireNumbering = true) })
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
        }
        val url = NewznabProtocol.searchUrl(indexer, request, caps) ?: return@coroutineScope season.await().getOrThrow()
        val episode = try {
            pages(indexer, url, request, caps, results)
                .filter { NewznabProtocol.matches(it, request, NewznabProtocol.isIdSearch(url)) }
        } catch (e: CancellationException) { throw e }
        // When the season answered, a failed or paused episode search still shows its releases.
        catch (e: Exception) { return@coroutineScope season.await().getOrNull()?.takeIf { it.isNotEmpty() } ?: throw e }
        // A failed season search leaves only the packs out.
        (episode + season.await().getOrDefault(emptyList())).distinctBy { it.nzbUrl }
    }

    /**
     * Checks the endpoint and the API key with live requests. Caps alone prove nothing about
     * the key, since many indexers serve them publicly; a one-result search uses it.
     */
    suspend fun verify(indexer: UsenetIndexer) {
        capabilities(indexer, live = true)
        val latest = NewznabProtocol.apiUrl(indexer, "search").withQueryParameter("limit", "1")
        // A search refused for its parameters still means the key was accepted; a page that is
        // no Newznab answer (a login page served with the public caps) does not.
        request(indexer, latest, ignoreCooldown = true, parse = NewznabProtocol::requireSearchAnswer)
    }

    /**
     * Watching a series asks for one episode after another, and a single season
     * search gives them all its packs for [SEASON_TTL_MS]. Memory only: release
     * URLs carry the API key.
     */
    private suspend fun seasonReleases(indexer: UsenetIndexer, request: UsenetSearchRequest,
        caps: NewznabCapabilities, results: Int): List<UsenetRelease>? {
        val url = NewznabProtocol.searchUrl(indexer, request, caps, wholeSeason = true) ?: return null
        // A season read for fewer results than asked for is read again.
        val key = "$url#$results"
        // Keyed by the endpoint and key, which another profile or a renamed indexer can share:
        // reused releases take the asking indexer's id and name, which ordering and deduplication use.
        synchronized(seasonsLock) { seasons[key] }?.takeIf { now() - it.first < SEASON_TTL_MS }?.let { cached ->
            return cached.second.map { it.copy(indexerId = indexer.id, indexerName = indexer.name) }
        }
        val releases = try {
            pages(indexer, url, request, caps, results, wholeSeason = true)
        } catch (e: CancellationException) { throw e }
        // Some indexers reject season-only searches; remember it so each episode does not retry.
        // Any other failure may pass, so it is not remembered: the next episode asks again.
        catch (e: Exception) { if (isSearchRejection(e)) emptyList() else throw e }
        synchronized(seasonsLock) { seasons[key] = now() to releases }
        return releases
    }

    /**
     * Bounds fetching to [results] items, or reads every page when zero; never downloads NZBs. Indexers
     * leave items out of a page while more follow, so the total they report says whether to ask for
     * the next; without one, a full page does. An empty page ends the search.
     */
    private suspend fun pages(indexer: UsenetIndexer, url: UsenetHttpUrl, request: UsenetSearchRequest,
        caps: NewznabCapabilities, results: Int, wholeSeason: Boolean = false): List<UsenetRelease> {
        require(results >= 0) { "Invalid fetch limit" }
        val limit = caps.limit.coerceIn(1, 100)
        val kind = if (request.series) ContentKind.SHOW else ContentKind.MOVIE
        val releases = mutableListOf<UsenetRelease>()
        val seenUrls = hashSetOf<String>()
        val seenPages = hashSetOf<List<Byte>>()
        var offset = 0
        while (results == 0 || offset < results) {
            currentCoroutineContext().ensureActive()
            val pageSize = if (results == 0) limit else minOf(limit, results - offset)
            val next = (if (offset == 0) url else
                NewznabProtocol.searchUrl(indexer, request, caps, offset, wholeSeason) ?: break)
                .withQueryParameter("limit", pageSize.toString())
            val answer = try {
                request(indexer, next, kind = kind) { xml ->
                    NewznabProtocol.releases(xml, indexer, caps) to
                        usenetSha256(xml.encodeToByteArray()).toList()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                // A failed first page is still an error; later failures retain the pages already read.
                if (offset == 0) throw e else break
            }
            val (page, fingerprint) = answer
            if (page.items == 0 || !seenPages.add(fingerprint)) break
            val fresh = page.releases.filter { seenUrls.add(it.nzbUrl) }
            // Some indexers ignore offsets or cycle through the same pages with changing metadata.
            if (page.releases.isNotEmpty() && fresh.isEmpty()) break
            releases += if (results == 0) fresh else fresh.take(pageSize)
            if (offset > Int.MAX_VALUE - pageSize) break
            offset += pageSize
            if (page.total?.let { offset >= it } ?: (page.items < pageSize)) break
        }
        return releases
    }

    /**
     * Skips indexers in a cooldown without a request, and opens one when an
     * indexer throttles us or reports a spent quota, so later searches do not
     * spend requests that can only fail. Every request sent counts in the indexer's statistics,
     * for [kind] when it searched for one.
     */
    private suspend fun <T> request(indexer: UsenetIndexer, url: UsenetHttpUrl, ignoreCooldown: Boolean = false,
        kind: ContentKind? = null, parse: (String) -> T): T {
        val blockedUntil = states.get(indexer)?.blockedUntil ?: 0
        if (!ignoreCooldown && blockedUntil > now()) throw IndexerCooldownException(blockedUntil)
        fun count(outcome: RequestOutcome, elapsedMs: Long = 0) = stats?.indexerRequest(indexer.id, kind, outcome, elapsedMs)
        val started = TimeSource.Monotonic.markNow()
        val response = try { transport.get(url, indexer.searchAgent(agent()), indexer.timeoutSeconds) }
            catch (e: CancellationException) { throw e }
            catch (e: IOException) {
                count(RequestOutcome.FAILED)
                // Through a proxy, the proxy is the likelier cause, and the one the user can fix.
                note(indexer, if (e is IndexerProxyException || route() != IndexerRoute.Direct) UsenetIndexerProblem.PROXY
                    else UsenetIndexerProblem.UNREACHABLE)
                throw e
            }
            catch (e: Exception) { count(RequestOutcome.FAILED); note(indexer, UsenetIndexerProblem.RESPONSE); throw e }
        val elapsedMs = started.elapsedNow().inWholeMilliseconds
        val retryAfter = retryAfterMs(response.header("Retry-After"))
        if (response.code == 429) {
            count(RequestOutcome.LIMITED)
            throw cooldown(indexer, retryAfter?.coerceAtMost(MAX_THROTTLE_MS) ?: THROTTLE_MS)
        }
        return try {
            if (response.code !in 200..299) {
                NewznabProtocol.throwIfKnownError(response.body)
                if (response.code == 401 || response.code == 403) throw NewznabAuthException()
                throw IndexerHttpException(response.code)
            }
            parse(response.body).also {
                val apiHitsLeft = left(response.header, API_LEFT_HEADERS)
                val grabsLeft = left(response.header, GRABS_LEFT_HEADERS)
                // Indexers announce a spent daily quota before they start refusing requests.
                if (apiHitsLeft == 0 || grabsLeft == 0) cooldown(indexer, EXHAUSTED_MS)
                if (apiHitsLeft != null || grabsLeft != null) states.update(indexer) {
                    it.copy(problem = null, apiHitsLeft = apiHitsLeft, grabsLeft = grabsLeft, leftAt = now())
                } else note(indexer, null)
                count(RequestOutcome.ANSWERED, elapsedMs)
            }
        } catch (_: NewznabQuotaException) {
            count(RequestOutcome.LIMITED)
            throw cooldown(indexer, retryAfter ?: QUOTA_MS)
        } catch (e: NewznabAuthException) {
            count(RequestOutcome.FAILED)
            note(indexer, UsenetIndexerProblem.AUTH); throw e
        } catch (e: Exception) {
            count(RequestOutcome.FAILED)
            note(indexer, UsenetIndexerProblem.RESPONSE); throw e
        }
    }

    /** Most requests succeed: only a changed outcome is written. */
    /**
     * The info hash of a Torznab release that only gave a .torrent link. Jackett and Prowlarr often
     * answer that link with a redirect to a magnet, which names the hash; otherwise the .torrent file
     * is read and hashed. Null when neither works. Goes through the indexer proxy like searches.
     */
    suspend fun torrentInfoHash(link: String): String? {
        var url = link.toUsenetHttpUrlOrNull() ?: return null
        repeat(MAX_TORRENT_REDIRECTS) {
            val answer = try { transport.getTorrent(url, agent()) ?: return null }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { return null }
            val location = answer.location
            when {
                answer.code in 300..399 && location != null -> {
                    if (location.startsWith("magnet:", ignoreCase = true)) return TorznabProtocol.magnetInfoHash(location)
                    url = url.resolve(location) ?: return null
                }
                answer.code in 200..299 -> {
                    val body = answer.body ?: return null
                    // Some indexers answer with the magnet as text.
                    val text = body.copyOfRange(0, minOf(body.size, 2048)).decodeToString().trim()
                    if (text.startsWith("magnet:", ignoreCase = true)) return TorznabProtocol.magnetInfoHash(text)
                    return TorznabProtocol.torrentInfoHash(body)
                }
                else -> return null
            }
        }
        return null
    }

    private fun note(indexer: UsenetIndexer, problem: UsenetIndexerProblem?) {
        if (states.get(indexer)?.problem != problem) states.update(indexer) { it.copy(problem = problem) }
    }

    /** Increments whenever an indexer status may have changed. */
    val statusChanges: StateFlow<Int> get() = states.revision

    fun status(indexer: UsenetIndexer): UsenetIndexerStatus = states.get(indexer).let { state ->
        // The counts are daily: one from before the indexer's last reset would mislead.
        val fresh = state != null && now() - state.leftAt < LEFT_TTL_MS
        UsenetIndexerStatus(state?.blockedUntil ?: 0, state?.problem, state?.apiHitsLeft?.takeIf { fresh },
            state?.grabsLeft?.takeIf { fresh }, state?.leftAt?.takeIf { fresh } ?: 0)
    }

    private fun left(header: (String) -> String?, names: List<String>) =
        names.firstNotNullOfOrNull { header(it)?.trim()?.toIntOrNull() }?.coerceAtLeast(0)

    /** Extends, never shortens, the cooldown: concurrent refusals must not undercut each other. */
    private fun cooldown(indexer: UsenetIndexer, durationMs: Long): IndexerCooldownException {
        states.update(indexer) { it.copy(blockedUntil = maxOf(it.blockedUntil, now() + durationMs)) }
        return IndexerCooldownException(states.get(indexer)?.blockedUntil ?: (now() + durationMs))
    }

    private fun retryAfterMs(value: String?): Long? {
        val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        text.toLongOrNull()?.let { return if (it > 0) it * 1000 else null }
        return parseRfc1123Date(text)?.let { it - now() }?.takeIf { it > 0 }
    }

    private fun now() = usenetNowMs()

    private companion object {
        const val CAPS_TTL_MS = 7L * 24 * 3600 * 1000
        const val THROTTLE_MS = 60_000L
        const val MAX_THROTTLE_MS = 15 * 60_000L
        const val QUOTA_MS = 30 * 60_000L
        const val EXHAUSTED_MS = 15 * 60_000L
        const val SEASON_TTL_MS = 2 * 3600_000L
        const val MAX_SEASONS = 50
        const val LEFT_TTL_MS = 24 * 3600_000L
        val API_LEFT_HEADERS = listOf("X-RateLimit-Daily-Remaining", "x-api-remaining")
        val GRABS_LEFT_HEADERS = listOf("X-DNZBLimit-Daily-Remaining", "x-grab-remaining")
    }
}
