package com.nuvio.app.core.format

import android.text.format.DateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal actual fun formatCalendarDate(
    isoDate: String,
    localeTag: String,
    includeYear: Boolean,
    abbreviatedMonth: Boolean,
    withWeekday: Boolean,
): String {
    val skeleton = calendarDateSkeleton(includeYear, abbreviatedMonth, withWeekday)
    val formatter = dateFormatters.getOrPut(localeTag to skeleton) {
        val locale = Locale.forLanguageTag(localeTag)
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
    }
    return formatter.format(LocalDate.parse(isoDate))
}

/** By language and date style. Finding the pattern takes far longer than formatting a date with it. */
private val dateFormatters = ConcurrentHashMap<Pair<String, String>, DateTimeFormatter>()
