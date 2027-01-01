package com.nuvio.app.core.ui.glass

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long glass has to rest before it looks at what it came to lie over. */
private const val StillGlassSettleMs = 120L

/** How long its picture then takes to get there, so that it doesn't jump. */
private const val StillGlassGlideMs = 260

/** Light rather than smoked: it brightens what is behind it, whatever that is. */
internal val LightGlassTint = Color.White.copy(alpha = 0.16f)

/** Light lying on a pane, over its tint. */
internal val LightGlassSheen = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.14f),
    0.5f to Color.White.copy(alpha = 0.04f),
    1f to Color.White.copy(alpha = 0.08f),
)

/** Light caught by the rim of a pane, most of it at the top. */
internal val LightGlassEdge = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.46f),
    0.5f to Color.White.copy(alpha = 0.16f),
    1f to Color.White.copy(alpha = 0.28f),
)

/**
 * The [source] for glass that scrolls with a page. Its glass is drawn once and then moves as it is, blur and
 * refraction included, instead of being made anew for every frame; it takes in its new surroundings only
 * once it has come to rest.
 */
internal class StillBackdrop(val source: NuvioBackdrop) : GlassBackdrop {

    override val followsGlass: Boolean get() = false

    /** Where on the source the glass lies, as far as its picture shows. */
    var position by mutableStateOf(Offset.Unspecified)

    override fun placeOf(target: LayoutCoordinates): Offset = position

    override fun keyFor(target: LayoutCoordinates?): Any? = position.takeIf { it.isSpecified }

    override fun DrawScope.drawBehindGlass(target: LayoutCoordinates?, zoom: ScaleFactor, size: Size) {
        val at = position
        if (at.isUnspecified) return
        translate(-at.x, -at.y) { drawLayer(source.graphicsLayer) }
    }
}

/** Has [backdrop] follow what it is on, but only from one rest to the next. */
internal class StillBackdropPositionElement(
    val backdrop: StillBackdrop,
) : ModifierNodeElement<StillBackdropPositionNode>() {

    override fun create() = StillBackdropPositionNode(backdrop)

    override fun update(node: StillBackdropPositionNode) = node.follow(backdrop)

    override fun InspectorInfo.inspectableProperties() {
        name = "stillBackdropPosition"
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is StillBackdropPositionElement && backdrop === other.backdrop)

    override fun hashCode(): Int = backdrop.hashCode()
}

internal class StillBackdropPositionNode(
    private var backdrop: StillBackdrop,
) : GlobalPositionAwareModifierNode, Modifier.Node() {

    private var coordinates: LayoutCoordinates? = null
    private var latest = Offset.Unspecified
    private var moves = 0
    private var settling: Job? = null

    fun follow(next: StillBackdrop) {
        settling?.cancel()
        settling = null
        backdrop = next
        latest = Offset.Unspecified
        coordinates?.let(::onGloballyPositioned)
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        val at = backdrop.source.placeOf(coordinates)
        if (at.isUnspecified || at == latest) return
        latest = at
        moves++
        if (backdrop.position.isUnspecified) {
            backdrop.position = at
        } else if (settling?.isActive != true) {
            settling = coroutineScope.launch { settle() }
        }
    }

    private suspend fun settle() {
        while (backdrop.position != latest) {
            do {
                val seen = moves
                delay(StillGlassSettleMs)
            } while (seen != moves)
            val from = backdrop.position
            val to = latest
            val seen = moves
            animate(0f, 1f, animationSpec = tween(StillGlassGlideMs)) { progress, _ ->
                // Moving on again, it stays as it is until it rests the next time.
                if (seen == moves) backdrop.position = if (progress >= 1f) to else lerp(from, to, progress)
            }
        }
    }

    override fun onDetach() {
        settling = null
        coordinates = null
        latest = Offset.Unspecified
    }
}

/**
 * Light liquid glass for a button: blur and refraction of [backdrop], or without one (or where glass is
 * off or can't be drawn) a light translucent pane. Neither is drawn again while the page scrolls.
 */
@Composable
internal fun Modifier.liquidGlassButton(
    backdrop: NuvioBackdrop?,
    shape: CornerBasedShape = CircleShape,
    tint: Color = LightGlassTint,
    blurRadius: Dp = 5.dp,
    refractionHeight: Dp = 12.dp,
    refractionAmount: Dp = 26.dp,
): Modifier {
    val source = backdrop?.takeIf { isLiquidGlassSupported() && it.isReady }
        ?: return lightGlassPane(shape, tint)
    val still = remember(source) { StillBackdrop(source) }
    val baked = source.baked
    val glass = remember(still, baked, shape, tint, blurRadius, refractionHeight, refractionAmount) {
        if (baked != null) {
            return@remember StillBackdropPositionElement(still) then baked.glass(
                style = BakedGlassStyle(
                    shape = shape,
                    tint = tint,
                    fallback = tint,
                    fallbackBrush = null,
                    blurRadius = blurRadius,
                    refractionHeight = refractionHeight,
                    refractionAmount = refractionAmount,
                    highlight = true,
                    backdropOpacity = 1f,
                ),
                still = still,
            )
        }
        StillBackdropPositionElement(still).liquidGlassSurface(
            backdrop = still,
            shape = shape,
            tint = tint,
            fallback = tint,
            blurRadius = if (source.soft) 0.dp else blurRadius,
            refractionHeight = refractionHeight,
            refractionAmount = refractionAmount,
            effects = true,
        )
    }
    return this then glass
}

/** Light glass without a backdrop of its own: what is behind it shows through as it is. */
internal fun Modifier.lightGlassPane(shape: CornerBasedShape, tint: Color = LightGlassTint): Modifier =
    clip(shape)
        .background(tint)
        .background(LightGlassSheen)
        .border(width = 1.dp, brush = LightGlassEdge, shape = shape)

/** Smoked, so that white text stands out on it whatever the artwork behind it is. */
internal val SmokedGlassTint = Color(0xFF14171D).copy(alpha = 0.30f)

/** Flat smoked glass with a thin even rim, for cards that are there for reading. */
internal fun Modifier.smokedGlassPane(shape: CornerBasedShape): Modifier =
    clip(shape)
        .background(SmokedGlassTint)
        .border(width = 1.dp, color = Color.White.copy(alpha = 0.14f), shape = shape)
