package com.nuvio.app.features.cinema

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Where the cards of a [CinemaDetailsHost] sit. All values are pixels, relative to the host.
 *
 * A page is always laid out as wide as the screen and only scaled down to its card, so growing to
 * the full screen never lays anything out again.
 */
internal data class CinemaMetrics(
    val width: Int,
    val height: Int,
    /** Free space left and right of the open card. */
    val inset: Int,
    /** Free space between two cards. */
    val gap: Int,
    /** Free space above the card. */
    val top: Int,
    /** Corner radius of a card, on screen. */
    val corner: Float,
    /** How far the page scrolls until its card fills the screen, in whole pixels: the page starts with as much empty space. */
    val expandDistance: Float,
) {
    val cardWidth: Int = (width - 2 * inset).coerceAtLeast(1)
    val cardScale: Float = cardWidth.toFloat() / width.coerceAtLeast(1)

    /** Distance between two neighbouring cards. Differs from [width] by an even number, so pages stay on whole pixels. */
    val step: Int = cardWidth + (gap / 2) * 2

    /** Height a page needs for its card, and for the smaller ones beside it, to reach the bottom of the screen. */
    val pageHeight: Int = max(
        height,
        ceil((height - top) * (1f - NeighbourDrop) / (cardScale * (1f - NeighbourShrink))).toInt(),
    )
    val overscan: Int = pageHeight - height

    /** The open card: at [expansion] 0 floating, at 1 the whole screen; [pull] is how far it is dragged down. */
    fun cardBounds(expansion: Float, pull: Float = 0f): Rect {
        val pullScale = 1f - PullShrink * (pull / height.coerceAtLeast(1)).coerceIn(0f, 1f)
        val cardWidth = width * lerp(cardScale, 1f, expansion) * pullScale
        val cardTop = top * (1f - expansion) + pull
        val left = (width - cardWidth) / 2f
        return Rect(left, cardTop, left + cardWidth, cardTop + (height - top * (1f - expansion)) * pullScale)
    }

    /**
     * The card [distance] pages away from the middle (negative: to the left), before the pager
     * moves it. It is a little smaller than the open one and keeps its gap to it.
     */
    fun neighbourBounds(bounds: Rect, distance: Float): Rect {
        val away = abs(distance).coerceAtMost(1f)
        if (away == 0f) return bounds
        val shrunk = bounds.width * NeighbourShrink * away
        val left = if (distance > 0f) bounds.left else bounds.left + shrunk
        return Rect(left, bounds.top + bounds.height * NeighbourDrop * away, left + bounds.width - shrunk, bounds.bottom)
    }

    /** Where a card comes from, or goes to, when no poster of its title is on screen. */
    fun sinkBounds(card: Rect): Rect {
        val sinkWidth = card.width * SinkScale
        val left = card.center.x - sinkWidth / 2f
        val sinkTop = card.top + height * SinkDrop
        return Rect(left, sinkTop, left + sinkWidth, sinkTop + card.height * SinkScale)
    }

    private companion object {
        const val PullShrink = 0.35f
        const val NeighbourShrink = 0.05f
        const val NeighbourDrop = 0.025f
        const val SinkScale = 0.86f
        const val SinkDrop = 0.10f
    }
}

internal fun cinemaMetrics(width: Int, height: Int, statusBar: Int, density: Float): CinemaMetrics {
    val dp = { value: Float -> value * density }
    return CinemaMetrics(
        width = width,
        height = height,
        inset = (width * 0.12f).coerceIn(dp(30f), dp(120f)).roundToInt(),
        gap = dp(12f).roundToInt(),
        top = statusBar + dp(26f).roundToInt(),
        corner = dp(28f),
        expandDistance = dp(220f).roundToInt().toFloat(),
    )
}

/**
 * How far a card has grown after its page scrolled by [offset]. [scrollable] is how far the page can
 * scroll at most, when known: a short page fills the screen by its end, one that hardly scrolls
 * stays a card.
 */
internal fun cinemaExpansion(offset: Float, expandDistance: Float, scrollable: Float?): Float {
    if (offset <= 0f) return 0f
    val distance = if (scrollable == null) expandDistance else minOf(expandDistance, scrollable)
    if (distance < expandDistance * 0.3f) return 0f
    return (offset / distance).coerceIn(0f, 1f)
}

/**
 * Follows [target] with a short delay that doesn't depend on the frame rate, so that a hard fling
 * into the top of the page still shows the card settling instead of snapping into place.
 */
internal fun followExpansion(current: Float, target: Float, frameSeconds: Float): Float {
    val next = current + (target - current) * (1f - exp(-frameSeconds * 24f))
    return if (abs(target - next) < 0.001f) target else next
}

/** The poster is all there is to the card near its place in the list, and dissolves as the card grows out of it. */
internal fun flyingPosterAlpha(open: Float): Float = 1f - smoothStep((open - 0.12f) / 0.6f)

/**
 * The card under a hero in flight. A hero is see-through where it melts into its page, so the card
 * dissolves in below it instead of being there at once.
 */
internal fun cardUnderHeroAlpha(open: Float): Float = smoothStep(open / 0.45f)

/**
 * How far a card has outgrown its poster, 0..1. The poster keeps the width of the card, where the
 * page shows the same artwork; below it the page appears, over which the poster's bottom fades.
 */
internal fun posterOutgrown(card: Rect, posterWidth: Float, posterHeight: Float): Float {
    if (card.width <= 0f || posterWidth <= 0f || posterHeight <= 0f) return 0f
    val excess = card.height / card.width / (posterHeight / posterWidth) - 1f
    return smoothStep(excess / 0.12f)
}

/** The blurred backdrop covers the list early while opening, and uncovers it early while closing. */
internal fun backdropAlpha(open: Float): Float = smoothStep(open.coerceIn(0f, 1f))

/** The neighbouring cards come in once the opened one has mostly taken its place. */
internal fun neighbourReveal(open: Float): Float = smoothStep((open - 0.55f) / 0.45f)

internal fun flightBounds(start: Rect, card: Rect, open: Float): Rect = lerp(start, card, open)

internal fun Rect.relativeTo(origin: Offset): Rect = translate(-origin.x, -origin.y)

private fun smoothStep(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
