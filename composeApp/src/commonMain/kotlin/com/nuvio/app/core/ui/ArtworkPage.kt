package com.nuvio.app.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import com.nuvio.app.isIos
import com.nuvio.app.core.ui.background.LocalAppBackgroundActive
import com.nuvio.app.core.ui.background.appBackgroundCover
import com.nuvio.app.core.ui.background.withTextShadow
import com.nuvio.app.core.ui.glass.NuvioBackdrop
import com.nuvio.app.core.ui.glass.backdropSlice
import com.nuvio.app.core.ui.glass.hiddenBackdropSource
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.liquidGlassBlur
import com.nuvio.app.core.ui.glass.liquidGlassButton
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
    /** Blurred for good, so that nothing on the page has to blur it again. See [SoftArtworkPage]. */
    val soft: Boolean = false,
    /** The page's background as it shows, blurred, where covers can take their part of it from there. */
    val blurred: NuvioBackdrop? = null,
)

/** Whether the page fades between artworks that were blurred once, instead of blurring the fade. */
private val FadesBlurredArtwork: Boolean = !isIos && isLiquidGlassAvailable()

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
    /** Told the artwork the page has come to show. */
    onArtworkShown: (String) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val backdrop = rememberNuvioBackdrop()
    val loaded = rememberCyclingArtwork(artworkUrls, isScrolling, onArtworkShown)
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
    val blurredPage = rememberNuvioBackdrop().takeIf { FadesBlurredArtwork }
    val page = remember(backdrop, showsArtwork, blurredPage) {
        ArtworkPageBackdrop(backdrop, showsArtwork, blurred = blurredPage)
    }

    Box(modifier = modifier.fillMaxSize()) {
        val background = MaterialTheme.colorScheme.background
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(
                    // With the blurred page over it, only the glass gets to show it.
                    if (blurredPage != null && showsArtwork) {
                        Modifier.hiddenBackdropSource(backdrop)
                    } else {
                        Modifier.nuvioBackdropSource(backdrop)
                    },
                )
                .background(background)
                .drawBehind {
                    val progress = fade.value
                    val next = shown
                    previous?.let { drawArtwork(it, if (next == null) 1f - progress else 1f) }
                    next?.let { drawArtwork(it, progress) }
                },
        )
        if (blurredPage != null) {
            if (showsArtwork) {
                Box(Modifier.matchParentSize().nuvioBackdropSource(blurredPage).background(background)) {
                    listOfNotNull(previous, shown).forEach { artwork ->
                        key(artwork) {
                            BlurredArtwork(
                                artwork = artwork,
                                background = background,
                                alpha = { if (artwork === shown) fade.value else 1f },
                            )
                        }
                    }
                }
            }
        } else if (showsArtwork) {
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

/**
 * One artwork of an [ArtworkPage], blurred over the whole page. Its blur is kept while [alpha] changes: a
 * fade between two of these looks the same as the blur of that fade, which would be made anew every frame.
 */
@Composable
private fun BoxScope.BlurredArtwork(artwork: TonedArtwork, background: Color, alpha: () -> Float) {
    val source = rememberNuvioBackdrop()
    Box(
        Modifier
            .matchParentSize()
            .hiddenBackdropSource(source)
            .background(background)
            .drawBehind { drawArtwork(artwork, 1f) },
    )
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer {
                this.alpha = alpha()
                // A single picture, so it needs no layer of its own to be faded as one.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .liquidGlassBlur(source, ArtworkPageBlur),
    )
}

private const val SoftArtworkBlurDivisor = 9
private const val SoftArtworkFadeMs = 450

/** Darker than an [ArtworkPage] may be, as this one is there for reading. */
private const val SoftArtworkMaxLuma = 0.28f

/**
 * A page over the colours of a single artwork, whose cards and controls are light glass. The artwork is
 * blurred once when it is loaded, so scrolling the page moves its content and draws nothing anew.
 */
@Composable
internal fun SoftArtworkPage(
    artworkUrl: String?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val backdrop = rememberNuvioBackdrop()
    val image = rememberArtworkBackdrop(imageUrl = artworkUrl, blurDivisor = SoftArtworkBlurDivisor)
    val artwork = remember(image) { image?.let { TonedArtwork(it, it.pageTone(SoftArtworkMaxLuma)) } }
    // Artwork that is known already is there from the first frame, as every settings page has its own.
    val fade = remember { Animatable(if (image != null) 1f else 0f) }
    LaunchedEffect(artwork != null) {
        if (artwork != null) fade.animateTo(1f, tween(SoftArtworkFadeMs))
    }

    val page = remember(backdrop, artwork != null) {
        ArtworkPageBackdrop(backdrop, showsArtwork = artwork != null, soft = true)
    }
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .nuvioBackdropSource(backdrop)
                .background(MaterialTheme.colorScheme.background)
                .drawBehind { artwork?.let { drawArtwork(it, fade.value) } },
        )
        CompositionLocalProvider(
            LocalArtworkPage provides page,
            LocalDynamicArtworkBackgroundActive provides true,
            // Clear panes have no colour that a colour for their text could be told from.
            LocalContentColor provides MaterialTheme.colorScheme.onSurface,
        ) {
            ArtworkReadableTheme(enabled = true, lightSurfaces = true, content = content)
        }
    }
}

