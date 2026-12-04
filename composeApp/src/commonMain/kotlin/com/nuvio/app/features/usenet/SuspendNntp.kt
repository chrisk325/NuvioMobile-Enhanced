package com.nuvio.app.features.usenet

import kotlin.time.TimeSource
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException

/*
 * The provider test and tuner for platforms whose sockets are asynchronous (iOS): the same steps,
 * replies and decisions as Android's blocking NntpProviderTester and NntpProviderTuner, over
 * coroutines. Only the socket itself is the platform's, behind [NntpDialer].
 */

/** An open connection to an NNTP server, TLS already negotiated when asked for. */
internal interface NntpStream {
    /** Fills [buffer] from its start; the count read, or -1 once the server closed. Throws [IOException] after [timeoutMs]. */
    suspend fun read(buffer: ByteArray): Int

    suspend fun write(bytes: ByteArray)

    /** How long one read or write may wait. */
    var timeoutMs: Int

    /** Closes at once; reads and writes in progress fail. */
    fun close()
}

/** The TLS handshake with the provider failed, or its certificate was refused. */
internal class NntpTlsException : IOException("TLS failed")

/** One address a provider's host name resolved to, as java.net.InetAddress classifies it. */
internal class NntpAddress(val bytes: ByteArray) {
    private fun u(i: Int) = bytes[i].toInt() and 0xFF
    private val v4 = bytes.size == 4

    val isAnyLocal: Boolean get() = bytes.all { it == 0.toByte() }
    val isMulticast: Boolean get() = if (v4) u(0) in 224..239 else u(0) == 0xFF
    val isLinkLocal: Boolean get() = if (v4) u(0) == 169 && u(1) == 254 else u(0) == 0xFE && (u(1) and 0xC0) == 0x80
    val isLoopback: Boolean get() = if (v4) u(0) == 127 else (0 until 15).all { bytes[it] == 0.toByte() } && u(15) == 1
    val isSiteLocal: Boolean get() = if (v4) {
        u(0) == 10 || (u(0) == 172 && (u(1) and 0xF0) == 16) || (u(0) == 192 && u(1) == 168)
    } else {
        u(0) == 0xFE && (u(1) and 0xC0) == 0xC0
    }

    /** The engine's dial policy, as NntpProviderTester.allowed applies it on Android. */
    fun allowed(allowPrivate: Boolean): Boolean {
        if (isAnyLocal || isMulticast || isLinkLocal) return false
        val private = isLoopback || isSiteLocal ||
            (v4 && u(0) == 100 && (u(1) and 0xC0) == 0x40) ||
            (bytes.size == 16 && (u(0) and 0xFE) == 0xFC)
        return allowPrivate || !private
    }
}

/** The platform's sockets. */
internal interface NntpDialer {
    /** Every address of [host]; throws [IOException] when it does not resolve. */
    suspend fun resolve(host: String): List<NntpAddress>

    /**
     * A connection to [host] on [port], with TLS and the host name checked when [tls] is set;
     * throws [NntpTlsException] when TLS fails and [IOException] when it cannot connect.
     * Cancelling closes it.
     */
    suspend fun connect(host: String, port: Int, tls: Boolean): NntpStream
}

/**
 * One NNTP connection with its own read buffer, so status lines and multi-line bodies can be read
 * from the same stream without reading past the end of a reply (pipelined replies follow it).
 */
internal class SuspendNntpSession(private val stream: NntpStream) {
    private val buffer = ByteArray(64 * 1024)
    private var position = 0
    private var limit = 0

    var timeoutMs: Int
        get() = stream.timeoutMs
        set(value) { stream.timeoutMs = value }

    suspend fun command(line: String) = stream.write("$line\r\n".encodeToByteArray())

    /** Several commands in one write, for pipelining. */
    suspend fun commands(lines: List<String>) = stream.write(lines.joinToString("") { "$it\r\n" }.encodeToByteArray())

    private suspend fun fill(): Boolean {
        position = 0
        limit = stream.read(buffer)
        if (limit <= 0) { limit = 0; return false }
        return true
    }

