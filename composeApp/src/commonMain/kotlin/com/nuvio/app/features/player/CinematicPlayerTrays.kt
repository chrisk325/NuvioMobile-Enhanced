package com.nuvio.app.features.player

import com.nuvio.app.core.ui.CardRowItem
import com.nuvio.app.core.ui.CardRowSheen
import com.nuvio.app.core.ui.GlideLazyRow
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.cardRowMotion
import com.nuvio.app.core.ui.rememberCardRowMotion
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The trays under the Cinematic time line, as on the Nuvio TV Cinema player. */
internal enum class CinematicTray { Info, Insight, History }

/** What the Cinematic trays show; provided by the player runtime. */
@Immutable
internal class CinematicTrayContent(
    val title: String,
    val details: String,
    val description: String?,
    val cast: List<MetaPerson>,
    val continueWatching: List<WatchProgressEntry>,
    /** Null when the player cannot leave for another title; the Continue Watching tray is then hidden. */
    val onOpenTitle: ((WatchProgressEntry) -> Unit)?,
    /** Keeps the controls on screen while a tray is open. */
    val onTrayOpenChange: (Boolean) -> Unit,
)

internal val LocalCinematicTrays = compositionLocalOf<CinematicTrayContent?> { null }

/** The Info, InSight and Continue Watching pills. */
@Composable
internal fun CinematicTrayTabs(
    content: CinematicTrayContent,
    open: CinematicTray?,
    onSelect: (CinematicTray) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CinematicTray.entries.forEach { tray ->
            if (tray == CinematicTray.History && content.onOpenTitle == null) return@forEach
            val (icon, label) = when (tray) {
                CinematicTray.Info -> CinematicGlyphs.Info to stringResource(Res.string.player_tray_info)
                CinematicTray.Insight -> CinematicGlyphs.Eye to stringResource(Res.string.player_tray_insight)
                CinematicTray.History -> CinematicGlyphs.History to stringResource(Res.string.player_tray_continue_watching)
            }
            TrayPill(icon = icon, label = label, selected = open == tray, onClick = { onSelect(tray) })
        }
    }
}

