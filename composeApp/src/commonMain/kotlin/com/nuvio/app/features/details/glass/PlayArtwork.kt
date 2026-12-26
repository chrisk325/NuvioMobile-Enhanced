package com.nuvio.app.features.details.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.LocalPlatformContext
import com.nuvio.app.core.ui.AppIconResource
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.appIconPainter
import com.nuvio.app.core.ui.blurBackdropPixels
import com.nuvio.app.core.ui.imageBitmapOf
import com.nuvio.app.core.ui.nuvio
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * The title's artwork at the start of its play panel, and the play button as a lens on it. Both are worked out
 * once, off the main thread, into two small pictures: the artwork with its fade into the glass, and what the lens
 * makes of it. Neither is drawn anew as the page scrolls or as the actions slide in.
 */

internal val PlayPanelHeight = 74.dp

private val PlayLensSize = 54.dp

/** The ring around the lens that tells how much was watched. */
private val PlayRingSize = 62.dp

private val PlayRingWidth = 3.dp

/** Where the panel's text starts beside the lens alone, and where it does with the most artwork between them. */
internal val PlayLabelStartMin = 78.dp

internal val PlayLabelStartMax = 140.dp

/** How far the artwork's fade reaches in below the text. */
private const val ArtworkOverlap = 6f

/** How much of the poster's colour the lens has. */
private const val LensAccent = 0.26f

/** What the pictures are made for, in dp. */
internal data class PlayArtSpec(
    val labelStart: Int,
    val height: Int,
    val lensSize: Int,
    /** Pixels to a dp. */
    val scale: Float,
    val rtl: Boolean,
) {
    val width: Float get() = labelStart + ArtworkOverlap
    val pixelWidth: Int get() = (width * scale).roundToInt()
    val pixelHeight: Int get() = (height * scale).roundToInt()
    val lensPixels: Int get() = (lensSize * scale).roundToInt()

    /** The lens' middle, from the left. */
    val lensX: Float get() = (height / 2f).let { if (rtl) width - it else it }
}

internal class PlayArt(val spec: PlayArtSpec, val strip: ImageBitmap, val lens: ImageBitmap)

/** The last ones made, about half a megabyte each. Only touched on the main thread. */
private object PlayArtCache {
    private const val Size = 6
    private val arts = linkedMapOf<String, PlayArt>()

    operator fun get(url: String?): PlayArt? = url?.let { arts[it] }

    operator fun set(url: String, art: PlayArt) {
        arts.remove(url)
        arts[url] = art
        if (arts.size > Size) arts.remove(arts.keys.first())
    }
}

/** The artwork at [url] for a panel whose text starts at [labelStart]. Null until it is there. */
@Composable
internal fun rememberPlayArt(
    url: String?,
    labelStart: Dp,
    /** Whether it may be made now, or only taken if it was made already. */
    enabled: Boolean,
    /** Told when there is no artwork, for the text to take its place. */
    onMissing: () -> Unit = {},
): PlayArt? {
    val context = LocalPlatformContext.current
    val density = LocalDensity.current.density
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val spec = remember(labelStart, density, rtl) {
        PlayArtSpec(
            labelStart = labelStart.value.roundToInt(),
            height = PlayPanelHeight.value.roundToInt(),
            lensSize = PlayLensSize.value.roundToInt(),
            scale = min(density, 3f),
            rtl = rtl,
        )
    }
    // Made for a text of another length, it stays until there is one that fits.
    var art by remember(url) { mutableStateOf(PlayArtCache[url]) }
    LaunchedEffect(url, spec, enabled, context) {
        if (!enabled || url.isNullOrBlank() || art?.spec == spec) return@LaunchedEffect
        val picture = loadSharpArtwork(context, url)
        val made = picture?.let {
            withContext(Dispatchers.Default) { runCatching { playArt(it, spec) }.getOrNull() }
        }
        if (made == null) {
            if (art == null) onMissing()
        } else {
            PlayArtCache[url] = made
            art = made
        }
    }
    return art
}

