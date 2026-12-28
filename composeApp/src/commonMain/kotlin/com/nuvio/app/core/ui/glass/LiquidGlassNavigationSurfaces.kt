package com.nuvio.app.core.ui.glass

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateMeasurementForSubtree
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.nuvio.app.core.ui.nuvio

private val LiquidGlassBarEdgeBrush = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.27f), Color.White.copy(alpha = 0.02f)),
)

/**
 * Invalidate measurements below a stable Backdrop layer when its effective shape key changes.
 * For the floating bar, also use [KeyedLiquidGlassRadius] around the complete visible/capture
 * group: nested Backdrop layers can retain stale rounded geometry even after a local remeasure.
 */
internal fun Modifier.remeasureOnKeyChange(key: Int): Modifier =
    this then RemeasureOnKeyChangeElement(key)

/**
 * Recreate radius-dependent glass layers when their effective corner radius changes.
 *
 * Backdrop installs its clip shape into a measured graphics layer. Radius-only edits keep the
 * same layout constraints, so a subtree remeasure can leave that layer stale on some frames.
 * Key by the same rounded percent used by RoundedCornerShape: the visible surface and its
 * optional capture copy are rebuilt together only when their rendered geometry changes.
 */
@Composable
internal fun KeyedLiquidGlassRadius(
    cornerRadiusPercent: Float,
    content: @Composable () -> Unit,
) {
    key(effectiveLiquidGlassCornerRadiusPercent(cornerRadiusPercent)) {
        content()
    }
}

private class RemeasureOnKeyChangeElement(
    private val key: Int,
) : ModifierNodeElement<RemeasureOnKeyChangeNode>() {
    override fun create(): RemeasureOnKeyChangeNode = RemeasureOnKeyChangeNode(key)

    override fun update(node: RemeasureOnKeyChangeNode) {
        if (node.key != key) {
            node.key = key
            node.invalidateMeasurementForSubtree()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "remeasureOnKeyChange"
        properties["key"] = key
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is RemeasureOnKeyChangeElement && key == other.key)

    override fun hashCode(): Int = key
}

private class RemeasureOnKeyChangeNode(
    var key: Int,
) : LayoutModifierNode, Modifier.Node() {
    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.place(0, 0)
        }
    }
}

/**
 * The navigation bar's glass, adapted from Kyant0's LiquidBottomTabs to Nuvio's pill geometry:
 * vibrancy, background blur, capsule refraction and a theme-aware tint. [settings] holds the
 * numbers (already filtered by the material), [style] the vibrancy/highlight/shadow flags.
 * Nuvio's existing JellyMotion and glow remain responsible for navigation interaction.
 *
 * [liquidShape] replaces the capsule when the bar has a detached circle; it is read in the layer,
 * draw and effect phases only, so animating it never recomposes the bar.
 */
