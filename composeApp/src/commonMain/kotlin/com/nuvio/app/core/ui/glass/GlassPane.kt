package com.nuvio.app.core.ui.glass

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil
import kotlin.math.roundToInt

/** A [look] that stays as it is. */
private data class FixedLook(val look: GlassLook) : () -> GlassLook {
    override fun invoke(): GlassLook = look
}

private val Unscaled: () -> ScaleFactor = { ScaleFactor(1f, 1f) }

/**
 * A pane of glass over [backdrop], with the content clipped to its shape. What is behind it is drawn small, blurred
 * there, and bent, tinted and lit in a single pass over the pane. None of that happens again until what is behind it
 * changes or the pane moves over it.
 */
internal fun Modifier.glassPane(backdrop: GlassBackdrop, look: GlassLook): Modifier {
    val fixed = FixedLook(look)
    val shadowed = if (look.shadow > 0f) this then GlassShadowElement(fixed) else this
    return shadowed then GlassPaneElement(backdrop, fixed, Unscaled, capture = null)
}

/** [glassPane] with a [look] that is read while it is laid out and drawn, for glass that is in motion. */
internal fun Modifier.glassPane(
    backdrop: GlassBackdrop,
    look: () -> GlassLook,
    /** How much larger than it is the pane is shown, for a backdrop that isn't to grow along with it. */
    zoom: () -> ScaleFactor = Unscaled,
    /** Is given the pane as it is without its bend, for other glass that lies over it. */
    capture: NuvioBackdrop? = null,
): Modifier = this then GlassShadowElement(look) then GlassPaneElement(backdrop, look, zoom, capture)

private data class GlassPaneElement(
    val backdrop: GlassBackdrop,
    val look: () -> GlassLook,
    val zoom: () -> ScaleFactor,
    val capture: NuvioBackdrop?,
) : ModifierNodeElement<GlassPaneNode>() {
    override fun create() = GlassPaneNode(backdrop, look, zoom, capture)

    override fun update(node: GlassPaneNode) = node.change(backdrop, look, zoom, capture)

    override fun InspectorInfo.inspectableProperties() {
        name = "glassPane"
    }
}

