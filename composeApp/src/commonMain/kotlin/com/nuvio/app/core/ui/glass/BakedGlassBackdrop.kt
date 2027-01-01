package com.nuvio.app.core.ui.glass

import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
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
    /** Glass over this backdrop, its content clipped to the shape of [style]. */
    fun glass(style: BakedGlassStyle): Modifier
}
