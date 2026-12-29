package com.nuvio.app.features.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * What the Cinematic time line's head turns into for a moment: the boosted speed while a hold lasts
 * ("2x" and a fast-forward mark) or the size of a skip ("+10", "-10").
 */
@Immutable
internal data class CinematicSeekBadge(
    val text: String,
    val fastForward: Boolean,
)

/** The badge the Cinematic time line shows in place of its head, if any. */
internal val LocalCinematicSeekBadge = compositionLocalOf<CinematicSeekBadge?> { null }

internal fun GestureFeedbackState.toCinematicSeekBadge(): CinematicSeekBadge? =
    seekbarBadge?.let { CinematicSeekBadge(text = it, fastForward = icon == GestureFeedbackIcon.Speed) }

/** The pill itself: the player's own light head colour, with dark type, never the theme accent. */
@Composable
internal fun CinematicSeekBadgePill(badge: CinematicSeekBadge, modifier: Modifier = Modifier) {
    val pop = remember { Animatable(0.6f) }
    LaunchedEffect(Unit) {
        pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
    }
    // Each new step (+10, +20, ...) gives a small bump.
    val bump = remember { Animatable(1f) }
    LaunchedEffect(badge.text) {
        bump.snapTo(1.12f)
        bump.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow))
    }
    Row(
        modifier = modifier
            .graphicsLayer {
                val s = pop.value * bump.value
                scaleX = s
                scaleY = s
            }
            .shadow(8.dp, CircleShape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(CircleShape)
            .background(CinematicTokens.GlassFocused)
            .padding(start = 14.dp, end = if (badge.fastForward) 11.dp else 14.dp)
            .height(30.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = badge.text,
            style = CinematicTokens.TimeText.copy(fontSize = 16.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold),
            color = CinematicTokens.TextOnLight,
            maxLines = 1,
            softWrap = false,
        )
        if (badge.fastForward) {
            Icon(
                imageVector = Icons.Rounded.FastForward,
                contentDescription = null,
                tint = CinematicTokens.TextOnLight,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Places the badge centred on the head at [progress], centred on a line [centerY] from the top of
 * the box, and never past either end of the bar.
 */
internal fun Modifier.cinematicBadgeAt(progress: Float, centerY: Dp): Modifier = layout { measurable, constraints ->
    val pill = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity))
    val width = constraints.maxWidth
    val x = (width * progress - pill.width / 2f)
        .coerceIn(0f, (width - pill.width).coerceAtLeast(0).toFloat())
    val y = centerY.toPx() - pill.height / 2f
    layout(width, constraints.maxHeight) { pill.place(x.roundToInt(), y.roundToInt()) }
}

/**
 * The time line on its own, shown while the controls are hidden, so a hold to speed up or a skip
 * still lands on the bar. It sits exactly where the Cinematic time line sits with the controls up.
 */
@Composable
internal fun CinematicSeekFlash(
    badge: CinematicSeekBadge,
    playedMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    sideMargin: Dp,
    metrics: PlayerLayoutMetrics,
    modifier: Modifier = Modifier,
) {
    val played = if (durationMs > 0) (playedMs.coerceIn(0L, durationMs).toFloat() / durationMs) else 0f
    val buffered = if (durationMs > 0) {
        bufferedMs.coerceIn(playedMs.coerceAtLeast(0L), durationMs).toFloat() / durationMs
    } else {
        0f
    }
    BoxWithConstraints(modifier) {
        val rowHeight = cinematicBottomRowHeight(cinematicControlsWide(maxWidth, sideMargin))
        Box(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(playerTimelineBottomInsets(metrics))
                .padding(horizontal = sideMargin),
        ) {
            Box(Modifier.fillMaxWidth().height(24.dp)) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 3.dp)
                        .fillMaxWidth()
                        .height(7.dp)
                        .drawWithCache {
                            val bar = Path().apply {
                                addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(size.height / 2f)))
                            }
                            onDrawBehind {
                                clipPath(bar) {
                                    val playedX = size.width * played
                                    val bufferedX = size.width * buffered
                                    drawRect(CinematicTokens.Played, size = Size(playedX, size.height))
                                    drawRect(CinematicTokens.Buffered, Offset(playedX, 0f), Size(bufferedX - playedX, size.height))
                                    drawRect(CinematicTokens.Remaining, Offset(bufferedX, 0f), Size(size.width - bufferedX, size.height))
                                }
                            }
                        },
                )
                CinematicSeekBadgePill(
                    badge = badge,
                    modifier = Modifier.matchParentSize().cinematicBadgeAt(played, CinematicBadgeCenterY),
                )
            }
            // The time row and the button row under the time line, kept empty so the bar does not move.
            Spacer(Modifier.height(CinematicTimeRowHeight + CinematicBottomRowGap + rowHeight))
        }
    }
}

/** The middle of the 7dp bar inside the 24dp time line box (3dp from its bottom). */
internal val CinematicBadgeCenterY = 24.dp - 3.dp - 3.5.dp

/** The times under the Cinematic time line: a 2dp gap and the text. */
private val CinematicTimeRowHeight = 2.dp + 17.dp

/** Between the times and the row of tray pills and round buttons. */
internal val CinematicBottomRowGap = 4.dp

/** Whether the round buttons fit beside the tray pills, under the time line. */
internal fun cinematicControlsWide(width: Dp, sideMargin: Dp): Boolean =
    width - sideMargin * 2 >= CinematicTokens.WideControlsWidth

/** The row under the times: the tray pills alone, or with the round buttons beside them. */
internal fun cinematicBottomRowHeight(wide: Boolean): Dp = if (wide) CinematicTokens.RoundButtonSize else 28.dp