private class GlassPaneNode(
    private var backdrop: GlassBackdrop,
    private var look: () -> GlassLook,
    private var zoom: () -> ScaleFactor,
    private var capture: NuvioBackdrop?,
) : Modifier.Node(), LayoutModifierNode, DrawModifierNode, GlobalPositionAwareModifierNode {

    override val shouldAutoInvalidate: Boolean
        get() = false

    private var coordinates: LayoutCoordinates? = null
    private var drawnAt = Offset.Unspecified

    /** What is behind the pane, small and blurred; and that on the pane, bent. Kept for as long as they are right. */
    private var soft: GraphicsLayer? = null
    private var bent: GraphicsLayer? = null

    /** What each of the two was made from. */
    private var softFrom: Blurred? = null
    private var bentFrom: Blurred? = null
    private var finished: Finished? = null
    private var captured: Captured? = null

    /** Everything that [soft] was made from. */
    private data class Blurred(
        val sigma: Float,
        val colors: GlassColors,
        val shrink: Int,
        val margin: Int,
        val size: Size,
        val behind: Any,
        val zoom: ScaleFactor,
    )

    /** Everything that the effect of [bent] was made from. */
    private data class Finished(
        val look: GlassLook,
        val size: Size,
        val density: Float,
        val direction: LayoutDirection,
        /** Set where that layer is blurred too. */
        val sigma: Float,
        /** How many pixels of that layer go into one of the screen, each way. */
        val part: Float,
    )

    private data class Captured(val blurred: Blurred, val look: GlassLook)

    /**
     * An edge that the shader draws needs no clip, which for anything but a rounded rectangle takes its time. Where a
     * layer isn't kept it does all the same: the clip is then what keeps the blur from being made for all the screen.
     */
    private val GlassLook.isClipped: Boolean
        get() = !(shape is LiquidBarShape && glassCanBend && glassLayersAreKept)

    private val clipToShape: GraphicsLayerScope.() -> Unit = {
        val now = look()
        clip = now.isClipped
        shape = now.shape
    }

    fun change(
        nextBackdrop: GlassBackdrop,
        nextLook: () -> GlassLook,
        nextZoom: () -> ScaleFactor,
        nextCapture: NuvioBackdrop?,
    ) {
        if (nextCapture !== capture) {
            capture?.sourceCoordinates = null
            captured = null
        }
        if (nextBackdrop !== backdrop) {
            softFrom = null
            bentFrom = null
            captured = null
            drawnAt = Offset.Unspecified
        }
        backdrop = nextBackdrop
        look = nextLook
        zoom = nextZoom
        capture = nextCapture
        invalidatePlacement()
        invalidateDraw()
    }

    override fun onDetach() {
        capture?.sourceCoordinates = null
        coordinates = null
        drawnAt = Offset.Unspecified
        softFrom = null
        bentFrom = null
        finished = null
        captured = null
        val context = requireGraphicsContext()
        soft?.let(context::releaseGraphicsLayer)
        bent?.let(context::releaseGraphicsLayer)
        soft = null
        bent = null
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0, layerBlock = clipToShape)
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached) return
        this.coordinates = coordinates
        capture?.sourceCoordinates = coordinates
        if (!backdrop.followsGlass) return
        val at = backdrop.placeOf(coordinates)
        if (at.isSpecified && drawnAt.isSpecified && (at - drawnAt).getDistanceSquared() < StillEnough) return
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        drawGlass()
        drawContent()
    }

    private fun DrawScope.drawGlass() {
        val own = coordinates
        val look = look().tuned(GlassTuning.current)
        val behind = backdrop.keyFor(own)
        drawnAt = own?.takeIf { it.isAttached }?.let(backdrop::placeOf) ?: Offset.Unspecified
        if (behind == null || size.minDimension < 1f) {
            if (look.tint.alpha > 0f) drawRect(look.tint)
            return
        }

        val radius = look.blurRadius.toPx()
        val sigma = glassBlurSigma(radius)
        // A blur that stands alone goes on past the pane with its edge. After a change of colour it takes what is there,
        // but for what the bend would not show of it.
        val margin = if (look.colors == GlassColors.Plain) {
            0
        } else {
            ceil(radius - if (look.bends) look.bendDepth.toPx() else 0f).toInt().coerceAtLeast(0)
        }
        val shrink = if (glassLayersAreKept) glassShrink(sigma) else 1
        val needsOptics = look.needsOptics
        val now = Blurred(sigma, look.colors, shrink, margin, size, behind, zoom())
        // With nothing to be gained from a small picture, blur and bend are one.
        val atOnce = needsOptics && shrink == 1 && capture == null
        if (!atOnce) blurBehind(now, own)

        if (needsOptics) {
            finish(look, now, own, atOnce)
        } else {
            drawSoft(now, look.opacity)
            drawPlainFinish(look)
        }
        capture?.let { if (captured != Captured(now, look)) captureInto(it, look, now) }
    }

    private fun GraphicsLayer.recordGlass(scope: DrawScope, size: IntSize, block: DrawScope.() -> Unit) {
        val density = requireDensity()
        with(scope) {
            record(size) {
                // Whatever is drawn in here has to find the density of this node, and not one that looks for it here.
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

    private fun DrawScope.blurBehind(now: Blurred, own: LayoutCoordinates?) {
        val before = softFrom
        val kept = soft
        if (kept != null && now == before) return
        softFrom = now
        val layer = kept ?: requireGraphicsContext().createGraphicsLayer().also { soft = it }
        if (kept == null || before == null ||
            before.sigma != now.sigma || before.colors != now.colors || before.shrink != now.shrink
        ) {
            layer.renderEffect = if (glassCanBlur) glassBlurEffect(now.sigma / now.shrink, now.colors) else null
        }
        val width = size.width + 2f * now.margin
        val height = size.height + 2f * now.margin
        val pixels = IntSize(
            (width / now.shrink).roundToInt().coerceAtLeast(1),
            (height / now.shrink).roundToInt().coerceAtLeast(1),
        )
        layer.recordGlass(this, pixels) {
            scale(pixels.width / width, pixels.height / height, Offset.Zero) {
                translate(now.margin.toFloat(), now.margin.toFloat()) { drawBehindGlass(own, now.zoom) }
            }
        }
    }

    private fun DrawScope.drawBehindGlass(own: LayoutCoordinates?, zoom: ScaleFactor) {
        with(backdrop) { drawBehindGlass(own, zoom, this@GlassPaneNode.sizeOf(own)) }
    }

    private fun sizeOf(own: LayoutCoordinates?): Size =
        own?.takeIf { it.isAttached }?.size?.let { Size(it.width.toFloat(), it.height.toFloat()) } ?: Size.Zero

    private fun DrawScope.drawSoft(now: Blurred, opacity: Float) {
        val layer = soft ?: return
        val width = now.size.width + 2f * now.margin
        val height = now.size.height + 2f * now.margin
        layer.alpha = opacity
        translate(-now.margin.toFloat(), -now.margin.toFloat()) {
            scale(width / layer.size.width, height / layer.size.height, Offset.Zero) { drawLayer(layer) }
        }
    }

    private fun DrawScope.finish(look: GlassLook, now: Blurred, own: LayoutCoordinates?, atOnce: Boolean) {
        val kept = bent
        val layer = kept ?: requireGraphicsContext().createGraphicsLayer().also { bent = it }
        val margin = if (atOnce) now.margin else 0
        // What is bent is blurred, so that fewer pixels show all that there is. Not so the line and the light on the edge,
        // of a pixel or two, which are then drawn by themselves.
        val part = if (atOnce) 1f else 1f / look.bendShrink(now.sigma)
        val next = Finished(look, size, density, layoutDirection, if (atOnce) now.sigma else 0f, part)
        if (kept == null || finished != next) {
            layer.renderEffect = GlassPrograms.of(look.shape).pane(
                look = if (part < 1f) {
                    look.copy(bendDepth = look.bendDepth * part, bend = look.bend * part, light = 0f, rim = 0f)
                } else {
                    look
                },
                size = size * part,
                direction = layoutDirection,
                density = this,
                corners = if (part < 1f) glassCorners(look.shape, size, layoutDirection, this, part) else null,
                margin = margin.toFloat(),
                clipped = look.isClipped,
                before = if (atOnce) glassBlurEffect(now.sigma, now.colors) else null,
            )
        }
        val pixels = IntSize(ceil(size.width * part).toInt() + 2 * margin, ceil(size.height * part).toInt() + 2 * margin)
        if (kept == null || bentFrom != now || layer.size != pixels || finished?.sigma != next.sigma) {
            bentFrom = now
            layer.topLeft = IntOffset(-margin, -margin)
            layer.recordGlass(this, pixels) {
                if (atOnce) {
                    translate(margin.toFloat(), margin.toFloat()) { drawBehindGlass(own, now.zoom) }
                } else {
                    scale(part, part, Offset.Zero) { drawSoft(now, 1f) }
                }
            }
        }
        finished = next
        scale(1f / part, 1f / part, Offset.Zero) { drawLayer(layer) }
        if (part < 1f) drawEdge(look, look.shape.createOutline(size, layoutDirection, this))
    }

    /** How many pixels of the screen go into one of the bent picture, each way. */
    private fun GlassLook.bendShrink(sigma: Float): Int =
        if (!glassLayersAreKept || !isClipped || innerShadow > 0f || GlassTuning.current.quality == GlassQuality.FINE) {
            1
        } else {
            (sigma / SigmaPerBentPixel).toInt().coerceIn(1, MostBendShrink)
        }

    /** The line around a pane and the light on it, of which a clip takes the outer half away. */
    private fun DrawScope.drawEdge(look: GlassLook, outline: Outline) {
        drawGlassRim(outline, look.rim)
        if (look.light <= 0f || !takesGlassPrograms()) return
        val width = glassLightWidth(size) + glassLightSoftness()
        drawOutline(
            outline = outline,
            brush = ReadyShader(GlassPrograms.of(look.shape).light(look, size, layoutDirection, this)),
            style = Stroke(width = width * 2f),
            blendMode = BlendMode.Plus,
        )
    }

    /** Tint, line and light where there is no shader for them. */
    private fun DrawScope.drawPlainFinish(look: GlassLook) {
        if (look.tint.alpha > 0f) drawRect(look.tint)
        if (look.rim <= 0f && look.light <= 0f) return
        val outline = look.shape.createOutline(size, layoutDirection, this)
        drawGlassRim(outline, look.rim)
        if (look.light > 0f) {
            drawOutline(
                outline = outline,
                color = Color.White.copy(alpha = GlassLight * look.light),
                // The clip takes the outer half away.
                style = Stroke(width = glassLightWidth(size) * 2f),
                blendMode = BlendMode.Plus,
            )
        }
    }

    private fun DrawScope.captureInto(target: NuvioBackdrop, look: GlassLook, now: Blurred) {
        captured = Captured(now, look)
        val pane = size
        val outline = look.shape.createOutline(size, layoutDirection, this)
        target.graphicsLayer.recordGlass(this, IntSize(ceil(size.width).toInt(), ceil(size.height).toInt())) {
            clipPath(Path().apply { addOutline(outline) }) {
                drawSoft(now, look.opacity)
                if (look.tint.alpha > 0f) drawRect(look.tint, size = pane)
                drawEdge(look, outline)
            }
        }
    }

    private companion object {
        /** A quarter of a pixel, squared. */
        const val StillEnough = 0.0625f

        /** How wide a blur has to be for each pixel of the screen that is left out of what it leaves. */
        const val SigmaPerBentPixel = 4.5f
        const val MostBendShrink = 4
    }
}

/** A shader as it is now; the next one may be the same object with something else in it. */
private class ReadyShader(private val shader: Shader) : ShaderBrush() {
    override fun createShader(size: Size): Shader = shader
}

private val GlassRimBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = GlassRimTop), Color.White.copy(alpha = GlassRimBottom)),
)

