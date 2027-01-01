package com.nuvio.app.core.ui.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import com.kyant.backdrop.Backdrop

/** How a pane of baked glass looks. Two equal ones draw the same, so composing it again redraws nothing. */
@Immutable
internal data class BakedGlassStyle(
    val shape: Shape,
    val tint: Color,
    /** Fills the pane until there is a picture to look through to. */
    val fallback: Color,
    val fallbackBrush: Brush?,
    val blurRadius: Dp,
    val refractionHeight: Dp,
    val refractionAmount: Dp,
    val highlight: Boolean,
    val backdropOpacity: Float,
)

/**
 * A backdrop whose vibrancy and blur are worked out once for each of its pictures and then shared by all the
 * glass over it. A pane only bends its part of that picture, in a single draw without a layer of its own,
 * where Kyant's glass blurs, bends and composites for every pane and every time anything in it changes.
 */
internal interface BakedGlassBackdrop : Backdrop, LiquidGlassBackdropHost {
    /**
     * Glass over this backdrop, its content clipped to the shape of [style]. With [still] it lies where that says,
     * and not where it is.
     */
    fun glass(style: BakedGlassStyle, still: StillBackdrop? = null): Modifier
}

/** A page's background, for the glass on it: [paint] draws all of it. The same [key] stands for the same picture. */
@Immutable
internal class GlassPainting(val key: Any, val paint: DrawScope.() -> Unit)

/**
 * Blurs what is painted on [source], of [size], once for all the glass over it, which until then is blurred pane by
 * pane. On its way from [previous] to [current] the glass is the two of them mixed by [progress], as the page is:
 * a blur of that mix is the same picture. Does nothing where glass isn't baked.
 */
@Composable
internal expect fun BakedPageGlass(
    source: NuvioBackdrop,
    size: IntSize,
    current: GlassPainting?,
    previous: GlassPainting?,
    blurRadius: Dp,
    progress: () -> Float,
)
