package com.nuvio.app.core.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nuvio.app.core.ui.background.appGlassBackdrop
import com.nuvio.app.isIos
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

object LiquidGlassSettings {
    var userChoice: Boolean? by mutableStateOf(null)
    var glassUiActive: Boolean by mutableStateOf(false)

    val enabled: Boolean
        get() = userChoice ?: !glassUiActive
}

fun isLiquidGlassAvailable(): Boolean = glassCanBlur

fun isLiquidGlassSupported(): Boolean = LiquidGlassSettings.enabled && isLiquidGlassAvailable()

fun isLiquidRefractionSupported(): Boolean = glassCanBend

interface LiquidGlassBackdropHost {
    val isReady: Boolean
    fun acquire() {}
    fun release() {}
}

/** What glass looks through to. */
@Stable
interface GlassBackdrop {
    /** Whether it depends on where a pane is what that shows. One that says no is asked to draw but once. */
    val followsGlass: Boolean

    /** Where a pane at [target] lies on this. Unspecified as long as there is nothing to lie on. */
    fun placeOf(target: LayoutCoordinates): Offset

    /** Tells one view of this from another; null while there is none. Two that are equal need no drawing in between. */
    fun keyFor(target: LayoutCoordinates?): Any? =
        target?.takeIf { it.isAttached }?.let(::placeOf)?.takeIf { it.isSpecified }

    /**
     * Draws what lies behind a pane of [size] at [target], from its top left. The pane is shown [zoom] times as large
     * as it is.
     */
    fun DrawScope.drawBehindGlass(target: LayoutCoordinates?, zoom: ScaleFactor, size: Size)
}

val LocalLiquidGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

