package com.nuvio.app.core.ui.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.IntBuffer
import kotlin.math.roundToInt

/** [BakedGlassBackdrop] for Android 12 and later. Everything in here but the blurring happens on the main thread. */
@RequiresApi(Build.VERSION_CODES.S)
internal abstract class GlassPictures : BakedGlassBackdrop {

    /** One blur of the picture shown, for all the glass that wants it. */
    class Blur(val radiusPx: Int) {
        var users = 0
        var picture: Picture? by mutableStateOf(null)
    }

    /** What the bounds of the pictures, and with them the places of the panes, are relative to; null for the screen. */
    open val source: NuvioBackdrop? = null

    abstract fun take(radiusPx: Int): Blur

    abstract fun give(blur: Blur)

    abstract fun pictureFor(blur: Blur?): Picture?

    /** What is there before [pictureFor], while the one turns into the other by [progress]. */
    open val earlier: Picture? get() = null

    open val progress: Float get() = 1f

    override fun glass(style: BakedGlassStyle, still: StillBackdrop?): Modifier =
        // The clip comes with a layer, so that new glass doesn't redraw anything but the pane.
        Modifier.clip(style.shape) then BakedGlassElement(this, style, still)

    override val followsGlass: Boolean get() = false

    /** Panes that work out their own glass have nothing to show of this one. */
    override fun placeOf(target: LayoutCoordinates): Offset = Offset.Unspecified

    override fun DrawScope.drawBehindGlass(target: LayoutCoordinates?, zoom: ScaleFactor, size: Size) = Unit

    class Frame(val pixels: GlassPixels, val bounds: Rect)

    /** [frame] blurred. A point of it is found in [bitmap] at `(point - bounds) * scale + margin`. */
    class Picture(
        val frame: Frame,
        val bitmap: Bitmap,
        val shader: BitmapShader,
        val scaleX: Float,
        val scaleY: Float,
        val margin: Float,
    )
}

/** Glass over [Frame]s that are given to [show]. Nothing is drawn again until there is another, or a pane changes or moves. */
@RequiresApi(Build.VERSION_CODES.S)
internal class BakedGlass : GlassPictures() {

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

    override fun take(radiusPx: Int): Blur {
        val blur = blurs.getOrPut(radiusPx) { Blur(radiusPx) }
        blur.users += 1
        if (blur.picture?.frame !== frame) requests.trySend(Unit)
        return blur
    }

    override fun give(blur: Blur) {
        blur.users -= 1
    }

    /** Any other blur stands in for one that isn't there yet, for the moment it takes. */
    override fun pictureFor(blur: Blur?): Picture? {
        blur?.picture?.let { return it }
        val current = frame ?: return null
        return blurs.values.firstNotNullOfOrNull { blur -> blur.picture?.takeIf { it.frame === current } }
    }

