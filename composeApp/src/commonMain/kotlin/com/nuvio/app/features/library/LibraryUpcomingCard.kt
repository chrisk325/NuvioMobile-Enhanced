package com.nuvio.app.features.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.artworkGlass
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.library_calendar_open
import nuvio.composeapp.generated.resources.library_calendar_upcoming
import nuvio.composeapp.generated.resources.library_new_episodes_today
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val CardShape = RoundedCornerShape(24.dp)

/** Today's new episodes of the saved series, or else the ones coming in the next days. Opens the calendar. */
@Composable
internal fun LibraryUpcomingCard(
    episodes: List<LibraryUpcomingEpisode>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (episodes.isEmpty()) return
    val today = CurrentDateProvider.todayIsoDate()
    val airingToday = remember(episodes, today) { episodes.filter { it.dateIso == today } }
    val titles = remember(episodes, airingToday) {
        airingToday.ifEmpty { episodes }.map { it.item.name }.distinct().joinToString(", ")
    }
    val colors = MaterialTheme.nuvio.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .artworkGlass(shape = CardShape, fallback = colors.surface)
            .clip(CardShape)
            .clickable(onClickLabel = stringResource(Res.string.library_calendar_open), onClick = onClick)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.CalendarMonth,
                contentDescription = null,
                tint = colors.textPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (airingToday.isNotEmpty()) {
                    pluralStringResource(Res.plurals.library_new_episodes_today, airingToday.size, airingToday.size)
                } else {
                    stringResource(Res.string.library_calendar_upcoming)
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = titles,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.textMuted,
        )
    }
}
