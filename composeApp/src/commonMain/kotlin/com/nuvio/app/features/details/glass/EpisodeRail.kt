package com.nuvio.app.features.details.glass

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.UnscaledMotionDurationScale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext

/*
 * A season's episodes in a row of which one is open and the others are slim strips of their stills. Scrolling
 * closes the open one and opens the next, following the finger.
 *
 * Every card is laid out and drawn once, at its full size. What scrolling changes is only where a card's layer
 * lies, how much of it is let through and how opaque it is, all of it read in graphicsLayer blocks: nothing is
 * composed, measured or drawn anew for a frame of it.
 */

/** The sizes of the row, in dp. */
@Immutable
internal data class EpisodeRailMetrics(
    val width: Dp,
    val openWidth: Dp,
    val stripWidth: Dp,
    val gap: Dp,
    val height: Dp,
)

internal fun episodeRailMetrics(widthDp: Float, episodeCount: Int, fontScale: Float): EpisodeRailMetrics {
    val strip = when {
        widthDp >= 1000f -> 76f
        widthDp >= 600f -> 64f
        else -> 48f
    }
    val gap = if (widthDp >= 600f) 10f else 8f
    val besideOpen = when {
        episodeCount <= 1 -> 0f
        episodeCount == 2 -> strip + gap
        // One strip and the start of another, which tells that there are more.
        else -> strip + gap * 2f + 8f
    }
    val open = (widthDp - besideOpen).coerceIn(minOf(widthDp, 200f), 400f)
    return EpisodeRailMetrics(
        width = widthDp.dp,
        openWidth = open.dp,
        stripWidth = strip.dp,
        gap = gap.dp,
        height = episodeCardHeight(open * 1.18f, fontScale, max = 360f),
    )
}

/** [wanted] within reason, with room for the pane to grow over the still where text is set larger. */
internal fun episodeCardHeight(wanted: Float, fontScale: Float, max: Float): Dp =
    (wanted.coerceIn(304f, max) + (fontScale - 1f).coerceAtLeast(0f) * 110f).dp

/**
 * Where the cards of the row lie, in whole pixels. A distance is how many episodes a card is after the row's
 * position: 0 for the open one, 1 for the strip after it, and anything between while the row moves.
 */
@Immutable
internal data class EpisodeRailGeometry(
    val viewport: Float,
    val open: Float,
    val strip: Float,
    val gap: Float,
    val count: Int,
    val rtl: Boolean = false,
) {
    /** How far the row scrolls from one episode to the next: the next one stays under the finger. */
    val step: Float get() = open + gap

    private val stripStep: Float get() = strip + gap

    /** The end of the row while [last] episodes are still to come. */
    private fun end(last: Float): Float = open + last * stripStep

    fun openness(distance: Float): Float = (1f - abs(distance)).coerceIn(0f, 1f)

    fun width(distance: Float): Float = strip + (open - strip) * openness(distance)

    fun left(distance: Float): Float = when {
        distance <= 0f -> distance * stripStep
        distance <= 1f -> distance * step
        else -> step + (distance - 1f) * stripStep
    }

    /** Towards the end the row runs out of strips to come; it is moved along then, so that those passed show. */
    fun shift(position: Float): Float {
        val last = (count - 1).coerceAtLeast(0).toFloat()
        return (minOf(viewport, end(last)) - end(last - position)).coerceAtLeast(0f)
    }

    /** From where scrolling has put a card to where it is to be. */
    fun translation(distance: Float, position: Float): Float {
        val x = left(distance) + shift(position) - distance * step
        return if (rtl) -x else x
    }

    /** How many cards beside the open one can be seen, given the [bleed] the row has at either end. */
    fun stripsInView(bleed: Float): Int =
        ceil((viewport + bleed - step) / stripStep).toInt().coerceIn(1, 24)
}

/** One card of the row, which knows how far it is open. To be read while drawing, never in composition. */
@Stable
internal class EpisodeRailItem(
    private val state: PagerState,
    private val page: Int,
    val geometry: EpisodeRailGeometry,
) {
    private val position: Float get() = state.position

    private val distance: Float get() = page - position

    val openness: Float get() = geometry.openness(distance)

    val width: Float get() = geometry.width(distance)

    val translation: Float
        get() {
            val at = position
            return geometry.translation(distance = page - at, position = at)
        }
}

/** The episode the row is at, in between two of them while it moves. */
internal val PagerState.position: Float get() = currentPage + currentPageOffsetFraction

@Composable
internal fun rememberEpisodeRailGeometry(metrics: EpisodeRailMetrics, count: Int): EpisodeRailGeometry {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(metrics, count, density, rtl) {
        with(density) {
            val open = metrics.openWidth.roundToPx()
            EpisodeRailGeometry(
                viewport = metrics.width.roundToPx().toFloat(),
                open = open.toFloat(),
                strip = metrics.stripWidth.roundToPx().toFloat(),
                // What the pager's rounded page leaves, so that both agree to the pixel.
                gap = ((metrics.openWidth + metrics.gap).roundToPx() - open).toFloat(),
                count = count,
                rtl = rtl,
            )
        }
    }
}