private fun playArt(picture: ImageBitmap, spec: PlayArtSpec): PlayArt {
    val width = picture.width
    val height = picture.height
    val pixels = IntArray(width * height)
    picture.readPixels(pixels)
    val place = artworkPlace(pixels, width, height, spec)
    val strip = stripPixels(pixels, width, height, place, spec)
    // Fine detail bent by the lens is only noise.
    blurBackdropPixels(pixels, width, height, blurDivisor = 120)
    val lens = playLensPixels(pixels, width, height, place, spec)
    return PlayArt(
        spec = spec,
        strip = imageBitmapOf(strip, spec.pixelWidth, spec.pixelHeight).also { it.prepareToDraw() },
        lens = imageBitmapOf(lens, spec.lensPixels, spec.lensPixels).also { it.prepareToDraw() },
    )
}

/** How large the artwork is, in dp to a pixel, and which of its places is the strip's top left, in dp. */
internal data class ArtworkPlace(val scale: Float, val left: Float, val top: Float)

/** Cells the artwork is looked through in, from side to side. */
private const val FocusColumns = 48
private const val FocusStepsX = 24
private const val FocusStepsY = 8

/**
 * The part of the artwork worth showing. Only a slip of it is seen between the lens and the text, and that is to
 * be a face rather than a wall: what has the colours of skin counts the most, and detail for artwork without.
 */
internal fun artworkPlace(pixels: IntArray, width: Int, height: Int, spec: PlayArtSpec): ArtworkPlace {
    // Larger than the strip, for there to be a choice.
    val scale = max(spec.height * 1.5f / height, spec.width / width)
    val spareX = (width * scale - spec.width).coerceAtLeast(0f)
    val spareY = (height * scale - spec.height).coerceAtLeast(0f)

    val columns = min(FocusColumns, width)
    val cell = width / columns.toFloat()
    val rows = (height / cell).toInt().coerceAtLeast(1)
    val red = FloatArray(columns * rows)
    val green = FloatArray(columns * rows)
    val blue = FloatArray(columns * rows)
    val count = IntArray(columns * rows)
    for (y in 0 until height) {
        val row = min((y / cell).toInt(), rows - 1)
        for (x in 0 until width) {
            val index = row * columns + min((x / cell).toInt(), columns - 1)
            val pixel = pixels[y * width + x]
            red[index] += ((pixel ushr 16) and 255).toFloat()
            green[index] += ((pixel ushr 8) and 255).toFloat()
            blue[index] += (pixel and 255).toFloat()
            count[index]++
        }
    }
    val light = FloatArray(columns * rows) { index ->
        val cells = count[index].coerceAtLeast(1)
        red[index] /= cells
        blue[index] /= cells
        red[index] * 0.299f + green[index] / cells * 0.587f + blue[index] * 0.114f
    }
    val interest = FloatArray(columns * rows) { index ->
        val here = light[index]
        val beside = if (index % columns > 0) abs(here - light[index - 1]) else 0f
        val above = if (index >= columns) abs(here - light[index - columns]) else 0f
        val towardsBlue = (blue[index] - here) * 0.564f
        val towardsRed = (red[index] - here) * 0.713f
        val skin = (1f - hypot((towardsRed - 20f) / 16f, (towardsBlue + 16f) / 18f)).coerceAtLeast(0f) *
            ((here - 35f) / 40f).coerceIn(0f, 1f) *
            ((235f - here) / 20f).coerceIn(0f, 1f)
        min(beside + above, 60f) / 60f * 0.5f + skin * 1.6f
    }

    // Seen best is what lies between the lens and the text.
    val seenFrom = spec.height / 2f + spec.lensSize / 2f + 2f
    val seenTo = max(spec.labelStart - 10f, seenFrom)
    val middle = ((seenFrom + seenTo) / 2f).let { if (spec.rtl) spec.width - it else it }
    val reachX = max(seenTo - seenFrom, 24f) / 2f * 1.25f
    val reachY = spec.height * 0.62f
    val step = cell * scale
    var best = Float.NEGATIVE_INFINITY
    var left = spareX / 2f
    var top = spareY / 4f
    for (stepY in 0..FocusStepsY) {
        val atY = stepY / FocusStepsY.toFloat()
        for (stepX in 0..FocusStepsX) {
            val atX = stepX / FocusStepsX.toFloat()
            var found = 0f
            var weights = 0f
            for (row in 0 until rows) {
                val offY = abs((row + 0.5f) * step - spareY * atY - spec.height / 2f)
                val weightY = 1f - offY / reachY
                if (weightY <= 0f) continue
                for (column in 0 until columns) {
                    val offX = abs((column + 0.5f) * step - spareX * atX - middle)
                    val weight = weightY * (1f - offX / reachX)
                    if (weight <= 0f) continue
                    found += interest[row * columns + column] * weight
                    weights += weight
                }
            }
            if (weights <= 0f) continue
            // Nothing in particular is best seen from the middle and a little from above.
            val score = found / weights - 0.06f * abs(atX - 0.5f) - 0.03f * abs(atY - 0.25f)
            if (score > best) {
                best = score
                left = spareX * atX
                top = spareY * atY
            }
        }
    }
    return ArtworkPlace(scale, left, top)
}

