package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import com.nuvio.app.core.ui.glass.BakedGlassBackdrop
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.ambientLiquidGlass

internal val PlayerGlassTint = Color(0xFF101014).copy(alpha = 0.52f)

// ---------------------------------------------------------------------------------------------
// Player liquid glass: clear glass with a light blur over the live video.
// ---------------------------------------------------------------------------------------------

/** Light blur so the video stays readable through the glass. */
internal val PlayerGlassBlur: Dp = 6.dp

/** Near-clear: a faint white sheen instead of a dark fill. */
internal val PlayerGlassSurfaceTint = Color.White.copy(alpha = 0.05f)

/**
 * How strongly the blurred video copy is drawn inside the glass. Below 1 the live video shows through,
 * so the glass stays translucent (and never turns dark if a captured frame comes back black).
 */
internal const val PlayerGlassBackdropOpacity = 0.55f

/** Used when there is no live backdrop (Android < 12, protected/DRM video, glass turned off). */
internal val PlayerGlassFallback = Color.White.copy(alpha = 0.08f)

/** Hairline rim that sells the glass edge on top of Kyant's highlight. */
internal val PlayerGlassRim = Color.White.copy(alpha = 0.22f)

/** False when "Glass Backgrounds on Controls" is off: player buttons and pills draw no backing. */
internal val LocalPlayerControlGlassEnabled = staticCompositionLocalOf { true }

/**
 * The one glass recipe every player control uses: vibrancy, a light blur, lens refraction and edge highlight
 * over the video, from [rememberVideoFrameBackdrop]. Falls back to a translucent fill when that isn't available.
 */
@Composable
internal fun Modifier.playerLiquidGlass(
    shape: Shape,
    blurRadius: Dp = PlayerGlassBlur,
    refractionHeight: Dp = 8.dp,
    refractionAmount: Dp = 12.dp,
    tint: Color = PlayerGlassSurfaceTint,
    fallback: Color = PlayerGlassFallback,
    backdropOpacity: Float = PlayerGlassBackdropOpacity,
    rim: Boolean = true,
    // Panels (e.g. chapters) keep their glass when the control backings are turned off: their
    // text needs a backing to stay readable over the video.
    isControl: Boolean = true,
): Modifier {
    if (isControl && !LocalPlayerControlGlassEnabled.current) return this
    // Baked glass brings its own clip.
    val pane = if (LocalLiquidGlassBackdrop.current is BakedGlassBackdrop) this else clip(shape)
    val glass = pane.ambientLiquidGlass(
        shape = shape,
        tint = tint,
        fallback = fallback,
        blurRadius = blurRadius,
        refractionHeight = refractionHeight,
        refractionAmount = refractionAmount,
        withVibrancy = true,
        withHighlight = true,
        withShadow = false,
        backdropOpacity = backdropOpacity,
    )
    return if (rim) glass.border(0.75.dp, PlayerGlassRim, shape) else glass
}

/**
 * Glass over the playing video, null where it can't be read. The glass is a still picture that is renewed
 * only when the video behind it has come to look different.
 */
@Composable
internal expect fun rememberVideoFrameBackdrop(enabled: Boolean): BakedGlassBackdrop?

/**
 * Glass over the [still] that fills [boundsOnScreen] on the pause screen, drawn once for each still however
 * long that drifts. Null where the glass has to follow what is drawn behind it instead.
 */
@Composable
internal expect fun rememberSceneGlassBackdrop(
    still: String?,
    boundsOnScreen: Rect,
    imageLoader: ImageLoader,
): BakedGlassBackdrop?
