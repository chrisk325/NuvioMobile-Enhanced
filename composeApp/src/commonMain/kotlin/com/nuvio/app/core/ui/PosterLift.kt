package com.nuvio.app.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import com.nuvio.app.features.cinema.CinemaCard
import com.nuvio.app.features.cinema.LocalCinemaCard
import com.nuvio.app.features.cinema.PosterLiftRegistry
import kotlinx.coroutines.launch

/** How far a poster shrinks while it is held down. */
internal const val PosterPressedScale = 0.95f

/** How far a poster grows while a pointer hovers over it (tablets with a trackpad or mouse). */
internal const val PosterHoveredScale = 1.04f

private val PosterFeedbackSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioLowBouncy,
    stiffness = Spring.StiffnessMediumLow,
)

internal val LocalPosterClickAnchor = staticCompositionLocalOf<((PosterZoomAnchor) -> Unit)?> { null }

/**
 * Where a card was last placed. Kept apart from [PosterLiftSource] and remembered for the card's
 * whole life, because the source is rebuilt when the card's image changes (artwork arriving on a
 * card already on screen) and onPlaced does not run again until the card moves.
 */
internal class PosterPlacement {
    var coordinates: LayoutCoordinates? = null
}

internal class PosterLiftSource(
    private val graphicsContext: GraphicsContext,
    internal val placement: PosterPlacement = PosterPlacement(),
    /** Names the title the card shows, so that a closing details card can find its way back to it. */
    val posterKey: String? = null,
    /** The details card whose page the poster is on, if any. */
    val owner: CinemaCard? = null,
    /** The hero of a page rather than a poster: it melts into the page, so what is behind it shows through. */
    val isHero: Boolean = false,
) : RememberObserver {
    val layer = graphicsContext.createGraphicsLayer()

    /** [bounds], but null once the card has left the screen. */
    val liveBounds: Rect?
        get() = if (placement.coordinates?.isAttached == true) bounds else null

    /**
     * The card's place on screen is worked out only when it is asked for (on a click or a long
     * press). Tracking it with onGloballyPositioned instead would run, and allocate, for every
     * visible poster on every frame of a scroll.
     */
    private var lastBounds: Rect? = null

    /** Where the card sits in the root, unscaled; the last known place once it has left the screen. */
    val bounds: Rect?
        get() {
            val current = placement.coordinates?.takeIf { it.isAttached } ?: return lastBounds
            // Both corners, as a card can sit on a page that is itself shown scaled down.
            return Rect(
                topLeft = current.localToRoot(Offset.Zero),
                bottomRight = current.localToRoot(
                    Offset(current.size.width.toFloat(), current.size.height.toFloat()),
                ),
            ).also { lastBounds = it }
        }

    var isLifted by mutableStateOf(false)
        private set
    private var rememberCount = 0

    val canLift: Boolean
        get() = rememberCount > 0 && !layer.isReleased && layer.size.width > 0 && layer.size.height > 0

    fun lift(): Boolean {
        if (!canLift) return false
        isLifted = true
        return true
    }

    fun land() {
        isLifted = false
        if (rememberCount == 0) release()
    }

    override fun onRemembered() {
        rememberCount++
        if (rememberCount == 1) PosterLiftRegistry.add(this)
    }

    override fun onForgotten() {
        rememberCount--
        if (rememberCount == 0) PosterLiftRegistry.remove(this)
        if (rememberCount == 0 && !isLifted) release()
    }

    override fun onAbandoned() {
        if (rememberCount == 0 && !isLifted) release()
    }

    private fun release() {
        if (!layer.isReleased) graphicsContext.releaseGraphicsLayer(layer)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.posterCardClickable(
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    zoomImageUrl: String? = null,
    zoomCornerRadius: Dp = NuvioTokens.Radius.poster,
    /** Called as the card is pressed, before the click lands, e.g. to start loading what it opens. */
    onPress: (() -> Unit)? = null,
    /** False for a card whose click does not open a title, so it takes no part in that transition. */
    opensPoster: Boolean = true,
    /** The stable key of the title the card shows, if it opens one. See [PosterLiftSource.posterKey]. */
    posterKey: String? = null,
): Modifier {
    val graphicsContext = LocalGraphicsContext.current
    val placement = remember { PosterPlacement() }
    val owner = LocalCinemaCard.current
    val source = remember(graphicsContext, zoomImageUrl, posterKey, owner) {
        PosterLiftSource(graphicsContext, placement, posterKey, owner)
    }
    val onPosterClickAnchor = LocalPosterClickAnchor.current.takeIf { opensPoster }
    val interactive = onClick != null || onLongClick != null
    val interactionSource = remember { MutableInteractionSource() }
    // One collector per card drives the press/hover scale. The scale is read only while drawing, so
    // pressing a poster redraws it without recomposing it, and a card costs one coroutine rather than
    // the three that collectIsPressedAsState, collectIsHoveredAsState and a press effect would start
    // for every poster built while scrolling.
    val feedbackScale = remember { Animatable(1f) }
    val hapticFeedback = LocalHapticFeedback.current
    val currentOnPress by rememberUpdatedState(onPress)
    LaunchedEffect(interactionSource, interactive) {
        if (!interactive) {
            feedbackScale.snapTo(1f)
            return@LaunchedEffect
        }
        val presses = mutableListOf<PressInteraction.Press>()
        val hovers = mutableListOf<HoverInteraction.Enter>()
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    val wasPressed = presses.isNotEmpty()
                    presses += interaction
                    if (!wasPressed) {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        currentOnPress?.invoke()
                    }
                }
                is PressInteraction.Release -> presses -= interaction.press
                is PressInteraction.Cancel -> presses -= interaction.press
                is HoverInteraction.Enter -> hovers += interaction
                is HoverInteraction.Exit -> hovers -= interaction.enter
            }
            val target = when {
                presses.isNotEmpty() -> PosterPressedScale
                hovers.isNotEmpty() -> PosterHoveredScale
                else -> 1f
            }
            if (feedbackScale.targetValue != target) {
                launch { feedbackScale.animateTo(target, PosterFeedbackSpring) }
            }
        }
    }
    // The press/hover scale is applied only where the recorded layer is drawn in place, so the
    // layer itself and the measured bounds stay unscaled for the poster open transition.
    val posterModifier = Modifier
        .drawWithContent {
            source.layer.record { this@drawWithContent.drawContent() }
            if (!source.isLifted) {
                val drawScale = feedbackScale.value
                if (drawScale == 1f) {
                    drawLayer(source.layer)
                } else {
                    scale(scale = drawScale) { drawLayer(source.layer) }
                }
            }
        }
        .onPlaced { coordinates -> placement.coordinates = coordinates }
        .then(this)
    if (!interactive) return posterModifier
    return posterModifier
        .hoverable(interactionSource)
        .combinedClickable(
            interactionSource = interactionSource,
            indication = if (onPosterClickAnchor == null) LocalIndication.current else null,
            onClick = {
                if (onClick != null) {
                    // For a card that plays, such as an episode.
                    PlayAnchorHolder.offer(source, zoomCornerRadius)
                    source.bounds?.let { bounds ->
                        onPosterClickAnchor?.invoke(
                            PosterZoomAnchor(bounds, zoomImageUrl, zoomCornerRadius).also { it.source = source },
                        )
                    }
                    onClick()
                }
            },
            onLongClick = onLongClick?.let { longClick ->
                {
                    source.bounds?.let { cardBounds ->
                        PosterZoomAnchorHolder.stash(
                            PosterZoomAnchor(cardBounds, zoomImageUrl, zoomCornerRadius).also {
                                it.source = source
                            },
                        )
                    }
                    longClick()
                }
            },
        )
}