@Composable
internal fun LiquidGlassFrostedBar(
    backdrop: Backdrop,
    modifier: Modifier,
    glowStrength: Float,
    settings: LiquidGlassEffectSettings = LiquidGlassEffectDefaults.floatingBar,
    style: LiquidGlassStyle = LiquidGlassStyle.Default,
    includeRefraction: Boolean = true,
    liquidShape: () -> LiquidBarShape? = { null },
) {
    val safeSettings = settings.sanitized(
        LiquidGlassEffectDefaults.floatingBar,
        LiquidGlassEffectDefaults.floatingBarLimits,
    )
    // Nuvio owns its palette independently from Android/iOS system appearance.
    // Tint the glass with the active Nuvio surface, not the device's light/dark setting.
    val containerColor = MaterialTheme.nuvio.colors.surface.copy(alpha = safeSettings.tintOpacity)
    val cornerRadiusPercent = effectiveLiquidGlassCornerRadiusPercent(safeSettings.cornerRadiusPercent)
    val cornerShape = RoundedCornerShape(cornerRadiusPercent)

    Box(
        modifier
            // drawBackdrop caches its clip Shape in a measured graphics layer.
            // A radius edit does not change constraints, so refresh that layer immediately.
            .remeasureOnKeyChange(cornerRadiusPercent)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { liquidShape() ?: cornerShape },
                effects = {
                    if (style.vibrancy) vibrancy()
                    if (safeSettings.blurRadiusDp > 0f) {
                        blur(safeSettings.blurRadiusDp.dp.toPx())
                    }
                    val liquid = liquidShape()
                    if (includeRefraction && safeSettings.refractionHeightDp > 0f && safeSettings.refractionAmountDp > 0f) {
                        if (liquid != null) {
                            liquidBarLens(
                                shape = liquid,
                                refractionHeight = safeSettings.refractionHeightDp.dp.toPx(),
                                refractionAmount = safeSettings.refractionAmountDp.dp.toPx(),
                                depthEffect = safeSettings.depthEffect,
                                chromaticAberration = safeSettings.chromaticAberration,
                            )
                        } else {
                            lens(
                                refractionHeight = safeSettings.refractionHeightDp.dp.toPx(),
                                refractionAmount = safeSettings.refractionAmountDp.dp.toPx(),
                                depthEffect = safeSettings.depthEffect,
                                chromaticAberration = safeSettings.chromaticAberration,
                            )
                        }
                    } else if (includeRefraction && liquid != null) {
                        liquidBarMask(liquid)
                    }
                },
                highlight = if (style.edgeHighlight) {
                    { liquidShape()?.let(::liquidBarHighlight) ?: Highlight.Default }
                } else {
                    null
                },
                shadow = if (style.shadow) DefaultGlassShadow else null,
                // The optional layerBackdrop captures this rendered child separately, so tint and
                // rim are drawn with capsule geometry instead of relying on an outer clip.
                onDrawSurface = { drawBarTint(liquidShape(), cornerRadiusPercent, containerColor) },
                onDrawFront = { drawBarRim(liquidShape(), cornerRadiusPercent, glowStrength) },
            ),
    )
}

private fun DrawScope.drawBarTint(liquid: LiquidBarShape?, cornerRadiusPercent: Int, color: Color) {
    if (liquid != null) {
        drawPath(liquid.silhouette(size, this).path, color)
    } else {
        val cornerRadius = size.minDimension * (cornerRadiusPercent / 100f)
        drawRoundRect(color = color, cornerRadius = CornerRadius(cornerRadius))
    }
}

private fun DrawScope.drawBarRim(liquid: LiquidBarShape?, cornerRadiusPercent: Int, glowStrength: Float) {
    val width = 0.75.dp.toPx()
    if (liquid != null) {
        drawLiquidRim(liquid.silhouette(size, this).path, LiquidGlassBarEdgeBrush, width, glowStrength)
    } else {
        val cornerRadius = size.minDimension * (cornerRadiusPercent / 100f)
        drawRoundRect(
            brush = LiquidGlassBarEdgeBrush,
            topLeft = Offset(width / 2, width / 2),
            size = Size(size.width - width, size.height - width),
            cornerRadius = CornerRadius((cornerRadius - width / 2).coerceAtLeast(0f)),
            style = Stroke(width),
            alpha = glowStrength,
        )
    }
}

/**
 * [LiquidGlassFrostedBar] together with the copy of it, without its lens, that the lens of the selected tab
 * samples through [capture].
 *
 * Both show the same blurred surroundings. They are blurred here once and handed to both, as the blur is
 * most of what the bar costs in a frame of scrolling, and each of two bars would do its own.
 */