/** Puts a card where it belongs in the row. */
internal fun Modifier.railPlace(item: EpisodeRailItem): Modifier =
    graphicsLayer { translationX = item.translation }

/** Lets through as much of a card as it is open. */
internal fun Modifier.railMask(item: EpisodeRailItem, radius: Dp): Modifier = graphicsLayer {
    val width = item.width
    val openRadius = radius.toPx()
    val stripRadius = minOf(openRadius, item.geometry.strip / 2f)
    clip = true
    shape = RailMaskShape(width, stripRadius + (openRadius - stripRadius) * item.openness)
}

/** Keeps the middle of the still in what is let through. */
internal fun Modifier.railStill(item: EpisodeRailItem): Modifier = graphicsLayer {
    val x = (item.width - item.geometry.open) / 2f
    translationX = if (item.geometry.rtl) -x else x
}

/** What an open card says; it comes up once there is room for it. */
internal fun Modifier.railOpenContent(item: EpisodeRailItem): Modifier = graphicsLayer {
    val shown = smoothStep((item.openness - 0.5f) / 0.5f)
    alpha = shown
    translationY = (1f - shown) * RailContentRise.toPx()
    // Faded as it is drawn, without a buffer for the whole card.
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

/** What a strip shows, gone before the card's own content comes up. */
internal fun Modifier.railStripContent(item: EpisodeRailItem): Modifier = graphicsLayer {
    alpha = 1f - smoothStep(item.openness / 0.5f)
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

/** A tap on a strip opens it rather than playing the episode. */
internal fun Modifier.opensRailStrip(item: EpisodeRailItem, onOpen: () -> Unit): Modifier =
    pointerInput(item) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (item.openness > 0.5f) return@awaitEachGesture
            // Before the card gets it; the row can still be dragged from here.
            down.consume()
            waitForUpOrCancellation(PointerEventPass.Initial)?.let { up ->
                up.consume()
                onOpen()
            }
        }
    }

private data class RailMaskShape(val width: Float, val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
        return Outline.Rounded(
            RoundRect(
                left = left,
                top = 0f,
                right = left + width,
                bottom = size.height,
                cornerRadius = CornerRadius(radius),
            ),
        )
    }
}

private val RailContentRise = 12.dp

private fun smoothStep(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** How the row goes to an episode by itself. */
internal val RailJumpSpec: AnimationSpec<Float> = spring(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 150f,
    visibilityThreshold = 0.5f,
)

/**
 * Lets the row glide on and come to rest with an episode open. Where it would have ended decides on the episode,
 * and a single critically damped spring then takes it there with the speed it was let go with, so that there is
 * neither a second movement to snap into place nor a jump in speed.
 */
internal class EpisodeRailFlingBehavior(
    private val state: PagerState,
    private val step: Float,
) : TargetedFlingBehavior {
    override suspend fun ScrollScope.performFling(
        initialVelocity: Float,
        onRemainingDistanceUpdated: (Float) -> Unit,
    ): Float {
        if (step <= 0f || state.pageCount == 0) return initialVelocity
        val start = state.position
        val target = railTarget(start, initialVelocity / step, state.pageCount)
        val distance = (target - start) * step
        // At either end already: what is left is for the overscroll.
        if (abs(distance) < 0.5f) return initialVelocity
        val rate = railSettleRate(distance, initialVelocity)
        // Like the other rows' glide, whatever the system's animator duration scale.
        withContext(UnscaledMotionDurationScale) {
            var last = 0f
            AnimationState(initialValue = 0f, initialVelocity = initialVelocity).animateTo(
                targetValue = distance,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = rate * rate,
                    visibilityThreshold = 0.5f,
                ),
            ) {
                scrollBy(value - last)
                last = value
                onRemainingDistanceUpdated(distance - value)
            }
        }
        return 0f
    }
}

/** How quickly the row slows down when it is let go, in 1/s. */
private const val RailGlideRate = 3.6f

/** The rates it settles at, in 1/s: from gentle to as quick as still looks smooth. */
private const val RailSettleRateMin = 10f
private const val RailSettleRateMax = 24f

/** The episode to come to rest at; [velocity] is in episodes per second. */
internal fun railTarget(position: Float, velocity: Float, count: Int): Int {
    var target = (position + velocity / RailGlideRate).roundToInt()
    if (abs(velocity) > 0.5f) {
        // Not one that is passed before the row could come to a halt, and never back against the flick.
        val halt = position + velocity / RailSettleRateMax
        if (velocity > 0f && target < halt) target++
        if (velocity < 0f && target > halt) target--
    }
    return target.coerceIn(0, (count - 1).coerceAtLeast(0))
}

/** The natural rate of the spring over [distance]: the least with which it doesn't overshoot. */
internal fun railSettleRate(distance: Float, velocity: Float): Float =
    (velocity / distance).coerceIn(RailSettleRateMin, RailSettleRateMax * 2f)
