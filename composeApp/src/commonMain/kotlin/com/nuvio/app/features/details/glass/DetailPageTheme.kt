package com.nuvio.app.features.details.glass

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.ContentScale
import com.kyant.backdrop.Backdrop
import com.nuvio.app.core.ui.ArtworkTint
import com.nuvio.app.core.ui.LocalNuvioThemeTokens
import com.nuvio.app.core.ui.LocalThemePalette
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.rememberArtworkTint
import com.nuvio.app.core.ui.themePalette
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What everything on a title's page shares. Its accent is taken from the title's artwork, and the greys that
 * are made for a near-black page are off-white, to be readable on light glass.
 */
@Composable
internal fun DetailPageTheme(
    artworkUrl: String?,
    glassBackdrop: Backdrop?,
    /** Whether the accent may be read from the artwork now, or only taken if it is known already. */
    sampleArtwork: Boolean = true,
    /** Null where the title is only previewed, and nothing on its page can be opened or held yet. */
    titleLinks: DetailTitleLinks? = null,
    /** Whether the page lies over its blurred artwork, which is [artwork] once it is there. */
    blursArtwork: Boolean = false,
    /** Told the artwork's accent, null while there is none, for what lies outside of the page. */
    onAccentChange: (Color?) -> Unit = {},
    artwork: ImageBitmap? = null,
    onHoldItem: ((DetailHoldTarget) -> Unit)? = null,
    onHoldPanel: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val tint = rememberArtworkTint(artworkUrl, enabled = sampleArtwork && !blursArtwork)
    var prominent by remember(artworkUrl) { mutableStateOf(prominentColors[artworkUrl]) }
    LaunchedEffect(artworkUrl, artwork) {
        if (artwork == null || prominent != null) return@LaunchedEffect
        prominent = withContext(Dispatchers.Default) { runCatching { artwork.prominentColor() }.getOrNull() }
            ?.also { color -> artworkUrl?.let { keepProminentColor(it, color) } }
    }
    val accent = remember(tint, prominent, blursArtwork) {
        val palette = (tint as? ArtworkTint.Tinted)?.palette
        when {
            blursArtwork -> prominent?.let(::artworkAccent)
            palette != null -> artworkAccent(palette.primary) ?: artworkAccent(palette.secondary)
            else -> null
        }
    }
    LaunchedEffect(accent) { onAccentChange(accent) }
    val tokens = MaterialTheme.nuvio
    val scheme = MaterialTheme.colorScheme
    val palette = MaterialTheme.themePalette
    // Dark on a light accent and white on a dark one.
    val onAccent = if (accent == null || accent.luminance() > 0.32f) Color(0xFF111111) else Color.White
    val pageTokens = remember(tokens, accent) {
        val colors = tokens.colors.copy(
            textSecondary = Color.White.copy(alpha = 0.86f),
            textMuted = Color.White.copy(alpha = 0.72f),
        )
        tokens.copy(
            colors = if (accent == null) {
                colors
            } else {
                colors.copy(
                    accent = accent,
                    accentStrong = accent,
                    onAccent = onAccent,
                    playerTimelineFill = accent,
                )
            },
        )
    }
    val pageScheme = remember(scheme, accent) {
        val readable = scheme.copy(onSurfaceVariant = Color.White.copy(alpha = 0.80f))
        if (accent == null) {
            readable
        } else {
            readable.copy(primary = accent, onPrimary = onAccent, secondary = accent, onSecondary = onAccent)
        }
    }
    val pagePalette = remember(palette, accent) {
        if (accent == null) {
            palette
        } else {
            palette.copy(
                secondary = accent,
                secondaryVariant = accent,
                accentGradient = listOf(accent),
                onSecondary = onAccent,
                onSecondaryVariant = onAccent,
                focusRing = accent,
            )
        }
    }
    CompositionLocalProvider(
        LocalLiquidGlassBackdrop provides glassBackdrop,
        LocalNuvioThemeTokens provides pageTokens,
        LocalThemePalette provides pagePalette,
        LocalDetailTitleLinks provides titleLinks,
        LocalDetailHoldMenu provides onHoldItem,
        LocalDetailPanelHold provides onHoldPanel,
    ) {
        MaterialTheme(
            colorScheme = pageScheme,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes,
            content = content,
        )
    }
}

/** Known already when a title is opened again or from its card, for its page not to change colour then. */
private val prominentColors = linkedMapOf<String?, Color>()

private fun keepProminentColor(url: String, color: Color) {
    prominentColors[url] = color
    if (prominentColors.size > 200) prominentColors.remove(prominentColors.keys.first())
}

