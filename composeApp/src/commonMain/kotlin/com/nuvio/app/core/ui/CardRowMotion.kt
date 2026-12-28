package com.nuvio.app.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.math.tanh

// How the cards of a horizontal row move while it scrolls (see CardScrollStyle). Everything here is
// applied through layers: a card is neither recomposed, measured nor drawn again for it, and at rest
// nothing runs.

/** A card's place in its row, for the parts of the card that move along with it, such as [CardRowSheen]. */
@Immutable
private data class CardInRow(val motion: CardRowMotion, val index: Int)

private val LocalCardInRow = staticCompositionLocalOf<CardInRow?> { null }

/**
 * The motion of the row that scrolls with [state], in the style the user chose; null when that is
 * off. Goes to the row itself with [cardRowMotion] and to each of its cards with [CardRowItem].
 */
@Composable
internal fun rememberCardRowMotion(state: LazyListState): CardRowMotion? {
    val style = rememberCardScrollStyle()
    val density = LocalDensity.current.density
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val motion = remember(state, style, density, isRtl) {
        if (style == CardScrollStyle.OFF) null else CardRowMotion(state, style, density, isRtl)
    }
    if (motion != null && motion.followsSpeed) {
        LaunchedEffect(motion) { motion.follow() }
    }
    return motion
}

/** Lets [motion] know where the finger is on the row. Goes on the row, after what changes its size. */
internal fun Modifier.cardRowMotion(motion: CardRowMotion?): Modifier =
    if (motion != null && motion.followsSpeed) this then CardRowTouchElement(motion) else this

/** One card of a row that moves with [motion]; [index] is its place among all items of the row. */
@Composable
internal fun CardRowItem(
    motion: CardRowMotion?,
    index: Int,
    content: @Composable () -> Unit,
) {
    if (motion == null) {
        content()
        return
    }
    Box(modifier = Modifier.graphicsLayer { with(motion) { place(index) } }) {
        if (motion.followsSpeed) {
            CompositionLocalProvider(LocalCardInRow provides CardInRow(motion, index), content = content)
        } else {
            content()
        }
    }
}

/**
 * The light that sweeps over a card's artwork as its row moves. Belongs last in the box that clips
 * the artwork to its shape. Shows nothing in a row at rest, or outside a row that has it.
 */
@Composable
internal fun BoxScope.CardRowSheen() {
    val card = LocalCardInRow.current ?: return
    Box(
        modifier = Modifier
            .matchParentSize()
            .graphicsLayer {
                val lean = card.motion.leanOnScreen(card.index)
                alpha = (abs(lean) * SheenStrength).coerceIn(0f, 1f)
                translationX = -lean * SheenTravel * size.width
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .drawWithCache {
                val slant = size.height * SheenSlant
                val sheen = Brush.linearGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = SheenAlpha), Color.Transparent),
                    start = Offset(0f, size.height / 2f - slant),
                    end = Offset(size.width, size.height / 2f + slant),
                )
                onDrawBehind { drawRect(sheen) }
            },
    )
}