@Composable
internal fun BoxScope.CapturedLiquidGlassBar(
    backdrop: Backdrop,
    capture: LayerBackdrop,
    glowStrength: Float,
    settings: LiquidGlassEffectSettings,
    style: LiquidGlassStyle,
    liquidShape: () -> LiquidBarShape?,
) {
    val safeSettings = settings.sanitized(
        LiquidGlassEffectDefaults.floatingBar,
        LiquidGlassEffectDefaults.floatingBarLimits,
    )
    val containerColor = MaterialTheme.nuvio.colors.surface.copy(alpha = safeSettings.tintOpacity)
    val cornerRadiusPercent = effectiveLiquidGlassCornerRadiusPercent(safeSettings.cornerRadiusPercent)
    val cornerShape = RoundedCornerShape(cornerRadiusPercent)
    val blurred = rememberNuvioBackdrop()

    Box(Modifier.matchParentSize().hiddenBackdropSource(blurred)) {
        Box(
            Modifier
                .matchParentSize()
                .drawPlainBackdrop(
                    backdrop = backdrop,
                    shape = { RectangleShape },
                    effects = {
                        if (style.vibrancy) vibrancy()
                        if (safeSettings.blurRadiusDp > 0f) blur(safeSettings.blurRadiusDp.dp.toPx())
                    },
                ),
        )
    }
    LiquidGlassFrostedBar(
        backdrop = blurred,
        modifier = Modifier.matchParentSize(),
        glowStrength = glowStrength,
        settings = safeSettings.copy(blurRadiusDp = 0f),
        style = style.copy(vibrancy = false),
        liquidShape = liquidShape,
    )
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = 0f }
            .layerBackdrop(capture),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    if (!blurred.isReady) return@drawBehind
                    val liquid = liquidShape()
                    val outline = (liquid ?: cornerShape).createOutline(size, layoutDirection, this)
                    clipPath(Path().apply { addOutline(outline) }) {
                        drawLayer(blurred.graphicsLayer)
                        drawBarTint(liquid, cornerRadiusPercent, containerColor)
                        drawBarRim(liquid, cornerRadiusPercent, glowStrength)
                    }
                },
        )
        if (style.edgeHighlight) {
            // The highlight alone, on glass with nothing behind it. It keeps its picture while the page scrolls.
            Box(
                Modifier
                    .matchParentSize()
                    .remeasureOnKeyChange(cornerRadiusPercent)
                    .drawBackdrop(
                        backdrop = emptyBackdrop(),
                        shape = { liquidShape() ?: cornerShape },
                        effects = {},
                        highlight = { liquidShape()?.let(::liquidBarHighlight) ?: Highlight.Default },
                        shadow = null,
                    ),
            )
        }
    }
}

/**
 * Refractive selected-tab lens based on Kyant0's LiquidBottomTabs implementation.
 * The frosted capsule stays behind it; Nuvio continues to own the tab icons and labels.
 */
@Composable
internal fun LiquidGlassSelectionSurface(
    backdrop: Backdrop,
    pressProgress: () -> Float,
    shape: () -> Shape,
    modifier: Modifier = Modifier,
    settings: LiquidGlassEffectSettings = LiquidGlassEffectDefaults.selectionLens,
    layerBlock: GraphicsLayerScope.() -> Unit = {},
) {
    val safeSettings = settings.sanitized(
        LiquidGlassEffectDefaults.selectionLens,
        LiquidGlassEffectDefaults.selectionLensLimits,
    )
    // Match the floating glass surface: tint comes from Nuvio's active palette, not system appearance.
    val containerColor = MaterialTheme.nuvio.colors.surface.copy(alpha = safeSettings.tintOpacity)
    Box(
        modifier
            .remeasureOnKeyChange(effectiveLiquidGlassCornerRadiusPercent(safeSettings.cornerRadiusPercent))
            .drawBackdrop(
                backdrop = backdrop,
                shape = shape,
                effects = {
                    if (safeSettings.blurRadiusDp > 0f) {
                        blur(safeSettings.blurRadiusDp.dp.toPx())
                    }
                    if (safeSettings.refractionHeightDp > 0f && safeSettings.refractionAmountDp > 0f) {
                        // Keep the configured lens active at rest so the settings controls have an
                        // immediate visible effect; pressProgress still drives the animated highlights
                        // and shadows below.
                        lens(
                            refractionHeight = safeSettings.refractionHeightDp.dp.toPx(),
                            refractionAmount = safeSettings.refractionAmountDp.dp.toPx(),
                            depthEffect = safeSettings.depthEffect,
                            chromaticAberration = safeSettings.chromaticAberration,
                        )
                    }
                },
                layerBlock = layerBlock,
                // None at all while nothing is pressed: with no opacity they would still be blurred.
                highlight = {
                    visiblePress(pressProgress)?.let { Highlight.Default.copy(alpha = it) }
                },
                shadow = {
                    visiblePress(pressProgress)?.let { Shadow(alpha = it) }
                },
                innerShadow = {
                    visiblePress(pressProgress)?.let { InnerShadow(radius = 8f.dp * it, alpha = it) }
                },
                onDrawSurface = {
                    val progress = pressProgress().coerceIn(0f, 1f)
                    drawRect(
                        containerColor,
                        alpha = 1f - progress,
                    )
                    drawRect(Color.Black.copy(alpha = 0.03f * progress))
                },
            ),
    )
}

