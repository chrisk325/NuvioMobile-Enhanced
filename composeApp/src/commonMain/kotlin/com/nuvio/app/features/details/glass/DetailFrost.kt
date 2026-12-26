package com.nuvio.app.features.details.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.glass.NuvioBackdrop
import com.nuvio.app.core.ui.glass.hiddenBackdropSource
import com.nuvio.app.core.ui.prepareArtworkBackdrop
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * The page's frosted glass. Blurring what is behind each pane anew for every frame is more than a phone
 * can do for a page full of them, so the artwork is blurred once, and every pane shows its part of that.
 */

/** Blurred only enough to tell the glass from the artwork behind it, which is still made out through it. */
private val pageFrost = Frost(size = 800, blurDivisor = 200, cached = 8)

/** Behind the text on a card, so a little softer. */
private val stillFrost = Frost(size = 160, blurDivisor = 45, cached = 80)

/** How large artwork is loaded and how much of that is blurred away, with the last ones made. */
private class Frost(val size: Int, val blurDivisor: Int, private val cached: Int) {
    private val images = linkedMapOf<String, ImageBitmap>()

    operator fun get(url: String?): ImageBitmap? = url?.let { images[it] }

    operator fun set(url: String, image: ImageBitmap) {
        images[url] = image
        if (images.size > cached) images.remove(images.keys.first())
    }
}

/** The artwork a page and its glass are laid over, lightly blurred. Null until it is there. */
@Composable
internal fun rememberPageArtwork(url: String?, enabled: Boolean = true): ImageBitmap? =
    rememberFrosted(url, pageFrost, enabled)

@Composable
private fun rememberFrosted(url: String?, frost: Frost, enabled: Boolean = true): ImageBitmap? {
    val context = LocalPlatformContext.current
    var image by remember(url) { mutableStateOf(frost[url]) }
    LaunchedEffect(url, enabled, context) {
        if (!enabled || url.isNullOrBlank() || image != null) return@LaunchedEffect
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(frost.size)
            .precision(Precision.EXACT)
            .build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
            ?: return@LaunchedEffect
        val frosted = withContext(Dispatchers.Default) {
            runCatching { prepareArtworkBackdrop(result.image, frost.blurDivisor) }.getOrNull()
        } ?: return@LaunchedEffect
        frost[url] = frosted
        image = frosted
    }
    return image
}

/** What the page's glass shows, laid out as the page's own background but never seen itself. */
@Composable
internal fun DetailFrostSource(
    backdrop: NuvioBackdrop,
    artwork: ImageBitmap?,
    background: Color = MaterialTheme.colorScheme.background,
    /** What else is behind the glass, over the artwork. */
    content: @Composable () -> Unit = {},
) {
    Box(modifier = Modifier.fillMaxSize().hiddenBackdropSource(backdrop)) {
        DetailArtworkBackdrop(image = artwork, background = background)
        content()
    }
}

/** Where the hero's picture is right now, told by the picture for the glass over it to show the same. */
@Stable
internal class HeroArtworkFrame {
    /** -1 shows the picture's left edge, 1 its right edge. */
    var panBias by mutableStateOf<State<Float>?>(null)

    /** How far the picture has faded in. */
    var reveal by mutableStateOf<State<Float>?>(null)
}

/**
 * The hero's picture for the glass below the hero: only the part that reaches there, as the panels
 * scroll together with it and never lie over more.
 */