/** The hold source of an element that keeps its own click handling, such as a stream row. See [heldCard]. */
@Composable
internal fun rememberHeldCard(): PosterLiftSource {
    val graphicsContext = LocalGraphicsContext.current
    return remember(graphicsContext) { PosterLiftSource(graphicsContext) }
}

/** Records the element so its menu can raise it. Goes before the modifiers that draw it. */
internal fun Modifier.heldCard(source: PosterLiftSource): Modifier = this
    .drawWithContent {
        source.layer.record { this@drawWithContent.drawContent() }
        if (!source.isLifted) drawLayer(source.layer)
    }
    .onPlaced { coordinates -> source.placement.coordinates = coordinates }

/** Runs [onLongClick] with this element on offer as the anchor of the menu it may open. */
internal fun PosterLiftSource.hold(cornerRadius: Dp, onLongClick: () -> Unit) {
    bounds?.let { cardBounds ->
        PosterZoomAnchorHolder.stash(
            PosterZoomAnchor(cardBounds, imageUrl = null, cornerRadius = cornerRadius, translucent = true).also {
                it.source = this
            },
        )
    }
    onLongClick()
    // Not every hold opens a menu; an anchor left behind would go to the next one that does.
    PosterZoomAnchorHolder.consume()
}

internal fun DrawScope.drawLiftedPoster(source: PosterLiftSource) {
    val layer = source.layer
    if (layer.isReleased || layer.size.width <= 0 || layer.size.height <= 0) return
    scale(
        scaleX = size.width / layer.size.width,
        scaleY = size.height / layer.size.height,
        pivot = Offset.Zero,
    ) {
        drawLayer(layer)
    }
}
