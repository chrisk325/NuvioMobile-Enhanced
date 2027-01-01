package com.nuvio.app.core.ui.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio

/** Everything the settings say about the bar's glass, as the engine takes it. */
private fun navigationBarLook(
    shape: Shape,
    glowStrength: Float,
    settings: LiquidGlassEffectSettings,
    style: LiquidGlassStyle,
    containerColor: Color,
): GlassLook = GlassLook(
    shape = shape,
    blurRadius = settings.blurRadiusDp.dp,
    colors = if (style.vibrancy) GlassColors.Vibrant else GlassColors.Plain,
    tint = containerColor,
    bendDepth = settings.refractionHeightDp.dp,
    bend = settings.refractionAmountDp.dp,
    bendsPastMiddle = true,
    domed = settings.depthEffect,
    prism = settings.chromaticAberration,
    light = if (style.edgeHighlight) 1f else 0f,
    rim = glowStrength,
    shadow = if (style.shadow) 1f else 0f,
)

/**
 * The navigation bar's glass in Nuvio's pill geometry: richer colours, background blur, refraction along its edge and
 * a theme-aware tint. [settings] holds the numbers (already filtered by the material), [style] the
 * vibrancy/highlight/shadow flags. Nuvio's existing JellyMotion and glow remain responsible for navigation interaction.
 *
 * [liquidShape] replaces the capsule when the bar has a detached circle; it is read in the layer and draw phases only,
 * so animating it never recomposes the bar. [capture] is given the bar as it is without its bend, for the lens of the
 * selected tab to lie over: both show the same blurred surroundings, which are blurred once for the two of them.
 */
@Composable
internal fun LiquidGlassFrostedBar(
    backdrop: GlassBackdrop,
    modifier: Modifier,
    glowStrength: Float,
    settings: LiquidGlassEffectSettings = LiquidGlassEffectDefaults.floatingBar,
    style: LiquidGlassStyle = LiquidGlassStyle.Default,
    liquidShape: () -> LiquidBarShape? = { null },
    capture: NuvioBackdrop? = null,
) {
    val safeSettings = settings.sanitized(
        LiquidGlassEffectDefaults.floatingBar,
        LiquidGlassEffectDefaults.floatingBarLimits,
    )
    // Nuvio owns its palette independently from Android/iOS system appearance.
    // Tint the glass with the active Nuvio surface, not the device's light/dark setting.
    val containerColor = MaterialTheme.nuvio.colors.surface.copy(alpha = safeSettings.tintOpacity)
    val cornerShape = RoundedCornerShape(effectiveLiquidGlassCornerRadiusPercent(safeSettings.cornerRadiusPercent))
    val currentLiquidShape by rememberUpdatedState(liquidShape)
    val look = remember(cornerShape, glowStrength, safeSettings, style, containerColor) {
        {
            navigationBarLook(
                shape = currentLiquidShape() ?: cornerShape,
                glowStrength = glowStrength,
                settings = safeSettings,
                style = style,
                containerColor = containerColor,
            )
        }
    }
    Box(modifier.glassPane(backdrop = backdrop, look = look, capture = capture))
}

/**
 * The lens over the selected tab. The frosted capsule stays behind it; Nuvio continues to own the tab icons and labels.
 */