@Composable
internal fun HeroFrost(
    artwork: ImageBitmap?,
    frame: HeroArtworkFrame,
    heroHeightPx: () -> Int,
    scrollOffsetPx: () -> Float = { 0f },
    stretchPx: () -> Float = { 0f },
    /** The picture is gone then; the glass has the page's artwork to show. */
    trailerShown: Boolean = false,
) {
    if (artwork == null) return
    val shown = animateFloatAsState(
        targetValue = if (trailerShown) 0f else 1f,
        animationSpec = NuvioMotion.standard(),
        label = "detail_hero_frost",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(HeroArtworkOverlap)
            .graphicsLayer {
                translationY = heroHeightPx() + stretchPx().coerceAtLeast(0f) - scrollOffsetPx()
                alpha = if (heroHeightPx() > 0) shown.value * (frame.reveal?.value ?: 0f) else 0f
                compositingStrategy = CompositingStrategy.Offscreen
                clip = true
            }
            .drawBehind {
                drawHeroFrost(
                    artwork = artwork,
                    heroHeight = heroHeightPx().toFloat(),
                    stretch = stretchPx().coerceAtLeast(0f),
                    scrollOffset = scrollOffsetPx(),
                    panBias = frame.panBias?.value ?: 0f,
                )
            },
    )
}

/** Lays [artwork] out exactly as the hero's own picture, seen from the hero's lower edge on. */
private fun DrawScope.drawHeroFrost(
    artwork: ImageBitmap,
    heroHeight: Float,
    stretch: Float,
    scrollOffset: Float,
    panBias: Float,
) {
    if (heroHeight <= 0f || size.minDimension <= 0f) return
    val top = heroHeight + stretch
    val pictureHeight = heroHeight + size.height
    val stretchedHeight = pictureHeight + stretch
    val zoom = stretchedHeight / pictureHeight
    val fit = maxOf(size.width / artwork.width, pictureHeight / artwork.height)
    val panOverflow = (pictureHeight * artwork.width / artwork.height - size.width).coerceAtLeast(0f)
    val pictureScale = fit * HERO_PICTURE_SCALE * zoom
    val centerX = size.width / 2f - zoom * panBias * panOverflow / 2f
    val centerY = zoom * (pictureHeight / 2f + scrollOffset * HERO_PARALLAX) - top
    withTransform({
        translate(left = centerX - artwork.width * pictureScale / 2f, top = centerY - artwork.height * pictureScale / 2f)
        scale(scaleX = pictureScale, scaleY = pictureScale, pivot = Offset.Zero)
    }) {
        drawImage(image = artwork, colorFilter = VividArtwork)
    }
    drawRect(Color.Black.copy(alpha = HERO_LOWER_SHADE))
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = HeroFadeStops,
            startY = stretchedHeight * HERO_FADE_START - top,
            endY = size.height,
        ),
        blendMode = BlendMode.DstIn,
    )
}

/** An episode's still as frosted glass, fading in over what is drawn before once it is there. */
@Composable
internal fun Modifier.episodeFrost(imageUrl: String?): Modifier {
    val frosted = rememberFrosted(imageUrl, stillFrost)
    val alpha = animateFloatAsState(
        targetValue = if (frosted != null) 1f else 0f,
        animationSpec = NuvioMotion.standard(),
        label = "detail_episode_frost",
    )
    if (frosted == null) return this
    return drawBehind { drawFrost(frosted, alpha.value) }
}

private fun DrawScope.drawFrost(image: ImageBitmap, alpha: Float) {
    if (alpha <= 0f || size.minDimension <= 0f) return
    val scale = maxOf(size.width / image.width, size.height / image.height)
    val width = (size.width / scale).roundToInt().coerceIn(1, image.width)
    val height = (size.height / scale).roundToInt().coerceIn(1, image.height)
    drawImage(
        image = image,
        // From the lower part of the still, which is what the pane lies over.
        srcOffset = IntOffset((image.width - width) / 2, image.height - height),
        srcSize = IntSize(width, height),
        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        alpha = alpha,
        colorFilter = MilkyStill,
    )
}

/** Milky, as a still can be of any brightness right behind the text: less contrast, but more colour. */
private val MilkyStill: ColorFilter = run {
    val contrast = 0.48f
    val lift = 0.09f * 255f
    val values = ColorMatrix().apply { setToSaturation(1.5f) }.values
    for (row in 0..2) {
        for (column in 0..3) values[row * 5 + column] *= contrast
        values[row * 5 + 4] = lift
    }
    ColorFilter.colorMatrix(ColorMatrix(values))
}
