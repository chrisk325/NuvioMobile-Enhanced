package com.nuvio.app.features.usenet

import com.nuvio.app.core.network.DnsProvider
import com.nuvio.app.core.network.DnsSettingsRepository
import com.nuvio.app.features.player.PlaybackMemoryInfo
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamSubtitle
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Runs the engine where the app cannot start a child process (iOS): it links the engine as a
 * library, whose loopback HTTP server runs inside the app's process. Starting it again restarts it.
 */
internal interface UsenetEngineLauncher {
    /** Starts the engine with the [bootstrap] record; returns its readiness record. Blocking. */
    fun start(bootstrap: String): String

    /** Stops the engine and closes its sessions; returns once they are closed. Blocking. */
    fun stop()

    /** Where the engine keeps downloaded NZBs. */
    val nzbCacheDir: String

    /** Deletes the cached NZBs. */
    fun clearNzbCache()
}

/**
 * Opens, prefetches and releases engine sessions for playback: Android's UsenetSidecar, with the
 * engine started through [launcher] instead of as a child process, and the control requests
 * sent with Ktor. Provider secrets only cross an authenticated loopback control request.
 */
internal class UsenetEngineController(
    private val launcher: UsenetEngineLauncher,
    /** Talks to the engine's loopback server only; times out after 150 seconds. */
    private val http: HttpClient,
    private val settings: () -> UsenetConfiguration,
    private val unplayable: UnplayableReleases,
    /** Counts NZB downloads, outcomes and what each provider did. */
    private val stats: UsenetSourceStats? = null,
    /** Keeps the last startup report for the diagnostics page. */
    private val saveStartupReport: (String) -> Unit = {},
) {
    private val mutex = Mutex()
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private var running = false
    private var runningProfile: String? = null
    private var endpoint: String? = null
    private var token: String? = null
    /** What the running engine named in its readiness record beyond protocol 1. */
    private var engineFeatures: Set<String> = emptySet()
    private var sessionId: String? = null
    /** The PAR2 repair key of each session the engine named one for, by playback URL. Guarded by tablesLock. */
    private val sessionRepairs = mutableMapOf<String, String>()
    @Volatile private var playbackUrl: String? = null
    private var idleStop: Job? = null
    private val retiredSessions = mutableSetOf<String>() // guarded by mutex

    /** A live session's servers, in the order its open sent them, and what it plays. */
    private class SessionStats(val servers: List<String>, val kind: ContentKind)

    /** By session id; the engine reports each session's providers when it closes. Guarded by mutex. */
    private val sessionStats = mutableMapOf<String, SessionStats>()
    private var retirementJob: Job? = null
    private val preparationGuard = SynchronizedObject()
    private var preparationJob: Job? = null
    private var preparationOwner: Any? = null
    private var preparationKey: PreparationKey? = null
    private var preparationGeneration: Any? = null
    // A prefetched session waiting for its Play. Guarded by mutex.
    private var preparedStream: StreamItem? = null
    private var preparedKey: PreparationKey? = null
    private var preparedGeneration: Any? = null
    private var preparedExpiry: Job? = null

    /** What makes a prepared session the one a later Play asks for. */
    private data class PreparationKey(
        val nzb: String?, val servers: List<String>, val headers: Map<String, String>,
        val fileIdx: Int?, val selector: String?, val season: Int?, val episode: Int?,
        val configuration: UsenetConfiguration, val profileId: Int?,
    )

    private fun preparationKey(stream: StreamItem, season: Int?, episode: Int?, profileId: Int?): PreparationKey {
        val configuration = settings()
        val (engineSeason, engineEpisode) = engineEpisode(stream, season, episode)
        return PreparationKey(stream.nzbUrl, stream.nzbServers, nzbHeaders(stream, configuration), stream.fileIdx,
            stream.fileMustInclude, engineSeason, engineEpisode, configuration, profileId)
    }

    private val tablesLock = SynchronizedObject()

    /** The release each recent engine URL plays, so playback outcomes reach its entry. */
    private val playing = UsenetLruMap<String, StreamItem>(8)

    /** Open timings by engine URL, logged once the first frame shows. */
    private val traces = UsenetLruMap<String, Trace>(4)

    private class Trace(val fast: Boolean, val fastNzb: Boolean) {
        private val lock = SynchronizedObject()
        private val start = TimeSource.Monotonic.markNow()
        val recordedAt = usenetNowMs()
        private val marks = LinkedHashMap<String, Long>()
        var engine: JsonObject = JsonObject(emptyMap())

        fun mark(name: String) = synchronized(lock) {
            if (name !in marks) marks[name] = start.elapsedNow().inWholeMilliseconds
        }

        fun value(name: String, value: Long) = synchronized(lock) {
            if (name !in marks) marks[name] = value
        }

        fun marksJson(): JsonObject = synchronized(lock) {
            JsonObject(marks.mapValues { JsonPrimitive(it.value) })
        }
    }

    private fun trace(url: String): Trace? = synchronized(tablesLock) { traces[url] }

    /** The player reached step [name] with the engine URL [url]; only its first time counts. */
    fun markStartup(url: String, name: String) {
        trace(url)?.mark(name)
    }

    /** A measured [value] for the startup of [url], such as how long the video decoder took to set up. */
    fun markStartupValue(url: String, name: String, value: Long) {
        trace(url)?.value(name, value)
    }

    /** Shares the session mutex so launch and Play cannot start the engine twice. */
    fun prewarm(): Job = cleanup.launch {
        mutex.withLock {
            if (sessionId != null) return@withLock
            if (!appForeground || !settings().prewarmOnLaunch) {
                stopLocked()
                return@withLock
            }
            try {
                start()
                if (!appForeground) stopLocked()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Optional startup must not crash browsing; Play retries and reports the error.
                stopLocked()
            }
        }
    }

    /** Results have made Usenet relevant. Warm the engine for two idle minutes. */
    fun prewarmForSources(): Job = cleanup.launch {
        mutex.withLock {
            if (!appForeground || sessionId != null) return@withLock
            try {
                start()
                if (!appForeground) { stopLocked(); return@withLock }
                if (!settings().prewarmOnLaunch) {
                    idleStop = cleanup.launch { stopWhenIdle(120_000) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                stopLocked()
            }
        }
    }

    /**
     * Opens [stream] now and keeps it ready for two minutes, so its Play starts from an open
     * session. Only one candidate may own a prepared session; [owner] is the screen asking.
     */
    fun prefetch(owner: Any, stream: StreamItem, season: Int?, episode: Int?, profileId: Int?): Job {
        val key = preparationKey(stream, season, episode, profileId)
        if (!key.configuration.prefetchResults) return Job().apply { complete() }
        return synchronized(preparationGuard) {
            if (preparationOwner === owner && preparationKey == key) return@synchronized preparationJob!!
            preparationJob?.cancel()
            preparationOwner = owner
            preparationKey = key
            val generation = Any()
            preparationGeneration = generation
            cleanup.launch {
                mutex.withLock {
                    // A session that plays is never replaced by a guess.
                    if (!appForeground || !settings().prefetchResults || (sessionId != null && preparedStream == null)) {
                        return@withLock
                    }
                    if (preparedStream != null) releaseSessionLocked()
                    try {
                        val resolved = openLocked(stream, season, episode, profileId)
                        preparedStream = resolved
                        preparedKey = key
                        preparedGeneration = generation
                        preparedExpiry = cleanup.launch {
                            delay(PREPARED_LIFETIME_MS)
                            mutex.withLock {
                                if (preparedGeneration === generation) {
                                    preparedExpiry = null
                                    releaseSessionLocked()
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Optional preparation is silent; Play retries it and reports the error.
                    }
                }
            }.also { preparationJob = it }
        }
    }

    /** Drops the prepared session of [owner], or of anyone when null; a session that plays stays. */
    fun cancelPrefetch(owner: Any? = null): Job {
        val generation = synchronized(preparationGuard) {
            if (owner != null && preparationOwner !== owner) return Job().apply { complete() }
            preparationJob?.cancel()
            preparationJob = null; preparationOwner = null; preparationKey = null
            preparationGeneration.also { preparationGeneration = null }
        }
        return cleanup.launch {
            mutex.withLock { if (generation != null && preparedGeneration === generation) releaseSessionLocked() }
        }
    }

    suspend fun resolve(stream: StreamItem, season: Int?, episode: Int?, profileId: Int?): StreamItem {
        var resolved: StreamItem? = null
        try {
            return withContext(Dispatchers.IO) {
                resolveLocked(stream, season, episode, profileId).also { resolved = it }
            }
        } catch (cancelled: CancellationException) {
            // withContext can discard a successful result when its caller is cancelled during
            // dispatcher handoff. No screen can own it then.
            release(resolved?.url)
            throw cancelled
        }
    }

    private suspend fun resolveLocked(stream: StreamItem, season: Int?, episode: Int?, profileId: Int?): StreamItem {
        val key = preparationKey(stream, season, episode, profileId)
        val pending = synchronized(preparationGuard) {
            if (preparationKey != key) preparationJob?.cancel()
            preparationJob
        }
        // Joined outside the session mutex, so Play shares an open that is already running.
        pending?.join()
        return mutex.withLock {
            synchronized(preparationGuard) {
                if (preparationJob === pending) {
                    preparationJob = null; preparationOwner = null; preparationKey = null; preparationGeneration = null
                }
            }
            val cached = preparedStream
            if (cached != null && preparedKey == key && running && engineAnswers()) {
                clearPreparedLocked()
                cached.url?.let { url -> trace(url)?.mark("prepared_session_reused") }
                return@withLock cached
            }
            if (preparedStream != null) releaseSessionLocked()
            openLocked(stream, season, episode, profileId)
        }
    }

    /**
     * The engine downloads the NZB with these. An addon's User-Agent, or a built-in indexer's own,
     * takes precedence over the download setting; searches have their own independent setting.
     */
    private fun nzbHeaders(stream: StreamItem, configuration: UsenetConfiguration): Map<String, String> {
        val headers = stream.behaviorHints.proxyHeaders?.request.orEmpty()
        return if (headers.keys.any { it.equals(USER_AGENT, ignoreCase = true) }) headers
        else headers + (USER_AGENT to configuration.downloadAgent)
    }

    /**
     * The proxy the engine downloads the NZB through, or null for a direct download. A proxy
     * that cannot be read, or an engine that would ignore it, stops the open: a direct download
     * would show the indexer the device's address.
     */
    private fun nzbProxy(configuration: UsenetConfiguration): String? = when (val route = IndexerRoute.of(configuration)) {
        IndexerRoute.Direct -> null
        IndexerRoute.Unavailable -> throw UsenetPreparationException(
            "The indexer proxy could not be read. Set it again in Usenet settings.", UsenetPreparationException.Scope.ENGINE, "proxy")
        is IndexerRoute.Via -> if (NZB_PROXY_FEATURE in engineFeatures) route.proxy.url() else throw UsenetPreparationException(
            "This Usenet engine cannot use the indexer proxy.", UsenetPreparationException.Scope.ENGINE, "proxy")
    }

    /** The app's DNS-over-HTTPS provider, or null for the system resolver. */
    private fun engineDnsProvider(): String? {
        if (!DnsSettingsRepository.isSupported) return null
        DnsSettingsRepository.ensureLoaded()
        return DnsSettingsRepository.provider.value.takeIf { it != DnsProvider.SYSTEM }?.storageId
    }

    private suspend fun openLocked(stream: StreamItem, season: Int?, episode: Int?, profileId: Int?): StreamItem {
        val configuration = settings()
        val trace = Trace(configuration.fastMkvStartup, configuration.fastNzbFetch)
        var previousId = sessionId
        var openedId: String? = null
        return try {
            trace.mark("resolve_lock_acquired")
            start(trace)
            previousId = sessionId
            trace.mark("engine_ready")
            val nzbProxy = nzbProxy(configuration)
            val (engineSeason, engineEpisode) = engineEpisode(stream, season, episode)
            val request = buildJsonObject {
                put("keepSessionId", previousId ?: "")
                // The NZB URL carries the indexer key, so profiles of one account share its cache
                // entry and a profile switch does not download it again.
                put("cacheScope", "unscoped")
                put("legacyCacheScope", profileId?.toString() ?: "unscoped")
                put("nzbUrl", stream.nzbUrl)
                put("servers", buildJsonArray { stream.nzbServers.forEach { add(JsonPrimitive(it)) } })
                stream.fileIdx?.let { put("fileIdx", it) }
                stream.fileMustInclude?.let { put("fileMustInclude", it) }
                // A pack's file is picked by the numbering the release was searched by.
                engineSeason?.let { put("season", it) }
                engineEpisode?.let { put("episode", it) }
                put("headers", JsonObject(nzbHeaders(stream, configuration).mapValues { JsonPrimitive(it.value) }))
                putJsonObject("config") {
                    put("profile", configuration.profile)
                    put("readAhead", configuration.readAhead)
                    put("maxConnections", configuration.maxConnections)
                    put("fastMkvStartup", configuration.fastMkvStartup)
                    put("fastNzbFetch", configuration.fastNzbFetch)
                    put("cacheNzb", configuration.cacheNzb)
                    put("allowPrivateNetwork", configuration.allowPrivateNetwork)
                    put("holeFilling", configuration.holeFilling)
                    // Engines without PAR2 repair ignore the field.
                    if (configuration.par2Repair) {
                        put("par2Repair", true)
                        // Playback that reaches articles the repair will rebuild waits for it
                        // instead of failing or filling the gap with zeros.
                        put("par2RepairWait", true)
                    }
                    put("maxMissingArticles", configuration.maxMissingArticles)
                    put("maxConsecutiveMissing", configuration.maxConsecutiveMissing)
                    nzbProxy?.let { put("nzbProxy", it) }
                    // NZB hosts are looked up as the app looks up addon hosts, so a name the
                    // network's DNS blocks is still found. Engines without it ignore the field.
                    engineDnsProvider()?.let { put("dnsOverHttps", it) }
                }
            }
            trace.mark("session_request")
            val result = json.parseToJsonElement(control("/sessions", request.toString())).jsonObject
            trace.mark("session_response")
            val newId = result.getValue("id").jsonPrimitive.content
            val newPath = result.getValue("path").jsonPrimitive.content
            require(newId.matches(Regex("[0-9a-f]{48}")) && newPath.startsWith("/stream/$newId/"))
            openedId = newId
            // The engine reconciled abandoned sessions before this open.
            retiredSessions.clear()
            val engineUrl = requireNotNull(endpoint)
            val url = UsenetEngineUrls.stream(engineUrl, newId, newPath)
            val nativeSubtitles = (result["subtitles"] as? JsonArray)?.map { element ->
                val item = element.jsonObject
                val subtitleId = item.getValue("id").jsonPrimitive.content
                require(subtitleId.toIntOrNull() != null)
                val filename = item.getValue("filename").jsonPrimitive.content
                StreamSubtitle(
                    url = "$engineUrl/subtitle/$newId/$subtitleId/${encodeUrlComponent(filename)}",
                    language = (item["lang"] as? JsonPrimitive)?.content ?: "und",
                    name = filename.takeIf { it.isNotBlank() },
                )
            }.orEmpty()
            trace.mark("resolved")
            // The NZB stays as the stream's identity; with a URL it is no longer prepared again.
            // The servers carry credentials and are not needed any more.
            val resolved = stream.copy(
                url = url,
                nzbServers = emptyList(),
                externalUrl = null,
                infoHash = null,
                externalSubtitles = stream.externalSubtitles + nativeSubtitles,
                behaviorHints = stream.behaviorHints.copy(
                    proxyHeaders = null,
                    filename = result.getValue("filename").jsonPrimitive.content,
                    videoSize = result.getValue("size").jsonPrimitive.long,
                ),
            )
            // Validate the entire response before replacing a working session.
            currentCoroutineContext().ensureActive()
            sessionId = newId
            playbackUrl = url
            sessionStats[newId] = SessionStats(stream.nzbServers, if (episode != null) ContentKind.SHOW else ContentKind.MOVIE)
            trace.engine = result["startup"] as? JsonObject ?: JsonObject(emptyMap())
            val repairKey = (result["repair"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            synchronized(tablesLock) {
                playing[url] = stream
                traces[url] = trace
                repairKey?.let { sessionRepairs[url] = it }
            }
            // Only an NZB the engine says it fetched counts as a download from the indexer.
            val nzbLookup = ((trace.engine["nzbCache"] as? JsonObject)?.get("lookup") as? JsonPrimitive)?.content
            if (nzbLookup == "miss" || nzbLookup == "disabled") stats?.grabbed(stream.nzbUrl)
            previousId?.let(::retireSessionLocked)
            resolved
        } catch (e: Exception) {
            // Prefetches open here too, so a release found unplayable before it was chosen counts.
            val repairing = (e as? UsenetPreparationException)?.failure == UsenetRepairs.REPAIRING
            (e as? UsenetPreparationException)?.failure?.takeUnless { repairing }?.let {
                unplayable.record(stream, it)
                if (it in UnplayableReleases.KINDS) stats?.unavailable(stream.nzbUrl)
            }
            // An open the engine refused never becomes a session to close: what its providers did,
            // such as the articles they lacked, came with the refusal.
            (e as? UsenetPreparationException)?.providers?.takeUnless { repairing }?.let { report ->
                runCatching {
                    stats?.providerSession(stream.nzbServers, if (episode != null) ContentKind.SHOW else ContentKind.MOVIE,
                        report, refused = true, failure = e.failure)
                }
            }
            if (e !is CancellationException) {
                usenetLog("UsenetPrepare", "open failed source=\"${stream.name}\" release=\"${stream.title?.lineSequence()?.firstOrNull()}\" " +
                    "kind=${(e as? UsenetPreparationException)?.failure ?: "-"} error=${e::class.simpleName}: " +
                    redactUrls(e.message.orEmpty()))
            }
            if (previousId != null && sessionId == previousId && running) {
                openedId?.let(::retireSessionLocked)
            } else if (repairing && running) {
                // The engine is rebuilding the release: keep it for the open that follows the repair.
                if (sessionId == null) { idleStop?.cancel(); idleStop = cleanup.launch { stopWhenIdle(REPAIR_IDLE_POLL_MS) } }
            } else {
                stopLocked()
            }
            throw e
        }
    }

    /**
     * Retry bounded cleanup without delaying playback. A later open also reconciles these IDs,
     * including lost open responses.
     */
    private fun retireSessionLocked(id: String) {
        retiredSessions += id
        if (retirementJob?.isActive == true) return
        retirementJob = cleanup.launch {
            repeat(3) { attempt ->
                if (attempt > 0) delay(1_000L * attempt)
                mutex.withLock {
                    for (retired in retiredSessions.toList()) {
                        val answer = try {
                            withTimeoutOrNull(2_000L) { control("/sessions/$retired", null, delete = true) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        if (answer != null) {
                            retiredSessions.remove(retired)
                            reportSessionLocked(retired, answer)
                        }
                    }
                }
            }
        }
    }

    /** The release behind [url] showed its first frame: remember it, and log how the open went. */
    fun firstFrame(url: String) {
        val (stream, opened) = synchronized(tablesLock) { playing[url] to traces.remove(url) }
        stream?.let {
            unplayable.recordPlayed(it)
            stats?.played(it.nzbUrl)
        }
        val trace = opened ?: return
        trace.mark("first_frame")
        cleanup.launch {
            val engine = mutex.withLock {
                val id = sessionId?.takeIf { url == playbackUrl } ?: return@withLock null
                // Diagnostics are optional and this holds the session lock: never wait long.
                try {
                    withTimeoutOrNull(5_000L) {
                        val response = http.get("$endpoint/sessions/$id/diagnostics") { header("Authorization", "Bearer $token") }
                        if (response.status.isSuccess()) json.parseToJsonElement(response.bodyAsText()).jsonObject else null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            } ?: trace.engine
            val marks = trace.marksJson()
            usenetLog("UsenetStartup", buildJsonObject {
                put("marksMs", marks)
                engine["marksMs"]?.let { put("engineMarksMs", it) }
            }.toString())
            runCatching {
                saveStartupReport(buildJsonObject {
                    put("fastMkvStartup", trace.fast)
                    put("fastNzbFetch", trace.fastNzb)
                    put("recordedAtMs", trace.recordedAt)
                    put("marksMs", marks)
                    put("engine", engine)
                }.toString())
            }
        }
    }

    /** Playback of [url] failed with the engine's [failure] kind; repeatable kinds are remembered. */
    fun playbackFailed(url: String, failure: String?) {
        synchronized(tablesLock) { playing[url] }?.let {
            unplayable.record(it, failure)
            if (failure in UnplayableReleases.KINDS) stats?.unavailable(it.nzbUrl)
        }
    }

    /**
     * Only release the session owned by the exiting player. An older screen must not tear down a
     * newer playback session during navigation.
     */
    fun release(url: String?) {
        cleanup.launch { mutex.withLock { if (url != null && url == playbackUrl) releaseSessionLocked() } }
    }

    private suspend fun releaseSessionLocked() {
        clearPreparedLocked()
        val id = sessionId
        sessionId = null; playbackUrl = null
        try {
            if (id != null) {
                val answer = withTimeoutOrNull(2_000L) { control("/sessions/$id", null, delete = true) }
                if (answer == null) { stopLocked(); return }
                reportSessionLocked(id, answer)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            stopLocked(); return
        }
        if (!appForeground) { stopLocked(); return }
        idleStop?.cancel()
        if (settings().prewarmOnLaunch) { idleStop = null; return }
        // Keep the engine and its trust roots across episode changes, while dropping all provider
        // sockets, credentials and article buffers.
        idleStop = cleanup.launch { stopWhenIdle(30_000) }
    }

    /** Adds what a closed session's providers did, as the engine answered its close, to their statistics. */
    private fun reportSessionLocked(id: String, answer: String) {
        val session = sessionStats.remove(id) ?: return
        runCatching { stats?.providerSession(session.servers, session.kind, answer) }
    }

    /** iOS suspends the app soon after: a session nobody plays is closed, and so is an idle engine. */
    fun onAppBackgrounded() {
        cancelPrefetch()
        cleanup.launch { mutex.withLock { if (sessionId == null) stopLocked() } }
    }

    /**
     * Stops the engine once no session owns it, [delayMs] from now, unless it is rebuilding a
     * release from PAR2: then it is asked again every [REPAIR_IDLE_POLL_MS] until the repair is done.
     * Any repair counts, not only those of sessions that opened: an open the engine answered with
     * "repairing" never became a session, and stopping the engine there threw its repair away, so
     * the next open started it again from nothing.
     */
    private suspend fun stopWhenIdle(delayMs: Long) {
        delay(delayMs)
        while (true) {
            mutex.withLock {
                if (sessionId != null) return
                if (!repairingLocked()) { stopLocked(); return }
            }
            delay(REPAIR_IDLE_POLL_MS)
        }
    }

    /** Whether the running engine has a PAR2 repair waiting or running. */
    private suspend fun repairingLocked(): Boolean {
        val url = endpoint ?: return false
        val bearer = token ?: return false
        return try {
            withTimeoutOrNull(5_000L) {
                val response = http.get("$url/repairs") { header("Authorization", "Bearer $bearer") }
                if (!response.status.isSuccess()) return@withTimeoutOrNull false
                val repairs = Json.parseToJsonElement(response.bodyAsText()).jsonObject["repairs"] as? JsonObject
                repairs?.values?.any { state ->
                    ((state as? JsonObject)?.get("finished") as? JsonPrimitive)?.booleanOrNull == false
                } ?: false
            } ?: false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /** The PAR2 repair key the engine named for the session at [url]. */
    fun repairKey(url: String): String? = synchronized(tablesLock) { sessionRepairs[url] }

    /** Where the engine's PAR2 repair [key] has got to; null when it has none or does not answer. */
    suspend fun repairState(key: String): UsenetRepairProgress? {
        val url = endpoint ?: return null
        val bearer = token ?: return null
        return try {
            withTimeoutOrNull(5_000L) {
                val response = http.get("$url/repairs/${encodeUrlComponent(key)}") { header("Authorization", "Bearer $bearer") }
                if (response.status.isSuccess()) UsenetRepairProgress.parse(response.bodyAsText()) else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun clearPreparedLocked() {
        preparedExpiry?.cancel(); preparedExpiry = null
        preparedStream = null; preparedKey = null
        preparedGeneration = null
    }

    fun settingsChanged(): Job {
        // An unused prepared session was opened with the old settings; playback keeps its own.
        val invalidation = cancelPrefetch()
        return cleanup.launch {
            invalidation.join()
            mutex.withLock {
                if (!settings().cacheNzb) runCatching { launcher.clearNzbCache() }
            }
            prewarm().join()
        }
    }

    /**
     * Whether the running engine still answers. iOS reclaims the listening socket of a suspended
     * app; the engine is then started again, which is how its library recovers.
     */
    private suspend fun engineAnswers(): Boolean {
        val url = endpoint ?: return false
        return try {
            withTimeoutOrNull(HEALTH_TIMEOUT_MS) {
                http.get("$url/health") { header("Authorization", "Bearer $token") }.status.isSuccess()
            } == true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun start(trace: Trace? = null) {
        idleStop?.cancel(); idleStop = null
        val cfg = settings()
        // A settings change must not restart the engine underneath the playing source while its
        // replacement is still being prepared. The new memory target applies once no session owns it.
        if (running && endpoint != null && (runningProfile == cfg.profile || sessionId != null) && engineAnswers()) {
            trace?.mark("sidecar_reused")
            return
        }
        trace?.mark("sidecar_starting")
        stopLocked()
        val secret = usenetSecureRandomBytes(32).toHex()
        val bootstrap = buildJsonObject {
            put("token", secret)
            put("nzbCacheDir", launcher.nzbCacheDir)
            put("memoryMiB", UsenetEngineMemory.memoryMiB(cfg.profile, PlaybackMemoryInfo.deviceMemoryMb()))
            // The engine trusts the system's roots on iOS.
            put("certificates", JsonArray(emptyList()))
        }
        try {
            val answer = withContext(Dispatchers.IO) { launcher.start(bootstrap.toString()) }
            trace?.mark("sidecar_spawned")
            val record = json.parseToJsonElement(answer).jsonObject
            require(record["error"] == null)
            require(record.getValue("protocol").jsonPrimitive.int == 1)
            val port = record.getValue("port").jsonPrimitive.int
            require(port in 1..65535)
            running = true
            runningProfile = cfg.profile
            endpoint = "http://127.0.0.1:$port"; token = secret
            engineFeatures = (record["features"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.content?.takeIf(String::isNotEmpty) }
                .orEmpty().toSet()
            UsenetEngineUrls.remember(port)
            trace?.mark("sidecar_ready")
        } catch (e: CancellationException) {
            stopLocked()
            throw e
        } catch (_: Exception) {
            stopLocked()
            throw UsenetPreparationException("The Usenet engine could not start.", UsenetPreparationException.Scope.ENGINE)
        }
    }

    private suspend fun control(path: String, payload: String?, delete: Boolean = false): String {
        val response: HttpResponse
        val text: String
        try {
            response = if (delete) {
                http.delete("$endpoint$path") { header("Authorization", "Bearer $token") }
            } else {
                http.post("$endpoint$path") {
                    header("Authorization", "Bearer $token")
                    contentType(ContentType.Application.Json)
                    setBody(payload.orEmpty())
                }
            }
            text = response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw UsenetPreparationException("Could not reach the Usenet engine.", UsenetPreparationException.Scope.ENGINE)
        }
        if (response.status.isSuccess()) return text
        val failure = response.headers["X-Usenet-Failure"]
        val scope = when (failure) {
            "configuration" -> UsenetPreparationException.Scope.ENGINE
            "provider" -> UsenetPreparationException.Scope.PROVIDER
            // Every release would fail the same way until the proxy is fixed.
            "proxy" -> UsenetPreparationException.Scope.ENGINE
            // Busy can be the previous cancelled open still unwinding.
            else -> UsenetPreparationException.Scope.SOURCE
        }
        throw UsenetPreparationException(
            text.take(240).ifBlank { "The Usenet engine answered HTTP ${response.status.value}." }, scope, failure,
            providers = response.headers["X-Usenet-Providers"],
            repair = response.headers["X-Usenet-Repair"],
        )
    }

    private fun stopLocked() {
        clearPreparedLocked()
        retirementJob?.cancel(); retirementJob = null
        retiredSessions.clear()
        // A stopped engine reports nothing more for its sessions.
        sessionStats.clear()
        idleStop?.cancel(); idleStop = null
        val wasRunning = running
        running = false
        runningProfile = null; endpoint = null; token = null; engineFeatures = emptySet(); sessionId = null; playbackUrl = null
        if (wasRunning) runCatching { launcher.stop() }
    }

    companion object {
        const val NZB_PROXY_FEATURE = "nzbProxy"
        private const val PREPARED_LIFETIME_MS = 120_000L
        private const val REPAIR_IDLE_POLL_MS = 30_000L
        private const val HEALTH_TIMEOUT_MS = 1_500L

        @Volatile var appForeground = true
    }
}