/** The thin line around a pane: twice as wide a stroke, of which a clip to [outline] leaves the inner half. */
internal fun DrawScope.drawGlassRim(outline: Outline, strength: Float) {
    if (strength <= 0f) return
    drawOutline(
        outline = outline,
        brush = GlassRimBrush,
        alpha = strength.coerceAtMost(1f),
        style = Stroke(width = GlassRimWidth.toPx() * 2f),
    )
}

private data class GlassShadowElement(val look: () -> GlassLook) : ModifierNodeElement<GlassShadowNode>() {
    override fun create() = GlassShadowNode(look)

    override fun update(node: GlassShadowNode) {
        node.look = look
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "glassShadow"
    }
}

/**
 * The shadow around a pane. It is worked out from the outline, so that there is nothing to blur for it, and kept as a
 * small picture for as long as that stays the same.
 */
private class GlassShadowNode(var look: () -> GlassLook) : Modifier.Node(), DrawModifierNode {

    override val shouldAutoInvalidate: Boolean
        get() = false

    private data class Made(
        val shape: Shape,
        val size: Size,
        val density: Float,
        val direction: LayoutDirection,
        val hollow: Boolean,
    )

    private var layer: GraphicsLayer? = null
    private var made: Made? = null

    override fun onDetach() {
        layer?.let(requireGraphicsContext()::releaseGraphicsLayer)
        layer = null
        made = null
    }