@Stable
class NuvioBackdrop internal constructor(
    internal val graphicsLayer: GraphicsLayer,
    /** Whether it keeps its size behind a pane that is shown larger than it is, and doesn't grow along with that. */
    private val steady: Boolean = false,
) : GlassBackdrop, LiquidGlassBackdropHost {

    override val followsGlass: Boolean get() = true

    internal var sourceCoordinates: LayoutCoordinates? by mutableStateOf(null)

    /** The same picture, blurred for all glass at once. See [BakedPageGlass]. */
    internal var baked: BakedGlassBackdrop? by mutableStateOf(null)

    /** How often the source was drawn, for glass that has to take in by itself what is new on it. */
    internal var timesDrawn: Int by mutableIntStateOf(0)

    /** A window that was stopped loses its layers, and doesn't always get all of them back by itself. */
    internal var timesStopped: Int by mutableIntStateOf(0)

    /** Set for a picture that is so blurred already that the blur of glass over it makes no difference to it. */
    internal var soft: Boolean = false

    override val isReady: Boolean
        get() = sourceCoordinates != null

    override fun DrawScope.drawBehindGlass(target: LayoutCoordinates?, zoom: ScaleFactor, size: Size) {
        val at = target?.let(::placeOf) ?: return
        if (at.isUnspecified) return
        val scaleX = if (steady) 1f / zoom.scaleX else 1f
        val scaleY = if (steady) 1f / zoom.scaleY else 1f
        scale(scaleX, scaleY, Offset.Zero) {
            translate(-at.x, -at.y) { drawLayer(graphicsLayer) }
        }
    }

    /**
     * Glass in the same window is drawn from the very layer that the source is drawn to, and so follows it. That doesn't
     * reach another window, such as that of a dialog, where the glass has to be drawn again.
     */
    override fun keyFor(target: LayoutCoordinates?): Any? {
        val at = target?.takeIf { it.isAttached }?.let(::placeOf)?.takeIf { it.isSpecified } ?: return null
        val apart = sourceCoordinates?.findRootCoordinates() !== target.findRootCoordinates()
        return View(at, if (apart) timesDrawn else 0, timesStopped)
    }

    private data class View(val at: Offset, val timesDrawn: Int, val timesStopped: Int)

    override fun placeOf(target: LayoutCoordinates): Offset {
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

/** A [NuvioBackdrop] for a part of a pane's own surroundings, which doesn't grow when the pane does. */
@Composable
internal fun rememberSteadyNuvioBackdrop(): NuvioBackdrop {
    val graphicsLayer = rememberGraphicsLayer()
    return remember(graphicsLayer) { NuvioBackdrop(graphicsLayer, steady = true) }
}

/** [under] and, over that, [over]. Where [overCovers] says that there are no holes in that, [under] may be left out. */
@Composable
internal fun rememberStackedBackdrop(
    under: GlassBackdrop,
    over: NuvioBackdrop,
    overCovers: () -> Boolean,
): GlassBackdrop = remember(under, over, overCovers) { StackedBackdrop(under, over, overCovers) }

private class StackedBackdrop(
    private val under: GlassBackdrop,
    private val over: NuvioBackdrop,
    private val overCovers: () -> Boolean,
) : GlassBackdrop {
    override val followsGlass: Boolean get() = true

    override fun placeOf(target: LayoutCoordinates): Offset {
        val at = under.placeOf(target)
        return if (at.isSpecified) at else over.placeOf(target)
    }

    override fun keyFor(target: LayoutCoordinates?): Any? {
        val below = under.keyFor(target)
        val above = over.keyFor(target)
        return if (below == null && above == null) null else Triple(below, above, overCovers())
    }

    override fun DrawScope.drawBehindGlass(target: LayoutCoordinates?, zoom: ScaleFactor, size: Size) {
        // All of a page is a lot to go through for what isn't seen.
        if (!hides(target, zoom, size)) with(under) { drawBehindGlass(target, zoom, size) }
        with(over) { drawBehindGlass(target, zoom, size) }
    }

    private fun hides(target: LayoutCoordinates?, zoom: ScaleFactor, size: Size): Boolean {
        if (target == null || !overCovers()) return false
        val at = over.placeOf(target)
        if (at.isUnspecified) return false
        val whole = over.graphicsLayer.size
        return at.x >= 0f && at.y >= 0f &&
            at.x + size.width * zoom.scaleX <= whole.width && at.y + size.height * zoom.scaleY <= whole.height
    }
}

/** A [NuvioBackdrop] for a picture that is blurred already, more than glass over it would blur it. */
@Composable
internal fun rememberSoftNuvioBackdrop(): NuvioBackdrop {
    val backdrop = rememberNuvioBackdrop()
    return remember(backdrop) { backdrop.also { it.soft = true } }
}

fun Modifier.nuvioBackdropSource(backdrop: NuvioBackdrop): Modifier =
    this then NuvioBackdropSourceElement(backdrop, drawn = true)

/** A [nuvioBackdropSource] that is seen only through the glass over it, never itself. */
internal fun Modifier.hiddenBackdropSource(backdrop: NuvioBackdrop): Modifier =
    this then NuvioBackdropSourceElement(backdrop, drawn = false)

/**
 * Whether a visible source shows the layer it was recorded into, rather than drawing its content once
 * for the screen and once more for the glass. Android with render nodes only; elsewhere it stays as it was.
 */
private val DrawsSourceFromItsLayer: Boolean = !isIos && isLiquidGlassAvailable()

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
) : DrawModifierNode, GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode, Modifier.Node() {

    override fun onAttach() {
        val lifecycle = currentValueOf(LocalLifecycleOwner).lifecycle
        coroutineScope.launch {
            lifecycle.currentStateFlow
                .map { it <= Lifecycle.State.CREATED }
                .distinctUntilChanged()
                .filter { it }
                .collect {
                    backdrop.timesStopped++
                    invalidateDraw()
                }
        }
    }

    override fun ContentDrawScope.draw() {
        if (drawn && !DrawsSourceFromItsLayer) drawContent()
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
        Snapshot.withoutReadObservation { backdrop.timesDrawn++ }
        // The layer has no effect of its own, so it looks like the content drawn a second time.
        if (drawn && DrawsSourceFromItsLayer) drawLayer(backdrop.graphicsLayer)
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

internal fun Modifier.liquidGlassSurface(
    backdrop: GlassBackdrop?,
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
    frost: GlassColors? = null,
): Modifier =
    if (backdrop == null || !effects) {
        val staticGlass = clip(shape).composed { appGlassBackdrop(shape) }
        if (fallbackBrush != null) staticGlass.background(fallbackBrush) else staticGlass.background(fallback)
    } else {
        val bends = shape is CornerBasedShape && refractionHeight > 0.dp && refractionAmount > 0.dp
        glassPane(
            backdrop,
            GlassLook(
                shape = shape,
                blurRadius = if ((backdrop as? NuvioBackdrop)?.soft == true) 0.dp else blurRadius,
                colors = frost ?: if (withVibrancy) GlassColors.Vibrant else GlassColors.Plain,
                opacity = backdropOpacity.coerceIn(0f, 1f),
                tint = tint,
                bendDepth = if (bends) refractionHeight else 0.dp,
                bend = if (bends) refractionAmount else 0.dp,
                light = if (withHighlight) 1f else 0f,
                shadow = if (withShadow) 1f else 0f,
            ),
        )
    }

internal fun Modifier.liquidGlassBlur(
    backdrop: GlassBackdrop?,
    radius: Dp,
    alphaProvider: () -> Float = { 1f },
): Modifier =
    if (backdrop == null || !isLiquidGlassAvailable()) {
        this
    } else {
        graphicsLayer { alpha = alphaProvider() }
            .glassPane(backdrop, GlassLook(shape = RectangleShape, blurRadius = radius))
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
    frost: GlassColors? = null,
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
    val baked = backdrop as? BakedGlassBackdrop ?: (backdrop as? NuvioBackdrop)?.baked
    if (baked != null && effects && frost == null && !withShadow) {
        return this then baked.glass(
            BakedGlassStyle(
                shape = shape,
                tint = tint,
                fallback = fallback,
                fallbackBrush = fallbackBrush,
                blurRadius = blurRadius,
                refractionHeight = refractionHeight,
                refractionAmount = refractionAmount,
                highlight = withHighlight,
                backdropOpacity = backdropOpacity,
            ),
        )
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

/**
 * [staticBackdropGlass] whose rim bends what is behind it a little, like the ground edge of a pane. The rim is
 * the same picture drawn slightly larger, so it needs neither a shader nor a layer of its own.
 */
internal fun Modifier.bevelledBackdropGlass(backdrop: NuvioBackdrop, shape: Shape, tint: Color): Modifier =
    clip(shape) then StaticBackdropGlassElement(backdrop, tint, bevel = shape)

/** One step of a bevelled rim: how far inside the edge it starts, and how far it moves what is behind it. */
private class BevelStep(val inset: Dp, val bend: Dp)

/** From the edge inwards. The last one is the flat middle of the pane. */
private val BevelSteps = listOf(
    BevelStep(inset = 0.dp, bend = 6.dp),
    BevelStep(inset = 2.dp, bend = 3.dp),
    BevelStep(inset = 4.5.dp, bend = 1.dp),
    BevelStep(inset = 7.dp, bend = 0.dp),
)

private class StaticBackdropGlassElement(
    val backdrop: NuvioBackdrop,
    val tint: Color,
    /** The shape whose rim is bevelled, null for flat glass. */
    val bevel: Shape? = null,
) : ModifierNodeElement<StaticBackdropGlassNode>() {

    override fun create(): StaticBackdropGlassNode = StaticBackdropGlassNode(backdrop, tint, bevel)

    override fun update(node: StaticBackdropGlassNode) {
        node.backdrop = backdrop
        node.tint = tint
        node.changeBevel(bevel)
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
        return backdrop == other.backdrop && tint == other.tint && bevel == other.bevel
    }

    override fun hashCode(): Int = 31 * (31 * backdrop.hashCode() + tint.hashCode()) + bevel.hashCode()
}

private class StaticBackdropGlassNode(
    var backdrop: NuvioBackdrop,
    var tint: Color,
    private var bevel: Shape?,
) : DrawModifierNode, GlobalPositionAwareModifierNode, Modifier.Node() {

    private var coordinates: LayoutCoordinates? = null

    /** The outlines of all steps of the bevel but the outermost, which the pane is clipped to already. */
    private var bevelPaths: List<Path> = emptyList()
    private var bevelSize = Size.Unspecified
    private var bevelDensity = 0f

    fun changeBevel(next: Shape?) {
        if (next == bevel) return
        bevel = next
        bevelSize = Size.Unspecified
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val target = coordinates
        if (target != null) {
            val shape = bevel
            // Too small for a rim, a pane is all middle.
            if (shape == null || size.minDimension < MinBevelledSize.toPx()) {
                drawSlice(target)
            } else {
                drawBevelled(shape, target)
            }
        }
        if (tint.alpha > 0f) drawRect(GlassTuning.current.tinted(tint))
        drawContent()
    }

    private fun DrawScope.drawSlice(target: LayoutCoordinates) {
        with(backdrop) { drawBehindGlass(target, ScaleFactor(1f, 1f), size) }
    }

    /** Each step is drawn over the one around it. */
    private fun DrawScope.drawBevelled(shape: Shape, target: LayoutCoordinates) {
        if (bevelSize != size || bevelDensity != density) {
            bevelPaths = BevelSteps.drop(1).map { insetPath(shape, it.inset.toPx()) }
            bevelSize = size
            bevelDensity = density
        }
        drawStep(BevelSteps.first(), target)
        bevelPaths.forEachIndexed { index, path ->
            clipPath(path) { drawStep(BevelSteps[index + 1], target) }
        }
    }

    /** Stretched so that every edge shows what lies the step's bend further in. */
    private fun DrawScope.drawStep(step: BevelStep, target: LayoutCoordinates) {
        val bend = step.bend.toPx()
        if (bend <= 0f) {
            drawSlice(target)
        } else {
            scale(
                scaleX = size.width / (size.width - 2f * bend),
                scaleY = size.height / (size.height - 2f * bend),
            ) {
                drawSlice(target)
            }
        }
    }

    private fun DrawScope.insetPath(shape: Shape, inset: Float): Path {
        val inner = Rect(0f, 0f, size.width, size.height).deflate(inset)
        val outline = shape.createOutline(size, layoutDirection, this)
        val round = (outline as? Outline.Rounded)?.roundRect
        fun corner(radius: CornerRadius?): CornerRadius =
            if (radius == null) {
                CornerRadius.Zero
            } else {
                CornerRadius((radius.x - inset).coerceAtLeast(0f), (radius.y - inset).coerceAtLeast(0f))
            }
        return Path().apply {
            addRoundRect(
                RoundRect(
                    rect = inner,
                    topLeft = corner(round?.topLeftCornerRadius),
                    topRight = corner(round?.topRightCornerRadius),
                    bottomRight = corner(round?.bottomRightCornerRadius),
                    bottomLeft = corner(round?.bottomLeftCornerRadius),
                ),
            )
        }
    }
}

/** The shorter side a pane needs for its rim not to take up most of it. */
private val MinBevelledSize = 64.dp