    /** A status line without its CRLF; null when the connection closed. */
    suspend fun readLine(): String? {
        val line = StringBuilder()
        while (true) {
            if (position == limit && !fill()) return null
            while (position < limit) {
                val byte = buffer[position++].toInt() and 0xFF
                if (byte == '\n'.code) return line.toString().removeSuffix("\r")
                if (line.length < MAX_LINE) line.append(byte.toChar())
            }
        }
    }

    /**
     * Reads a multi-line body up to its terminating "." line, reporting the bytes as they arrive;
     * returns its size. Only the body is consumed: a following pipelined reply stays buffered.
     */
    suspend fun skipBody(onBytes: (Int) -> Unit = {}): Long {
        // The status line ended with CRLF, so the body starts at the beginning of a line.
        var state = AT_LINE_START
        var total = 0L
        while (true) {
            if (position == limit && !fill()) throw IOException("Connection closed")
            val start = position
            while (position < limit) {
                val byte = buffer[position++]
                state = when (state) {
                    AFTER_CR -> if (byte == LF) AT_LINE_START else if (byte == CR) AFTER_CR else IN_LINE
                    AT_LINE_START -> if (byte == DOT) AFTER_DOT else if (byte == CR) AFTER_CR else IN_LINE
                    AFTER_DOT -> if (byte == CR) AFTER_DOT_CR else IN_LINE
                    AFTER_DOT_CR -> if (byte == LF) DONE else if (byte == CR) AFTER_CR else IN_LINE
                    else -> if (byte == CR) AFTER_CR else IN_LINE
                }
                if (state == DONE) break
            }
            val read = position - start
            total += read
            onBytes(read)
            if (state == DONE) return total
        }
    }

    fun close() { runCatching { stream.close() } }

    private companion object {
        const val MAX_LINE = 1024
        const val CR = '\r'.code.toByte()
        const val LF = '\n'.code.toByte()
        const val DOT = '.'.code.toByte()
        const val IN_LINE = 0
        const val AFTER_CR = 1
        const val AT_LINE_START = 2
        const val AFTER_DOT = 3
        const val AFTER_DOT_CR = 4
        const val DONE = 5
    }
}

/** [session] is open and signed in only when [result] is [UsenetProviderTestResult.SUCCESS]. */
internal class SuspendOpenResult(val result: UsenetProviderTestResult, val session: SuspendNntpSession? = null)

/**
 * Connects and signs in to an NNTP provider the way playback will, so settings can be checked
 * before anything is played. Results are categories only: raw errors could echo credentials.
 */
internal class SuspendNntpProviderTester(private val dialer: NntpDialer) {

    suspend fun test(provider: UsenetProvider, allowPrivateNetwork: Boolean): UsenetProviderTestResult {
        val opened = open(provider, allowPrivateNetwork)
        opened.session?.let { session ->
            withContext(NonCancellable) {
                withTimeoutOrNull(QUIT_WAIT_MS) { runCatching { session.command("QUIT") } }
            }
            session.close()
        }
        return opened.result
    }

    /**
     * A signed-in connection ([SuspendOpenResult.session], closed by the caller) or why there is
     * none: the same resolve, dial, TLS and sign-in steps as [test]. [addresses] skips the lookup.
     */
    suspend fun open(provider: UsenetProvider, allowPrivateNetwork: Boolean,
        addresses: List<NntpAddress>? = null): SuspendOpenResult {
        if (addresses == null) {
            val (_, failure) = resolveUsable(provider, allowPrivateNetwork)
            if (failure != null) return SuspendOpenResult(failure)
        }
        val host = provider.host.removeSurrounding("[", "]")
        var stream: NntpStream? = null
        var keep = false
        try {
            stream = withTimeoutOrNull(TIMEOUT_MS.toLong()) { dialer.connect(host, provider.port, provider.tls) }
                ?: return SuspendOpenResult(UsenetProviderTestResult.UNREACHABLE)
            stream.timeoutMs = TIMEOUT_MS
            val session = SuspendNntpSession(stream)
            val result = signIn(session, provider)
            keep = result == UsenetProviderTestResult.SUCCESS
            return if (keep) SuspendOpenResult(result, session) else SuspendOpenResult(result)
        } catch (_: NntpTlsException) {
            return SuspendOpenResult(UsenetProviderTestResult.TLS)
        } catch (_: IOException) {
            return SuspendOpenResult(UsenetProviderTestResult.UNREACHABLE)
        } finally {
            if (!keep) stream?.let { runCatching { it.close() } }
        }
    }