@Composable
private fun TrayPill(icon: ImageVector?, label: String, selected: Boolean, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) CinematicTokens.PRESSED_SCALE else 1f,
        CinematicTokens.press(pressed),
        label = "cinematicTrayPill",
    )
    val lit = selected || pressed
    val ink = if (lit) CinematicTokens.TextOnLight else Color.White
    Row(
        modifier = Modifier
            .height(28.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(
                if (lit) {
                    Modifier.clip(CircleShape).background(CinematicTokens.GlassFocused, CircleShape)
                } else {
                    Modifier
                },
            )
            .clickable(interactionSource = interactions, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
        Text(label, color = ink, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** The open tray: a glass panel under the pills. */
@Composable
internal fun CinematicTrayPanel(
    content: CinematicTrayContent,
    open: CinematicTray?,
    chapterTitle: String?,
    modifier: Modifier = Modifier,
) {
    var person by remember(open) { mutableStateOf<MetaPerson?>(null) }
    AnimatedVisibility(
        visible = open != null,
        enter = expandVertically(NuvioMotion.standard(), expandFrom = Alignment.Top) + fadeIn(NuvioMotion.standard()),
        exit = shrinkVertically(NuvioMotion.exit(), shrinkTowards = Alignment.Top) + fadeOut(NuvioMotion.exit()),
        modifier = modifier,
    ) {
        val last = remember { mutableStateOf(open ?: CinematicTray.Info) }
        open?.let { current -> SideEffect { last.value = current } }
        val shape = RoundedCornerShape(18.dp)
        Box(
            Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
                .height(TrayPanelHeight)
                .cinematicGlass(
                    shape = shape,
                    tint = CinematicTokens.MenuGlassTint,
                    fallback = CinematicTokens.MenuFill,
                    blurRadius = CinematicTokens.MenuBlur,
                    rim = CinematicTokens.MenuRim,
                    isControl = false,
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Crossfade(open ?: last.value, animationSpec = NuvioMotion.quick(), label = "cinematicTray") { tray ->
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                    when (tray) {
                        CinematicTray.Info -> InfoTray(content)
                        CinematicTray.Insight -> InsightTray(content, chapterTitle, person) { person = it }
                        CinematicTray.History -> HistoryTray(content)
                    }
                }
            }
        }
    }
}

private val TrayPanelHeight = 128.dp

@Composable
private fun InfoTray(content: CinematicTrayContent) {
    TrayText(content.title, heading = true)
    if (content.details.isNotBlank()) TrayText(content.details)
    Spacer(Modifier.height(4.dp))
    TrayText(
        content.description?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.player_tray_no_info),
        lines = 3,
    )
}

@Composable
private fun InsightTray(
    content: CinematicTrayContent,
    chapterTitle: String?,
    person: MetaPerson?,
    onPerson: (MetaPerson?) -> Unit,
) {
    if (person != null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TrayPhoto(person.photo, person.name, Modifier.size(84.dp).clip(CircleShape))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TrayText(person.name, heading = true)
                person.role?.takeIf { it.isNotBlank() }?.let { TrayText(it) }
                Spacer(Modifier.height(4.dp))
                TrayPill(icon = CinematicGlyphs.ChevronLeft, label = stringResource(Res.string.player_tray_cast), selected = true) {
                    onPerson(null)
                }
            }
        }
        return
    }
    TrayText(listOfNotNull(stringResource(Res.string.player_tray_cast), chapterTitle).joinToString("  ·  "), heading = true)
    if (content.cast.isEmpty()) {
        TrayText(stringResource(Res.string.player_tray_no_cast))
        return
    }
    val rowState = rememberLazyListState()
    val motion = rememberCardRowMotion(rowState)
    GlideLazyRow(
        modifier = Modifier.cardRowMotion(motion),
        state = rowState,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 6.dp),
    ) {
        itemsIndexed(
            content.cast,
            key = { _, member -> member.tmdbId?.let { id -> "tmdb:$id" } ?: "name:${member.name}" },
        ) { index, member ->
            CardRowItem(motion, index) {
                Column(
                    Modifier
                        .width(76.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onPerson(member) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TrayPhoto(member.photo, member.name, Modifier.size(48.dp).clip(CircleShape))
                    Spacer(Modifier.height(3.dp))
                    TrayText(member.name, small = true)
                    member.role?.takeIf { it.isNotBlank() }?.let { TrayText(it, small = true, muted = true) }
                }
            }
        }
    }
}

@Composable
private fun HistoryTray(content: CinematicTrayContent) {
    val open = content.onOpenTitle ?: return
    if (content.continueWatching.isEmpty()) {
        TrayText(stringResource(Res.string.player_tray_empty))
        return
    }
    val rowState = rememberLazyListState()
    val motion = rememberCardRowMotion(rowState)
    GlideLazyRow(
        modifier = Modifier.cardRowMotion(motion),
        state = rowState,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(content.continueWatching, key = { _, entry -> entry.videoId }) { index, entry ->
            CardRowItem(motion, index) {
                Column(
                    Modifier
                        .width(132.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { open(entry) },
                ) {
                    Box(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(8.dp))) {
                        TrayPhoto(
                            entry.episodeThumbnail ?: entry.landscapePoster ?: entry.background ?: entry.poster,
                            entry.title,
                            Modifier.fillMaxSize(),
                            person = false,
                        )
                        Box(
                            Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth(entry.progressFraction.coerceIn(0f, 1f))
                                .height(3.dp)
                                .background(Color.White),
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    TrayText(entry.title, small = true)
                    val episode = if (entry.seasonNumber != null && entry.episodeNumber != null) {
                        "S${entry.seasonNumber} E${entry.episodeNumber}  ·  "
                    } else {
                        ""
                    }
                    TrayText(episode + formatPlaybackTime(entry.lastPositionMs), small = true, muted = true)
                }
            }
        }
    }
}

@Composable
private fun TrayPhoto(url: String?, name: String, modifier: Modifier, person: Boolean = true) {
    Box(modifier.background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        Icon(
            if (person) CinematicGlyphs.Person else CinematicGlyphs.Play,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp),
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(model = url, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        CardRowSheen()
    }
}

@Composable
private fun TrayText(
    text: String,
    heading: Boolean = false,
    small: Boolean = false,
    muted: Boolean = false,
    lines: Int = 1,
) {
    Text(
        text = text,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
        style = when {
            heading -> TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
            small -> TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
            else -> TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
        },
        color = when {
            heading -> Color.White
            muted -> Color.White.copy(alpha = 0.75f)
            else -> Color.White.copy(alpha = 0.95f)
        },
    )
}

/**
 * Directors, writers and actors can repeat a person once per credit. Keep one entry per person, in
 * first-seen order, with their roles joined.
 */
internal fun mergeTrayCast(people: List<MetaPerson>): List<MetaPerson> {
    val merged = LinkedHashMap<String, MetaPerson>()
    for (member in people) {
        if (member.name.isBlank()) continue
        val key = member.tmdbId?.let { "tmdb:$it" } ?: "name:${member.name.trim().lowercase()}"
        val existing = merged[key]
        if (existing == null) {
            merged[key] = member
            continue
        }
        val roles = listOfNotNull(existing.role, member.role)
            .flatMap { it.split(" / ") }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        merged[key] = existing.copy(
            role = roles.joinToString(" / ").ifEmpty { null },
            photo = existing.photo ?: member.photo,
        )
    }
    return merged.values.toList()
}
