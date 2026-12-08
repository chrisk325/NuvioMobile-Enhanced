package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.request.prepareHead
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.TimeSource

enum class SpeedTestPhase { Idle, TestingLatency, TestingDownload, Done, Error }

data class SpeedTestState(
    val phase: SpeedTestPhase = SpeedTestPhase.Idle,
    val latencyMs: Long? = null,
    val downloadMbps: Double? = null,
) {
    val isRunning: Boolean
        get() = phase == SpeedTestPhase.TestingLatency || phase == SpeedTestPhase.TestingDownload
}

enum class StreamTestPhase { Idle, MeasuringBitrate, MeasuringSpeed, Done, Error }

data class StreamTestState(
    val phase: StreamTestPhase = StreamTestPhase.Idle,
    /** The server measured, for the results. */
    val host: String? = null,
    /** The stream's average bitrate: its file size over its duration. Null when the size is unknown. */
    val averageBitrateMbps: Double? = null,
    val streamMbps: Double? = null,
) {
    val isRunning: Boolean
        get() = phase == StreamTestPhase.MeasuringBitrate || phase == StreamTestPhase.MeasuringSpeed
}

/**
 * The network tests in Advanced settings: latency and download speed through fast.com, and the
 * download speed of the last played stream's server. Results live here, not in the screen, so a
 * test keeps running and its result stays while the settings page scrolls or closes.
 */
object NetworkTestsRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true }

    private val client: HttpClient by lazy {
        createApiHttpClient().config {
            // Speed-test servers and stream links often redirect, to another host or scheme.
            followRedirects = true
            install(HttpRedirect) { allowHttpsDowngrade = true }
        }
    }

    private val _speedTest = MutableStateFlow(SpeedTestState())
    val speedTest: StateFlow<SpeedTestState> = _speedTest.asStateFlow()

    private val _streamTest = MutableStateFlow(StreamTestState())
    val streamTest: StateFlow<StreamTestState> = _streamTest.asStateFlow()

    fun runSpeedTest() {
        if (_speedTest.value.isRunning) return
        _speedTest.value = SpeedTestState(phase = SpeedTestPhase.TestingLatency)
        scope.launch {
            try {
                val latency = measureLatencyMs()
                _speedTest.update { it.copy(phase = SpeedTestPhase.TestingDownload, latencyMs = latency) }
                val download = measureFastComDownloadMbps()
                _speedTest.update { it.copy(phase = SpeedTestPhase.Done, downloadMbps = download) }
            } catch (error: CancellationException) {
                _speedTest.update { it.copy(phase = SpeedTestPhase.Error) }
                throw error
            } catch (_: Throwable) {
                _speedTest.update { it.copy(phase = SpeedTestPhase.Error) }
            }
        }
    }

    fun runStreamTest(stream: LastPlayedStream) {
        if (_streamTest.value.isRunning) return
        _streamTest.value = StreamTestState(phase = StreamTestPhase.MeasuringBitrate, host = stream.host)
        scope.launch {
            try {
                val sizeBytes = stream.fileSizeBytes?.takeIf { it > 0L }
                    ?: fetchContentLength(stream.url, stream.headers)
                val bitrate = sizeBytes
                    ?.takeIf { stream.durationMs > 0L }
                    ?.let { size -> size * 8.0 / (stream.durationMs / 1000.0) / 1_000_000.0 }
                _streamTest.update {
                    it.copy(phase = StreamTestPhase.MeasuringSpeed, averageBitrateMbps = bitrate)
                }
                val speed = measureStreamMbps(stream.url, stream.headers)
                _streamTest.update {
                    it.copy(
                        phase = if (speed != null) StreamTestPhase.Done else StreamTestPhase.Error,
                        streamMbps = speed,
                    )
                }
            } catch (error: CancellationException) {
                _streamTest.update { it.copy(phase = StreamTestPhase.Error) }
                throw error
            } catch (_: Throwable) {
                _streamTest.update { it.copy(phase = StreamTestPhase.Error) }
            }
        }
    }

    /** Average time of three requests to Cloudflare, after one that opens the connection. */
    private suspend fun measureLatencyMs(): Long {
        val url = "https://cloudflare.com/cdn-cgi/trace"
        timedGet(url)
        val samples = List(LATENCY_SAMPLES) { timedGet(url) }
        return samples.sum() / samples.size
    }

    private suspend fun timedGet(url: String): Long {
        val start = TimeSource.Monotonic.markNow()
        client.prepareGet(url).execute { response ->
            if (!response.status.isSuccess()) error("HTTP ${response.status.value}")
            response.bodyAsChannel().readAvailable(ByteArray(1), 0, 1)
        }
        return start.elapsedNow().inWholeMilliseconds
    }

    /** Downloads from fast.com's servers over several connections for a fixed time. */
    private suspend fun measureFastComDownloadMbps(): Double {
        val urls = fetchFastComUrls()
        val start = TimeSource.Monotonic.markNow()
        val totalBytes = coroutineScope {
            urls.flatMap { url -> List(CONNECTIONS_PER_SERVER) { url } }
                .map { url ->
                    async {
                        downloadUntil(
                            url = url,
                            headers = emptyMap(),
                            startedAt = start,
                            durationMs = DOWNLOAD_TEST_MS,
                            repeat = true,
                        )
                    }
                }
                .awaitAll()
                .sum()
        }
        val elapsedMs = start.elapsedNow().inWholeMilliseconds.coerceAtLeast(1L)
        if (totalBytes <= 0L) error("No data received")
        return toMbps(totalBytes, elapsedMs)
    }

    private suspend fun fetchFastComUrls(): List<String> {
        val html = getText("https://fast.com")
        val scriptPath = Regex("""<script src="(/app[^"]+\.js)"""").find(html)?.groupValues?.get(1)
            ?: error("fast.com script not found")
        val script = getText("https://fast.com$scriptPath")
        val token = Regex("""token:"([^"]+)"""").find(script)?.groupValues?.get(1)
            ?: error("fast.com token not found")
        val response = getText(
            "https://api.fast.com/netflix/speedtest/v2?https=true&token=$token&urlCount=$FAST_COM_SERVERS",
        )
        val urls = json.parseToJsonElement(response).jsonObject["targets"]
            ?.jsonArray
            ?.mapNotNull { target -> target.jsonObject["url"]?.jsonPrimitive?.contentOrNull }
            .orEmpty()
            .filter { it.startsWith("https://", ignoreCase = true) }
        if (urls.isEmpty()) error("fast.com returned no servers")
        return urls
    }

    private suspend fun getText(url: String): String =
        client.prepareGet(url) {
            header(HttpHeaders.UserAgent, BROWSER_USER_AGENT)
        }.execute { response ->
            if (!response.status.isSuccess()) error("HTTP ${response.status.value}")
            readBoundedResponseBody(response.bodyAsChannel(), response.contentLength())
        }

    /**
     * The stream's download speed over one connection, like the player's: the first bytes, while
     * the connection speeds up, are left out. Null when the server sends nothing.
     */
    private suspend fun measureStreamMbps(url: String, headers: Map<String, String>): Double? {
        var measuredBytes = 0L
        var measureStart: TimeSource.Monotonic.ValueTimeMark? = null
        var measureEnd: TimeSource.Monotonic.ValueTimeMark? = null
        withTimeoutOrNull(STREAM_TEST_TIMEOUT_MS) {
            client.prepareGet(url) { applyHeaders(headers) }.execute { response ->
                if (!response.status.isSuccess()) error("HTTP ${response.status.value}")
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(BUFFER_SIZE)
                val warmUpStart = TimeSource.Monotonic.markNow()
                var warmUpBytes = 0L
                while (warmUpBytes < STREAM_WARM_UP_BYTES &&
                    warmUpStart.elapsedNow().inWholeMilliseconds < STREAM_WARM_UP_MS
                ) {
                    val read = channel.readAvailable(buffer, 0, buffer.size)
                    if (read == -1) return@execute
                    warmUpBytes += read
                }
                val start = TimeSource.Monotonic.markNow()
                measureStart = start
                while (measuredBytes < STREAM_MEASURE_BYTES &&
                    start.elapsedNow().inWholeMilliseconds < STREAM_MEASURE_MS
                ) {
                    val read = channel.readAvailable(buffer, 0, buffer.size)
                    if (read == -1) break
                    measuredBytes += read
                    measureEnd = TimeSource.Monotonic.markNow()
                }
            }
        }
        val start = measureStart ?: return null
        val end = measureEnd ?: return null
        if (measuredBytes <= 0L) return null
        val elapsedMs = (end - start).inWholeMilliseconds.coerceAtLeast(1L)
        return toMbps(measuredBytes, elapsedMs)
    }

    /**
     * Reads [url] until [durationMs] after [startedAt] and gives the bytes read. A failed or
     * stalled connection gives what it read; with [repeat], a finished download starts again.
     */
    private suspend fun downloadUntil(
        url: String,
        headers: Map<String, String>,
        startedAt: TimeSource.Monotonic.ValueTimeMark,
        durationMs: Long,
        repeat: Boolean,
    ): Long {
        var bytes = 0L
        fun remainingMs() = durationMs - startedAt.elapsedNow().inWholeMilliseconds
        try {
            withTimeoutOrNull(remainingMs().coerceAtLeast(1L)) {
                do {
                    var readThisRequest = 0L
                    client.prepareGet(url) { applyHeaders(headers) }.execute { response ->
                        if (!response.status.isSuccess()) return@execute
                        val channel = response.bodyAsChannel()
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (remainingMs() > 0L) {
                            val read = channel.readAvailable(buffer, 0, buffer.size)
                            if (read == -1) break
                            bytes += read
                            readThisRequest += read
                        }
                    }
                } while (repeat && readThisRequest > 0L && remainingMs() > 0L)
            }
        } catch (error: Throwable) {
            // The deadline ended this connection, or it failed: keep what it read. A cancelled
            // test still ends here.
            if (error is CancellationException) currentCoroutineContext().ensureActive()
        }
        return bytes
    }

    /** The stream's file size, from a HEAD request or else a one-byte range request. */
    private suspend fun fetchContentLength(url: String, headers: Map<String, String>): Long? {
        val fromHead = runCatchingNonCancellation {
            withTimeoutOrNull(SIZE_REQUEST_TIMEOUT_MS) {
                client.prepareHead(url) { applyHeaders(headers) }.execute { response ->
                    response.contentLengthIfSuccessful()
                }
            }
        }
        if (fromHead != null) return fromHead
        return runCatchingNonCancellation {
            withTimeoutOrNull(SIZE_REQUEST_TIMEOUT_MS) {
                client.prepareGet(url) {
                    applyHeaders(headers)
                    header(HttpHeaders.Range, "bytes=0-0")
                }.execute { response ->
                    if (!response.status.isSuccess()) return@execute null
                    response.headers[HttpHeaders.ContentRange]?.let(::totalFromContentRange)
                        ?: response.contentLengthIfSuccessful()?.takeIf { response.status.value != 206 }
                }
            }
        }
    }

    private fun HttpResponse.contentLengthIfSuccessful(): Long? =
        if (status.isSuccess()) headers[HttpHeaders.ContentLength]?.toLongOrNull()?.takeIf { it > 0L } else null

    private fun HttpRequestBuilder.applyHeaders(headers: Map<String, String>) {
        headers.forEach { (name, value) -> header(name, value) }
    }

    private suspend fun <T> runCatchingNonCancellation(block: suspend () -> T?): T? =
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }

    private const val LATENCY_SAMPLES = 3
    private const val FAST_COM_SERVERS = 5
    private const val CONNECTIONS_PER_SERVER = 3
    private const val DOWNLOAD_TEST_MS = 10_000L
    private const val BUFFER_SIZE = 64 * 1024
    private const val STREAM_WARM_UP_BYTES = 8L * 1024 * 1024
    private const val STREAM_WARM_UP_MS = 750L
    private const val STREAM_MEASURE_BYTES = 64L * 1024 * 1024
    private const val STREAM_MEASURE_MS = 8_000L
    private const val STREAM_TEST_TIMEOUT_MS = 20_000L
    private const val SIZE_REQUEST_TIMEOUT_MS = 10_000L
    private const val BROWSER_USER_AGENT = "Mozilla/5.0"
}

internal fun toMbps(bytes: Long, elapsedMs: Long): Double = bytes * 8.0 / (elapsedMs * 1000.0)

/** The total size in a `Content-Range` header such as `bytes 0-0/12345`, or null when unknown. */
internal fun totalFromContentRange(value: String): Long? =
    value.substringAfterLast('/', missingDelimiterValue = "").trim().toLongOrNull()?.takeIf { it > 0L }