/** See [rememberCardRowMotion]. */
@Stable
internal class CardRowMotion(
    private val state: LazyListState,
    private val style: CardScrollStyle,
    private val density: Float,
    isRtl: Boolean,
) {
    /** Whether the cards also move with the speed of the row, rather than only with their place in it. */
    val followsSpeed: Boolean = style == CardScrollStyle.SIGNATURE

    // The list measures from its start edge, so in right-to-left layouts sideways is the other way round.
    private val direction = if (isRtl) -1f else 1f

    private val springs = CardRowSprings()

    /** Goes up with every frame the springs run, for what is placed by [leanHistory]; 0 at rest. */
    private var frame by mutableIntStateOf(0)

    /** How far the cards lean into the movement, from -1 to 1, now and just before. */
    private val leanHistory = LeanHistory()

    /** The place on the row, from its start edge, that the cards trail towards: where the finger is. */
    private var anchor = Float.NaN
    private var touch = Float.NaN

    /** How far the card at [index] leans right now, positive towards the right of the screen. */
    fun leanOnScreen(index: Int): Float {
        if (frame == 0) return 0f
        val layout = state.layoutInfo
        val item = layout.cardAt(index) ?: return 0f
        return direction * leanAt(distanceFromFinger(layout, item))
    }

    private fun distanceFromFinger(layout: LazyListLayoutInfo, item: LazyListItemInfo): Float {
        val center = if (anchor.isNaN()) layout.rowWidth / 2f else anchor
        return item.offset - layout.viewportStartOffset + item.size / 2f - center
    }

    /** The lean spreads along the row from the finger, a little later for each card. */
    private fun leanAt(distance: Float): Float {
        val cards = (abs(distance) / (CardUnit * density)).coerceAtMost(LeanMaxCards)
        return leanHistory.valueAgo(cards * LeanDelaySeconds)
    }

    fun onTouch(x: Float, rowWidth: Int) {
        touch = if (direction < 0f) rowWidth - x else x
    }

    /** Moves the layer of the card at [index] to where it belongs right now. */
    fun GraphicsLayerScope.place(index: Int) {
        val layout = state.layoutInfo
        val item = layout.cardAt(index) ?: return

        val rowWidth = layout.rowWidth
        val startPadding = -layout.viewportStartOffset
        val width = item.size.toFloat()
        val start = (item.offset + startPadding).toFloat()

        var shift = 0f
        var turn = 0f
        var speedScale = 1f
        if (followsSpeed && frame != 0) {
            val distance = distanceFromFinger(layout, item)
            shift = cardTrailShift(trail = springs.trail, distance = distance, unit = CardUnit * density)
            turn = leanAt(distance)
            speedScale = 1f - LeanShrink * abs(turn)
        }

        val shown = cardShownFraction(
            start = start + shift,
            width = width,
            rowWidth = rowWidth.toFloat(),
            startPadding = startPadding.toFloat(),
            fadeWidth = EdgeFadeWidth * density,
        )
        val edgeScale = mix(style.edgeScale, 1f, shown)
        // The side of the card that faces the row stays where it is, so that the gap beside it does too.
        val towardsRow = if (start + shift < startPadding) 0.5f else -0.5f
        translationX = direction * (shift + towardsRow * (1f - edgeScale) * width)
        scaleX = edgeScale * speedScale
        scaleY = edgeScale * speedScale
        alpha = mix(style.edgeAlpha, 1f, shown)
        transformOrigin = CardOrigin
        if (turn != 0f) {
            rotationY = -direction * turn * LeanDegrees
            cameraDistance = LeanCameraDistance * density
        }
    }

    /** The row has moved on by [moved] pixels in the last [seconds]. */
    private fun advance(moved: Float, seconds: Float) {
        // A jump to another part of the row is not a movement the cards could follow.
        val speed = if (abs(moved) > state.layoutInfo.viewportSize.width) 0f else moved / seconds / density
        springs.advance(speedDpPerSecond = speed, seconds = seconds)
        if (!touch.isNaN() && !anchor.isNaN()) {
            anchor += (touch - anchor) * (1f - exp(-AnchorRatePerSecond * seconds))
        }
        leanHistory.add(springs.lean, seconds)
        frame++
    }

    /** Runs the springs from when the row starts to move until its cards have come to rest. */
    suspend fun follow() {
        while (true) {
            snapshotFlow { state.isScrollInProgress }.first { it }
            var lastNanos = 0L
            var known = state.placeOfFirstCard()
            if (!touch.isNaN()) anchor = touch
            var restingSeconds = 0f
            do {
                withFrameNanos { now ->
                    val seconds = if (lastNanos == 0L) 0f else ((now - lastNanos) / NanosPerSecond)
                    lastNanos = now
                    if (seconds > 0f) {
                        val moved = known?.let { state.movedSince(it) } ?: 0f
                        known = state.placeOfFirstCard()
                        advance(moved, seconds)
                        restingSeconds = if (springs.isAtRest) restingSeconds + seconds else 0f
                    }
                }
                // Cards further down the row still lean for a moment after the springs have come to rest.
            } while (state.isScrollInProgress || restingSeconds <= LeanMaxCards * LeanDelaySeconds)
            springs.reset()
            leanHistory.clear()
            frame = 0
        }
    }
}

