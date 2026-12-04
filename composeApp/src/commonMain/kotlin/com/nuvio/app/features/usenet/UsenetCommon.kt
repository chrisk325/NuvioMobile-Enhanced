package com.nuvio.app.features.usenet

import kotlin.time.Clock
import kotlinx.datetime.toLocalDateTime

/** The wall clock, in milliseconds since the epoch. */
internal fun usenetNowMs(): Long = Clock.System.now().toEpochMilliseconds()

/** An informational line in the platform log. Callers never pass credentials, keys or links. */
internal expect fun usenetLog(tag: String, message: String)

internal expect fun usenetSha256(bytes: ByteArray): ByteArray

/** [text] in Unicode canonical decomposition (NFD), so accents can be stripped from their letters. */
internal expect fun usenetNfd(text: String): String

/**
 * A case-insensitive matcher for a pattern a user wrote in a sorting profile: true when the pattern
 * is found anywhere in the text. Throws for a pattern [isValidRankingPattern] rejects.
 */
internal expect fun userRankingMatcher(pattern: String): (String) -> Boolean

/** [value] with [decimals] digits after the point, as `"%.Nf"` formats it in the root locale. */
internal expect fun usenetDecimal(value: Double, decimals: Int): String

/** [this] as lowercase hexadecimal, two digits a byte. */
internal fun ByteArray.toHex(): String = buildString(size * 2) {
    for (byte in this@toHex) {
        val value = byte.toInt() and 0xFF
        append(HEX[value shr 4]).append(HEX[value and 15])
    }
}

private const val HEX = "0123456789abcdef"

/** [this] in at least two digits, as `"%02d"` formats it. */
internal fun Int.twoDigits(): String = if (this in 0..9) "0$this" else toString()

/**
 * [pattern] with its `%1$s`, `%2$s` … and plain `%s` placeholders replaced by [args] in order, and
 * `%%` by a percent sign: the only forms the Usenet labels use. Anything else stays as written.
 */
internal fun usenetFormat(pattern: String, vararg args: Any?): String = buildString {
    var next = 0
    var i = 0
    while (i < pattern.length) {
        val c = pattern[i]
        if (c != '%' || i + 1 >= pattern.length) { append(c); i++; continue }
        if (pattern[i + 1] == '%') { append('%'); i += 2; continue }
        if (pattern[i + 1] == 's') { append(args.getOrNull(next++).toString()); i += 2; continue }
        var j = i + 1
        while (j < pattern.length && pattern[j].isDigit()) j++
        if (j > i + 1 && pattern.startsWith("\$s", j)) {
            val index = pattern.substring(i + 1, j).toInt() - 1
            append(args.getOrNull(index).toString())
            i = j + 2
            continue
        }
        append(c)
        i++
    }
}

/** [text] in Unicode canonical composition (NFC). */
internal expect fun usenetNfc(text: String): String

/** Whether [c] is a letter of the Latin script, the script indexers search and name releases in. */
internal expect fun isLatinScriptLetter(c: Char): Boolean

/** An RFC 1123 date, as HTTP headers and RSS feeds write them, in milliseconds since the epoch. */
internal expect fun parseRfc1123Date(text: String): Long?

/** An ISO-8601 instant such as 2024-05-01T10:00:00Z, in milliseconds since the epoch. */
internal expect fun parseIsoInstant(text: String): Long?

/** [epochMs] as a short local time of day, such as 18:30. */
internal expect fun usenetClockTime(epochMs: Long): String

/** Throws [IllegalArgumentException] when a provider's nntp(s) [url] is no valid URI, its host included. */
internal expect fun requireValidServerUrl(url: String)

/**
 * A map that keeps its [max] most recently used entries: reading or writing an entry makes it the
 * newest, and adding past [max] drops the oldest. Not thread-safe: callers hold their own lock.
 */
internal class UsenetLruMap<K, V : Any>(private val max: Int) {
    private val map = LinkedHashMap<K, V>()

    val size: Int get() = map.size

    operator fun get(key: K): V? {
        val value = map.remove(key) ?: return null
        map[key] = value
        return value
    }

    operator fun set(key: K, value: V) {
        map.remove(key)
        map[key] = value
        if (map.size > max) map.remove(map.keys.first())
    }

    fun remove(key: K): V? = map.remove(key)

    fun clear() = map.clear()
}

/** [count] bytes from the platform's cryptographically secure generator. */
internal expect fun usenetSecureRandomBytes(count: Int): ByteArray

/** A time zone; on Android, kotlinx-datetime's wraps the JDK's ZoneId. */
internal typealias UsenetTimeZone = kotlinx.datetime.TimeZone

internal fun systemUsenetTimeZone(): UsenetTimeZone = kotlinx.datetime.TimeZone.currentSystemDefault()

/** The local date of [epochMs] in [zone], as days since 1970-01-01. */
internal fun localEpochDay(epochMs: Long, zone: UsenetTimeZone): Long =
    kotlin.time.Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone).date.toEpochDays().toLong()

/** Runs [task] off the calling thread, after every task handed in before it. */
internal expect fun runUsenetStatsWrite(task: kotlinx.coroutines.Runnable)

/** The parts of a provider's nntp(s) server URL, as java.net.URI gives them; [port] is -1 when absent. */
internal class ServerUri(val scheme: String?, val host: String?, val port: Int, val rawUserInfo: String?)

/** [text] as a URI; null when it is none. */
internal expect fun parseServerUri(text: String): ServerUri?

/** A URL's percent-encoded user info, decoded as UTF-8; a plus sign stays one. */
internal expect fun decodeServerUserInfo(raw: String): String