@Composable
internal fun LiquidGlassSelectionSurface(
    backdrop: GlassBackdrop,
    pressProgress: () -> Float,
    shape: () -> Shape,
    modifier: Modifier = Modifier,
    settings: LiquidGlassEffectSettings = LiquidGlassEffectDefaults.selectionLens,
    layerBlock: GraphicsLayerScope.() -> Unit = {},
    /** How much larger than it is [layerBlock] shows the lens. */
    zoom: () -> ScaleFactor = { ScaleFactor(1f, 1f) },
) {
    val safeSettings = settings.sanitized(
        LiquidGlassEffectDefaults.selectionLens,
        LiquidGlassEffectDefaults.selectionLensLimits,
    )
    // Match the floating glass surface: tint comes from Nuvio's active palette, not system appearance.
    val containerColor = MaterialTheme.nuvio.colors.surface.copy(alpha = safeSettings.tintOpacity)
    val currentPress by rememberUpdatedState(pressProgress)
    val currentShape by rememberUpdatedState(shape)
    val look = remember(safeSettings, containerColor) {
        {
            val progress = currentPress().coerceIn(0f, 1f)
            // None at all while nothing is pressed.
            val visible = if (progress > 0.002f) progress else 0f
            GlassLook(
                shape = currentShape(),
                blurRadius = safeSettings.blurRadiusDp.dp,
                // A press takes the tint away, and leaves the glass a little darker.
                tint = Color.Black.copy(alpha = 0.03f * progress)
                    .compositeOver(containerColor.copy(alpha = containerColor.alpha * (1f - progress))),
                // Keep the configured lens active at rest so the settings controls have an
                // immediate visible effect; a press still drives the light and the shadows.
                bendDepth = safeSettings.refractionHeightDp.dp,
                bend = safeSettings.refractionAmountDp.dp,
                bendsPastMiddle = true,
                domed = safeSettings.depthEffect,
                prism = safeSettings.chromaticAberration,
                light = visible,
                shadow = visible,
                innerShadow = visible,
            )
        }
    }
    Box(
        modifier
            .graphicsLayer(layerBlock)
            .glassPane(backdrop = backdrop, look = look, zoom = zoom),
    )
}

/**
 * Refract only the optional tab-icon source. Keep this pass separate from the primary lens so the
 * selected-lens blur affects the screen/bar backdrop, not the icon glyphs that should remain legible.
 * Like the selected-tab lens, this uses the same moving graphics-layer transform; unlike the
 * primary lens it draws no tint, blur, light, or shadow over the icon content.
 */
@Composable
internal fun LiquidGlassIconRefractionSurface(
    backdrop: GlassBackdrop,
    shape: () -> Shape,
    modifier: Modifier = Modifier,
    settings: LiquidGlassEffectSettings = LiquidGlassEffectDefaults.selectionLens,
    layerBlock: GraphicsLayerScope.() -> Unit = {},
    /** How much larger than it is [layerBlock] shows the lens. */
    zoom: () -> ScaleFactor = { ScaleFactor(1f, 1f) },
) {
    val safeSettings = settings.sanitized(
        LiquidGlassEffectDefaults.selectionLens,
        LiquidGlassEffectDefaults.selectionLensLimits,
    )
    val currentShape by rememberUpdatedState(shape)
    val look = remember(safeSettings) {
        {
            GlassLook(
                shape = currentShape(),
                bendDepth = safeSettings.refractionHeightDp.dp,
                bend = safeSettings.refractionAmountDp.dp,
                bendsPastMiddle = true,
                domed = safeSettings.depthEffect,
                prism = safeSettings.chromaticAberration,
            )
        }
    }
    Box(
        modifier
            .graphicsLayer(layerBlock)
            .glassPane(backdrop = backdrop, look = look, zoom = zoom),
    )
}

internal val GlassSurfaceColor = Color(0xFF1C1C1E)

/**
 * A dark fill and a thin top-lit edge: the navigation pill without any backdrop (SOLID material,
 * glass turned off app-wide, or no RenderEffect). The glass version is [LiquidGlassFrostedBar].
 */
@Composable
internal fun SolidGlassBar(
    modifier: Modifier,
    edgeHighlight: Boolean = true,
    liquidShape: () -> LiquidBarShape? = { null },
) {
    Box(
        modifier
            .drawWithCache {
                val fill = GlassSurfaceColor.copy(alpha = 0.82f)
                val capsule = Outline.Rounded(
                    RoundRect(0f, 0f, size.width, size.height, CornerRadius(size.height / 2)),
                )
                val capsulePath = Path().apply { addOutline(capsule) }
                onDrawBehind {
                    val path = liquidShape()?.silhouette(size, this)?.path ?: capsulePath
                    drawPath(path, fill)
                    if (edgeHighlight) clipPath(path) { drawGlassRim(Outline.Generic(path), 1f) }
                }
            },
    )
}
