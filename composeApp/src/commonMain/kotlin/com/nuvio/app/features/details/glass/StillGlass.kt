package com.nuvio.app.features.details.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.imageBitmapOf
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Liquid glass on an episode's still. The still never changes under it, so its blur, its refraction and its tint
 * are worked out once, off the main thread, into a small picture. Drawing the glass is drawing that picture: it
 * can be moved, clipped and faded for nothing, and it needs neither shaders nor render effects.
 */

/** A soft copy of an episode's still, and what tells it from those of others. */
internal class SoftStill(val key: String, val image: ImageBitmap)

/** Light caught by the rim, from the top left and the bottom right. */
private val StillGlassEdge = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.62f),
    0.32f to Color.White.copy(alpha = 0.18f),
    0.66f to Color.White.copy(alpha = 0.12f),
    1f to Color.White.copy(alpha = 0.44f),
)

/** In place of the glass until it is there. */
private val StillGlassFallback = Color(0xFF14161E).copy(alpha = 0.62f)

/**
 * A lens of glass over [still], for a direct child of a box of [cardSize] that the still fills. [stillShift] is how
 * far the still is moved within that box.
 */
internal fun Modifier.stillGlass(
    still: SoftStill?,
    cardSize: DpSize,
    shape: CornerBasedShape,
    radius: Dp,
    rim: Dp,
    stillShift: Dp = 0.dp,
): Modifier = clip(shape)
    .then(StillGlassElement(still, cardSize, radius, rim, stillShift))
    .border(width = 1.dp, brush = StillGlassEdge, shape = shape)

private data class StillGlassElement(
    val still: SoftStill?,
    val cardSize: DpSize,
    val radius: Dp,
    val rim: Dp,
    val stillShift: Dp,
) : ModifierNodeElement<StillGlassNode>() {
    override fun create() = StillGlassNode(this)

    override fun update(node: StillGlassNode) = node.change(this)

    override fun InspectorInfo.inspectableProperties() {
        name = "stillGlass"
    }
}

/** A lens' place, in dp: one of its pixels is one dp, which is plenty for something this soft. */
internal data class StillLens(
    val still: String,
    val cardWidth: Int,
    val cardHeight: Int,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val radius: Int,
    val rim: Int,
)

/** The last lenses made, about 100 KB for a card. Only touched on the main thread. */
private object StillLensCache {
    private const val Size = 120
    private val lenses = linkedMapOf<StillLens, ImageBitmap>()

    operator fun get(lens: StillLens): ImageBitmap? = lenses[lens]

    operator fun set(lens: StillLens, image: ImageBitmap) {
        lenses[lens] = image
        if (lenses.size > Size) lenses.remove(lenses.keys.first())
    }
}

