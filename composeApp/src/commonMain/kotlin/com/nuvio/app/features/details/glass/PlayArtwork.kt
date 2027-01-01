package com.nuvio.app.features.details.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.LocalPlatformContext
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.glass.blurBackdropPixels
import com.nuvio.app.core.ui.imageBitmapOf
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * The artwork across the play panel, with the pill that plays and the toggle of the actions as liquid glass on it.
 * All of it is worked out once, off the main thread, into three pictures, so that nothing is blurred or drawn anew
 * as the page scrolls or as the actions slide in.
 */

internal val PlayPanelHeight = 74.dp

internal val PlayPillHeight = 54.dp

/** The room around the pill, the same on all sides. */
internal val PlayPillInset = (PlayPanelHeight - PlayPillHeight) / 2

internal val PlayPillMinWidth = 140.dp

internal val PlayToggleSize = 46.dp

internal val PlayToggleInset = (PlayPanelHeight - PlayToggleSize) / 2

/** What the panel's pictures are made for, in dp. */
internal data class PlayArtSpec(
    val width: Int,
    val height: Int,
    val pillWidth: Int,
    val pillHeight: Int,
    /** Null for a panel without a toggle. */
    val toggleSize: Int?,
    /** Pixels to a dp. */
    val scale: Float,
    val rtl: Boolean,
) {
    val pixelWidth: Int get() = (width * scale).roundToInt()
    val pixelHeight: Int get() = (height * scale).roundToInt()

    private val pillInset: Int get() = (height - pillHeight) / 2
    private val toggleInset: Int get() = toggleSize?.let { (height - it) / 2 } ?: 0

    /** From the left. */
    val pillLeft: Int get() = if (rtl) width - pillInset - pillWidth else pillInset
    val toggleLeft: Int get() = if (rtl) toggleInset else width - toggleInset - (toggleSize ?: 0)

    /** The part of the panel, from its start, in which the artwork is seen through no glass. */
    val clearFrom: Int get() = pillInset + pillWidth
    val clearTo: Int get() = width - (toggleSize?.let { it + toggleInset } ?: pillInset)
}

/** The pictures the panel can show, the best one first. */
internal data class PlayArtSource(
    /** Of the episode that would be played. */
    val still: String? = null,
    val backdrop: String? = null,
    /** Whether the still is only to be made out as a blur, for not giving the episode away. */
    val stillHidden: Boolean = false,
)

internal class PlayArt(
    val source: PlayArtSource,
    val spec: PlayArtSpec,
    val artwork: ImageBitmap,
    val pill: ImageBitmap,
    val toggle: ImageBitmap?,
)

/** The last one of each title, for a page to have it from the start. Only touched on the main thread. */
private object PlayArtCache {
    private const val Size = 6
    private val arts = linkedMapOf<String, PlayArt>()

    operator fun get(titleId: String): PlayArt? = arts[titleId]

    operator fun set(titleId: String, art: PlayArt) {
        arts.remove(titleId)
        arts[titleId] = art
        if (arts.size > Size) arts.remove(arts.keys.first())
    }
}

/** What a play panel shows: its pictures, or while they fade in, those before them too. */
@Stable
internal class PlayArtState(initial: PlayArt?) {
    var art by mutableStateOf(initial)
        private set
    private var previous by mutableStateOf<PlayArt?>(null)
    private val fade = Animatable(1f)

    suspend fun show(next: PlayArt) {
        fade.snapTo(0f)
        previous = art
        art = next
    }

    suspend fun fadeIn() {
        if (fade.value < 1f) fade.animateTo(1f, NuvioMotion.emphasized())
        previous = null
    }

    /** Draws one of the pictures over all of what is drawn on. */
    fun DrawScope.drawArt(picture: (PlayArt) -> ImageBitmap?) {
        val shown = fade.value
        if (shown < 1f) previous?.let(picture)?.let { drawFilling(it, alpha = 1f) }
        art?.let(picture)?.let { drawFilling(it, alpha = shown) }
    }

    private fun DrawScope.drawFilling(image: ImageBitmap, alpha: Float) {
        drawImage(
            image = image,
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            alpha = alpha,
        )
    }
}