/** The last values of the lean, by how long ago they were. */
internal class LeanHistory {
    private val values = FloatArray(HistorySize)
    private val seconds = FloatArray(HistorySize)
    private var newest = 0

    /** [value] came [secondsLater] than the one before it. */
    fun add(value: Float, secondsLater: Float) {
        newest = (newest + 1) % HistorySize
        values[newest] = value
        seconds[newest] = secondsLater
    }

    fun valueAgo(secondsAgo: Float): Float {
        var at = newest
        var left = secondsAgo
        repeat(HistorySize - 1) {
            val before = (at + HistorySize - 1) % HistorySize
            val gap = seconds[at]
            if (gap <= 0f) return values[at]
            if (left <= gap) return mix(values[at], values[before], left / gap)
            left -= gap
            at = before
        }
        return values[at]
    }

    fun clear() {
        values.fill(0f)
        seconds.fill(0f)
    }
}

/** The two springs that turn the speed of a row into how far its cards trail and lean, from -1 to 1. */
internal class CardRowSprings {
    /** How far the cards trail behind the row; positive while it moves on to later cards. */
    var trail = 0f
        private set

    /** How far the cards lean into the movement, with the same sign as [trail]. */
    var lean = 0f
        private set
    private var trailSpeed = 0f
    private var leanSpeed = 0f

    val isAtRest: Boolean
        get() = abs(trail) < RestDistance && abs(lean) < RestDistance &&
            abs(trailSpeed) < RestSpeed && abs(leanSpeed) < RestSpeed

    /** [speedDpPerSecond] is positive while the row moves on to later cards. */
    fun advance(speedDpPerSecond: Float, seconds: Float) {
        val trailTarget = tanh(speedDpPerSecond / TrailFullSpeed)
        val leanTarget = tanh(speedDpPerSecond / LeanFullSpeed)
        // In small steps of their own, so that the springs move alike at 60 and 120 Hz.
        var left = seconds.coerceAtMost(LongestFrameSeconds)
        while (left > 0f) {
            val step = minOf(left, SpringStepSeconds)
            left -= step
            trailSpeed += springForce(trailTarget - trail, trailSpeed, TrailFrequency, TrailDamping) * step
            trail += trailSpeed * step
            leanSpeed += springForce(leanTarget - lean, leanSpeed, LeanFrequency, LeanDamping) * step
            lean += leanSpeed * step
        }
    }

    fun reset() {
        trail = 0f
        lean = 0f
        trailSpeed = 0f
        leanSpeed = 0f
    }

    private fun springForce(distance: Float, speed: Float, frequency: Float, damping: Float): Float =
        frequency * frequency * distance - 2f * damping * frequency * speed
}

/**
 * How far a card [distance] away from the finger is moved while the row [trail]s. The further away
 * a card is the later it follows, which opens the gaps ahead of the finger and closes them a little
 * behind it. [unit] is about the width of a card.
 */
internal fun cardTrailShift(trail: Float, distance: Float, unit: Float): Float {
    if (trail == 0f || unit <= 0f) return 0f
    val cards = distance / unit
    // Rounded off around the finger, so that a card passing under it does not change its pace abruptly.
    val away = (sqrt(cards * cards + 0.12f) - sqrt(0.12f)).coerceAtMost(TrailMaxCards)
    val ahead = 0.5f + 0.5f * tanh(4f * trail * cards)
    return trail * away * unit * mix(TrailClose, TrailOpen, ahead)
}

/**
 * How much of a card counts as on the row, eased: 1 for a card in full view, 0 for one that has left
 * it. A card starts to leave as soon as it passes the row's [startPadding], and has fully arrived at
 * the other end once all of it, or [fadeWidth] of a wide one, is in view.
 */
internal fun cardShownFraction(
    start: Float,
    width: Float,
    rowWidth: Float,
    startPadding: Float,
    fadeWidth: Float,
): Float {
    if (width <= 0f || rowWidth <= 0f) return 1f
    val range = minOf(width, fadeWidth)
    val atStart = if (start < startPadding) (start + width) / (startPadding + range) else 1f
    val atEnd = (rowWidth - start) / range
    val fraction = minOf(atStart, atEnd).coerceIn(0f, 1f)
    return fraction * fraction * (3f - 2f * fraction)
}

