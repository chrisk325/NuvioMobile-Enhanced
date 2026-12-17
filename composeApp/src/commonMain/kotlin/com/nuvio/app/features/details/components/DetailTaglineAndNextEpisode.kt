package com.nuvio.app.features.details.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.format.formatWeekdayShortDate
import com.nuvio.app.core.time.daysUntilEpisodeRelease
import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaNextEpisode
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressClock
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The title's catchphrase, in a light italic like a poster's. */
@Composable
internal fun DetailTagline(
    tagline: String?,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Center,
) {
    val text = tagline?.trim()?.takeIf(String::isNotEmpty) ?: return
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.titleMedium.copy(
            fontStyle = FontStyle.Italic,
            fontWeight = FontWeight.Light,
            fontSize = 17.sp,
            letterSpacing = 0.2.sp,
        ),
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f),
        textAlign = textAlign,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

internal data class UpcomingEpisode(
    val season: Int,
    val episode: Int,
    val airDate: String,
    val daysUntil: Int,
)

/**
 * The next episode still to air: the earliest future episode in the meta's videos, else the one
 * a metadata provider named. Null for movies and for series with nothing scheduled.
 */
internal fun findUpcomingEpisode(
    meta: MetaDetails,
    todayIsoDate: String,
    nowEpochMs: Long,
): UpcomingEpisode? {
    val isSeries = when (meta.type.trim().lowercase()) {
        "series", "tv", "show", "tvshow", "anime" -> true
        else -> meta.videos.any { it.season != null && it.episode != null }
    }
    if (!isSeries) return null

    fun upcoming(season: Int, episode: Int, airDate: String?): UpcomingEpisode? {
        val date = airDate?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val daysUntil = daysUntilEpisodeRelease(todayIsoDate, date) ?: return null
        if (daysUntil < 0) return null
        val epochMs = parseEpisodeReleaseEpochMs(date)
        // A date-only value counts as aired from that day; a timestamp from its exact instant.
        if (daysUntil == 0 && epochMs != null && date.length > 10 && epochMs <= nowEpochMs) return null
        return UpcomingEpisode(season, episode, date, daysUntil)
    }

    val fromVideos = meta.videos
        .mapNotNull { video ->
            val season = video.season ?: return@mapNotNull null
            val episode = video.episode ?: return@mapNotNull null
            upcoming(season, episode, video.released)
        }
        // Specials (season 0) only when nothing regular is scheduled.
        .sortedWith(compareBy<UpcomingEpisode>({ it.season == 0 }, { it.daysUntil }, { it.season }, { it.episode }))
        .firstOrNull()
    if (fromVideos != null) return fromVideos

    val provided: MetaNextEpisode = meta.nextEpisodeToAir ?: return null
    return upcoming(provided.season, provided.episode, provided.airDate)
}

/** "S24E01 airs in 3 weeks  Tue, Jan 5", with a calendar icon. */
@Composable
internal fun DetailNextEpisodeLine(
    meta: MetaDetails,
    modifier: Modifier = Modifier,
) {
    val todayIsoDate = remember { CurrentDateProvider.todayIsoDate() }
    val upcoming = remember(meta.id, meta.videos, meta.nextEpisodeToAir, todayIsoDate) {
        findUpcomingEpisode(meta, todayIsoDate, WatchProgressClock.nowEpochMs())
    } ?: return

    val code = "S${upcoming.season.toString().padStart(2, '0')}E${upcoming.episode.toString().padStart(2, '0')}"
    val days = upcoming.daysUntil
    val relative = when {
        days <= 0 -> stringResource(Res.string.details_next_episode_airs_today)
        days == 1 -> stringResource(Res.string.details_next_episode_airs_tomorrow)
        days < 14 -> pluralStringResource(Res.plurals.details_next_episode_airs_in_days, days, days)
        days < 60 -> (days / 7).let { pluralStringResource(Res.plurals.details_next_episode_airs_in_weeks, it, it) }
        else -> (days / 30).let { pluralStringResource(Res.plurals.details_next_episode_airs_in_months, it, it) }
    }
    val dateText = remember(upcoming.airDate, todayIsoDate) {
        formatWeekdayShortDate(upcoming.airDate, todayIsoDate)
    }
    val description = stringResource(Res.string.details_next_episode_content_description, code, relative, dateText)
    val textStyle = MaterialTheme.typography.titleSmall.copy(letterSpacing = 0.sp)

    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.CalendarMonth,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = code,
            style = textStyle,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
        )
        Text(
            text = relative,
            style = textStyle,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
        )
        Text(
            text = dateText,
            style = textStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
