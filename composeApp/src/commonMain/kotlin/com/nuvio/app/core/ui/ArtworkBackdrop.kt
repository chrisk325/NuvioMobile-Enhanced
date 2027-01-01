package com.nuvio.app.core.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import com.nuvio.app.core.ui.glass.BakedPageGlass
import com.nuvio.app.core.ui.glass.GlassPainting
import com.nuvio.app.core.ui.glass.NuvioBackdrop
import com.nuvio.app.core.ui.glass.glassBlurSigma
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val BackdropDecodeSize = 320
internal val LocalOnBackdrop = staticCompositionLocalOf { false }

@Composable
internal fun backdropControlColor(default: Color): Color =
    if (LocalOnBackdrop.current) {
        MaterialTheme.nuvio.colors.textPrimary.copy(alpha = NuvioTokens.Opacity.hover)
    } else {
        default
    }

private val backdropCache = linkedMapOf<String, ImageBitmap>()

/** About 230 KB each; enough to swipe through a row of titles and back without blurring them again. */
private const val BackdropCacheSize = 24
private val backdropScrim = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.34f),
    0.55f to Color.Black.copy(alpha = 0.48f),
    1f to Color.Black.copy(alpha = 0.64f),
)

@Composable
internal fun rememberArtworkBackdrop(
    imageUrl: String?,
    enabled: Boolean = true,
    /** The loader whose cache may hold the image already; the app's default one if null. */
    imageLoader: ImageLoader? = null,
    /** See [prepareArtworkBackdrop]. */
    blurDivisor: Int = BackdropBlurDivisor,
): ImageBitmap? {
    val context = LocalPlatformContext.current
    val cacheKey = if (blurDivisor == BackdropBlurDivisor) imageUrl.orEmpty() else "$blurDivisor:$imageUrl"
    var image by remember(cacheKey) { mutableStateOf(backdropCache[cacheKey]) }

    LaunchedEffect(cacheKey, enabled, context) {
        if (!enabled || imageUrl.isNullOrBlank() || image != null) return@LaunchedEffect
        val request = ImageRequest.Builder(context)
            .data(imageUrl)
            .size(BackdropDecodeSize)
            .precision(Precision.EXACT)
            .build()
        val result = (imageLoader ?: SingletonImageLoader.get(context)).execute(request) as? SuccessResult
            ?: return@LaunchedEffect
        val blurred = withContext(Dispatchers.Default) {
            runCatching { prepareArtworkBackdrop(result.image, blurDivisor) }.getOrNull()
        } ?: return@LaunchedEffect
        backdropCache[cacheKey] = blurred
        if (backdropCache.size > BackdropCacheSize) backdropCache.remove(backdropCache.keys.first())
        image = blurred
    }

    return image
}

/** Artwork already blurred by an [ArtworkBlur], by the picture it was made from and how strong the blur is. */
private val blurredArtwork = linkedMapOf<Pair<ImageBitmap, Int>, ImageBitmap>()

/**
 * What a blur of [radiusPx] on the screen does to artwork that fills a [viewport], cropped, done to the artwork
 * itself. Shown in its place it looks the same, and no frame has to blur anything.
 */
internal class ArtworkBlur(private val viewport: IntSize, private val radiusPx: Float) {
    private fun boxRadius(image: ImageBitmap): Int {
        if (radiusPx <= 0f || viewport.width <= 0 || viewport.height <= 0) return 0
        val scale = maxOf(viewport.width / image.width.toFloat(), viewport.height / image.height.toFloat())
        return boxBlurRadius(glassBlurSigma(radiusPx) / scale)
    }

    /** The blurred [image] if there is one already, or [image] itself where that isn't to be blurred. */
    fun cached(image: ImageBitmap): ImageBitmap? {
        val radius = boxRadius(image)
        return if (radius == 0) image else blurredArtwork[image to radius]
    }

    suspend fun of(image: ImageBitmap): ImageBitmap {
        cached(image)?.let { return it }
        return keep(image, withContext(Dispatchers.Default) { image.boxBlurred(boxRadius(image)) })
    }

    /** As [of], for the frame that is about to be drawn. */
    fun now(image: ImageBitmap): ImageBitmap =
        cached(image) ?: keep(image, image.boxBlurred(boxRadius(image)))

    private fun keep(image: ImageBitmap, blurred: ImageBitmap): ImageBitmap {
        blurredArtwork[image to boxRadius(image)] = blurred
        if (blurredArtwork.size > BackdropCacheSize) blurredArtwork.remove(blurredArtwork.keys.first())
        return blurred
    }
}