    override fun ContentDrawScope.draw() {
        val now = look().tuned(GlassTuning.current)
        if (now.shadow > 0f && size.minDimension >= 1f) drawShadow(now)
        drawContent()
    }

    private fun DrawScope.drawShadow(look: GlassLook) {
        val measures = glassShadow(look.shadow)
        // Where a layer isn't kept it would be worked out anew for each frame.
        if (!glassCanBend || !glassLayersAreKept) return drawSoftened(look, measures)
        val area = Size(size.width + 2f * measures.reach, size.height + 2f * measures.reach + measures.drop)
        // Seen through the pane it has to end where that starts, for which a small picture is too coarse.
        val hollow = look.opacity < 1f
        val shrink = if (hollow) 1f else ShadowShrink
        val kept = layer ?: requireGraphicsContext().createGraphicsLayer().also {
            it.compositingStrategy = CompositingStrategy.Offscreen
            layer = it
        }
        val next = Made(look.shape, size, density, layoutDirection, hollow)
        if (made != next) {
            made = next
            val pixels = IntSize(ceil(area.width / shrink).toInt(), ceil(area.height / shrink).toInt())
            // As dark as it gets: how dark it is now is left to the layer, which then needs no drawing for that.
            val shader = GlassPrograms.of(look.shape)
                .shadow(look, size, layoutDirection, this, glassShadow(1f), shrink, hollow)
            kept.record(pixels) { if (takesGlassPrograms()) drawRect(ReadyShader(shader)) }
        }
        val extra = (look.shadow - 1f).coerceAtLeast(0f)
        translate(-measures.reach, -measures.reach) {
            scale(shrink, shrink, Offset.Zero) {
                kept.alpha = if (extra > 0f) 1f else look.shadow
                drawLayer(kept)
            }
        }
        // Darker than it was designed: once more over that.
        if (extra > 0f) drawSoftened(look, glassShadow(extra))
    }

    /** Blurred by the platform's own means. */
    private fun DrawScope.drawSoftened(look: GlassLook, measures: GlassShadowMeasures) {
        val outline = look.shape.createOutline(size, layoutDirection, this)
        val paint = Paint()
        paint.color = Color.Black.copy(alpha = measures.darkness)
        paint.soften(measures.radius)
        clipPath(Path().apply { addOutline(outline) }, ClipOp.Difference) {
            translate(0f, measures.drop) { drawContext.canvas.drawOutline(outline, paint) }
        }
    }

    private companion object {
        /** How many pixels of the screen go into one of the shadow, each way. */
        const val ShadowShrink = 4f
    }
}