/** The artwork, a little darkened and fading out where the text starts. */
internal fun stripPixels(
    artwork: IntArray,
    width: Int,
    height: Int,
    place: ArtworkPlace,
    spec: PlayArtSpec,
): IntArray {
    val outWidth = spec.pixelWidth
    val outHeight = spec.pixelHeight
    val fadeFrom = max(spec.labelStart - 44f, 50f)
    val fadeTo = spec.labelStart + ArtworkOverlap - 2f
    val out = IntArray(outWidth * outHeight)
    for (x in 0 until outWidth) {
        val atX = (x + 0.5f) / spec.scale
        val fromStart = if (spec.rtl) spec.width - atX else atX
        val t = ((fromStart - fadeFrom) / (fadeTo - fadeFrom)).coerceIn(0f, 1f)
        val alpha = ((1f - t * t * (3f - 2f * t)) * 255f).roundToInt()
        if (alpha == 0) continue
        val fromX = (place.left + atX) / place.scale - 0.5f
        for (y in 0 until outHeight) {
            val fromY = (place.top + (y + 0.5f) / spec.scale) / place.scale - 0.5f
            val pixel = packed(
                artwork.sample(width, height, fromX, fromY, shift = 16) * 0.88f + 1.2f,
                artwork.sample(width, height, fromX, fromY, shift = 8) * 0.88f + 1.3f,
                artwork.sample(width, height, fromX, fromY, shift = 0) * 0.88f + 2.2f,
            )
            out[y * outWidth + x] = (pixel and 0xFFFFFF) or (alpha shl 24)
        }
    }
    return out
}

/** The part of the lens in which it bends what is behind it, in dp, and how far at most. */
private const val PlayLensRim = 17f
private const val PlayLensBend = 24f
private const val PlayLensDispersion = 0.10f

/** The brightness the lens is darkened to, for the white mark on it. */
private const val PlayLensBrightness = 0.36f

/** What the lens makes of the [artwork] behind it; the corners around it are not to be seen. */
internal fun playLensPixels(
    artwork: IntArray,
    width: Int,
    height: Int,
    place: ArtworkPlace,
    spec: PlayArtSpec,
): IntArray {
    val size = spec.lensPixels
    val radius = spec.lensSize / 2f
    val middleX = place.left + spec.lensX
    val middleY = place.top + spec.height / 2f
    val red = FloatArray(size * size)
    val green = FloatArray(size * size)
    val blue = FloatArray(size * size)
    var brightness = 0.0
    var seen = 0
    for (y in 0 until size) {
        val fromMiddleY = (y + 0.5f) / spec.scale - radius
        for (x in 0 until size) {
            val fromMiddleX = (x + 0.5f) / spec.scale - radius
            val distance = hypot(fromMiddleX, fromMiddleY)
            val slope = (1f - (radius - distance) / PlayLensRim).coerceIn(0f, 1f)
            val bent = PlayLensBend * (1f - sqrt(1f - slope * slope)) / max(distance, 0.01f)
            fun channel(shift: Int, amount: Float): Float = artwork.sample(
                width = width,
                height = height,
                x = (middleX + fromMiddleX * (1f - bent * amount)) / place.scale - 0.5f,
                y = (middleY + fromMiddleY * (1f - bent * amount)) / place.scale - 0.5f,
                shift = shift,
            )
            val index = y * size + x
            red[index] = channel(16, 1f - PlayLensDispersion)
            green[index] = channel(8, 1f)
            blue[index] = channel(0, 1f + PlayLensDispersion)
            if (distance < radius) {
                brightness += red[index] * 0.299f + green[index] * 0.587f + blue[index] * 0.114f
                seen++
            }
        }
    }
    val average = (brightness / seen.coerceAtLeast(1) / 255.0).toFloat().coerceAtLeast(0.01f)
    val tint = (1f - PlayLensBrightness / average).coerceIn(0.08f, 0.66f)
    return IntArray(size * size) { index ->
        packed(
            red[index] * (1f - tint) + 10f * tint,
            green[index] * (1f - tint) + 12f * tint,
            blue[index] * (1f - tint) + 20f * tint,
        )
    }
}