    /** The provider's addresses this device may dial, or why there are none. */
    suspend fun resolveUsable(provider: UsenetProvider, allowPrivateNetwork: Boolean): Pair<List<NntpAddress>, UsenetProviderTestResult?> {
        val addresses = try {
            dialer.resolve(provider.host.removeSurrounding("[", "]"))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return emptyList<NntpAddress>() to UsenetProviderTestResult.UNREACHABLE
        }
        // Mirror the engine's dial policy, or a test could pass where playback is refused.
        val usable = addresses.filter { it.allowed(allowPrivateNetwork) }
        return usable to if (usable.isEmpty()) UsenetProviderTestResult.PRIVATE_NETWORK else null
    }

    private suspend fun signIn(session: SuspendNntpSession, provider: UsenetProvider): UsenetProviderTestResult {
        suspend fun code() = session.readLine()?.take(3)?.toIntOrNull() ?: throw IOException("Connection closed")
        // 400 and 502 greetings mean the service is unavailable, often too many connections.
        if (code() !in 200..201) return UsenetProviderTestResult.REFUSED
        if (provider.username.isNotEmpty() || provider.password.isNotEmpty()) {
            session.command("AUTHINFO USER ${provider.username}")
            var reply = code()
            if (reply == 381) {
                session.command("AUTHINFO PASS ${provider.password}")
                reply = code()
            }
            when (reply) {
                281 -> Unit
                // Some providers report too many connections (or a spent block) as 502.
                502 -> return UsenetProviderTestResult.REFUSED
                else -> return UsenetProviderTestResult.AUTH
            }
        }
        return UsenetProviderTestResult.SUCCESS
    }

    internal companion object {
        const val TIMEOUT_MS = 10_000
        const val QUIT_WAIT_MS = 2_000L
    }
}

/**
 * Measures, with real articles, the connection limit of a provider account and the port and
 * connection allowance that download fastest on this network: Android's NntpProviderTuner over
 * coroutines, deciding with the same [TunePlan].
 */
