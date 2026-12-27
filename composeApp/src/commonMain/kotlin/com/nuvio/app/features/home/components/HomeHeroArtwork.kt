package com.nuvio.app.features.home.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/** Slow to leave and slower to arrive: these transitions change the whole picture. */
internal val HeroStyledTransitionEasing: Easing = CubicBezierEasing(0.6f, 0f, 0.2f, 1f)
internal const val HERO_STYLED_TRANSITION_MS = 1_150

private const val HeroSoftBlurDivisor = 40
private const val HeroDeepBlurDivisor = 14

/** Where the sharp artwork gives way to its soft copy: from about the title down, not over the picture above. */
private const val HeroSharpFadeFrom = 0.56f
private const val HeroSharpFadeTo = 0.86f
private val HeroSharpMask = heroRamp(from = HeroSharpFadeFrom, to = HeroSharpFadeTo, startAlpha = 1f, endAlpha = 0f)

internal val HeroGalleryCardShape = RoundedCornerShape(26.dp)
private val HeroGalleryMask = heroRamp(from = 0.56f, to = 0.97f, startAlpha = 1f, endAlpha = 0f)
private val HeroGalleryEdge = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.38f), Color.White.copy(alpha = 0.14f)),
)

private val HeroExpandStartRadius = 10.dp
private val HeroExpandBulgeRadius = 22.dp

/** 0 at 0 and 1 at 1, level at both ends. */
internal fun heroEase(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * t * (t * (t * 6f - 15f) + 10f)
}

/**
 * Artwork that is brought in and out of focus with blurred copies of itself. The copies are blurred
 * once when they load, so a change of focus only fades layers and never blurs anything mid-frame.
 */