/**
 * Refract only the optional tab-icon source. Keep this pass separate from the primary lens so the
 * selected-lens blur affects the screen/bar backdrop, not the icon glyphs that should remain legible.
 * Like Kyant's selected-tab lens, this uses the same moving graphics-layer transform; unlike the
 * primary lens it draws no tint, blur, highlight, or shadow over the icon content.
 */
@Composable
internal fun LiquidGlassIconRefractionSurface(
    backdrop: Backdrop,
    shape: () -> Shape,
    modifier: Modifier = Modifier,
    settings: LiquidGlassEffectSettings = LiquidGlassEffectDefaults.selectionLens,
    layerBlock: GraphicsLayerScope.() -> Unit = {},
) {
    val safeSettings = settings.sanitized(
        LiquidGlassEffectDefaults.selectionLens,
        LiquidGlassEffectDefaults.selectionLensLimits,
    )
    Box(
        modifier
            .remeasureOnKeyChange(effectiveLiquidGlassCornerRadiusPercent(safeSettings.cornerRadiusPercent))
            .drawBackdrop(
                backdrop = backdrop,
                shape = shape,
                effects = {
                    if (safeSettings.refractionHeightDp > 0f && safeSettings.refractionAmountDp > 0f) {
                        lens(
                            refractionHeight = safeSettings.refractionHeightDp.dp.toPx(),
                            refractionAmount = safeSettings.refractionAmountDp.dp.toPx(),
                            depthEffect = safeSettings.depthEffect,
                            chromaticAberration = safeSettings.chromaticAberration,
                        )
                    }
                },
                highlight = { null },
                shadow = { null },
                layerBlock = layerBlock,
            ),
    )
}

/** How far the press has come, or null while that is too little for a single step of a colour. */
private fun visiblePress(progress: () -> Float): Float? =
    progress().coerceIn(0f, 1f).takeIf { it > 0.002f }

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
                val width = 0.75.dp.toPx()
                onDrawBehind {
                    val liquid = liquidShape()
                    if (liquid != null) {
                        val path = liquid.silhouette(size, this).path
                        drawPath(path, fill)
                        if (edgeHighlight) drawLiquidRim(path, LiquidGlassBarEdgeBrush, width, 1f)
                        return@onDrawBehind
                    }
                    drawRoundRect(fill, cornerRadius = CornerRadius(size.height / 2))
                    if (edgeHighlight) {
                        drawRoundRect(
                            brush = LiquidGlassBarEdgeBrush,
                            topLeft = Offset(width / 2, width / 2),
                            size = Size(size.width - width, size.height - width),
                            cornerRadius = CornerRadius((size.height - width) / 2),
                            style = Stroke(width),
                        )
                    }
                }
            },
    )
}

/** A rim of [width] along the inside of [path]: twice as wide a stroke with its outer half clipped off. */
private fun DrawScope.drawLiquidRim(path: Path, brush: Brush, width: Float, alpha: Float) {
    clipPath(path) {
        drawPath(path = path, brush = brush, alpha = alpha, style = Stroke(width * 2f))
    }
}