internal class SuspendNntpProviderTuner(
    private val tester: SuspendNntpProviderTester,
    /** The test NZB's message ids. */
    private val testArticles: suspend () -> List<String>,
    private val stepMs: Long = STEP_MS,
    private val settleMs: Long = SETTLE_MS,
    private val warmupMs: Long = WARMUP_MS,
) {
    // A restart may arrive while cancellation is still releasing the previous provider slots.
    private val runMutex = Mutex()

    suspend fun tune(provider: UsenetProvider, allowPrivateNetwork: Boolean, pipeline: Int,
        onProgress: (TuneProgress) -> Unit): TuneOutcome = runMutex.withLock {
        coroutineScope { Run(provider, allowPrivateNetwork, pipeline.coerceAtLeast(1), onProgress).execute(this) }
    }

    private inner class Run(
        val provider: UsenetProvider,
        val allowPrivate: Boolean,
        val pipeline: Int,
        val onProgress: (TuneProgress) -> Unit,
    ) {
        val readingsLock = SynchronizedObject()
        val readings = mutableListOf<TuneReading>()
        val downloaded = atomic(0L)
        lateinit var addresses: List<NntpAddress>
        lateinit var articles: List<String>
        val next = atomic(0)
        var failure: TuneFailure? = null

        suspend fun execute(scope: kotlinx.coroutines.CoroutineScope): TuneOutcome {
            val (usableAddresses, unusable) = tester.resolveUsable(provider, allowPrivate)
            if (unusable != null) return TuneOutcome.Failed(TuneFailure.CONNECT, unusable)
            addresses = usableAddresses
            // The test articles download while the limit is checked.
            val testData = scope.async {
                try { testArticles() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            }

            // 1. The limit: sign in batch after batch, holding every connection, until one is refused.
            val cap = TunePlan.probeCap(provider.connections)
            val held = mutableListOf<SuspendNntpSession>()
            var limit: Int? = null
            try {
                while (held.size < cap) {
                    progress(TuneProgress.Phase.LIMIT, held.size, provider.port, provider.tls)
                    val batch = openBatch(provider, minOf(TunePlan.PROBE_BATCH, cap - held.size))
                    batch.mapNotNull { it.session }.let(held::addAll)
                    val failed = batch.firstOrNull { it.session == null }?.result
                    if (failed != null) {
                        // The first connection failing is a setup problem, not a limit.
                        if (held.isEmpty()) {
                            testData.cancel()
                            return TuneOutcome.Failed(TuneFailure.CONNECT, failed)
                        }
                        val retry = openBatch(provider, 1).single()
                        if (retry.session == null) {
                            if (retry.result == UsenetProviderTestResult.REFUSED && batch.any { it.result == UsenetProviderTestResult.REFUSED }) {
                                limit = held.size
                            }
                            break
                        }
                        held += retry.session
                    }
                }
            } finally {
                withContext(NonCancellable) { signOut(held) }
            }
            val tried = if (limit == null) held.size else limit + 1
            settle()

            articles = testData.await()
            if (articles.size < MIN_ARTICLES) return TuneOutcome.Failed(TuneFailure.TEST_DATA)
            next.value = articles.indices.random()
            val usable = TunePlan.usable(limit, tried)

            // 2. The port, at a few connections.
            val ports = TunePlan.ports(provider)
            val portConnections = minOf(TunePlan.PORT_CONNECTIONS, usable)
            for ((port, tls) in ports) {
                val reading = measure(TuneProgress.Phase.PORT, port, tls, portConnections)
                if (reading == null && failure == TuneFailure.MISSING_ARTICLES) return TuneOutcome.Failed(TuneFailure.MISSING_ARTICLES)
            }
            // TunePlan.pickPort asks for remeasurements synchronously: they are taken first.
            val remeasured = mutableMapOf<Pair<Int, Boolean>, TuneReading?>()
            val working = snapshot().filter { it.mbps > 0 }
            val count = working.minOfOrNull { it.connections }
            if (count != null) {
                for (reading in working.filter { it.connections != count }.distinctBy { it.port to it.tls }) {
                    remeasured[reading.port to reading.tls] = measure(TuneProgress.Phase.PORT, reading.port, reading.tls, count)
                }
            }
            val (port, tls) = TunePlan.pickPort(snapshot().filter { r -> remeasured.values.none { it === r } },
                provider.port to provider.tls) { reading, _ -> remeasured[reading.port to reading.tls] }
                ?: return TuneOutcome.Failed(failure ?: TuneFailure.TOO_SLOW)

            // 3. The connection count on that port, rising until more stop helping or the limit is reached.
            val rising = mutableListOf<Double>()
            for (step in TunePlan.ladder(usable)) {
                val reading = measure(TuneProgress.Phase.CONNECTIONS, port, tls, step)
                rising += reading?.mbps ?: 0.0
                if (reading == null && failure == TuneFailure.CONNECT) break
                if (TunePlan.stopRising(rising)) break
            }
            val current = provider.connections
            if (current <= usable && snapshot().none { it.port == port && it.tls == tls && it.connections == current }) {
                measure(TuneProgress.Phase.CONNECTIONS, port, tls, current)
            }
            val round = snapshot().filter { it.port == port && it.tls == tls }
            val initial = TunePlan.averages(round) { it.connections }
            val candidate = TunePlan.fastestConnections(round) ?: return TuneOutcome.Failed(TuneFailure.TOO_SLOW)
            val repeats = mutableMapOf<Int, Double>()
            for (repeatCount in TunePlan.countsToRepeat(current, candidate, initial)) {
                val repeat = measure(TuneProgress.Phase.CONNECTIONS, port, tls, repeatCount)
                if (repeat?.connections == repeatCount) repeats[repeatCount] = repeat.mbps
            }
            val final = snapshot().filter { it.port == port && it.tls == tls }
            val fastest = TunePlan.fastestConnections(final) ?: return TuneOutcome.Failed(TuneFailure.TOO_SLOW)
            val recommended = TunePlan.recommend(current, fastest, limit, tried, initial, repeats)
            val speed = TunePlan.averages(final) { it.connections }
            val mbps = speed[recommended] ?: speed.filterKeys { it <= recommended }.maxByOrNull { it.key }?.value ?: speed.getValue(fastest)
            return TuneOutcome.Success(TuneResult(limit, tried, port, tls, recommended, fastest, mbps, snapshot(), downloaded.value))
        }

        fun snapshot(): List<TuneReading> = synchronized(readingsLock) { readings.toList() }

        fun progress(phase: TuneProgress.Phase, connections: Int, port: Int, tls: Boolean) =
            onProgress(TuneProgress(phase, connections, port, tls, snapshot()))

        /** Opens [count] connections at once; each result keeps its session when it signed in. */
        suspend fun openBatch(target: UsenetProvider, count: Int): List<SuspendOpenResult> {
            val lock = SynchronizedObject()
            val results = arrayOfNulls<SuspendOpenResult>(count)
            try {
                coroutineScope {
                    List(count) { i ->
                        async {
                            val result = try {
                                tester.open(target, allowPrivate, addresses)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                SuspendOpenResult(UsenetProviderTestResult.UNREACHABLE)
                            }
                            synchronized(lock) { results[i] = result }
                        }
                    }.awaitAll()
                }
            } catch (e: CancellationException) {
                // The sessions already open are signed out.
                val opened = synchronized(lock) { results.mapNotNull { it?.session } }
                withContext(NonCancellable) { signOut(opened) }
                throw e
            }
            return synchronized(lock) { results.map { it ?: SuspendOpenResult(UsenetProviderTestResult.UNREACHABLE) } }
        }

        /**
         * Downloads with [connections] connections for [stepMs] after a short warm-up; null (and
         * [failure]) when nothing could be measured. Sign-in time is not measured.
         */
        suspend fun measure(phase: TuneProgress.Phase, port: Int, tls: Boolean, connections: Int): TuneReading? {
            failure = null
            progress(phase, connections, port, tls)
            val target = provider.copy(port = port, tls = tls)
            val opened = openBatch(target, connections)
            val sessions = opened.mapNotNull { it.session }
            if (sessions.isEmpty()) {
                failure = TuneFailure.CONNECT
                settle()
                return null
            }
            val received = atomic(0L)
            val bodies = atomic(0)
            val answered = atomic(0)
            val missing = atomic(0)
            val ending = atomic(false)
            var bytesPerSecond = 0.0
            var stopped = false
            return coroutineScope {
                val workers = sessions.map { session ->
                    launch {
                        download(session, { received.addAndGet(it.toLong()) }, { bodies.incrementAndGet() },
                            { answered.incrementAndGet() }, { missing.incrementAndGet() }, { ending.value })
                    }
                }
                try {
                    delay(warmupMs)
                    val startBytes = received.value
                    val start = TimeSource.Monotonic.markNow()
                    while (true) {
                        delay(POLL_MS)
                        val elapsed = start.elapsedNow().inWholeMilliseconds
                        if (elapsed >= stepMs) break
                        if (elapsed >= MIN_STEP_MS && received.value - startBytes >= MAX_STEP_BYTES) break
                        if (workers.none { it.isActive }) break
                    }
                    val seconds = start.elapsedNow().inWholeNanoseconds / 1e9
                    val bytes = received.value - startBytes
                    bytesPerSecond = bytes / seconds
                    if (answered.value >= MISSING_SAMPLE && missing.value * 2 > answered.value) {
                        failure = TuneFailure.MISSING_ARTICLES
                        return@coroutineScope null
                    }
                    if (bytes <= 0) { failure = TuneFailure.TOO_SLOW; return@coroutineScope null }
                    val reading = TuneReading(port, tls, sessions.size, bytes * 8 / 1e6 / seconds)
                    synchronized(readingsLock) { readings += reading }
                    progress(phase, connections, port, tls)
                    reading
                } catch (e: CancellationException) {
                    stopped = true
                    throw e
                } finally {
                    withContext(NonCancellable) {
                        val drainMs = if (stopped) TunePlan.MIN_DRAIN_MS
                            else TunePlan.drainMs(sessions.size, pipeline, received.value.toDouble() / bodies.value.coerceAtLeast(1), bytesPerSecond)
                        ending.value = true
                        val spent = finish(sessions, workers, drainMs)
                        downloaded.addAndGet(received.value)
                        // Signed-out slots are freed while the replies drain, so only the rest of the settle
                        // time is left. A connection closed in the middle of a reply gets the whole of it.
                        if (!stopped) delay(if (spent == null) settleMs else (settleMs - spent).coerceAtLeast(0))
                    }
                }
            }
        }

        /**
         * Ends a step, once its workers were told to: each sends QUIT after its next reply and reads the replies still due
         * up to the goodbye, within [drainMs]. Then every session is closed. Returns the time spent
         * when every worker was done in time, or null when some were closed in the middle of a reply.
         */
        suspend fun finish(sessions: List<SuspendNntpSession>, workers: List<Job>, drainMs: Long): Long? {
            val start = TimeSource.Monotonic.markNow()
            val done = withTimeoutOrNull(drainMs) { workers.joinAll() } != null
            sessions.forEach { it.close() }
            workers.forEach { it.cancel() }
            withTimeoutOrNull(1_000) { workers.joinAll() }
            return if (done) start.elapsedNow().inWholeMilliseconds else null
        }

        /**
         * BODY requests, [pipeline] in flight. Once [ending] is set: QUIT after the next reply, then
         * the replies still due up to the goodbye. Until then, or until the session is closed.
         */
        suspend fun download(session: SuspendNntpSession, onBytes: (Int) -> Unit, onBody: () -> Unit,
            onAnswer: () -> Unit, onMissing: () -> Unit, ending: () -> Boolean) {
            fun nextId() = articles[next.getAndIncrement().mod(articles.size)]
            var quitting = false
            try {
                session.timeoutMs = READ_TIMEOUT_MS
                session.commands(List(pipeline) { "BODY <${nextId()}>" })
                while (true) {
                    val status = session.readLine() ?: return
                    onAnswer()
                    when (status.take(3)) {
                        "222" -> { session.skipBody(onBytes); onBody() }
                        "430", "423" -> onMissing()
                        // The goodbye after QUIT, or an error.
                        else -> return
                    }
                    if (quitting) continue
                    if (ending()) {
                        quitting = true
                        session.command("QUIT")
                    } else {
                        session.command("BODY <${nextId()}>")
                    }
                }
            } catch (_: IOException) {
                // Closed at the end of the step, or the connection failed: either way this worker is done.
            }
        }

        /** Gives the server time to free the slots of closed connections. */
        suspend fun settle() = delay(settleMs)
    }

    internal companion object {
        const val STEP_MS = 8_000L
        const val SETTLE_MS = 2_500L
        const val WARMUP_MS = 1_500L
        const val MIN_STEP_MS = 3_000L
        const val POLL_MS = 100L
        /** A step on a fast line ends early once this much was measured, to spare block accounts. */
        const val MAX_STEP_BYTES = 250L * 1024 * 1024
        const val READ_TIMEOUT_MS = 15_000
        const val MIN_ARTICLES = 50
        /** Missing articles are judged once this many replies arrived. */
        const val MISSING_SAMPLE = 10
        /** How long idle sessions being signed out wait for their goodbyes, all together. */
        const val SIGN_OUT_MS = 2_000L

        /**
         * Signs idle sessions out and waits briefly for each goodbye before closing. Some servers
         * keep counting a connection closed without QUIT for minutes, and a rerun would hit it.
         */
        suspend fun signOut(sessions: List<SuspendNntpSession>) {
            if (sessions.isEmpty()) return
            withTimeoutOrNull(SIGN_OUT_MS) {
                coroutineScope {
                    sessions.forEach { session ->
                        launch { runCatching { session.command("QUIT"); session.readLine() } }
                    }
                }
            }
            sessions.forEach { it.close() }
        }
    }
}