@Composable
internal fun HeroFocusArtwork(
    artworkUrl: String?,
    contentDescription: String?,
    imageLoader: ImageLoader,
    alignment: Alignment,
    /** 0 in focus, 1 out of it. */
    defocus: () -> Float,
    /** How far the lower part of the artwork has gone soft: 0 leaves it sharp down to the edge. */
    softBottom: () -> Float,
    onSuccess: (AsyncImagePainter.State.Success) -> Unit,
    onError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val soft = rememberArtworkBackdrop(
        imageUrl = artworkUrl,
        imageLoader = imageLoader,
        blurDivisor = HeroSoftBlurDivisor,
    )
    val deep = rememberArtworkBackdrop(
        imageUrl = artworkUrl,
        imageLoader = imageLoader,
        blurDivisor = HeroDeepBlurDivisor,
    )
    Box(modifier = modifier) {
        if (soft != null) {
            Image(
                bitmap = soft,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                alignment = alignment,
                contentScale = ContentScale.Crop,
            )
        }
        AsyncImage(
            model = artworkUrl,
            contentDescription = contentDescription,
            imageLoader = imageLoader,
            modifier = Modifier
                .fillMaxSize()
                .then(if (soft != null) Modifier.heroSharpLayer(defocus, softBottom) else Modifier),
            alignment = alignment,
            contentScale = ContentScale.Crop,
            onSuccess = onSuccess,
            onError = { onError() },
        )
        if (deep != null) {
            Image(
                bitmap = deep,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = heroEase((defocus() - 0.35f) / 0.65f) },
                alignment = alignment,
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/** Fades the sharp picture out over its soft copy: from the bottom up at rest, all of it out of focus. */
private fun Modifier.heroSharpLayer(
    defocus: () -> Float,
    softBottom: () -> Float,
): Modifier = graphicsLayer {
    alpha = 1f - heroEase(defocus() / 0.5f)
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithContent {
    drawContent()
    val strength = softBottom()
    if (strength >= 1f) {
        drawRect(HeroSharpMask, blendMode = BlendMode.DstIn)
    } else if (strength > 0f) {
        drawRect(
            heroRamp(from = HeroSharpFadeFrom, to = HeroSharpFadeTo, startAlpha = 1f, endAlpha = 1f - strength),
            blendMode = BlendMode.DstIn,
        )
    }
}

/**
 * The opacity of a full-width layer [distance] pages away. The layer in front hands over only once
 * both are out of focus, so the two pictures are never seen on top of each other.
 */
internal fun heroFocusLayerAlpha(distance: Float, isFront: Boolean): Float = when {
    isFront -> 1f - 0.5f * heroEase((distance - 0.18f) / 0.32f)
    distance < 1f -> 1f
    else -> 0f
}

/** The size of the poster in the Gallery hero, and how far below the top of the hero it starts. */
internal data class HeroGalleryLayout(
    val top: Dp,
    val width: Dp,
    val height: Dp,
)

internal fun heroGalleryLayout(
    maxWidth: Dp,
    heroHeight: Dp,
    statusBarHeight: Dp,
): HeroGalleryLayout {
    val top = statusBarHeight + 12.dp
    val height = (heroHeight * 0.67f - top).coerceAtLeast(160.dp)
    return HeroGalleryLayout(
        top = top,
        width = minOf(maxWidth * 0.69f, height * 0.72f),
        height = height,
    )
}

/** A poster in the Gallery hero, [offset] pages to the right of the middle one. */
internal fun Modifier.heroGalleryPlacement(
    spacing: Dp,
    offset: () -> Float,
    visibility: () -> Float = { 1f },
): Modifier = graphicsLayer {
    val shift = offset()
    val side = shift.coerceIn(-1f, 1f)
    val distance = if (side < 0f) -side else side
    alpha = if (shift > -1.6f && shift < 1.6f) visibility() else 0f
    translationX = shift * spacing.toPx()
    translationY = distance * 14.dp.toPx()
    rotationY = side * -16f
    scaleX = 1f - 0.14f * distance
    scaleY = scaleX
    cameraDistance = 14f
}

/** Rounds a poster and dissolves its lower part, so that it has no bottom edge. */
internal fun Modifier.heroGalleryCard(): Modifier = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithContent {
    drawContent()
    drawRect(HeroGalleryMask, blendMode = BlendMode.DstIn)
}
    .clip(HeroGalleryCardShape)
    .border(1.dp, HeroGalleryEdge, HeroGalleryCardShape)

/** The change of page under way: [progress] of the way from [page] to the one after it. */
internal class HeroPageTransition(val page: Int, val progress: Float)

/** Read page by page: a page number is too large to add a fraction to. */
internal fun heroPageTransition(currentPage: Int, offsetFraction: Float): HeroPageTransition =
    if (offsetFraction >= 0f) {
        HeroPageTransition(currentPage, offsetFraction)
    } else {
        HeroPageTransition(currentPage - 1, 1f + offsetFraction)
    }

internal fun PagerState.heroTransition(): HeroPageTransition =
    heroPageTransition(currentPage, currentPageOffsetFraction)

/** How far [page] has grown from its thumbnail into the hero: 0 is still a thumbnail, 1 fills the hero. */
internal fun PagerState.heroGrowth(page: Int): Float {
    val transition = heroTransition()
    return when {
        page <= transition.page -> 1f
        page == transition.page + 1 -> transition.progress
        else -> 0f
    }
}

/** In the Up Next hero the next page grows over the one before it, which leaves once it is covered. */
internal fun PagerState.heroGrowLayerAlpha(page: Int): Float {
    val transition = heroTransition()
    return when (page) {
        transition.page -> 1f - heroEase((transition.progress - 0.6f) / 0.4f)
        transition.page + 1 -> if (transition.progress > 0f) 1f else 0f
        else -> 0f
    }
}

/** How far a growing layer has taken on the soft lower part of the full hero. */
internal fun heroGrowthMelt(growth: Float): Float = heroEase((growth - 0.25f) / 0.75f)

/** Shows the hero within [thumbnail], growing until it fills its own bounds. */
internal fun Modifier.heroGrowFrom(
    thumbnail: Rect,
    growth: () -> Float,
): Modifier = drawWithContent {
    val progress = growth()
    if (progress >= 1f) {
        drawContent()
        return@drawWithContent
    }
    val full = Rect(Offset.Zero, size)
    if (progress <= 0f || full.isEmpty || thumbnail.isEmpty) return@drawWithContent
    val frame = lerp(thumbnail, full, progress)
    val radius = HeroExpandStartRadius.toPx() * (1f - progress) +
        HeroExpandBulgeRadius.toPx() * sin(progress * PI.toFloat())
    val cover = max(frame.width / size.width, frame.height / size.height)
    val outline = Path().apply { addRoundRect(RoundRect(frame, CornerRadius(radius))) }
    clipPath(outline) {
        withTransform({
            translate(
                left = frame.center.x - size.width * cover / 2f,
                top = frame.center.y - size.height * cover / 2f,
            )
            scale(scaleX = cover, scaleY = cover, pivot = Offset.Zero)
        }) {
            this@drawWithContent.drawContent()
        }
    }
}
