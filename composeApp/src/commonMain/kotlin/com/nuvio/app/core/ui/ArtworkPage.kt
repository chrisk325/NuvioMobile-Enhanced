package com.nuvio.app.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.background.appBackgroundCover
import com.nuvio.app.core.ui.glass.NuvioBackdrop
import com.nuvio.app.core.ui.glass.backdropSlice
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.liquidGlassBlur
import com.nuvio.app.core.ui.glass.liquidGlassSurface
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The [ArtworkPage] around the content: what its glass samples, and whether artwork is up yet. */
@Immutable
internal data class ArtworkPageBackdrop(
    val backdrop: NuvioBackdrop,
    val showsArtwork: Boolean,
)

internal val LocalArtworkPage = compositionLocalOf<ArtworkPageBackdrop?> { null }

/** The most titles whose artwork a page cycles through; few enough to all stay in the backdrop cache. */
internal const val ArtworkPageMaxTitles = 20

private const val ArtworkCycleMs = 9_000L
private const val ArtworkFadeMs = 1_600
private val ArtworkPageBlur = 40.dp

/** The brightness every artwork is brought to: light enough for glass, dark enough for white text. */
private const val ArtworkMinLuma = 0.26f
private const val ArtworkMaxLuma = 0.42f
private const val LumaSampleStep = 37

private val ArtworkGlassTint = Color.White.copy(alpha = 0.10f)
private val ArtworkGlassSelectedTint = Color.White.copy(alpha = 0.30f)
private val ArtworkGlassEdge = Color.White.copy(alpha = 0.18f)

/** A backdrop with the colour that evens out its brightness. */
private class TonedArtwork(val image: ImageBitmap, val tone: Color)

/**
 * A page over the blurred artwork of its own titles, fading from one of [artworkUrls] to the next.
 * Its controls draw liquid glass over that artwork with [artworkGlass].
 */
@Composable
internal fun ArtworkPage(
    artworkUrls: List<String>,
    modifier: Modifier = Modifier,
    /** Whether the content is scrolling; the page moves on to its next artwork only when it is not. */
    isScrolling: () -> Boolean = { false },
    content: @Composable () -> Unit,
) {
    val backdrop = rememberNuvioBackdrop()
    val loaded = rememberCyclingArtwork(artworkUrls, isScrolling)
    // Artwork that is still cached is there from the first frame, so returning to a page does not flash dark.
    var shown by remember { mutableStateOf(loaded?.let { image -> TonedArtwork(image, image.pageTone()) }) }
    var previous by remember { mutableStateOf<TonedArtwork?>(null) }
    val fade = remember { Animatable(1f) }

    LaunchedEffect(loaded) {
        if (loaded === shown?.image) return@LaunchedEffect
        val next = loaded?.let { image ->
            TonedArtwork(image, withContext(Dispatchers.Default) { image.pageTone() })
        }
        fade.snapTo(0f)
        previous = shown
        shown = next
        fade.animateTo(1f, tween(ArtworkFadeMs))
        previous = null
    }

    val showsArtwork = shown != null
    val page = remember(backdrop, showsArtwork) { ArtworkPageBackdrop(backdrop, showsArtwork) }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .nuvioBackdropSource(backdrop)
                .background(MaterialTheme.colorScheme.background)
                .drawBehind {
                    val progress = fade.value
                    val next = shown
                    previous?.let { drawArtwork(it, if (next == null) 1f - progress else 1f) }
                    next?.let { drawArtwork(it, progress) }
                },
        )
        if (showsArtwork) {
            Box(Modifier.matchParentSize().liquidGlassBlur(backdrop, ArtworkPageBlur))
        }
        CompositionLocalProvider(
            LocalArtworkPage provides page,
            // The artwork is the page's background, so its lists leave theirs out.
            LocalDynamicArtworkBackgroundActive provides true,
        ) {
            ArtworkReadableTheme(enabled = showsArtwork, content = content)
        }
    }
}

/** Secondary text and icons are greys made for a near-black page; over artwork they are off-white. */
@Composable
private fun ArtworkReadableTheme(enabled: Boolean, content: @Composable () -> Unit) {
    val tokens = MaterialTheme.nuvio
    val scheme = MaterialTheme.colorScheme
    val readableTokens = remember(tokens, enabled) {
        if (enabled) {
            tokens.copy(
                colors = tokens.colors.copy(
                    textSecondary = Color.White.copy(alpha = 0.88f),
                    textMuted = Color.White.copy(alpha = 0.78f),
                    textDisabled = Color.White.copy(alpha = 0.55f),
                ),
            )
        } else {
            tokens
        }
    }
    val readableScheme = remember(scheme, enabled) {
        if (enabled) scheme.copy(onSurfaceVariant = Color.White.copy(alpha = 0.85f)) else scheme
    }
    CompositionLocalProvider(LocalNuvioThemeTokens provides readableTokens) {
        MaterialTheme(
            colorScheme = readableScheme,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes,
            content = content,
        )
    }
}

