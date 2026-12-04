package com.nuvio.app.features.usenet

/**
 * Platform-free versions of what Android takes from the JDK, for the platforms without one. The
 * Android build keeps the JDK's; host tests check these against it.
 */
internal object PortableDates {
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val DAYS = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
    private val RFC_1123 = Regex(
        "^(?:([A-Za-z]{3}), )?(\\d{1,2}) ([A-Za-z]{3}) (\\d{4}) (\\d{2}):(\\d{2})(?::(\\d{2}))? (GMT|[+-]\\d{4})$",
        RegexOption.IGNORE_CASE,
    )

    /** As the JDK's RFC_1123_DATE_TIME reads it: an optional weekday that must fit, GMT or an offset. */
    fun rfc1123(text: String): Long? {
        val match = RFC_1123.matchEntire(text) ?: return null
        val (weekday, dayText, monthText, yearText, hourText, minuteText, secondText, zone) = match.destructured
        val month = MONTHS.indexOf(monthText.lowercase()) + 1
        if (month == 0) return null
        val year = yearText.toInt()
        val hour = hourText.toInt()
        val minute = minuteText.toInt()
        val second = secondText.ifEmpty { "0" }.toInt()
        if (hour > 23 || minute > 59 || second > 59) return null
        val dayOfMonth = dayText.toInt()
        if (dayOfMonth !in 1..31) return null
        val day = minOf(dayOfMonth, monthLength(year, month))
        val epochDay = epochDay(year, month, day)
        if (weekday.isNotEmpty()) {
            val index = DAYS.indexOf(weekday.lowercase())
            if (index < 0 || index != (epochDay + 3).mod(7L).toInt()) return null
        }
        val offsetSeconds = if (zone.equals("GMT", ignoreCase = true)) 0 else {
            val sign = if (zone[0] == '-') -1 else 1
            val hours = zone.substring(1, 3).toInt()
            val minutes = zone.substring(3, 5).toInt()
            if (hours > 18 || minutes > 59) return null
            sign * (hours * 3600 + minutes * 60)
        }
        return ((epochDay * 86400 + hour * 3600 + minute * 60 + second) - offsetSeconds) * 1000
    }

    private fun monthLength(year: Int, month: Int) = when (month) {
        2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    /** Days since 1970-01-01 of a proleptic Gregorian date. */
    private fun epochDay(year: Int, month: Int, day: Int): Long {
        val y = (if (month <= 2) year - 1 else year).toLong()
        val era = y.floorDiv(400L)
        val yearOfEra = y - era * 400
        val shifted = (month + 9) % 12
        val dayOfYear = (153 * shifted + 2) / 5 + day - 1
        val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
        return era * 146097 + dayOfEra - 719468
    }
}

/** The Basic Multilingual Plane's Latin-script letters, as the JDK classifies them (Unicode 15). */
internal object PortableLatinLetters {
    // Inclusive first and last code of each run, in order.
    private val RANGES = intArrayOf(
        0x0041, 0x005A,
        0x0061, 0x007A,
        0x00AA, 0x00AA,
        0x00BA, 0x00BA,
        0x00C0, 0x00D6,
        0x00D8, 0x00F6,
        0x00F8, 0x02B8,
        0x02E0, 0x02E4,
        0x1D00, 0x1D25,
        0x1D2C, 0x1D5C,
        0x1D62, 0x1D65,
        0x1D6B, 0x1D77,
        0x1D79, 0x1DBE,
        0x1E00, 0x1EFF,
        0x2071, 0x2071,
        0x207F, 0x207F,
        0x2090, 0x209C,
        0x212A, 0x212B,
        0x2132, 0x2132,
        0x214E, 0x214E,
        0x2183, 0x2184,
        0x2C60, 0x2C7F,
        0xA722, 0xA787,
        0xA78B, 0xA7CA,
        0xA7D0, 0xA7D1,
        0xA7D3, 0xA7D3,
        0xA7D5, 0xA7D9,
        0xA7F2, 0xA7FF,
        0xAB30, 0xAB5A,
        0xAB5C, 0xAB64,
        0xAB66, 0xAB69,
        0xFB00, 0xFB06,
        0xFF21, 0xFF3A,
        0xFF41, 0xFF5A,
    )

    fun contains(c: Char): Boolean {
        val code = c.code
        var low = 0
        var high = RANGES.size / 2 - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            when {
                code < RANGES[mid * 2] -> high = mid - 1
                code > RANGES[mid * 2 + 1] -> low = mid + 1
                else -> return true
            }
        }
        return false
    }
}

/** A provider's server URL read as java.net.URI reads a server-based one, for the platforms without it. */
internal object PortableServerUri {
    private val URI = Regex("""^([A-Za-z][A-Za-z0-9+.\-]*)://(?:([^@/?#]*)@)?(\[[0-9A-Fa-f:.]+\]|[^:/?#\[\]@]*)(?::([0-9]*))?([/?#].*)?$""")

    fun parse(text: String): ServerUri? {
        val match = URI.matchEntire(text) ?: return null
        val (scheme, userInfo, host, port) = match.destructured
        if (host.isEmpty() || !userInfo.all(::isUserInfoChar)) return null
        return ServerUri(scheme, host, port.toIntOrNull() ?: -1, match.groups[2]?.value)
    }

    private fun isUserInfoChar(c: Char) = c.isLetterOrDigit() || c in "-._~!$&'()*+,;=:%"

    /** Percent escapes decoded as UTF-8; anything else, a plus sign included, as written. */
    fun decode(raw: String): String {
        if ('%' !in raw) return raw
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            if (raw[i] != '%') {
                val next = raw.indexOf('%', i).let { if (it < 0) raw.length else it }
                out.appendRange(raw, i, next)
                i = next
                continue
            }
            // A run of escapes is one UTF-8 sequence.
            val bytes = ArrayList<Byte>()
            while (i < raw.length && raw[i] == '%') {
                require(i + 3 <= raw.length) { "Invalid escape" }
                val value = raw.substring(i + 1, i + 3).toIntOrNull(16) ?: throw IllegalArgumentException("Invalid escape")
                bytes += value.toByte()
                i += 3
            }
            out.append(bytes.toByteArray().decodeToString())
        }
        return out.toString()
    }
}