    private suspend fun bake(frame: Frame) {
        val wanted = blurs.values.filter { it.users > 0 && it.picture?.frame !== frame }
        if (wanted.isEmpty()) return
        val pictures = withContext(Dispatchers.Default) { wanted.map { pictureOf(frame, it.radiusPx.toFloat()) } }
        wanted.forEachIndexed { index, blur -> blur.picture = pictures[index] }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun pictureOf(frame: GlassPictures.Frame, radiusPx: Float): GlassPictures.Picture {
    val bounds = frame.bounds
    val pixelsPerPoint = frame.pixels.width / bounds.width
    val baked = bakeGlass(frame.pixels, glassBlurSigma(radiusPx) * pixelsPerPoint)
    val drawn = Bitmap.createBitmap(baked.width, baked.height, Bitmap.Config.ARGB_8888)
    drawn.copyPixelsFromBuffer(IntBuffer.wrap(baked.pixels))
    // Uploaded here and now rather than by the next frame that draws it.
    val bitmap = drawn.copy(Bitmap.Config.HARDWARE, false) ?: drawn
    // The margin is transparent, and so is all that lies beyond it.
    val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        shader.filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
    return GlassPictures.Picture(
        frame = frame,
        bitmap = bitmap,
        shader = shader,
        scaleX = baked.scale * pixelsPerPoint,
        scaleY = baked.scale * frame.pixels.height / bounds.height,
        margin = baked.margin.toFloat(),
    )
}

/**
 * Glass over a page whose background is a still picture, and on its way to another one at times. One blur does for
 * all of it, as the picture has next to nothing left for a blur to take away.
 */
@RequiresApi(Build.VERSION_CODES.S)
private class PageGlass(override val source: NuvioBackdrop) : GlassPictures() {

    private class Painted(val key: Any, val picture: Picture)

    private val shared = Blur(0)
    private var pictures by mutableStateOf(emptyList<Painted>())
    private var currentKey by mutableStateOf<Any?>(null)
    private var previousKey by mutableStateOf<Any?>(null)
    private var pageProgress: () -> Float by mutableStateOf({ 1f })

    override val isReady: Boolean
        get() = true

    fun follow(current: Any?, previous: Any?, progress: () -> Float) {
        currentKey = current
        previousKey = previous
        pageProgress = progress
    }

    fun keep(key: Any, picture: Picture) {
        pictures = pictures.filter { it.key != key && (it.key == currentKey || it.key == previousKey) } +
            Painted(key, picture)
    }

    override fun take(radiusPx: Int): Blur = shared

    override fun give(blur: Blur) = Unit

    private fun pictureOf(key: Any?): Picture? =
        if (key == null) null else pictures.firstOrNull { it.key == key }?.picture

    override fun pictureFor(blur: Blur?): Picture? = pictureOf(currentKey)

    override val earlier: Picture?
        get() = pictureOf(previousKey)

    override val progress: Float
        // Until the picture is made, which takes a moment, the one before it stays.
        get() = if (currentKey != null && pictureOf(currentKey) == null) 0f else pageProgress()
}

/** The longer side of what a page is painted at for its glass. */
private const val PagePaintingSize = 480

@Composable
internal actual fun BakedPageGlass(
    source: NuvioBackdrop,
    size: IntSize,
    current: GlassPainting?,
    previous: GlassPainting?,
    blurRadius: Dp,
    progress: () -> Float,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !isLiquidGlassSupported()) return
    val glass = remember(source) { PageGlass(source) }
    val currentProgress by rememberUpdatedState(progress)
    val pageProgress = remember { { currentProgress() } }
    SideEffect { glass.follow(current?.key, previous?.key, pageProgress) }
    val tuning = GlassTuning.current
    val radiusPx = with(LocalDensity.current) { blurRadius.toPx() } * tuning.blur
    LaunchedEffect(glass, current, size, radiusPx, tuning.colour) {
        if (current == null || size.width <= 0 || size.height <= 0) return@LaunchedEffect
        val picture = withContext(Dispatchers.Default) {
            runCatching { pictureOf(paint(current, size), radiusPx) }.getOrNull()
        } ?: return@LaunchedEffect
        glass.keep(current.key, picture)
        source.baked = glass
    }
    DisposableEffect(source, glass) {
        onDispose { if (source.baked === glass) source.baked = null }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun paint(painting: GlassPainting, size: IntSize): GlassPictures.Frame {
    val shrink = (PagePaintingSize / maxOf(size.width, size.height).toFloat()).coerceAtMost(1f)
    val width = (size.width * shrink).roundToInt().coerceAtLeast(1)
    val height = (size.height * shrink).roundToInt().coerceAtLeast(1)
    val image = ImageBitmap(width, height)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(width.toFloat(), height.toFloat())) {
        painting.paint(this)
    }
    val pixels = GlassPixels(width, height, IntArray(width * height))
    image.asAndroidBitmap().copyPixelsToBuffer(IntBuffer.wrap(pixels.pixels))
    return GlassPictures.Frame(
        pixels = vibrantGlassPixels(pixels),
        bounds = Rect(0f, 0f, size.width.toFloat(), size.height.toFloat()),
    )
}

@RequiresApi(Build.VERSION_CODES.S)
private class BakedGlassElement(
    val glass: GlassPictures,
    val style: BakedGlassStyle,
    val still: StillBackdrop?,
) : ModifierNodeElement<BakedGlassNode>() {

    override fun create() = BakedGlassNode(glass, style, still)

    override fun update(node: BakedGlassNode) = node.change(glass, style, still)

    override fun InspectorInfo.inspectableProperties() {
        name = "bakedGlass"
        properties["style"] = style
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is BakedGlassElement && glass === other.glass && style == other.style && still === other.still)

    override fun hashCode(): Int = 31 * glass.hashCode() + style.hashCode()
}

@RequiresApi(Build.VERSION_CODES.S)
private class BakedGlassNode(
    private var glass: GlassPictures,
    private var style: BakedGlassStyle,
    /** Says where the pane lies, in place of where it is. */
    private var still: StillBackdrop?,
) : LayoutModifierNode, DrawModifierNode, GlobalPositionAwareModifierNode, Modifier.Node() {

    override val shouldAutoInvalidate: Boolean
        get() = false

    private var blur: GlassPictures.Blur? = null
    private var coordinates: LayoutCoordinates? = null
    private var origin = Offset.Unspecified

    /** Only for Android 12, which has no shaders of its own to look through. */
    private var plainPaint: Paint? = null

    fun change(nextGlass: GlassPictures, nextStyle: BakedGlassStyle, nextStill: StillBackdrop?) {
        val sameBlur = nextGlass === glass && nextStyle.blurRadius == style.blurRadius
        if (!sameBlur) giveBlur()
        if (nextGlass !== glass) origin = Offset.Unspecified
        glass = nextGlass
        style = nextStyle
        still = nextStill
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
        coordinates = null
        origin = Offset.Unspecified
    }

    private fun takeBlur() {
        val radiusPx = with(requireDensity()) { style.blurRadius.toPx() * GlassTuning.current.blur }.roundToInt()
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
        this.coordinates = coordinates
        if (still != null) return
        val at = placeOf(coordinates)
        if (at.isUnspecified) return
        if (origin.isSpecified && (at - origin).getDistanceSquared() < 0.25f) return
        origin = at
        invalidateDraw()
    }

    private fun placeOf(coordinates: LayoutCoordinates): Offset {
        if (!coordinates.isAttached) return Offset.Unspecified
        glass.source?.let { return it.placeOf(coordinates) }
        val onScreen = coordinates.positionOnScreen()
        return if (onScreen.isSpecified) onScreen else coordinates.positionInWindow()
    }

    override fun ContentDrawScope.draw() {
        val still = still
        if (still == null && origin.isUnspecified) coordinates?.let { origin = placeOf(it) }
        val origin = if (still != null) still.position else origin
        // Hardware bitmaps can't be drawn into a picture or a bitmap.
        val drawable = origin.isSpecified && drawContext.canvas.nativeCanvas.isHardwareAccelerated
        val later = if (drawable) glass.pictureFor(blur) else null
        val earlier = if (drawable) glass.earlier else null
        val progress = glass.progress.coerceIn(0f, 1f)
        // Without the other one, either of them fades against the page itself, which is fading behind the pane.
        val laterShare = if (later != null) progress else 0f
        val earlierShare = if (earlier != null) 1f - progress else 0f
        val picture = later ?: earlier
        val tuning = GlassTuning.current
        when {
            picture == null -> {
                val brush = style.fallbackBrush
                if (brush != null) drawRect(brush) else drawRect(style.fallback)
                drawContent()
            }

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                PictureOptics.draw(this, picture, laterShare, earlier ?: picture, earlierShare, origin, style, tuning)
                drawContent()
            }

            else -> {
                // The one on top lets as much of the other through as is left of it.
                if (earlier != null && earlierShare > 0f) {
                    drawPlain(earlier, if (later != null) 1f else earlierShare, origin)
                }
                if (later != null && laterShare > 0f) drawPlain(later, laterShare, origin)
                if (style.tint.alpha > 0f) drawRect(tuning.tinted(style.tint))
                drawContent()
                if (style.highlight) {
                    drawOutline(
                        outline = style.shape.createOutline(size, layoutDirection, this),
                        color = Color.White.copy(alpha = GlassLight * tuning.lit(1f)),
                        style = Stroke(width = glassLightWidth(size) * 2f),
                        blendMode = BlendMode.Plus,
                    )
                }
            }
        }
    }

    private fun DrawScope.drawPlain(picture: GlassPictures.Picture, share: Float, origin: Offset) {
        val paint = plainPaint ?: Paint().also {
            it.isFilterBitmap = true
            plainPaint = it
        }
        val bounds = picture.frame.bounds
        val shader = BitmapShader(picture.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(
            Matrix().apply {
                setTranslate(-picture.margin, -picture.margin)
                postScale(1f / picture.scaleX, 1f / picture.scaleY)
                postTranslate(bounds.left - origin.x, bounds.top - origin.y)
            },
        )
        paint.shader = shader
        paint.alpha = (style.backdropOpacity * share * 255f).roundToInt().coerceIn(0, 255)
        drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
    }
}

/** Bends the picture at the rim of a pane, tints it and lights its edge, all in one draw. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object PictureOptics {

    private val program = GlassProgram(PaneGeometry + GlassFinish + PictureMain)
    private val paint = Paint().also { it.shader = program.platformShader }

    fun draw(
        scope: DrawScope,
        picture: GlassPictures.Picture,
        /** How much of [picture], and how much of [earlier], is in the glass. */
        share: Float,
        earlier: GlassPictures.Picture,
        earlierShare: Float,
        origin: Offset,
        style: BakedGlassStyle,
        tuning: GlassTuning,
    ) = with(scope) {
        val look = GlassLook(
            shape = style.shape,
            tint = style.tint,
            bendDepth = style.refractionHeight,
            bend = style.refractionAmount,
            light = if (style.highlight) 1f else 0f,
        ).tuned(tuning)
        val opacity = style.backdropOpacity.coerceIn(0f, 1f)
        val corners = glassCorners(style.shape, size, layoutDirection, this)
        program.set("size", size.width, size.height)
        program.set("corners", corners[0], corners[1], corners[2], corners[3])
        program.setFinish(look, size, this)
        program.platformShader.setInputShader("picture", picture.shader)
        program.set("pictureScale", picture.scaleX, picture.scaleY)
        program.set("pictureShift", picture.shiftX(origin), picture.shiftY(origin))
        program.platformShader.setInputShader("earlier", earlier.shader)
        program.set("earlierScale", earlier.scaleX, earlier.scaleY)
        program.set("earlierShift", earlier.shiftX(origin), earlier.shiftY(origin))
        program.set("shares", opacity * share, opacity * earlierShare)
        drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
    }

