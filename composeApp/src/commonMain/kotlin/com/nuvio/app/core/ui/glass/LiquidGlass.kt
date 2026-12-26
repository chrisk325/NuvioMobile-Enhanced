package com.nuvio.app.core.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.opacity
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.isRenderEffectSupported
import com.kyant.backdrop.isRuntimeShaderSupported
import com.kyant.backdrop.shadow.Shadow
import com.nuvio.app.core.ui.background.appGlassBackdrop

object LiquidGlassSettings {
    var userChoice: Boolean? by mutableStateOf(null)
    var glassUiActive: Boolean by mutableStateOf(false)

    val enabled: Boolean
        get() = userChoice ?: !glassUiActive
}

fun isLiquidGlassAvailable(): Boolean = isRenderEffectSupported()

fun isLiquidGlassSupported(): Boolean = LiquidGlassSettings.enabled && isLiquidGlassAvailable()

fun isLiquidRefractionSupported(): Boolean = isRuntimeShaderSupported()

interface LiquidGlassBackdropHost {
    val isReady: Boolean
    fun acquire() {}
    fun release() {}
}

val LocalLiquidGlassBackdrop = staticCompositionLocalOf<Backdrop?> { null }

@Stable
class NuvioBackdrop internal constructor(
    internal val graphicsLayer: GraphicsLayer,
) : Backdrop, LiquidGlassBackdropHost {

    override val isCoordinatesDependent: Boolean = true

    internal var sourceCoordinates: LayoutCoordinates? by mutableStateOf(null)

    override val isReady: Boolean
        get() = sourceCoordinates != null

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        val target = coordinates ?: return
        val source = sourceCoordinates ?: return
        if (!target.isAttached || !source.isAttached) return
        val offset = offsetBetween(source, target)
        translate(-offset.x, -offset.y) {
            drawLayer(graphicsLayer)
        }
    }

    /** Where [target] lies on the source, unspecified while either of them is not on the screen. */
    internal fun positionOf(target: LayoutCoordinates): Offset {
        val source = sourceCoordinates ?: return Offset.Unspecified
        if (!target.isAttached || !source.isAttached) return Offset.Unspecified
        return offsetBetween(source, target)
    }

    private fun offsetBetween(source: LayoutCoordinates, target: LayoutCoordinates): Offset {
        if (source.findRootCoordinates() === target.findRootCoordinates()) {
            try {
                return source.localPositionOf(target, Offset.Zero)
            } catch (_: Exception) {
            }
        }
        val targetOnScreen = target.positionOnScreen()
        val sourceOnScreen = source.positionOnScreen()
        return if (targetOnScreen.isSpecified && sourceOnScreen.isSpecified) {
            targetOnScreen - sourceOnScreen
        } else {
            target.positionInWindow() - source.positionInWindow()
        }
    }
}

@Composable
fun rememberNuvioBackdrop(): NuvioBackdrop {
    val graphicsLayer = rememberGraphicsLayer()
    return remember(graphicsLayer) { NuvioBackdrop(graphicsLayer) }
}

fun Modifier.nuvioBackdropSource(backdrop: NuvioBackdrop): Modifier =
    this then NuvioBackdropSourceElement(backdrop, drawn = true)

/** A [nuvioBackdropSource] that is seen only through the glass over it, never itself. */
internal fun Modifier.hiddenBackdropSource(backdrop: NuvioBackdrop): Modifier =
    this then NuvioBackdropSourceElement(backdrop, drawn = false)

private class NuvioBackdropSourceElement(
    val backdrop: NuvioBackdrop,
    val drawn: Boolean,
) : ModifierNodeElement<NuvioBackdropSourceNode>() {

    override fun create(): NuvioBackdropSourceNode = NuvioBackdropSourceNode(backdrop, drawn)

    override fun update(node: NuvioBackdropSourceNode) {
        if (node.backdrop != backdrop) {
            node.backdrop.sourceCoordinates = null
            node.backdrop = backdrop
        }
        node.drawn = drawn
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "nuvioBackdropSource"
        properties["backdrop"] = backdrop
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NuvioBackdropSourceElement) return false
        return backdrop == other.backdrop && drawn == other.drawn
    }

    override fun hashCode(): Int = 31 * backdrop.hashCode() + drawn.hashCode()
}