private class StillGlassNode(
    private var element: StillGlassElement,
) : Modifier.Node(), DrawModifierNode, LayoutAwareModifierNode {
    private var coordinates: LayoutCoordinates? = null
    private var lens: StillLens? = null
    private var image: ImageBitmap? = null
    private var making: Job? = null
    private var fadingIn = false
    private val shown = Animatable(0f)

    fun change(next: StillGlassElement) {
        element = next
        refresh()
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        refresh()
    }

    override fun onDetach() {
        coordinates = null
        making = null
        lens = null
        image = null
    }

    private fun refresh() {
        val place = coordinates?.takeIf { it.isAttached } ?: return
        val still = element.still
        val next = if (still == null || place.size.width <= 0 || place.size.height <= 0) {
            null
        } else {
            with(requireDensity()) {
                val at = place.positionInParent()
                StillLens(
                    still = still.key,
                    cardWidth = element.cardSize.width.value.roundToInt(),
                    cardHeight = element.cardSize.height.value.roundToInt(),
                    left = (at.x.toDp() - element.stillShift).value.roundToInt(),
                    top = at.y.toDp().value.roundToInt(),
                    width = place.size.width.toDp().value.roundToInt().coerceAtLeast(1),
                    height = place.size.height.toDp().value.roundToInt().coerceAtLeast(1),
                    radius = element.radius.value.roundToInt(),
                    rim = element.rim.value.roundToInt(),
                )
            }
        }
        if (next == lens) return
        val sameStill = next != null && next.still == lens?.still
        lens = next
        making?.cancel()
        making = null
        fadingIn = false
        val ready = next?.let { StillLensCache[it] }
        // Another size of the same glass is stretched until it is made anew.
        if (ready != null || !sameStill) image = ready
        invalidateDraw()
        if (next == null || still == null || ready != null) return
        making = coroutineScope.launch {
            val made = withContext(Dispatchers.Default) {
                runCatching {
                    imageBitmapOf(lensPixels(still.image, next), next.width, next.height)
                        .also { it.prepareToDraw() }
                }.getOrNull()
            } ?: return@launch
            StillLensCache[next] = made
            if (image == null) {
                shown.snapTo(0f)
                fadingIn = true
            }
            image = made
            invalidateDraw()
            if (fadingIn) {
                shown.animateTo(1f, tween(StillGlassFadeMs))
                fadingIn = false
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val glass = image
        val alpha = if (glass == null) 0f else if (fadingIn) shown.value else 1f
        if (alpha < 1f) drawRect(StillGlassFallback)
        if (glass != null && alpha > 0f) {
            drawImage(
                image = glass,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                alpha = alpha,
            )
        }
        drawContent()
    }
}

private const val StillGlassFadeMs = 220

private fun lensPixels(still: ImageBitmap, lens: StillLens): IntArray {
    val pixels = IntArray(still.width * still.height)
    still.readPixels(pixels)
    return lensPixels(pixels, still.width, still.height, lens)
}

/** How strongly the edge bends what is behind it, in widths of the rim. */
private const val LensBend = 2.1f

/** How much further blue is bent than green, and red less. */
private const val LensDispersion = 0.12f
private const val LensSaturation = 1.45f

/** The brightness the glass is darkened to, on which white text can be read whatever the still is like. */
private const val LensBrightness = 0.36f

/** What a lens over a [still] that fills the card shows. */
internal fun lensPixels(still: IntArray, stillWidth: Int, stillHeight: Int, lens: StillLens): IntArray {
    val width = lens.width
    val height = lens.height
    val out = IntArray(width * height)
    val scale = max(lens.cardWidth / stillWidth.toFloat(), lens.cardHeight / stillHeight.toFloat())
    val radius = min(lens.radius.toFloat(), min(width, height) / 2f)
    val rim = min(lens.rim.toFloat(), min(width, height) / 2f).coerceAtLeast(1f)
    val bend = rim * LensBend
    val originX = stillWidth / 2f + (lens.left - lens.cardWidth / 2f) / scale
    val originY = stillHeight / 2f + (lens.top - lens.cardHeight / 2f) / scale
    var brightness = 0.0

    for (y in 0 until height) {
        val fromMiddleY = y + 0.5f - height / 2f
        val cornerY = abs(fromMiddleY) - (height / 2f - radius)
        for (x in 0 until width) {
            val fromMiddleX = x + 0.5f - width / 2f
            val cornerX = abs(fromMiddleX) - (width / 2f - radius)
            val outside = hypot(max(cornerX, 0f), max(cornerY, 0f))
            val depth = radius - outside - min(max(cornerX, cornerY), 0f)
            // Curved like the edge of a drop: steepest at the very rim and flat further in.
            val slope = (1f - depth / rim).coerceIn(0f, 1f)
            val bent = bend * (1f - sqrt(1f - slope * slope))
            var towardsX = 0f
            var towardsY = 0f
            if (bent > 0f) {
                if (cornerX > 0f && cornerY > 0f) {
                    towardsX = cornerX / outside * sign(fromMiddleX)
                    towardsY = cornerY / outside * sign(fromMiddleY)
                } else if (cornerX > cornerY) {
                    towardsX = sign(fromMiddleX)
                } else {
                    towardsY = sign(fromMiddleY)
                }
            }
            val pullX = towardsX * bent
            val pullY = towardsY * bent
            fun channel(shift: Int, amount: Float): Float = still.sample(
                width = stillWidth,
                height = stillHeight,
                x = originX + (x + 0.5f - pullX * amount) / scale - 0.5f,
                y = originY + (y + 0.5f - pullY * amount) / scale - 0.5f,
                shift = shift,
            )
            val red = channel(16, 1f - LensDispersion)
            val green = channel(8, 1f)
            val blue = channel(0, 1f + LensDispersion)
            val grey = red * 0.299f + green * 0.587f + blue * 0.114f
            brightness += grey
            out[y * width + x] = packed(
                grey + (red - grey) * LensSaturation,
                grey + (green - grey) * LensSaturation,
                grey + (blue - grey) * LensSaturation,
            )
        }
    }

    val average = (brightness / out.size / 255.0).toFloat().coerceAtLeast(0.01f)
    val tint = (1f - LensBrightness / average).coerceIn(0.38f, 0.66f)
    val left = 1f - tint
    for (index in out.indices) {
        val pixel = out[index]
        out[index] = packed(
            ((pixel ushr 16) and 255) * left + 10f * tint,
            ((pixel ushr 8) and 255) * left + 12f * tint,
            (pixel and 255) * left + 20f * tint,
        )
    }
    return out
}

internal fun packed(red: Float, green: Float, blue: Float): Int =
    (255 shl 24) or
        (red.roundToInt().coerceIn(0, 255) shl 16) or
        (green.roundToInt().coerceIn(0, 255) shl 8) or
        blue.roundToInt().coerceIn(0, 255)

/** One channel at a place between pixels; past an edge, what is at the edge. */
internal fun IntArray.sample(width: Int, height: Int, x: Float, y: Float, shift: Int): Float {
    val atX = x.coerceIn(0f, (width - 1).toFloat())
    val atY = y.coerceIn(0f, (height - 1).toFloat())
    val left = atX.toInt()
    val top = atY.toInt()
    val right = min(left + 1, width - 1)
    val bottom = min(top + 1, height - 1)
    val partX = atX - left
    val partY = atY - top
    fun at(column: Int, row: Int): Int = (this[row * width + column] ushr shift) and 255
    val upper = at(left, top) + (at(right, top) - at(left, top)) * partX
    val lower = at(left, bottom) + (at(right, bottom) - at(left, bottom)) * partX
    return upper + (lower - upper) * partY
}