/** The pictures for the panel of the title with [titleId]. What was there before stays until they are made. */
@Composable
internal fun rememberPlayArt(
    titleId: String,
    source: PlayArtSource,
    width: Dp,
    pillWidth: Dp,
    hasToggle: Boolean,
    /** Whether they may be made now, or only taken if they were made already. */
    enabled: Boolean,
): PlayArtState {
    val context = LocalPlatformContext.current
    val density = LocalDensity.current.density
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val spec = remember(width, pillWidth, hasToggle, density, rtl) {
        PlayArtSpec(
            width = width.value.roundToInt(),
            height = PlayPanelHeight.value.roundToInt(),
            pillWidth = pillWidth.value.roundToInt(),
            pillHeight = PlayPillHeight.value.roundToInt(),
            toggleSize = if (hasToggle) PlayToggleSize.value.roundToInt() else null,
            scale = min(density, 2.5f),
            rtl = rtl,
        )
    }
    val state = remember(titleId) { PlayArtState(PlayArtCache[titleId]) }
    LaunchedEffect(state, source, spec, enabled, context) {
        val current = state.art
        if (!enabled || current != null && current.source == source && current.spec == spec) return@LaunchedEffect
        for (url in listOf(source.still, source.backdrop)) {
            if (url.isNullOrBlank()) continue
            val picture = loadSharpArtwork(context, url) ?: continue
            val hidden = source.stillHidden && url == source.still
            val made = withContext(Dispatchers.Default) {
                runCatching { playArt(picture, source, spec, hidden) }.getOrNull()
            } ?: continue
            PlayArtCache[titleId] = made
            state.show(made)
            break
        }
    }
    LaunchedEffect(state, state.art) { state.fadeIn() }
    return state
}

/** What the panel of the title with [titleId] showed last, for a place where nothing is to be made for it. */
@Composable
internal fun rememberShownPlayArt(titleId: String): PlayArtState =
    remember(titleId) { PlayArtState(PlayArtCache[titleId]) }

private fun playArt(picture: ImageBitmap, source: PlayArtSource, spec: PlayArtSpec, hidden: Boolean): PlayArt {
    val width = picture.width
    val height = picture.height
    val pixels = IntArray(width * height)
    picture.readPixels(pixels)
    if (hidden) blurBackdropPixels(pixels, width, height, blurDivisor = 22)
    val place = artworkPlace(pixels, width, height, spec)
    val artwork = panelPixels(pixels, width, height, place, spec)
    softenForGlass(pixels, width, height, place.scale)

    fun glass(left: Int, glassWidth: Int, glassHeight: Int, rim: Int): ImageBitmap {
        val lens = StillLens(
            still = "",
            cardWidth = (width * place.scale).roundToInt(),
            cardHeight = (height * place.scale).roundToInt(),
            left = (place.left + left).roundToInt(),
            top = (place.top + (spec.height - glassHeight) / 2f).roundToInt(),
            width = glassWidth,
            height = glassHeight,
            radius = glassHeight / 2,
            rim = rim,
        )
        return imageBitmapOf(lensPixels(pixels, width, height, lens), glassWidth, glassHeight)
            .also { it.prepareToDraw() }
    }
    return PlayArt(
        source = source,
        spec = spec,
        artwork = imageBitmapOf(artwork, spec.pixelWidth, spec.pixelHeight).also { it.prepareToDraw() },
        pill = glass(spec.pillLeft, spec.pillWidth, spec.pillHeight, rim = 18),
        toggle = spec.toggleSize?.let { glass(spec.toggleLeft, it, it, rim = 14) },
    )
}

/** How far the glass blurs, in dp. */
private const val GlassBlur = 3.5f

/** From here on up, highlights are held back, which white text could not be read on. */
private const val GlassHighlight = 140

internal fun softenForGlass(pixels: IntArray, width: Int, height: Int, scale: Float) {
    val radius = (GlassBlur / scale).coerceAtLeast(2f)
    blurBackdropPixels(pixels, width, height, blurDivisor = (min(width, height) / radius).roundToInt().coerceAtLeast(1))
    fun held(channel: Int): Int =
        if (channel <= GlassHighlight) channel else GlassHighlight + (channel - GlassHighlight) * 2 / 5
    for (index in pixels.indices) {
        val pixel = pixels[index]
        pixels[index] = (255 shl 24) or
            (held((pixel ushr 16) and 255) shl 16) or
            (held((pixel ushr 8) and 255) shl 8) or
            held(pixel and 255)
    }
}

/** How large the artwork is, in dp to a pixel, and which of its places is the panel's top left, in dp. */
internal data class ArtworkPlace(val scale: Float, val left: Float, val top: Float)

