package com.nuvio.app.core.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Smoked, so that white text stands out on it whatever the artwork behind it is. */
internal val RaisedGlassTint = Color(0xFF14171D).copy(alpha = 0.30f)

/** Light falling on a raised pane from above, over its tint. */
private val RaisedGlassSheen = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.09f),
    0.55f to Color.White.copy(alpha = 0.02f),
    1f to Color.Black.copy(alpha = 0.08f),
)

/** The rim of a raised pane: lit at the top, turned away from the light further down. */
private val RaisedGlassEdge = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.40f),
    0.4f to Color.White.copy(alpha = 0.12f),
    1f to Color.White.copy(alpha = 0.10f),
)

private val RaisedTileFace = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.03f)),
)
private val RaisedTileEdge = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.32f), Color.White.copy(alpha = 0.06f)),
)

/** Together no more than the gap between two cards, so that a shadow doesn't fall on the next card. */
private val RaisedShadowSpread = 9.dp
private val RaisedShadowDrop = 3.dp

private const val ShadowRings = 9
private const val PaneShadowRingAlpha = 0.034f
private const val TileShadowRingAlpha = 0.02f

/**
 * A pane of smoked glass standing a little off the page: a soft shadow around it, a lit upper edge and a
 * shaded lower one. All of it is plain drawing that moves with the pane, so scrolling draws nothing anew.
 */
internal fun Modifier.raisedGlassPane(shape: CornerBasedShape): Modifier =
    drawBehind { drawRaisedShadow(shape.topStart.toPx(size, this)) }
        .clip(shape)
        .background(RaisedGlassTint)
        .background(RaisedGlassSheen)
        .drawWithCache {
            val lit = 8.dp.toPx().coerceAtMost(size.height / 2)
            val shaded = 12.dp.toPx().coerceAtMost(size.height / 2)
            val light = Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.08f), Color.Transparent),
                startY = 0f,
                endY = lit,
            )
            val shade = Brush.verticalGradient(
                listOf(Color.Transparent, Color.Black.copy(alpha = 0.16f)),
                startY = size.height - shaded,
                endY = size.height,
            )
            onDrawBehind {
                drawRect(light, size = Size(size.width, lit))
                drawRect(shade, topLeft = Offset(0f, size.height - shaded), size = Size(size.width, shaded))
            }
        }
        .border(width = 1.dp, brush = RaisedGlassEdge, shape = shape)

/** A small tile, such as the one behind an icon, raised off the pane it is on. */
internal fun Modifier.raisedGlassTile(shape: CornerBasedShape): Modifier =
    drawBehind {
        drawRaisedShadow(shape.topStart.toPx(size, this), spread = 4.dp, drop = 1.5.dp, ringAlpha = TileShadowRingAlpha)
    }
        .clip(shape)
        .background(RaisedTileFace)
        .border(width = 1.dp, brush = RaisedTileEdge, shape = shape)

/**
 * The shadow around a pane that reaches from [top] to [bottom]. It is left out beneath the pane itself,
 * where it would show through the glass.
 */
internal fun DrawScope.drawRaisedShadow(
    cornerRadius: Float,
    top: Float = 0f,
    bottom: Float = size.height,
    spread: Dp = RaisedShadowSpread,
    drop: Dp = RaisedShadowDrop,
    ringAlpha: Float = PaneShadowRingAlpha,
) {
    val pane = Path().apply {
        addRoundRect(RoundRect(0f, top, size.width, bottom, CornerRadius(cornerRadius)))
    }
    val reach = spread.toPx()
    val fall = drop.toPx()
    clipPath(pane, ClipOp.Difference) {
        // The rings lie on one another, closer together near the pane, so the shadow deepens towards it.
        repeat(ShadowRings) { ring ->
            val step = (ring + 1f) / ShadowRings
            val out = reach * step * step
            drawRoundRect(
                color = Color.Black.copy(alpha = ringAlpha),
                topLeft = Offset(-out, top - out + fall),
                size = Size(size.width + 2 * out, bottom - top + 2 * out),
                cornerRadius = CornerRadius(cornerRadius + out),
            )
        }
    }
}
