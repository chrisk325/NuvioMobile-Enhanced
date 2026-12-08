package com.nuvio.app.features.usenet

import com.google.re2j.Pattern
import java.io.StringReader
import java.security.MessageDigest
import java.text.DateFormat
import java.text.Normalizer
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.w3c.dom.Element
import org.w3c.dom.EntityReference
import org.w3c.dom.Text
import org.xml.sax.InputSource

internal actual fun usenetLog(tag: String, message: String) {
    // Unit tests run without Android's log.
    runCatching { android.util.Log.i(tag, message) }
}

internal actual fun usenetSha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

internal actual fun usenetNfd(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)

/** User-written profile patterns run on RE2J, which rejects lookaround and backreferences. */
internal actual fun isValidRankingPattern(value: String): Boolean =
    runCatching { Pattern.compile(value, Pattern.CASE_INSENSITIVE) }.isSuccess

internal actual fun userRankingMatcher(pattern: String): (String) -> Boolean {
    val compiled = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE)
    return { compiled.matcher(it).find() }
}

internal actual fun usenetDecimal(value: Double, decimals: Int): String = "%.${decimals}f".format(Locale.ROOT, value)

internal actual fun usenetNfc(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)

internal actual fun isLatinScriptLetter(c: Char): Boolean =
    c.isLetter() && Character.UnicodeScript.of(c.code) == Character.UnicodeScript.LATIN

internal actual fun parseRfc1123Date(text: String): Long? =
    runCatching { ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()

internal actual fun parseIsoInstant(text: String): Long? = runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()

internal actual fun usenetClockTime(epochMs: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epochMs))

/** OkHttp's URL, as the Newznab code used before it was shared with iOS. */
internal actual class UsenetHttpUrl(val url: HttpUrl) {
    actual val nonEmptyPathSegments: List<String> get() = url.pathSegments.filter { it.isNotEmpty() }
    actual val username: String get() = url.username
    actual val password: String get() = url.password
    actual val fragment: String? get() = url.fragment
    actual val host: String get() = url.host

    actual fun queryParameter(name: String): String? = url.queryParameter(name)

    actual fun withQueryParameter(name: String, value: String): UsenetHttpUrl =
        UsenetHttpUrl(url.newBuilder().setQueryParameter(name, value).build())

    actual fun withoutQueryParameter(name: String): UsenetHttpUrl =
        UsenetHttpUrl(url.newBuilder().removeAllQueryParameters(name).build())

    actual fun publicUrl(): UsenetHttpUrl =
        UsenetHttpUrl(url.newBuilder().username("").password("").query(null).fragment(null).build())

    actual fun withPathSegments(path: String): UsenetHttpUrl = UsenetHttpUrl(url.newBuilder().addPathSegments(path).build())

    actual fun resolve(link: String): UsenetHttpUrl? = url.resolve(link)?.let(::UsenetHttpUrl)

    override fun toString(): String = url.toString()
    override fun equals(other: Any?): Boolean = other is UsenetHttpUrl && other.url == url
    override fun hashCode(): Int = url.hashCode()
}

internal actual fun String.toUsenetHttpUrlOrNull(): UsenetHttpUrl? = toHttpUrlOrNull()?.let(::UsenetHttpUrl)

/** The platform's DOM parser, as before the code was shared, read into the shared element form. */
internal actual fun parseUsenetXml(xml: String): UsenetXmlElement {
    val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false }
    return factory.newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement.toUsenetXml()
}

private fun Element.toUsenetXml(): UsenetXmlElement {
    val attributes = LinkedHashMap<String, String>()
    for (i in 0 until this.attributes.length) {
        val attribute = this.attributes.item(i)
        attributes[attribute.nodeName] = attribute.nodeValue
    }
    val children = ArrayList<Any>()
    var child = firstChild
    while (child != null) {
        when (child) {
            is Element -> children += child.toUsenetXml()
            // CDATA sections are text nodes too.
            is Text -> children += child.data
            is EntityReference -> child.textContent?.let { children += it }
        }
        child = child.nextSibling
    }
    return UsenetXmlElement(tagName, localName ?: tagName, attributes, children)
}

internal actual fun requireValidServerUrl(url: String) {
    java.net.URI(url)
}

internal actual fun parseServerUri(text: String): ServerUri? =
    runCatching { java.net.URI(text) }.getOrNull()?.let { ServerUri(it.scheme, it.host, it.port, it.rawUserInfo) }

internal actual fun decodeServerUserInfo(raw: String): String = java.net.URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")


private val STATS_WRITER = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "usenet-stats").apply { isDaemon = true }
}

internal actual fun runUsenetStatsWrite(task: kotlinx.coroutines.Runnable) = STATS_WRITER.execute(task)

internal actual fun usenetSecureRandomBytes(count: Int): ByteArray = ByteArray(count).also { java.security.SecureRandom().nextBytes(it) }
