package com.nuvio.app.core.network

import io.ktor.http.URLProtocol
import io.ktor.http.Url
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Device-local storage for the stream the player last played, kept as JSON; null clears it. */
internal expect object LastPlayedStreamStorage {
    fun load(): String?
    fun save(value: String?)
}

/** A stream the player played, kept so the network tests can measure its server. */
@Serializable
data class LastPlayedStream(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val durationMs: Long,
    /** The file size the addon gave, when it gave one. */
    val fileSizeBytes: Long? = null,
) {
    /** The server the stream came from, as shown to the user. */
    val host: String
        get() = runCatching { Url(url).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: url
}

object LastPlayedStreamRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private val _stream = MutableStateFlow<LastPlayedStream?>(null)
    private var loaded = false

    /** The last stream played from a remote http(s) server, or null when there's none. */
    val stream: StateFlow<LastPlayedStream?> = _stream.asStateFlow()

    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        _stream.value = LastPlayedStreamStorage.load()
            ?.let { stored -> runCatching { json.decodeFromString(LastPlayedStream.serializer(), stored) }.getOrNull() }
            ?.takeIf { isRemoteStreamUrl(it.url) && it.durationMs > 0L }
    }

    /**
     * Keeps a stream that started playing. Only a file on a remote http(s) server is kept: a live
     * channel or an HLS/DASH playlist has no single file to measure, and a local proxy (torrent or
     * Usenet engine) measures nothing useful.
     */
    fun record(
        url: String,
        headers: Map<String, String>,
        durationMs: Long,
        fileSizeBytes: Long?,
        streamType: String? = null,
    ) {
        if (durationMs <= 0L || !isRemoteStreamUrl(url) || isAdaptiveStream(url, streamType)) return
        ensureLoaded()
        val stream = LastPlayedStream(
            url = url,
            headers = headers,
            durationMs = durationMs,
            fileSizeBytes = fileSizeBytes?.takeIf { it > 0L },
        )
        if (stream == _stream.value) return
        _stream.value = stream
        LastPlayedStreamStorage.save(json.encodeToString(LastPlayedStream.serializer(), stream))
    }

    fun clear() {
        loaded = true
        _stream.value = null
        LastPlayedStreamStorage.save(null)
    }
}

/** An HLS or DASH stream: its URL is a playlist, not the video file. */
internal fun isAdaptiveStream(url: String, streamType: String?): Boolean {
    val type = streamType?.trim()?.lowercase()
    if (type == "hls" || type == "dash" || type == "m3u8" || type == "mpd") return true
    val path = runCatching { Url(url).encodedPath }.getOrNull()?.lowercase() ?: return false
    return path.endsWith(".m3u8") || path.endsWith(".m3u") || path.endsWith(".mpd") ||
        path.endsWith("/manifest") || path.endsWith(".ism/manifest")
}

internal fun isRemoteStreamUrl(url: String): Boolean {
    val parsed = runCatching { Url(url) }.getOrNull() ?: return false
    if (parsed.protocol != URLProtocol.HTTP && parsed.protocol != URLProtocol.HTTPS) return false
    if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) return false
    val host = parsed.host.lowercase().removePrefix("[").removeSuffix("]")
    return host.isNotBlank() &&
        host != "localhost" &&
        !host.endsWith(".localhost") &&
        !host.startsWith("127.") &&
        host != "::1" &&
        host != "0.0.0.0"
}