private val LazyListLayoutInfo.rowWidth: Int
    get() = viewportEndOffset - viewportStartOffset

private fun LazyListLayoutInfo.cardAt(index: Int): LazyListItemInfo? {
    val first = visibleItemsInfo.firstOrNull() ?: return null
    return visibleItemsInfo.getOrNull(index - first.index)?.takeIf { it.index == index }
}

private class PlaceOfCard(val index: Int, val offset: Int)

private fun LazyListState.placeOfFirstCard(): PlaceOfCard? =
    layoutInfo.visibleItemsInfo.firstOrNull()?.let { PlaceOfCard(it.index, it.offset) }

/** How far the row has moved on since a card was at [place], in pixels; 0 if that can't be told. */
private fun LazyListState.movedSince(place: PlaceOfCard): Float {
    val layout = layoutInfo
    val visible = layout.visibleItemsInfo
    val first = visible.firstOrNull() ?: return 0f
    visible.getOrNull(place.index - first.index)?.let { return (place.offset - it.offset).toFloat() }
    // The card has left the row within this one frame: go by the size of the cards.
    val last = visible.last()
    val cards = last.index - first.index
    val pitch = if (cards > 0) (last.offset - first.offset).toFloat() / cards else (first.size + layout.mainAxisItemSpacing).toFloat()
    return (first.index - place.index) * pitch + place.offset - first.offset
}

private data class CardRowTouchElement(private val motion: CardRowMotion) : ModifierNodeElement<CardRowTouchNode>() {
    override fun create() = CardRowTouchNode(motion)

    override fun update(node: CardRowTouchNode) {
        node.motion = motion
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "cardRowMotion"
    }
}

/** Only looks on: it consumes nothing. */
private class CardRowTouchNode(var motion: CardRowMotion) : Modifier.Node(), PointerInputModifierNode {
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Initial) return
        val change = pointerEvent.changes.firstOrNull { it.pressed } ?: return
        motion.onTouch(change.position.x, bounds.width)
    }

    override fun onCancelPointerInput() = Unit
}

private fun mix(from: Float, to: Float, fraction: Float): Float = from + (to - from) * fraction

/** The middle of a poster that has its title below it. */
private val CardOrigin = TransformOrigin(0.5f, 0.42f)

/** About the width of a poster and the gap beside it, in dp. */
private const val CardUnit = 145f

/** How much of a wide card has to be in view for it to have fully arrived, in dp. */
private const val EdgeFadeWidth = 160f

/** The speeds, in dp per second, at which the trail and the lean are at three quarters. */
private const val TrailFullSpeed = 740f
private const val LeanFullSpeed = 800f

private const val TrailFrequency = 12f
private const val TrailDamping = 0.68f
private const val LeanFrequency = 13f
private const val LeanDamping = 0.82f

/** How much the gaps open ahead of the finger and close behind it, as a share of a card. */
private const val TrailOpen = 0.097f
private const val TrailClose = 0.029f

/** Cards further away than this many trail no more than one that is this far away. */
private const val TrailMaxCards = 4f

/** How fast the cards take to a finger that lands somewhere else on the row, in 1/s. */
private const val AnchorRatePerSecond = 10f

private const val LeanDegrees = 9f

/** How much later each card further from the finger leans, and from how many cards on no later still. */
private const val LeanDelaySeconds = 0.032f
private const val LeanMaxCards = 4f

private const val LeanShrink = 0.02f
private const val LeanCameraDistance = 5f

private const val SheenAlpha = 0.55f
private const val SheenStrength = 0.34f
private const val SheenTravel = 0.92f
private const val SheenSlant = 0.09f

/** Enough frames to look back [LeanMaxCards] at 120 Hz and beyond. */
private const val HistorySize = 32

private const val SpringStepSeconds = 1f / 240f
private const val LongestFrameSeconds = 0.05f
private const val RestDistance = 0.002f
private const val RestSpeed = 0.02f
private const val NanosPerSecond = 1_000_000_000f
