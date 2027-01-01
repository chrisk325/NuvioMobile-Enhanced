package com.nuvio.app.core.ui.glass

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * Blurs what this is on, by as much as the platform's own blur of [radius] and [radiusY] does. It is drawn at a fraction
 * of its size for that, which the blur hides, and kept until it changes. Without blurs on the platform it stays sharp.
 * With [spreads] it fades out past its edges; otherwise it fills its place up to them and ends there.
 */
internal fun Modifier.softened(radius: Dp, radiusY: Dp = radius, spreads: Boolean = false): Modifier =
    if (!glassCanBlur) this else this then SoftenedElement(StaticSoftness(radius, radiusY), if (spreads) SoftEdge.Fades else SoftEdge.Ends)

/**
 * As [softened], for a blur that changes from frame to frame, by what [softness] returns as the frame is drawn. Only this
 * is drawn again then, as long as there is a `graphicsLayer` between it and the content. Its edges go on past its place, as
 * those of a layer with a blur do.
 */
internal fun Modifier.softened(softness: Softness): Modifier = this then SoftenedElement(softness, SoftEdge.GoesOn)

/** How blurred something is, as the radius of the platform's blur in pixels, and how much of it there is. */
internal interface Softness {
    fun DrawScope.radius(): Size
    fun DrawScope.alpha(): Float = 1f
}

private enum class SoftEdge { Ends, GoesOn, Fades }

private data class StaticSoftness(val x: Dp, val y: Dp) : Softness {
    override fun DrawScope.radius() = Size(x.toPx(), y.toPx())
}

private data class SoftenedElement(
    private val softness: Softness,
    private val edge: SoftEdge,
) : ModifierNodeElement<SoftenedNode>() {
    override fun create() = SoftenedNode(softness, edge)

    override fun update(node: SoftenedNode) {
        node.softness = softness
        node.edge = edge
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "softened"
    }
}

private class SoftenedNode(var softness: Softness, var edge: SoftEdge) : Modifier.Node(), DrawModifierNode {
    private data class Effect(val radiusX: Float, val radiusY: Float, val edge: SoftEdge)

    private var layer: GraphicsLayer? = null
    private var effect: Effect? = null

    override val shouldAutoInvalidate get() = false

    override fun ContentDrawScope.draw() {
        val alpha = with(softness) { alpha() }
        if (alpha <= 0f || size.width <= 0f || size.height <= 0f) return
        val radius = with(softness) { radius() }
        val blurs = glassCanBlur && radius.width > LeastRadius && radius.height > LeastRadius
        if (!blurs && alpha >= 1f) {
            drawContent()
            return
        }
        val kept = layer ?: requireGraphicsContext().createGraphicsLayer().also { layer = it }
        val sigmaX = glassBlurSigma(radius.width)
        val sigmaY = glassBlurSigma(radius.height)
        val shrinkX = if (blurs && glassLayersAreKept) glassShrink(sigmaX) else 1
        val shrinkY = if (blurs && glassLayersAreKept) glassShrink(sigmaY) else 1
        val next = if (blurs) {
            Effect(glassBlurRadius(sigmaX / shrinkX), glassBlurRadius(sigmaY / shrinkY), edge)
        } else {
            null
        }
        if (effect != next) {
            effect = next
            kept.renderEffect = next?.let {
                BlurEffect(it.radiusX, it.radiusY, if (edge == SoftEdge.Fades) TileMode.Decal else TileMode.Clamp)
            }
        }
        kept.alpha = alpha
        val small = IntSize(
            (size.width / shrinkX).roundToInt().coerceAtLeast(1),
            (size.height / shrinkY).roundToInt().coerceAtLeast(1),
        )
        // The content fills the small picture to the last pixel, or its edges would fade into nothing.
        val scaleX = small.width / size.width
        val scaleY = small.height / size.height
        val content = this
        kept.recordGlass(this, requireDensity(), small) {
            scale(scaleX, scaleY, Offset.Zero) { content.drawContent() }
        }
        if (edge == SoftEdge.Ends) {
            clipRect { scale(1f / scaleX, 1f / scaleY, Offset.Zero) { drawLayer(kept) } }
        } else {
            scale(1f / scaleX, 1f / scaleY, Offset.Zero) { drawLayer(kept) }
        }
    }

    override fun onDetach() {
        layer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        layer = null
        effect = null
    }

    private companion object {
        /** Less than this is not to be seen. */
        const val LeastRadius = 0.1f
    }
}

/** Records [block] at this [size]. What is drawn in it finds the [density] of its node. */
internal fun GraphicsLayer.recordGlass(
    scope: DrawScope,
    density: Density,
    size: IntSize,
    block: DrawScope.() -> Unit,
) {
    with(scope) {
        record(size) {
            // Whatever is drawn in here has to find the density of the node, and not one that looks for it here.
            val outer = drawContext.density
            drawContext.density = density
            try {
                block()
            } finally {
                drawContext.density = outer
            }
        }
    }
}
