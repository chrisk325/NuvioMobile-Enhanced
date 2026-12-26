package com.nuvio.app.features.details.glass

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.format.formatWeekdayShortDate
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.components.findUpcomingEpisode
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressClock
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The title's catchphrase, in a light italic like a poster's, shown in full however long. */
@Composable
internal fun DetailTagline(
    tagline: String?,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Center,
    /** What tapping what is behind the line does, which it would keep the tap from otherwise. */
    onTap: (() -> Unit)? = null,
) {
    val text = tagline?.trim()?.takeIf(String::isNotEmpty) ?: return
    Text(
        text = text,
        modifier = modifier.holdToCopy(text, onTap = onTap),
        style = MaterialTheme.typography.titleMedium.copy(
            fontStyle = FontStyle.Italic,
            fontWeight = FontWeight.Light,
            fontSize = 17.sp,
            letterSpacing = 0.2.sp,
        ),
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f),
        textAlign = textAlign,
    )
}

/** "S24E01 airs in 3 weeks  Tue, Jan 5", with a calendar icon. */
@Composable
internal fun DetailNextEpisodeLine(
    meta: MetaDetails,
    modifier: Modifier = Modifier,
    /** As a row across the whole width, with the date at its end. */
    fillWidth: Boolean = false,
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

    val copy = rememberDetailCopy()
    val copyLabel = stringResource(Res.string.details_copy_text)
    Row(
        modifier = modifier
            .holdToCopy(description)
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .clearAndSetSemantics {
                contentDescription = description
                onLongClick(copyLabel) {
                    copy(description)
                    true
                }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.CalendarMonth,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.nuvio.colors.accent,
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
            modifier = if (fillWidth) Modifier.weight(1f) else Modifier,
            style = textStyle,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