/** How far the artwork has faded in: there at once if it was made before the panel was. */
@Composable
internal fun playArtShown(art: PlayArt?): State<Float> = animateFloatAsState(
    targetValue = if (art != null) 1f else 0f,
    animationSpec = NuvioMotion.standard(),
    label = "detail_play_artwork",
)

/** The artwork at the start of the panel. [shown], how much of it there is, is read only where it is drawn. */
@Composable
internal fun PlayArtworkStrip(art: PlayArt, shown: () -> Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .width(art.spec.width.dp)
            .fillMaxHeight()
            .graphicsLayer {
                alpha = shown()
                // A single picture, which needs no buffer of its own to be faded.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .drawBehind { drawFilling(art.strip) },
    )
}

private fun DrawScope.drawFilling(image: ImageBitmap) {
    drawImage(image = image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
}

/** Light caught by the edge of the lens. */
private val PlayLensEdge = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.72f),
    0.40f to Color.White.copy(alpha = 0.20f),
    0.65f to Color.White.copy(alpha = 0.14f),
    1f to Color.White.copy(alpha = 0.50f),
)

/** Light lying on the upper part of the lens. */
private val PlayLensSheen = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.22f),
    0.45f to Color.White.copy(alpha = 0f),
)

/** The play mark on its lens, with how much was watched around it. In the accent alone without [art]. */
@Composable
internal fun PlayLens(
    art: PlayArt?,
    /** How far [art] has faded in, read only where it is drawn. */
    artShown: () -> Float,
    enabled: Boolean,
    progress: Float?,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val colors = MaterialTheme.nuvio.colors
    val accent = colors.accent
    val watched = animateFloatAsState(
        targetValue = progress?.coerceIn(0f, 1f) ?: 0f,
        animationSpec = NuvioMotion.emphasized(),
        label = "detail_play_progress",
    )
    Box(
        modifier = modifier
            .size(PlayRingSize)
            .then(
                if (progress == null) {
                    Modifier
                } else {
                    Modifier.drawBehind {
                        val stroke = Stroke(width = PlayRingWidth.toPx(), cap = StrokeCap.Round)
                        val inset = stroke.width / 2f
                        val arcSize = Size(size.width - stroke.width, size.height - stroke.width)
                        drawArc(
                            color = Color.White.copy(alpha = 0.28f),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = stroke,
                        )
                        drawArc(
                            color = accent,
                            startAngle = -90f,
                            sweepAngle = 360f * watched.value,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = stroke,
                        )
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(PlayLensSize)
                .clip(CircleShape)
                .then(
                    if (enabled) {
                        Modifier.background(accentFadeBrush())
                    } else {
                        Modifier.background(colorScheme.onSurface.copy(alpha = 0.10f))
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (art != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = artShown() }
                        .drawBehind {
                            drawFilling(art.lens)
                            if (enabled) drawRect(accent.copy(alpha = LensAccent))
                            drawRect(PlayLensSheen)
                        }
                        .border(width = 1.dp, brush = PlayLensEdge, shape = CircleShape),
                )
            }
            Icon(
                painter = appIconPainter(AppIconResource.PlayerPlay),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = when {
                    !enabled -> colorScheme.onSurface.copy(alpha = 0.38f)
                    art != null -> Color.White
                    else -> colors.onAccent
                },
            )
        }
    }
}

/** From the panel's edge to the box of a [PlayLens]. */
internal val PlayLensStart = (PlayPanelHeight - PlayRingSize) / 2
