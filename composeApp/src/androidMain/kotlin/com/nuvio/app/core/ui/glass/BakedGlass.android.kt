package com.nuvio.app.core.ui.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.IntBuffer
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * [BakedGlassBackdrop] for Android 12 and later. Everything in here but the blurring itself happens on the
 * main thread. Nothing is drawn again until [show] gets another picture, or a pane changes or moves.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal class BakedGlass : BakedGlassBackdrop {

    /** One blur of the picture shown, for all the glass that wants it. */
    class Blur(val radiusPx: Int) {
        var users = 0
        var picture: Picture? by mutableStateOf(null)
    }

    class Frame(val pixels: GlassPixels, val boundsOnScreen: Rect)

    /** [frame] blurred. A point of the screen is found in [bitmap] at `(point - bounds) * scale + margin`. */
    class Picture(
        val frame: Frame,
        val bitmap: Bitmap,
        val shader: BitmapShader,
        val scaleX: Float,
        val scaleY: Float,
        val margin: Float,
    )

    private val blurs = HashMap<Int, Blur>()
    private val baking = Mutex()
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private var frame: Frame? = null

    private var ready: Boolean by mutableStateOf(false)

    override val isReady: Boolean
        get() = ready

    /** How much glass over this backdrop is on the screen. */
    var consumers by mutableIntStateOf(0)
        private set

    override fun acquire() {
        consumers += 1
    }

    override fun release() {
        consumers = (consumers - 1).coerceAtLeast(0)
    }

    override fun glass(style: BakedGlassStyle): Modifier =
        // The clip comes with a layer, so that new glass doesn't redraw anything but the pane.
        Modifier.clip(style.shape) then BakedGlassElement(this, style)

    override val isCoordinatesDependent: Boolean = false

    /** Kyant's glass is not used over this one. */
    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) = Unit

    /** Puts [pixels], which lie at [boundsOnScreen], behind all the glass. */
    suspend fun show(pixels: GlassPixels, boundsOnScreen: Rect) {
        if (boundsOnScreen.isEmpty) return
        baking.withLock {
            val next = Frame(pixels, boundsOnScreen)
            frame = next
            bake(next)
            ready = true
        }
    }

    /** Back to the plain fallback. */
    suspend fun clear() {
        baking.withLock {
            frame = null
            blurs.values.forEach { it.picture = null }
            ready = false
        }
    }

    /** Blurs the picture shown for glass that came up after it. Has to run for as long as there is glass. */
    suspend fun bakeOnRequest() {
        for (request in requests) {
            baking.withLock { frame?.let { bake(it) } }
        }
    }

    fun take(radiusPx: Int): Blur {
        val blur = blurs.getOrPut(radiusPx) { Blur(radiusPx) }
        blur.users += 1
        if (blur.picture?.frame !== frame) requests.trySend(Unit)
        return blur
    }

    fun give(blur: Blur) {
        blur.users -= 1
    }

    /** Stands in for a blur that isn't there yet, for the moment it takes. */
    fun anyPicture(): Picture? {
        val current = frame ?: return null
        return blurs.values.firstNotNullOfOrNull { blur -> blur.picture?.takeIf { it.frame === current } }
    }

    private suspend fun bake(frame: Frame) {
        val wanted = blurs.values.filter { it.users > 0 && it.picture?.frame !== frame }
        if (wanted.isEmpty()) return
        val pictures = withContext(Dispatchers.Default) { wanted.map { pictureOf(frame, it.radiusPx) } }
        wanted.forEachIndexed { index, blur -> blur.picture = pictures[index] }
    }

    private fun pictureOf(frame: Frame, radiusPx: Int): Picture {
        val bounds = frame.boundsOnScreen
        val pixelsPerPoint = frame.pixels.width / bounds.width
        val baked = bakeGlass(frame.pixels, glassBlurSigma(radiusPx.toFloat()) * pixelsPerPoint)
        val drawn = Bitmap.createBitmap(baked.width, baked.height, Bitmap.Config.ARGB_8888)
        drawn.copyPixelsFromBuffer(IntBuffer.wrap(baked.pixels))
        // Uploaded here and now rather than by the next frame that draws it.
        val bitmap = drawn.copy(Bitmap.Config.HARDWARE, false) ?: drawn
        // The margin is transparent, and so is all that lies beyond it.
        val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shader.filterMode = BitmapShader.FILTER_MODE_LINEAR
        }
        return Picture(
            frame = frame,
            bitmap = bitmap,
            shader = shader,
            scaleX = baked.scale * pixelsPerPoint,
            scaleY = baked.scale * frame.pixels.height / bounds.height,
            margin = baked.margin.toFloat(),
        )
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private class BakedGlassElement(
    val glass: BakedGlass,
    val style: BakedGlassStyle,
) : ModifierNodeElement<BakedGlassNode>() {

    override fun create() = BakedGlassNode(glass, style)

    override fun update(node: BakedGlassNode) = node.change(glass, style)

    override fun InspectorInfo.inspectableProperties() {
        name = "bakedGlass"
        properties["style"] = style
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is BakedGlassElement && glass === other.glass && style == other.style)

    override fun hashCode(): Int = 31 * glass.hashCode() + style.hashCode()
}