private class NuvioBackdropSourceNode(
    var backdrop: NuvioBackdrop,
    var drawn: Boolean,
) : DrawModifierNode, GlobalPositionAwareModifierNode, Modifier.Node() {

    override fun ContentDrawScope.draw() {
        if (drawn) drawContent()
        val nodeDensity = requireDensity()
        val contentScope = this
        backdrop.graphicsLayer.record {
            val previousDensity = drawContext.density
            drawContext.density = nodeDensity
            try {
                contentScope.drawContent()
            } finally {
                drawContext.density = previousDensity
            }
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (coordinates.isAttached) {
            backdrop.sourceCoordinates = coordinates
        }
    }

    override fun onDetach() {
        backdrop.sourceCoordinates = null
    }
}

enum class LiquidGlassMaterial(val key: String) {
    LIQUID("liquid"),
    FROSTED("frosted"),
    CLEAR("clear"),
    SOLID("solid"),
    ;

    companion object {
        fun fromKey(key: String?): LiquidGlassMaterial =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: LIQUID
    }
}

@Immutable
data class LiquidGlassStyle(
    val material: LiquidGlassMaterial = LiquidGlassMaterial.LIQUID,
    val vibrancy: Boolean = true,
    val edgeHighlight: Boolean = true,
    val shadow: Boolean = true,
    val selectionLens: Boolean = true,
) {
    val usesBackdrop: Boolean
        get() = material != LiquidGlassMaterial.SOLID

    val usesBlur: Boolean
        get() = material == LiquidGlassMaterial.LIQUID || material == LiquidGlassMaterial.FROSTED

    val usesLens: Boolean
        get() = material == LiquidGlassMaterial.LIQUID || material == LiquidGlassMaterial.CLEAR

    fun encode(): String = listOf(
        EncodingVersion,
        material.key,
        vibrancy.encodeFlag(),
        edgeHighlight.encodeFlag(),
        shadow.encodeFlag(),
        selectionLens.encodeFlag(),
    ).joinToString(Separator)

    companion object {
        val Default = LiquidGlassStyle()

        private const val EncodingVersion = "2"
        private const val LegacyEncodingVersion = "1"
        internal const val Separator = ";"

        fun decode(raw: String?): LiquidGlassStyle {
            if (raw.isNullOrBlank()) return Default
            val parts = raw.split(Separator)
            val (vibrancyAt, highlightAt, shadowAt, lensAt) = when (parts.firstOrNull()) {
                EncodingVersion -> listOf(2, 3, 4, 5)
                LegacyEncodingVersion -> listOf(5, 7, 8, 9)
                else -> return Default
            }
            fun flag(index: Int, fallback: Boolean): Boolean =
                when (parts.getOrNull(index)) {
                    "1" -> true
                    "0" -> false
                    else -> fallback
                }
            return LiquidGlassStyle(
                material = LiquidGlassMaterial.fromKey(parts.getOrNull(1)),
                vibrancy = flag(vibrancyAt, Default.vibrancy),
                edgeHighlight = flag(highlightAt, Default.edgeHighlight),
                shadow = flag(shadowAt, Default.shadow),
                selectionLens = flag(lensAt, Default.selectionLens),
            )
        }

        internal fun isLegacyEncoding(raw: String?): Boolean =
            raw?.split(Separator)?.firstOrNull() == LegacyEncodingVersion

        private fun Boolean.encodeFlag(): String = if (this) "1" else "0"
    }
}

/**
 * What frosted glass does to the colours behind it. A [contrast] below 1 brings the dark ones up and
 * the bright ones down, so that the glass is light over anything and text on it is still readable.
 */
@Immutable
internal data class GlassFrost(
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
)

internal val DefaultGlassHighlight: () -> Highlight? = { Highlight.Default }

internal val DefaultGlassShadow: () -> Shadow? = { Shadow.Default }

internal fun Modifier.liquidGlassSurface(
    backdrop: Backdrop?,
    shape: Shape,
    tint: Color,
    fallback: Color,
    blurRadius: Dp,
    refractionHeight: Dp = 0.dp,
    refractionAmount: Dp = refractionHeight,
    withVibrancy: Boolean = true,
    withHighlight: Boolean = true,
    withShadow: Boolean = false,
    fallbackBrush: Brush? = null,
    backdropOpacity: Float = 1f,
    effects: Boolean = isLiquidGlassSupported(),
    /** Frosts the glass; in place of its vibrancy. */
    frost: GlassFrost? = null,
): Modifier =
    if (backdrop == null || !effects) {
        val staticGlass = clip(shape).composed { appGlassBackdrop(shape) }
        if (fallbackBrush != null) staticGlass.background(fallbackBrush) else staticGlass.background(fallback)
    } else {
        drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                if (frost != null) {
                    colorControls(frost.brightness, frost.contrast, frost.saturation)
                } else if (withVibrancy) {
                    vibrancy()
                }
                if (blurRadius > 0.dp) blur(blurRadius.toPx())
                if (shape is CornerBasedShape && refractionHeight > 0.dp && refractionAmount > 0.dp) {
                    lens(
                        refractionHeight = refractionHeight.toPx().coerceAtMost(size.minDimension / 2f),
                        refractionAmount = refractionAmount.toPx(),
                    )
                }
                if (backdropOpacity < 1f) opacity(backdropOpacity.coerceIn(0f, 1f))
            },
            highlight = if (withHighlight) DefaultGlassHighlight else null,
            shadow = if (withShadow) DefaultGlassShadow else null,
            onDrawSurface = if (tint.alpha > 0f) {
                { drawRect(tint) }
            } else {
                null
            },
        )
    }

