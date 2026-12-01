package com.nuvio.app.core.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset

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

/** Deferred [androidx.compose.foundation.layout.widthIn] with only `max` specified. */
internal fun Modifier.deferredMaxWidth(maxWidth: () -> Dp): Modifier = layout { measurable, constraints ->
    val maxWidthPx = maxWidth().roundToPx().coerceAtLeast(0)
    val placeable = measurable.measure(constraints.constrain(Constraints(maxWidth = maxWidthPx)))
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

/** Deferred `Modifier.padding(horizontal = …)`. */
internal fun Modifier.deferredHorizontalPadding(padding: () -> Dp): Modifier = layout { measurable, constraints ->
    val paddingPx = padding().roundToPx()
    val horizontal = paddingPx + paddingPx
    val placeable = measurable.measure(constraints.offset(horizontal = -horizontal))
    val width = constraints.constrainWidth(placeable.width + horizontal)
    val height = constraints.constrainHeight(placeable.height)
    layout(width, height) { placeable.placeRelative(paddingPx, 0) }
}

/** Deferred [androidx.compose.ui.draw.alpha]: same clip-while-translucent behaviour, draw-phase read. */
internal fun Modifier.deferredAlpha(alphaProvider: () -> Float): Modifier = graphicsLayer {
    val value = alphaProvider()
    alpha = value
    clip = value != 1f
}