@RequiresApi(Build.VERSION_CODES.S)
private class BakedGlassNode(
    private var glass: BakedGlass,
    private var style: BakedGlassStyle,
) : LayoutModifierNode, DrawModifierNode, GlobalPositionAwareModifierNode, Modifier.Node() {

    override val shouldAutoInvalidate: Boolean
        get() = false

    private var blur: BakedGlass.Blur? = null
    private var origin = Offset.Unspecified

    /** Only for Android 12, which has no shaders of its own to look through. */
    private var plainPaint: Paint? = null

    fun change(nextGlass: BakedGlass, nextStyle: BakedGlassStyle) {
        val sameBlur = nextGlass === glass && nextStyle.blurRadius == style.blurRadius
        if (!sameBlur) giveBlur()
        glass = nextGlass
        style = nextStyle
        if (!sameBlur) takeBlur()
        invalidateDraw()
    }

    override fun onAttach() = takeBlur()

    override fun onDensityChange() {
        if (!isAttached) return
        giveBlur()
        takeBlur()
        invalidateDraw()
    }

    override fun onDetach() {
        giveBlur()
        origin = Offset.Unspecified
    }

    private fun takeBlur() {
        val radiusPx = with(requireDensity()) { style.blurRadius.toPx() }.roundToInt()
        blur = glass.take(radiusPx)
    }

    private fun giveBlur() {
        blur?.let(glass::give)
        blur = null
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            // In a layer of its own, content that changes leaves the glass alone, and the other way round.
            placeable.placeWithLayer(0, 0)
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached) return
        val onScreen = coordinates.positionOnScreen()
        val at = if (onScreen.isSpecified) onScreen else coordinates.positionInWindow()
        if (at.isUnspecified) return
        if (origin.isSpecified && (at - origin).getDistanceSquared() < 0.25f) return
        origin = at
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val picture = (blur?.picture ?: glass.anyPicture())
            // Hardware bitmaps can't be drawn into a picture or a bitmap.
            ?.takeIf { origin.isSpecified && drawContext.canvas.nativeCanvas.isHardwareAccelerated }
        when {
            picture == null -> {
                val brush = style.fallbackBrush
                if (brush != null) drawRect(brush) else drawRect(style.fallback)
                drawContent()
            }

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                GlassLens.draw(this, picture, origin, style)
                drawContent()
            }

            else -> {
                drawPlain(picture)
                drawContent()
                if (style.highlight) {
                    drawOutline(
                        outline = style.shape.createOutline(size, layoutDirection, this),
                        color = Color.White.copy(alpha = HighlightAlpha),
                        style = Stroke(width = highlightWidth() * 2f),
                        blendMode = BlendMode.Plus,
                    )
                }
            }
        }
    }

    private fun DrawScope.drawPlain(picture: BakedGlass.Picture) {
        val paint = plainPaint ?: Paint().also {
            it.isFilterBitmap = true
            plainPaint = it
        }
        val bounds = picture.frame.boundsOnScreen
        val shader = BitmapShader(picture.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(
            Matrix().apply {
                setTranslate(-picture.margin, -picture.margin)
                postScale(1f / picture.scaleX, 1f / picture.scaleY)
                postTranslate(bounds.left - origin.x, bounds.top - origin.y)
            },
        )
        paint.shader = shader
        paint.alpha = (style.backdropOpacity * 255f).roundToInt().coerceIn(0, 255)
        drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        if (style.tint.alpha > 0f) drawRect(style.tint)
    }
}

// What Kyant's default highlight comes down to.
private const val HighlightAlpha = 0.5f
private val HighlightWidth = 0.5.dp
private val HighlightBlur = 0.25.dp

private fun DrawScope.highlightWidth(): Float =
    ceil(HighlightWidth.toPx().coerceAtMost(size.minDimension / 2f))