/** An [ArtworkBlur] for artwork behind a whole window; it leaves everything as it is where glass can't blur either. */
@Composable
internal fun rememberArtworkBlur(radius: Dp): ArtworkBlur {
    val viewport = LocalWindowInfo.current.containerSize
    val radiusPx = if (isLiquidGlassAvailable()) with(LocalDensity.current) { radius.toPx() } else 0f
    return remember(viewport, radiusPx) { ArtworkBlur(viewport, radiusPx) }
}

private fun ImageBitmap.boxBlurred(radius: Int): ImageBitmap {
    val pixels = IntArray(width * height)
    readPixels(pixels)
    boxBlurPixels(pixels, width, height, radius)
    return imageBitmapOf(pixels, width, height)
}

/**
 * The glass over [source], where that is an [ArtworkBackdrop] of [image] and [scrim]: blurred once, and then fading
 * from one picture to the next along with it.
 */
@Composable
internal fun ArtworkBackdropGlass(
    source: NuvioBackdrop,
    size: IntSize,
    image: ImageBitmap?,
    scrim: Color,
    blurRadius: Dp,
) {
    val background = MaterialTheme.colorScheme.background
    val painting: GlassPainting? = remember(image, scrim, background) {
        // Without a background of its own there is more to see through the glass than this.
        if (background.alpha < 1f) return@remember null
        GlassPainting(key = image ?: background) {
            drawRect(background)
            if (image != null) drawCropped(image)
            drawRect(scrim)
        }
    }
    var current by remember { mutableStateOf(painting) }
    var previous by remember { mutableStateOf<GlassPainting?>(null) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(painting) {
        if (painting === current) return@LaunchedEffect
        fade.snapTo(0f)
        previous = current
        current = painting
        fade.animateTo(1f, NuvioMotion.emphasized())
        previous = null
    }
    BakedPageGlass(
        source = source,
        size = size,
        current = current,
        previous = previous,
        blurRadius = blurRadius,
        progress = { fade.value },
    )
}

/** Fills the area with the middle of [image]. */
internal fun DrawScope.drawCropped(image: ImageBitmap, alpha: Float = 1f) {
    if (size.width <= 0f || size.height <= 0f) return
    val scale = maxOf(size.width / image.width, size.height / image.height)
    val sourceWidth = (size.width / scale).roundToInt().coerceIn(1, image.width)
    val sourceHeight = (size.height / scale).roundToInt().coerceIn(1, image.height)
    drawImage(
        image = image,
        srcOffset = IntOffset((image.width - sourceWidth) / 2, (image.height - sourceHeight) / 2),
        srcSize = IntSize(sourceWidth, sourceHeight),
        dstOffset = IntOffset.Zero,
        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        alpha = alpha,
    )
}

/**
 * Makes the blurred copy of [imageUrl] ahead of the page that shows it. A composable of its own, so
 * that the one calling it is not composed again when the copy is there.
 */
@Composable
internal fun ArtworkBackdropWarmUp(imageUrl: String?, enabled: Boolean) {
    rememberArtworkBackdrop(imageUrl, enabled)
}

@Composable
internal fun ArtworkBackdrop(
    image: ImageBitmap?,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    // Fork: callers pass their own scrim so the cinematic look can be tuned per screen
    // without touching the shared component (upstream's default stays as-is).
    scrim: Brush = backdropScrim,
) {
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Crossfade(
            targetState = image,
            animationSpec = NuvioMotion.emphasized(),
            label = "artwork_backdrop",
        ) { bitmap ->
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    alignment = alignment,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Box(Modifier.fillMaxSize().background(scrim))
    }
}

internal fun Modifier.featherArtwork(
    edgeMask: (CacheDrawScope.() -> Brush)? = null,
): Modifier = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithCache {
    val fade = Brush.verticalGradient(
        colorStops = Array(17) { index ->
            val t = index / 16f
            val progress = t * t * t * (t * (t * 6f - 15f) + 10f)
            t to Color.Black.copy(alpha = 1f - progress)
        },
        startY = size.height * 0.58f,
        endY = size.height,
    )
    val extraFade = edgeMask?.invoke(this)
    onDrawWithContent {
        drawContent()
        drawRect(fade, blendMode = BlendMode.DstIn)
        if (extraFade != null) drawRect(extraFade, blendMode = BlendMode.DstIn)
    }
}

/**
 * Blurred by a [blurDivisor]th of the shorter side: the larger it is, the more of the picture is left. All of it is
 * with 0, for a picture whose pixels are only to be read.
 */
internal expect fun prepareArtworkBackdrop(
    image: coil3.Image,
    blurDivisor: Int = BackdropBlurDivisor,
): ImageBitmap

/** A picture of ARGB [pixels], row by row. */
internal expect fun imageBitmapOf(pixels: IntArray, width: Int, height: Int): ImageBitmap

internal const val BackdropBlurDivisor = 36

/** The radius at which three box blurs are as strong as a Gaussian one of [sigma]. */
internal fun boxBlurRadius(sigma: Float): Int = ((sqrt(1f + 4f * sigma * sigma) - 1f) / 2f).roundToInt()

/** Three box blurs of [radius] both ways, for opaque [pixels]. The edges go on past the picture, as in a clamped blur. */
internal fun boxBlurPixels(pixels: IntArray, width: Int, height: Int, radius: Int) {
    if (radius <= 0) return
    val scratch = IntArray(pixels.size)
    repeat(3) {
        boxBlurLines(pixels, scratch, lines = height, length = width, lineStep = width, step = 1, radius = radius)
        boxBlurLines(scratch, pixels, lines = width, length = height, lineStep = 1, step = width, radius = radius)
    }
}

private fun boxBlurLines(
    source: IntArray,
    target: IntArray,
    lines: Int,
    length: Int,
    lineStep: Int,
    step: Int,
    radius: Int,
) {
    val count = radius * 2 + 1
    // Rounded rather than cut off, or each of the passes would darken the picture a little.
    val half = count / 2
    for (line in 0 until lines) {
        val start = line * lineStep
        var red = half
        var green = half
        var blue = half
        for (offset in -radius..radius) {
            val pixel = source[start + offset.coerceIn(0, length - 1) * step]
            red += (pixel ushr 16) and 255
            green += (pixel ushr 8) and 255
            blue += pixel and 255
        }
        for (position in 0 until length) {
            target[start + position * step] = (0xFF shl 24) or
                ((red / count) shl 16) or ((green / count) shl 8) or (blue / count)
            val leaving = source[start + (position - radius).coerceAtLeast(0) * step]
            val entering = source[start + (position + radius + 1).coerceAtMost(length - 1) * step]
            red += ((entering ushr 16) and 255) - ((leaving ushr 16) and 255)
            green += ((entering ushr 8) and 255) - ((leaving ushr 8) and 255)
            blue += (entering and 255) - (leaving and 255)
        }
    }
}

internal fun blurBackdropPixels(
    pixels: IntArray,
    width: Int,
    height: Int,
    blurDivisor: Int = BackdropBlurDivisor,
) {
    require(width > 0 && height > 0 && pixels.size == width * height)
    if (blurDivisor == 0) return
    val scratch = IntArray(pixels.size)
     val radius = (minOf(width, height) / blurDivisor).coerceAtLeast(2)
    repeat(3) {
        blurBackdropPass(pixels, scratch, width, height, radius, horizontal = true)
        blurBackdropPass(scratch, pixels, width, height, radius, horizontal = false)
    }
}

private fun blurBackdropPass(
    source: IntArray,
    target: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    horizontal: Boolean,
) {
    val length = if (horizontal) width else height
    val lines = if (horizontal) height else width
    val stride = if (horizontal) 1 else width
    val count = radius * 2 + 1

    repeat(lines) { line ->
        val start = if (horizontal) line * width else line
        var alpha = 0
        var red = 0
        var green = 0
        var blue = 0
        for (offset in -radius..radius) {
            val pixel = source[start + offset.coerceIn(0, length - 1) * stride]
            alpha += pixel ushr 24
            red += (pixel ushr 16) and 255
            green += (pixel ushr 8) and 255
            blue += pixel and 255
        }
        repeat(length) { position ->
            target[start + position * stride] = ((alpha / count) shl 24) or
                ((red / count) shl 16) or ((green / count) shl 8) or (blue / count)
            val leaving = source[start + (position - radius).coerceAtLeast(0) * stride]
            val entering = source[start + (position + radius + 1).coerceAtMost(length - 1) * stride]
            alpha += (entering ushr 24) - (leaving ushr 24)
            red += ((entering ushr 16) and 255) - ((leaving ushr 16) and 255)
            green += ((entering ushr 8) and 255) - ((leaving ushr 8) and 255)
            blue += (entering and 255) - (leaving and 255)
        }
    }
}