/** The blurred artwork to show now. The last one stays while the next loads or when one fails. */
@Composable
private fun rememberCyclingArtwork(urls: List<String>, isScrolling: () -> Boolean): ImageBitmap? {
    var index by remember(urls) { mutableIntStateOf(0) }
    ScreenActivityEffect(urls, isScrolling) { screenActive ->
        if (!screenActive || urls.size < 2) return@ScreenActivityEffect
        while (true) {
            delay(ArtworkCycleMs)
            awaitPageSettled(isScrolling)
            index = (index + 1) % urls.size
        }
    }
    val image = rememberArtworkBackdrop(imageUrl = urls.getOrNull(index))
    var held by remember { mutableStateOf(image) }
    LaunchedEffect(image, urls.isEmpty()) {
        if (image != null || urls.isEmpty()) held = image
    }
    return held
}

private fun ImageBitmap.pageTone(): Color {
    val pixels = IntArray(width * height)
    readPixels(pixels)
    var sum = 0f
    var count = 0
    for (position in pixels.indices step LumaSampleStep) {
        val pixel = pixels[position]
        sum += 0.299f * ((pixel ushr 16) and 255) +
            0.587f * ((pixel ushr 8) and 255) +
            0.114f * (pixel and 255)
        count++
    }
    val luma = if (count == 0) 0f else sum / (count * 255f)
    return when {
        luma < ArtworkMinLuma -> Color.White.copy(alpha = (ArtworkMinLuma - luma) / (1f - luma))
        luma > ArtworkMaxLuma -> Color.Black.copy(alpha = 1f - ArtworkMaxLuma / luma)
        else -> Color.Transparent
    }
}

/** Fills the area with the middle of the artwork, then evens out its brightness. */
private fun DrawScope.drawArtwork(artwork: TonedArtwork, alpha: Float) {
    val image = artwork.image
    if (size.width <= 0f || size.height <= 0f) return
    val scale = max(size.width / image.width, size.height / image.height)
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
    drawRect(artwork.tone, alpha = alpha)
}

/**
 * Hides what scrolls beneath a pinned part of the page with the page's own background, artwork
 * included. Outside an [ArtworkPage], or before it has artwork, this is [appBackgroundCover].
 */
@Composable
internal fun Modifier.artworkPageCover(fallback: Color): Modifier {
    val page = LocalArtworkPage.current
    if (page == null || !page.showsArtwork || !page.backdrop.isReady) return appBackgroundCover(fallback)
    return backdropSlice(page.backdrop).liquidGlassBlur(page.backdrop, ArtworkPageBlur)
}

/** Softens the edge where a list scrolls out beneath the pinned controls above it. */
@Composable
internal fun ArtworkPageTopFade(height: Dp, modifier: Modifier = Modifier) {
    ArtworkPageFade(
        mask = remember { Brush.verticalGradient(listOf(Color.Black, Color.Transparent)) },
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    )
}

/** Covers what is beneath with the page's own background, as strongly as [mask] is opaque. */
@Composable
internal fun ArtworkPageFade(mask: Brush, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(brush = mask, blendMode = BlendMode.DstIn)
            }
            .artworkPageCover(Color.Transparent),
    )
}

/**
 * Kyant liquid glass over the artwork of the [ArtworkPage] around it, or plain [fallback] outside
 * one. Where the device or the user's settings rule liquid glass out, it is a light translucent
 * surface with a thin edge.
 */
@Composable
internal fun Modifier.artworkGlass(
    shape: Shape,
    fallback: Color,
    selected: Boolean = false,
): Modifier {
    val page = LocalArtworkPage.current ?: return clip(shape).background(fallback)
    val tint = if (selected) ArtworkGlassSelectedTint else ArtworkGlassTint
    val backdrop = page.backdrop.takeIf { it.isReady && isLiquidGlassSupported() }
    val glass = liquidGlassSurface(
        backdrop = backdrop,
        shape = shape,
        tint = tint,
        fallback = tint,
        blurRadius = 10.dp,
        refractionHeight = 12.dp,
        refractionAmount = 24.dp,
    )
    return if (backdrop == null) glass.border(1.dp, ArtworkGlassEdge, shape) else glass
}

/** A round liquid glass button for an icon. */
@Composable
internal fun ArtworkGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    size: Dp = 40.dp,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .size(size)
            .artworkGlass(shape = CircleShape, fallback = MaterialTheme.nuvio.colors.surface)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** One choice in a row of glass pills. The selected one is solid white, or brighter glass if not [solidSelection]. */
@Composable
internal fun ArtworkGlassPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    solidSelection: Boolean = true,
) {
    val tokens = MaterialTheme.nuvio
    val solid = selected && solidSelection
    Box(
        modifier = modifier
            .then(
                if (solid) {
                    Modifier.clip(CircleShape).background(Color.White)
                } else {
                    Modifier.artworkGlass(shape = CircleShape, fallback = tokens.colors.surface, selected = selected)
                },
            )
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s10),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (solid) Color.Black else tokens.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