/**
 * Bends the picture at the rim of a pane, tints it and lights its edge, all in one draw. One shader does for
 * all the glass: a display list keeps what it was given at the time.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object GlassLens {

    private val shader = RuntimeShader(GlassLensShader)
    private val paint = Paint().also { it.shader = shader }
    private val radii = FloatArray(4)

    fun draw(scope: DrawScope, picture: BakedGlass.Picture, origin: Offset, style: BakedGlassStyle) = with(scope) {
        val bounds = picture.frame.boundsOnScreen
        val refracts = style.refractionHeight > 0.dp && style.refractionAmount > 0.dp
        measureCorners(style)
        shader.setInputShader("picture", picture.shader)
        shader.setFloatUniform("pictureScale", picture.scaleX, picture.scaleY)
        shader.setFloatUniform(
            "pictureShift",
            (origin.x - bounds.left) * picture.scaleX + picture.margin,
            (origin.y - bounds.top) * picture.scaleY + picture.margin,
        )
        shader.setFloatUniform("pictureOpacity", style.backdropOpacity.coerceIn(0f, 1f))
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("cornerRadii", radii)
        shader.setFloatUniform(
            "refractionHeight",
            if (refracts) style.refractionHeight.toPx().coerceAtMost(size.minDimension / 2f) else 0f,
        )
        shader.setFloatUniform("refractionAmount", if (refracts) style.refractionAmount.toPx() else 0f)
        shader.setColorUniform("tint", style.tint.toArgb())
        shader.setFloatUniform("highlight", if (style.highlight) HighlightAlpha else 0f)
        shader.setFloatUniform("highlightWidth", highlightWidth())
        shader.setFloatUniform("highlightSoftness", 1.6f * glassBlurSigma(HighlightBlur.toPx()))
        drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
    }

    private fun DrawScope.measureCorners(style: BakedGlassStyle) {
        when (val outline = style.shape.createOutline(size, layoutDirection, this)) {
            is Outline.Rectangle -> radii.fill(0f)
            is Outline.Rounded -> {
                radii[0] = outline.roundRect.topLeftCornerRadius.x
                radii[1] = outline.roundRect.topRightCornerRadius.x
                radii[2] = outline.roundRect.bottomRightCornerRadius.x
                radii[3] = outline.roundRect.bottomLeftCornerRadius.x
            }
            is Outline.Generic -> radii.fill(size.minDimension / 2f)
        }
        val largest = size.minDimension / 2f
        for (index in radii.indices) radii[index] = radii[index].coerceAtMost(largest)
    }
}

/**
 * Refraction and highlight as in Kyant's backdrop (Apache License 2.0, Copyright 2025 Kyant), brought together
 * with the tint. The highlight is light added to the glass, which for a premultiplied colour is a plain sum.
 */
private const val GlassLensShader = """
uniform shader picture;

uniform float2 pictureScale;
uniform float2 pictureShift;
uniform float pictureOpacity;
uniform float2 size;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
layout(color) uniform half4 tint;
uniform float highlight;
uniform float highlightWidth;
uniform float highlightSoftness;

float cornerRadiusAt(float2 centred) {
    if (centred.x >= 0.0) {
        return centred.y <= 0.0 ? cornerRadii.y : cornerRadii.z;
    }
    return centred.y <= 0.0 ? cornerRadii.x : cornerRadii.w;
}

float distanceToEdge(float2 centred, float2 halfSize, float radius) {
    float2 corner = abs(centred) - (halfSize - float2(radius));
    float outside = length(max(corner, float2(0.0))) - radius;
    float inside = min(max(corner.x, corner.y), 0.0);
    return outside + inside;
}

float2 directionToEdge(float2 centred, float2 halfSize, float radius) {
    float2 corner = abs(centred) - (halfSize - float2(radius));
    float2 side = float2(centred.x >= 0.0 ? 1.0 : -1.0, centred.y >= 0.0 ? 1.0 : -1.0);
    if (corner.x > 0.0 || corner.y > 0.0) {
        return side * normalize(max(corner, float2(0.0)));
    }
    return corner.x >= corner.y ? float2(side.x, 0.0) : float2(0.0, side.y);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centred = coord - halfSize;
    float radius = cornerRadiusAt(centred);
    float depth = max(-distanceToEdge(centred, halfSize, radius), 0.0);
    float2 direction = directionToEdge(centred, halfSize, min(radius * 1.5, min(halfSize.x, halfSize.y)));

    float2 seen = coord;
    if (depth < refractionHeight) {
        float rim = 1.0 - depth / refractionHeight;
        seen -= (1.0 - sqrt(max(1.0 - rim * rim, 0.0))) * refractionAmount * direction;
    }
    half4 color = picture.eval(seen * pictureScale + pictureShift) * half(pictureOpacity);
    color = half4(tint.rgb * tint.a, tint.a) + color * (1.0 - tint.a);

    float edge = 1.0 - smoothstep(highlightWidth - highlightSoftness, highlightWidth + highlightSoftness, depth);
    float light = highlight * edge * abs(dot(direction, float2(0.70710678, 0.70710678)));
    return min(color + half4(half(light)), half4(1.0));
}
"""