/** Cells the artwork is looked through in, from side to side. */
private const val FocusColumns = 48
private const val FocusStepsX = 24
private const val FocusStepsY = 12

/**
 * The part of the artwork worth showing. Only a slip of it is seen clearly, between the pill and the toggle, and
 * that is to be a face rather than a wall: what has the colours of skin counts the most, and detail for artwork without.
 */
internal fun artworkPlace(pixels: IntArray, width: Int, height: Int, spec: PlayArtSpec): ArtworkPlace {
    // Larger than the panel, for there to be a choice.
    val scale = max(spec.height * 1.5f / height, spec.width * 1.25f / width)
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

    val seenFrom = spec.clearFrom.toFloat()
    val seenTo = max(spec.clearTo.toFloat(), seenFrom)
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

/** The part of the artwork behind the panel, a little darkened. */
internal fun panelPixels(
    artwork: IntArray,
    width: Int,
    height: Int,
    place: ArtworkPlace,
    spec: PlayArtSpec,
): IntArray {
    val outWidth = spec.pixelWidth
    val outHeight = spec.pixelHeight
    val out = IntArray(outWidth * outHeight)
    for (y in 0 until outHeight) {
        val fromY = (place.top + (y + 0.5f) / spec.scale) / place.scale - 0.5f
        for (x in 0 until outWidth) {
            val fromX = (place.left + (x + 0.5f) / spec.scale) / place.scale - 0.5f
            out[y * outWidth + x] = packed(
                artwork.sample(width, height, fromX, fromY, shift = 16) * PanelBrightness,
                artwork.sample(width, height, fromX, fromY, shift = 8) * PanelBrightness,
                artwork.sample(width, height, fromX, fromY, shift = 0) * PanelBrightness,
            )
        }
    }
    return out
}

private const val PanelBrightness = 0.9f

/** Light caught by the edge of the glass. */
private val PlayGlassEdge = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.66f),
    0.36f to Color.White.copy(alpha = 0.22f),
    0.66f to Color.White.copy(alpha = 0.16f),
    1f to Color.White.copy(alpha = 0.46f),
)

/** Light lying on the upper part of the glass. */
private val PlayGlassSheen = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.16f),
    0.50f to Color.White.copy(alpha = 0f),
)

/** Under the artwork and what is on it: smoked for white text where the artwork is faint or missing. */
internal val PlayPanelSmoke = Color(0xFF0E0F16).copy(alpha = 0.30f)

/** The glass where there is no artwork behind it, or none yet. */
private val PlayGlassClear = Color.White.copy(alpha = 0.13f)

/** The artwork across the panel. [shown], how much of it there is, is read only where it is drawn. */
@Composable
internal fun PlayArtwork(state: PlayArtState, shown: () -> Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .graphicsLayer {
                alpha = shown()
                // Pictures only, which need no buffer of their own to be faded.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .drawBehind {
                with(state) { drawArt { it.artwork } }
            },
    )
}

/**
 * Liquid glass over the panel's artwork, with [picture] as what is seen through it. It is as long as it is laid out
 * to be, and with [closed] at 1 only the circle at its start is left; that is read only where it is drawn.
 */
internal fun Modifier.playGlass(
    state: PlayArtState,
    closed: () -> Float = { 0f },
    picture: (PlayArt) -> ImageBitmap?,
): Modifier = this
    .graphicsLayer {
        clip = true
        shape = PlayPillShape(closed())
    }
    .drawWithContent {
        drawRect(PlayGlassClear)
        with(state) { drawArt(picture) }
        drawRect(PlayGlassSheen)
        drawContent()
        val line = 1.dp.toPx()
        val width = pillWidth(size, closed())
        val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
        drawRoundRect(
            brush = PlayGlassEdge,
            topLeft = Offset(left + line / 2f, line / 2f),
            size = Size(width - line, size.height - line),
            cornerRadius = CornerRadius((size.height - line) / 2f),
            style = Stroke(line),
        )
    }

private fun pillWidth(size: Size, closed: Float): Float =
    size.width + (min(size.height, size.width) - size.width) * closed

/** A pill that is drawn together towards its start. */
private data class PlayPillShape(val closed: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val width = pillWidth(size, closed)
        val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
        return Outline.Rounded(
            RoundRect(
                left = left,
                top = 0f,
                right = left + width,
                bottom = size.height,
                cornerRadius = CornerRadius(size.height / 2f),
            ),
        )
    }
}
