package com.nuvio.app.features.usenet

import com.nuvio.app.features.plugins.cryptointerop.CC_SHA256
import com.nuvio.app.features.plugins.cryptointerop.CC_SHA256_DIGEST_LENGTH
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.refTo
import kotlin.time.Instant
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSLog
import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.decomposedStringWithCanonicalMapping
import platform.Foundation.precomposedStringWithCanonicalMapping
import platform.darwin.dispatch_async
import platform.darwin.dispatch_queue_create

internal actual fun usenetLog(tag: String, message: String) {
    // NSLog reads its text as a format: percent signs are doubled so none is read as one.
    NSLog("$tag: $message".replace("%", "%%"))
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun usenetSha256(bytes: ByteArray): ByteArray {
    val output = UByteArray(CC_SHA256_DIGEST_LENGTH.toInt())
    // refTo(0) needs an element; an empty input hashes an empty one-byte view's first zero bytes.
    val input = if (bytes.isEmpty()) ByteArray(1) else bytes
    CC_SHA256(input.refTo(0), bytes.size.toUInt(), output.refTo(0))
    return output.toByteArray()
}

internal actual fun usenetNfd(text: String): String =
    NSString.create(string = text).decomposedStringWithCanonicalMapping

/**
 * Profiles are shared with Android, which runs user patterns on RE2: what RE2 refuses (lookaround
 * and backreferences) is refused here too, so a profile behaves the same on both. The rest runs on
 * Kotlin's regex over titles bounded to 2048 characters.
 */
internal actual fun isValidRankingPattern(value: String): Boolean =
    !RE2_UNSUPPORTED.containsMatchIn(value) && runCatching { Regex(value, RegexOption.IGNORE_CASE) }.isSuccess

internal actual fun userRankingMatcher(pattern: String): (String) -> Boolean {
    require(isValidRankingPattern(pattern)) { "Unsupported pattern" }
    val compiled = Regex(pattern, RegexOption.IGNORE_CASE)
    return { compiled.containsMatchIn(it) }
}

/** Lookahead, lookbehind, atomic groups, possessive quantifiers and backreferences, unescaped. */
private val RE2_UNSUPPORTED = Regex("""(?<!\\)(?:\\\\)*(?:\(\?(?:=|!|<=|<!|>)|\\[1-9]|\\k<|[*+?}]\+)""")

internal actual fun usenetDecimal(value: Double, decimals: Int): String {
    if (value.isNaN() || value.isInfinite()) return value.toString()
    var factor = 1L
    repeat(decimals) { factor *= 10 }
    // Half away from zero, as Java's %f rounds the shown digits.
    val scaled = kotlin.math.floor(kotlin.math.abs(value) * factor + 0.5).toLong()
    val whole = scaled / factor
    val fraction = (scaled % factor).toString().padStart(decimals, '0')
    val sign = if (value < 0 && scaled != 0L) "-" else ""
    return if (decimals == 0) "$sign$whole" else "$sign$whole.$fraction"
}

internal actual fun usenetNfc(text: String): String =
    NSString.create(string = text).precomposedStringWithCanonicalMapping

internal actual fun isLatinScriptLetter(c: Char): Boolean = PortableLatinLetters.contains(c)

internal actual fun parseRfc1123Date(text: String): Long? = PortableDates.rfc1123(text)

internal actual fun parseIsoInstant(text: String): Long? =
    runCatching { Instant.parse(text).toEpochMilliseconds() }.getOrNull()

internal actual fun usenetClockTime(epochMs: Long): String {
    val formatter = NSDateFormatter()
    formatter.dateStyle = NSDateFormatterNoStyle
    formatter.timeStyle = NSDateFormatterShortStyle
    return formatter.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0))
}

/** Ktor's URL, through [PortableHttpUrl]: iOS has no OkHttp. */
internal actual class UsenetHttpUrl(private val url: PortableHttpUrl) {
    actual val nonEmptyPathSegments: List<String> get() = url.nonEmptyPathSegments
    actual val username: String get() = url.username
    actual val password: String get() = url.password
    actual val fragment: String? get() = url.fragment
    actual val host: String get() = url.host

    actual fun queryParameter(name: String): String? = url.queryParameter(name)

    actual fun withQueryParameter(name: String, value: String): UsenetHttpUrl =
        UsenetHttpUrl(url.withQueryParameter(name, value))

    actual fun withoutQueryParameter(name: String): UsenetHttpUrl = UsenetHttpUrl(url.withoutQueryParameter(name))

    actual fun publicUrl(): UsenetHttpUrl = UsenetHttpUrl(url.publicUrl())

    actual fun withPathSegments(path: String): UsenetHttpUrl = UsenetHttpUrl(url.withPathSegments(path))

    actual fun resolve(link: String): UsenetHttpUrl? = url.resolve(link)?.let(::UsenetHttpUrl)

    override fun toString(): String = url.toString()
    override fun equals(other: Any?): Boolean = other is UsenetHttpUrl && other.url == url
    override fun hashCode(): Int = url.hashCode()
}

internal actual fun String.toUsenetHttpUrlOrNull(): UsenetHttpUrl? = PortableHttpUrl.parse(this)?.let(::UsenetHttpUrl)

internal actual fun parseUsenetXml(xml: String): UsenetXmlElement = UsenetXmlParser.parse(xml)

internal actual fun requireValidServerUrl(url: String) {
    requireNotNull(PortableServerUri.parse(url)) { "Invalid server URL" }
}

internal actual fun parseServerUri(text: String): ServerUri? = PortableServerUri.parse(text)

internal actual fun decodeServerUserInfo(raw: String): String = PortableServerUri.decode(raw)


private val statsWriter = dispatch_queue_create("com.nuvio.usenet.stats", null)

internal actual fun runUsenetStatsWrite(task: kotlinx.coroutines.Runnable) {
    dispatch_async(statsWriter) { task.run() }
}

internal actual fun usenetSecureRandomBytes(count: Int): ByteArray =
    com.nuvio.app.features.profiles.ProfilePinCrypto.secureRandomBytes(count)