    private fun GlassPictures.Picture.shiftX(origin: Offset): Float =
        (origin.x - frame.bounds.left) * scaleX + margin

    private fun GlassPictures.Picture.shiftY(origin: Offset): Float =
        (origin.y - frame.bounds.top) * scaleY + margin
}

/** The glass of a pane over one picture, or over two of them that are turning into one another. */
private const val PictureMain = """
uniform shader picture;
uniform float2 pictureScale;
uniform float2 pictureShift;
uniform shader earlier;
uniform float2 earlierScale;
uniform float2 earlierShift;
uniform float2 shares;

half4 pictureAt(float2 at) {
    half4 color = picture.eval(at * pictureScale + pictureShift) * half(shares.x);
    if (shares.y > 0.0) {
        color += earlier.eval(at * earlierScale + earlierShift) * half(shares.y);
    }
    return color;
}

half4 main(float2 at) {
    float depth = depthAt(at);
    // Most of a pane is flat, and lies far from everything that there is at its edge.
    if (depth > max(bend.x, light.y + light.z)) {
        return half4(tint) + pictureAt(at) * half(1.0 - tint.a);
    }
    float2 edge = edgeAt(at);
    float2 bent = bentBy(depth, edge);
    half4 color = pictureAt(at + bent);
    if (rainbow > 0.0 && depth < bend.x) {
        color.r = pictureAt(at + bent * (1.0 - rainbow)).r;
        color.b = pictureAt(at + bent * (1.0 + rainbow)).b;
    }
    color = half4(tint) + color * half(1.0 - tint.a);
    return lit(color, depth, edge);
}
"""