/** The title's blurred artwork behind its page, made as dark as the text over it needs. */
@Composable
internal fun DetailArtworkBackdrop(
    image: ImageBitmap?,
    modifier: Modifier = Modifier,
    background: Color = MaterialTheme.colorScheme.background,
    /** Blurring greys colours out; this brings them back. */
    colorFilter: ColorFilter = VividArtwork,
) {
    // Read here rather than by the page, which would be recomposed for every step of its animation.
    val scrim = rememberArtworkScrimAlpha(image)
    Box(modifier.fillMaxSize().background(background)) {
        Crossfade(
            targetState = image,
            animationSpec = NuvioMotion.emphasized(),
            label = "detail_artwork_backdrop",
        ) { bitmap ->
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    colorFilter = colorFilter,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Box(Modifier.fillMaxSize().background(background.copy(alpha = scrim)))
    }
}

/**
 * How dark the blurred artwork behind a page is made: as little as possible, as the glass over it is
 * meant to be light, but more the brighter the artwork is, for the white text on it to be readable.
 */
@Composable
private fun rememberArtworkScrimAlpha(image: ImageBitmap?): Float {
    var target by remember { mutableFloatStateOf(MinArtworkScrim) }
    LaunchedEffect(image) {
        if (image == null) return@LaunchedEffect
        target = withContext(Dispatchers.Default) {
            runCatching { artworkScrimAlpha(image.brightLuminance()) }.getOrDefault(MinArtworkScrim)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = target,
        animationSpec = NuvioMotion.emphasized(),
        label = "detail_artwork_scrim",
    )
    return alpha
}

private val VividArtwork = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.35f) })

private const val MinArtworkScrim = 0.16f

private const val MaxArtworkScrim = 0.52f

/** The luminance artwork may have behind light glass with white text on it. */
private const val ReadableLuminance = 0.155f

/** The scrim that brings artwork with parts as bright as [luminance] down to where text is readable. */
internal fun artworkScrimAlpha(luminance: Float): Float {
    if (luminance <= ReadableLuminance) return MinArtworkScrim
    return (1f - (ReadableLuminance / luminance).pow(1f / 2.2f)).coerceIn(MinArtworkScrim, MaxArtworkScrim)
}

/**
 * The colour there is most of in the picture, greys aside: of all hues the one whose pixels add up to
 * the most colour. Null for a picture without any.
 */
internal fun ImageBitmap.prominentColor(): Color? {
    val pixels = toPixelMap()
    val step = (minOf(width, height) / 48).coerceAtLeast(1)
    val weights = FloatArray(HueBins)
    val sums = Array(HueBins) { FloatArray(3) }
    for (y in 0 until height step step) {
        for (x in 0 until width step step) {
            val color = pixels[x, y]
            val max = maxOf(color.red, color.green, color.blue)
            val chroma = max - minOf(color.red, color.green, color.blue)
            if (chroma < 0.08f) continue
            val sextant = when (max) {
                color.red -> ((color.green - color.blue) / chroma + 6f) % 6f
                color.green -> (color.blue - color.red) / chroma + 2f
                else -> (color.red - color.green) / chroma + 4f
            }
            val bin = (sextant / 6f * HueBins).toInt().coerceIn(0, HueBins - 1)
            // Squared, for a small bright patch to count as much as a large dull one.
            val weight = chroma * chroma
            weights[bin] += weight
            sums[bin][0] += color.red * weight
            sums[bin][1] += color.green * weight
            sums[bin][2] += color.blue * weight
        }
    }
    // Neighbours count too: a hue may lie on the border of two bins.
    val best = (0 until HueBins).maxBy { bin ->
        weights[bin] + 0.5f * (weights[(bin + 1) % HueBins] + weights[(bin + HueBins - 1) % HueBins])
    }
    val weight = weights[best]
    if (weight <= 0f) return null
    return Color(sums[best][0] / weight, sums[best][1] / weight, sums[best][2] / weight)
}

private const val HueBins = 18

private const val MinAccentLuminance = 0.36f

/** The luminance only a tenth of the picture is brighter than. */
private fun ImageBitmap.brightLuminance(): Float {
    val pixels = toPixelMap()
    val step = (minOf(width, height) / 24).coerceAtLeast(1)
    val samples = buildList {
        for (y in 0 until height step step) {
            for (x in 0 until width step step) add(pixels[x, y].luminance())
        }
    }.sorted()
    return samples[(samples.size * 9 / 10).coerceAtMost(samples.lastIndex)]
}

/**
 * [color] made vivid and light enough to be an accent on glass, keeping its hue. Null for a grey,
 * which has no hue to take: the app's own accent is used for such artwork.
 */
internal fun artworkAccent(color: Color): Color? {
    val max = maxOf(color.red, color.green, color.blue)
    val min = minOf(color.red, color.green, color.blue)
    val chroma = max - min
    val lightness = (max + min) / 2f
    if (chroma < 0.02f) return null
    val saturation = chroma / (1f - kotlin.math.abs(2f * lightness - 1f)).coerceAtLeast(0.001f)
    if (saturation < 0.16f) return null
    val sector = when (max) {
        color.red -> ((color.green - color.blue) / chroma + 6f) % 6f
        color.green -> (color.blue - color.red) / chroma + 2f
        else -> (color.red - color.green) / chroma + 4f
    }
    val hue = (sector * 60f).coerceIn(0f, 360f)
    val vivid = saturation.coerceIn(0.78f, 0.96f)
    // Only as light as the hue needs to stand out on the glass: a yellow is long before a blue.
    var accentLightness = lightness.coerceIn(0.58f, 0.66f)
    var accent = Color.hsl(hue, vivid, accentLightness)
    while (accent.luminance() < MinAccentLuminance && accentLightness < 0.80f) {
        accentLightness += 0.02f
        accent = Color.hsl(hue, vivid, accentLightness.coerceAtMost(0.80f))
    }
    return accent
}