internal fun Modifier.liquidGlassBlur(
    backdrop: Backdrop?,
    radius: Dp,
    alphaProvider: () -> Float = { 1f },
): Modifier =
    if (backdrop == null || !isLiquidGlassAvailable()) {
        this
    } else {
        graphicsLayer { alpha = alphaProvider() }
            .drawPlainBackdrop(
                backdrop = backdrop,
                shape = { RectangleShape },
                effects = { blur(radius.toPx()) },
            )
    }

@Composable
internal fun isAmbientLiquidGlassActive(): Boolean {
    val backdrop = LocalLiquidGlassBackdrop.current ?: return false
    val host = backdrop as? LiquidGlassBackdropHost
    return isLiquidGlassSupported() && (host?.isReady ?: true)
}

@Composable
internal fun Modifier.ambientLiquidGlass(
    shape: Shape,
    tint: Color,
    fallback: Color,
    blurRadius: Dp = 16.dp,
    refractionHeight: Dp = 10.dp,
    refractionAmount: Dp = refractionHeight * 1.6f,
    withVibrancy: Boolean = true,
    withHighlight: Boolean = true,
    withShadow: Boolean = false,
    fallbackBrush: Brush? = null,
    backdropOpacity: Float = 1f,
    staticFromBackdrop: Boolean = false,
    effects: Boolean = isLiquidGlassSupported(),
    /** Frosts the glass; in place of its vibrancy. */
    frost: GlassFrost? = null,
): Modifier {
    val backdrop = LocalLiquidGlassBackdrop.current
    val host = backdrop as? LiquidGlassBackdropHost
    if (host != null) {
        DisposableEffect(host) {
            host.acquire()
            onDispose { host.release() }
        }
    }
    val ready = backdrop != null && (host?.isReady ?: true)
    if (staticFromBackdrop && ready && backdrop is NuvioBackdrop && !effects) {
        return clip(shape) then StaticBackdropGlassElement(backdrop, tint)
    }
    return liquidGlassSurface(
        backdrop = if (ready) backdrop else null,
        shape = shape,
        tint = tint,
        fallback = fallback,
        blurRadius = blurRadius,
        refractionHeight = refractionHeight,
        refractionAmount = refractionAmount,
        withVibrancy = withVibrancy,
        withHighlight = withHighlight,
        withShadow = withShadow,
        fallbackBrush = fallbackBrush,
        backdropOpacity = backdropOpacity,
        effects = effects,
        frost = frost,
    )
}

/** The part of [backdrop] behind this node as it is, drawn without any effect. */
internal fun Modifier.backdropSlice(backdrop: NuvioBackdrop): Modifier =
    clip(RectangleShape) then StaticBackdropGlassElement(backdrop, Color.Transparent)

/**
 * The part of [backdrop] behind this node, in its [shape] and under a [tint]. For a backdrop that is
 * soft already: nothing is blurred for it, so any number of these can move over the backdrop.
 */
internal fun Modifier.staticBackdropGlass(backdrop: NuvioBackdrop, shape: Shape, tint: Color): Modifier =
    clip(shape) then StaticBackdropGlassElement(backdrop, tint)

private class StaticBackdropGlassElement(
    val backdrop: NuvioBackdrop,
    val tint: Color,
) : ModifierNodeElement<StaticBackdropGlassNode>() {

    override fun create(): StaticBackdropGlassNode = StaticBackdropGlassNode(backdrop, tint)

    override fun update(node: StaticBackdropGlassNode) {
        node.backdrop = backdrop
        node.tint = tint
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "staticBackdropGlass"
        properties["backdrop"] = backdrop
        properties["tint"] = tint
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StaticBackdropGlassElement) return false
        return backdrop == other.backdrop && tint == other.tint
    }

    override fun hashCode(): Int = 31 * backdrop.hashCode() + tint.hashCode()
}

private class StaticBackdropGlassNode(
    var backdrop: NuvioBackdrop,
    var tint: Color,
) : DrawModifierNode, GlobalPositionAwareModifierNode, Modifier.Node() {

    private var coordinates: LayoutCoordinates? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val target = coordinates
        if (target != null) {
            with(backdrop) { drawBackdrop(requireDensity(), target, null) }
        }
        if (tint.alpha > 0f) drawRect(tint)
        drawContent()
    }
}
