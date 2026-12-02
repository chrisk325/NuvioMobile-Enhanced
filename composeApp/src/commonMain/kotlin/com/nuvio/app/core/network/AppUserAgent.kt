package com.nuvio.app.core.network

import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Device-local storage for the app-wide User-Agent; blank means none was chosen. */
internal expect object AppUserAgentStorage {
    fun load(): String?
    fun save(value: String)
}

/**
 * A User-Agent the user chose for the whole app: addon catalog, metadata and stream requests,
 * artwork, playback (when a stream names no User-Agent of its own) and Usenet (when its own
 * User-Agents are left on the default). A User-Agent a request already sets, such as one an
 * addon supplies for its stream, is always kept.
 */
object AppUserAgentRepository {
    private val _userAgent = MutableStateFlow("")

    /** The chosen User-Agent, or blank when each part of the app sends its own default. */
    val userAgent: StateFlow<String> = _userAgent.asStateFlow()
    private var loaded = false

    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        _userAgent.value = sanitize(AppUserAgentStorage.load().orEmpty())
    }

    /** The chosen User-Agent, or null to keep each request's built-in default. Safe on any thread. */
    val custom: String?
        get() {
            ensureLoaded()
            return _userAgent.value.takeIf { it.isNotEmpty() }
        }

    /** Saves [value]; blank restores the defaults. Returns false, saving nothing, when it is not a valid header value. */
    fun setUserAgent(value: String): Boolean {
        ensureLoaded()
        val trimmed = value.trim()
        if (!isValidAppUserAgent(trimmed)) return false
        if (_userAgent.value == trimmed) return true
        _userAgent.value = trimmed
        AppUserAgentStorage.save(trimmed)
        return true
    }

    /** [custom] when one is chosen, else [fallback]. */
    fun orDefault(fallback: String): String = custom ?: fallback

    private fun sanitize(value: String): String = value.trim().takeIf(::isValidAppUserAgent).orEmpty()
}

/** An HTTP header value: printable ASCII on one line. */
fun isValidAppUserAgent(value: String): Boolean = value.length <= 256 && value.all { it in ' '..'~' }

/** Adds the user's User-Agent to Ktor requests that do not set one themselves. */
internal val AppUserAgentPlugin = createClientPlugin("AppUserAgent") {
    onRequest { request, _ ->
        val agent = AppUserAgentRepository.custom ?: return@onRequest
        if (request.headers[HttpHeaders.UserAgent] == null) {
            request.headers.append(HttpHeaders.UserAgent, agent)
        }
    }
}