/** A [SoftArtworkPage], or the plain page where the user has chosen a background image for the app. */
@Composable
internal fun GlassArtworkPage(
    artworkUrl: String?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (LocalAppBackgroundActive.current) {
        Box(modifier = modifier.fillMaxSize()) { content() }
    } else {
        SoftArtworkPage(artworkUrl = artworkUrl, modifier = modifier, content = content)
    }
}

/** Whether the surfaces of the page around are panes of light glass, as on a [SoftArtworkPage]. */
@Composable
internal fun isOnLightGlassPage(): Boolean = LocalArtworkPage.current?.soft == true

/** What the glass of a button on this page is made of: the page's artwork, if it is over any. */
@Composable
internal fun pageGlassBackdrop(): NuvioBackdrop? {
    val page = LocalArtworkPage.current
    if (page != null) return page.backdrop.takeIf { page.showsArtwork }
    return LocalLiquidGlassBackdrop.current as? NuvioBackdrop ?: LocalArtworkWashBackdrop.current
}

/** Secondary text and icons are greys made for a near-black page; over artwork they are off-white. */
@Composable
private fun ArtworkReadableTheme(
    enabled: Boolean,
    /** Whether fields, tracks and lines are made for light glass too, rather than for a near-black page. */
    lightSurfaces: Boolean = false,
    content: @Composable () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val scheme = MaterialTheme.colorScheme
    val readableTokens = remember(tokens, enabled, lightSurfaces) {
        if (enabled) {
            tokens.copy(
                colors = tokens.colors.copy(
                    textSecondary = Color.White.copy(alpha = if (lightSurfaces) 0.92f else 0.88f),
                    textMuted = Color.White.copy(alpha = if (lightSurfaces) 0.86f else 0.78f),
                    textDisabled = Color.White.copy(alpha = 0.55f),
                    borderSubtle = if (lightSurfaces) Color.White.copy(alpha = 0.14f) else tokens.colors.borderSubtle,
                    borderDefault = if (lightSurfaces) Color.White.copy(alpha = 0.24f) else tokens.colors.borderDefault,
                ),
            )
        } else {
            tokens
        }
    }
    val readableScheme = remember(scheme, enabled, lightSurfaces) {
        val readable = if (enabled) scheme.copy(onSurfaceVariant = Color.White.copy(alpha = 0.85f)) else scheme
        if (lightSurfaces) {
            readable.copy(
                surface = Color.White.copy(alpha = 0.10f),
                surfaceVariant = Color(0xFF7C828C),
                outline = Color.White.copy(alpha = 0.24f),
                outlineVariant = Color.White.copy(alpha = 0.16f),
            )
        } else {
            readable
        }
    }
    val typography = MaterialTheme.typography
    val readableTypography = remember(typography, lightSurfaces) {
        // Buttons keep theirs plain: their labels may be dark, on a light fill.
        if (lightSurfaces) typography.withTextShadow().copy(labelLarge = typography.labelLarge) else typography
    }
    CompositionLocalProvider(LocalNuvioThemeTokens provides readableTokens) {
        MaterialTheme(
            colorScheme = readableScheme,
            typography = readableTypography,
            shapes = MaterialTheme.shapes,
            content = content,
        )
    }
}

/** The blurred artwork to show now. The last one stays while the next loads or when one fails. */
@Composable
private fun rememberCyclingArtwork(
    urls: List<String>,
    isScrolling: () -> Boolean,
    onShown: (String) -> Unit,
): ImageBitmap? {
    var index by remember(urls) { mutableIntStateOf(0) }
    ScreenActivityEffect(urls, isScrolling) { screenActive ->
        if (!screenActive || urls.size < 2) return@ScreenActivityEffect
        while (true) {
            delay(ArtworkCycleMs)
            awaitPageSettled(isScrolling)
            index = (index + 1) % urls.size
        }
    }
    val url = urls.getOrNull(index)
    val image = rememberArtworkBackdrop(imageUrl = url)
    var held by remember { mutableStateOf(image) }
    val currentOnShown by rememberUpdatedState(onShown)
    LaunchedEffect(image, url, urls.isEmpty()) {
        if (image != null || urls.isEmpty()) held = image
        if (image != null && url != null) currentOnShown(url)
    }
    return held
}

private fun ImageBitmap.pageTone(maxLuma: Float = ArtworkMaxLuma): Color {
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
        luma > maxLuma -> Color.Black.copy(alpha = 1f - maxLuma / luma)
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
    if (page.soft) return backdropSlice(page.backdrop)
    if (page.blurred?.isReady == true) return backdropSlice(page.blurred)
    return backdropSlice(page.backdrop).liquidGlassBlur(page.backdrop, ArtworkPageBlur)
}

/**
 * The page's own background again, for a part of the page that is a backdrop of its own: glass over it
 * then has the artwork behind the content too. Outside a [SoftArtworkPage] it is plain [color].
 */
@Composable
internal fun Modifier.pageBackground(color: Color): Modifier =
    if (isOnLightGlassPage()) artworkPageCover(color) else background(color)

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
    if (shape is CornerBasedShape) {
        return liquidGlassButton(
            backdrop = page.backdrop,
            shape = shape,
            tint = tint,
            blurRadius = 10.dp,
            refractionAmount = 24.dp,
        )
    }
    return clip(shape).background(tint).border(1.dp, ArtworkGlassEdge, shape)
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
