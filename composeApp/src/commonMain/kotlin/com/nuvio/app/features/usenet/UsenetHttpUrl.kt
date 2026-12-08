package com.nuvio.app.features.usenet

import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.appendPathSegments

/**
 * An http or https URL of an indexer, as the Newznab code builds and reads them. Android wraps
 * OkHttp's HttpUrl, as before the code was shared; iOS wraps [PortableHttpUrl].
 */
internal expect class UsenetHttpUrl {
    /** The path's segments, empty ones left out. */
    val nonEmptyPathSegments: List<String>
    val username: String
    val password: String
    /** Null when the URL has no fragment at all. */
    val fragment: String?
    /** The host, without a port. */
    val host: String

    /** The first value of the query parameter [name], decoded; null when there is none. */
    fun queryParameter(name: String): String?

    /** This URL with every value of [name] replaced by [value]. */
    fun withQueryParameter(name: String, value: String): UsenetHttpUrl

    /** This URL without any value of the query parameter [name]. */
    fun withoutQueryParameter(name: String): UsenetHttpUrl

    /** This URL without credentials, query or fragment: what may be shown of an advertised link. */
    fun publicUrl(): UsenetHttpUrl

    /** This URL with the slash-separated [path] appended to its path. */
    fun withPathSegments(path: String): UsenetHttpUrl

    /** [link] read relative to this URL; null when it is no http or https URL. */
    fun resolve(link: String): UsenetHttpUrl?
}

/** [this] as an http or https URL; null for anything else. */
internal expect fun String.toUsenetHttpUrlOrNull(): UsenetHttpUrl?

/** An http or https URL built on Ktor's, for the platforms without OkHttp. */
internal class PortableHttpUrl private constructor(private val url: Url, private val hasFragment: Boolean) {
    val nonEmptyPathSegments: List<String> get() = url.segments.filter { it.isNotEmpty() }
    val username: String get() = url.user.orEmpty()
    val password: String get() = url.password.orEmpty()
    val fragment: String? get() = if (hasFragment) url.fragment else null
    val host: String get() = url.host

    fun queryParameter(name: String): String? = url.parameters[name]

    fun withoutQueryParameter(name: String): PortableHttpUrl =
        PortableHttpUrl(URLBuilder(url).apply { parameters.remove(name) }.build(), hasFragment)

    fun publicUrl(): PortableHttpUrl = PortableHttpUrl(URLBuilder(url).apply {
        user = null
        password = null
        parameters.clear()
        fragment = ""
    }.build(), hasFragment = false)

    fun withQueryParameter(name: String, value: String): PortableHttpUrl =
        PortableHttpUrl(URLBuilder(url).apply { parameters[name] = value }.build(), hasFragment)

    fun withPathSegments(path: String): PortableHttpUrl =
        PortableHttpUrl(URLBuilder(url).appendPathSegments(path.split('/')).build(), hasFragment)

    /** [link] read against this URL as RFC 3986 reads a reference, as OkHttp's resolve does. */
    fun resolve(link: String): PortableHttpUrl? {
        val reference = link.trim()
        if (SCHEME.containsMatchIn(reference)) return parse(reference)
        val base = PARTS.matchEntire(url.toString()) ?: return null
        val (origin, basePath, baseQuery) = base.destructured
        val path = basePath.ifEmpty { "/" }
        val target = when {
            reference.startsWith("//") -> return parse(origin.substringBefore("//") + reference)
            reference.isEmpty() -> origin + path + baseQuery
            reference.startsWith("#") -> origin + path + baseQuery + reference
            reference.startsWith("?") -> origin + path + reference
            else -> {
                val end = reference.indexOfFirst { it == '?' || it == '#' }.let { if (it < 0) reference.length else it }
                val relative = reference.substring(0, end)
                val merged = if (relative.startsWith("/")) relative else path.substringBeforeLast('/') + "/" + relative
                origin + removeDotSegments(merged) + reference.substring(end)
            }
        }
        return parse(target)
    }

    override fun toString(): String = url.toString()

    override fun equals(other: Any?): Boolean = other is PortableHttpUrl && other.url == url
    override fun hashCode(): Int = url.hashCode()

    companion object {
        fun parse(input: String): PortableHttpUrl? {
            // Any run of slashes after the scheme is read as "//", as OkHttp reads it.
            val text = SLASHES.replace(input.trim()) { "${it.groupValues[1]}//" }
            // Ktor reads a bare host as a relative path; only absolute http(s) URLs are accepted.
            if (!HTTP_URL.containsMatchIn(text)) return null
            val url = runCatching { Url(text) }.getOrNull() ?: return null
            return of(url, '#' in text)
        }

        private fun of(url: Url, hasFragment: Boolean): PortableHttpUrl? {
            if (url.protocol != URLProtocol.HTTP && url.protocol != URLProtocol.HTTPS) return null
            if (url.host.isBlank()) return null
            return PortableHttpUrl(url, hasFragment)
        }

        private val HTTP_URL = Regex("^https?://[^/?#]", RegexOption.IGNORE_CASE)
        private val SLASHES = Regex("^(https?:)[/\\\\]+", RegexOption.IGNORE_CASE)
        private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.\\-]*:")
        /** Origin (scheme and authority), path and query of an absolute URL. */
        private val PARTS = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*://[^/?#]*)([^?#]*)(\\?[^#]*)?(?:#.*)?$", RegexOption.DOT_MATCHES_ALL)

        private fun removeDotSegments(path: String): String {
            val out = ArrayList<String>()
            val segments = path.split('/')
            segments.forEachIndexed { index, segment ->
                val last = index == segments.lastIndex
                when (segment) {
                    "." -> if (last) out += ""
                    ".." -> {
                        if (out.size > 1) out.removeAt(out.lastIndex)
                        if (last) out += ""
                    }
                    else -> out += segment
                }
            }
            return out.joinToString("/").let { if (it.startsWith("/")) it else "/$it" }
        }
    }
}
