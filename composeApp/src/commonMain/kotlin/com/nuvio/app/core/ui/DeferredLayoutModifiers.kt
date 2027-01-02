package com.nuvio.app.core.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import kotlin.math.roundToInt

/*
 * Phase-deferred equivalents of size / padding / alpha modifiers.
 *
 * The value lambdas are invoked during measure or draw instead of composition, so a value that
 * animates every frame (scroll-driven collapse, label show/hide, …) only re-measures or redraws
 * the affected node rather than recomposing the whole caller. Measure logic mirrors foundation's
 * SizeNode / PaddingNode with enforceIncoming = true, and ui's Modifier.alpha.
 */

/** Deferred [androidx.compose.foundation.layout.height]. */
internal fun Modifier.deferredHeight(height: () -> Dp): Modifier = layout { measurable, constraints ->
    val heightPx = height().roundToPx().coerceAtLeast(0)
    val placeable = measurable.measure(
        constraints.constrain(Constraints(minHeight = heightPx, maxHeight = heightPx)),
    )
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

/** Deferred [androidx.compose.foundation.layout.width]. */
internal fun Modifier.deferredWidth(width: () -> Dp): Modifier = layout { measurable, constraints ->
    val widthPx = width().roundToPx().coerceAtLeast(0)
    val placeable = measurable.measure(
        constraints.constrain(Constraints(minWidth = widthPx, maxWidth = widthPx)),
    )
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

/** Deferred [androidx.compose.foundation.layout.size] (square). */
internal fun Modifier.deferredSize(size: () -> Dp): Modifier = layout { measurable, constraints ->
    val sizePx = size().roundToPx().coerceAtLeast(0)
    val placeable = measurable.measure(
        constraints.constrain(
            Constraints(minWidth = sizePx, maxWidth = sizePx, minHeight = sizePx, maxHeight = sizePx),
        ),
    )
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

/** Deferred [androidx.compose.foundation.layout.fillMaxWidth] with a fraction. */
internal fun Modifier.deferredFillWidth(fraction: () -> Float): Modifier = layout { measurable, constraints ->
    val now = fraction()
    val placeable = measurable.measure(
        if (constraints.hasBoundedWidth) {
            val widthPx = (constraints.maxWidth * now).roundToInt().coerceIn(constraints.minWidth, constraints.maxWidth)
            constraints.copy(minWidth = widthPx, maxWidth = widthPx)
        } else {
            constraints
        },
    )
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

/** Deferred [androidx.compose.foundation.layout.fillMaxHeight] with a fraction. */
internal fun Modifier.deferredFillHeight(fraction: () -> Float): Modifier = layout { measurable, constraints ->
    val now = fraction()
    val placeable = measurable.measure(
        if (constraints.hasBoundedHeight) {
            val heightPx = (constraints.maxHeight * now).roundToInt().coerceIn(constraints.minHeight, constraints.maxHeight)
            constraints.copy(minHeight = heightPx, maxHeight = heightPx)
        } else {
            constraints
        },
    )
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

/** Deferred [androidx.compose.foundation.layout.padding] on both sides. */
internal fun Modifier.deferredHorizontalPadding(horizontal: () -> Dp): Modifier = layout { measurable, constraints ->
    val sidePx = horizontal().roundToPx().coerceAtLeast(0)
    val placeable = measurable.measure(constraints.offset(horizontal = -sidePx * 2))
    layout(constraints.constrainWidth(placeable.width + sidePx * 2), placeable.height) {
        placeable.placeRelative(sidePx, 0)
    }
}

/** Deferred [androidx.compose.foundation.layout.padding] at the end. */
internal fun Modifier.deferredEndPadding(end: () -> Dp): Modifier = layout { measurable, constraints ->
    val endPx = end().roundToPx().coerceAtLeast(0)
    val placeable = measurable.measure(constraints.offset(horizontal = -endPx))
    layout(constraints.constrainWidth(placeable.width + endPx), placeable.height) {
        placeable.placeRelative(0, 0)
    }
}

/** The shadow of a Surface's `shadowElevation`, for one that is being animated. */
internal fun Modifier.deferredShadow(shape: Shape, elevation: () -> Dp): Modifier = graphicsLayer {
    shadowElevation = elevation().toPx()
    this.shape = shape
    clip = false
}

/** Deferred [androidx.compose.ui.draw.alpha]: same clip-while-translucent behaviour, draw-phase read. */
internal fun Modifier.deferredAlpha(alphaProvider: () -> Float): Modifier = graphicsLayer {
    val value = alphaProvider()
    alpha = value
    clip = value != 1f
}
