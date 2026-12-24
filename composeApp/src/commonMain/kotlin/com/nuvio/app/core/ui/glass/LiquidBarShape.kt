package com.nuvio.app.core.ui.glass

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.RuntimeShader
import com.kyant.backdrop.RuntimeShaderCache
import com.kyant.backdrop.effects.runtimeShaderEffect
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.nuvio.app.core.ui.jelly.JellyDetachedGap
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * The navigation bar's silhouette: a tab pill and a circle that behave like two drops of the same
 * liquid. As [open] falls from 1 to 0 the pill draws back from the circle until it is a circle
 * itself, one at either end of the bar.
 *
 * It is one shape rather than two surfaces, so blur, refraction, tint and rim light all follow
 * the neck and nothing is drawn twice where the drops overlap.
 *
 * @param bridge pulls the drops together for as long as the selection crosses between them: a neck
 * forms, carries it over, then thins and pinches off.
 */
internal data class LiquidBarShape(
    val open: Float,
    val bridge: Float,
    val cornerRadiusPercent: Int,
    val mirrored: Boolean,
) : Shape {
    private var cachedSize = Size.Unspecified
    private var cachedDensity = 0f
    private var cachedSilhouette: LiquidBarSilhouette? = null

    /** Shared by the clip, tint, rim, shadow and shaders of a frame. */
    fun silhouette(size: Size, density: Density): LiquidBarSilhouette {
        cachedSilhouette?.let { if (cachedSize == size && cachedDensity == density.density) return it }
        return liquidBarSilhouette(
            width = size.width,
            height = size.height,
            cornerRadius = size.minDimension * cornerRadiusPercent / 100f,
            open = open,
            bridge = bridge,
            unit = density.density,
            mirrored = mirrored,
        ).also {
            cachedSize = size
            cachedDensity = density.density
            cachedSilhouette = it
        }
    }

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val silhouette = silhouette(size, density)
        return if (silhouette.whole) {
            Outline.Rounded(
                RoundRect(0f, 0f, size.width, size.height, CornerRadius(silhouette.cornerRadius)),
            )
        } else {
            Outline.Generic(silhouette.path)
        }
    }
}

/**
 * Measured left to right, whichever way [mirrored] draws it.
 *
 * @property bodyEnd right edge of the tab pill; the full width once the drops are one.
 * @property neckX where the neck is thinnest.
 * @property neckReach half the distance between the corner centres the neck connects.
 * @property neckHalf half the neck's thickness, measured from those centres.
 * @property neckFillet radius of the curve on either side of the neck; 0 while there is none.
 */
internal class LiquidBarSilhouette(
    val width: Float,
    val height: Float,
    val cornerRadius: Float,
    val bodyEnd: Float,
    val mirrored: Boolean,
    val neckX: Float = 0f,
    val neckReach: Float = 0f,
    val neckHalf: Float = 0f,
    val neckFillet: Float = 0f,
) {
    val whole: Boolean get() = bodyEnd >= width
    val joined: Boolean get() = neckFillet > 0f

    val path: Path by lazy(LazyThreadSafetyMode.NONE) {
        when {
            whole -> Path().apply { addBlock(0f, width) }
            joined -> joinedPath()
            else -> Path().apply {
                addBlock(0f, bodyEnd)
                addBlock(width - height, width)
            }
        }
    }

    private fun Path.addBlock(start: Float, end: Float) {
        addRoundRect(
            RoundRect(
                left = if (mirrored) width - end else start,
                top = 0f,
                right = if (mirrored) width - start else end,
                bottom = height,
                cornerRadius = CornerRadius(cornerRadius),
            ),
        )
    }

    private fun joinedPath(): Path = Path().apply {
        fun x(value: Float) = if (mirrored) width - value else value
        fun arc(centerX: Float, centerY: Float, radius: Float, start: Float, sweep: Float) {
            arcTo(
                rect = Rect(center = Offset(x(centerX), centerY), radius = radius),
                startAngleDegrees = if (mirrored) 180f - start else start,
                sweepAngleDegrees = if (mirrored) -sweep else sweep,
                forceMoveTo = false,
            )
        }

        val radius = cornerRadius
        val top = radius
        val bottom = height - radius
        val bodyX = neckX - neckReach
        val circleX = neckX + neckReach
        val filletOffset = neckHalf + neckFillet
        val angle = (atan2(filletOffset, neckReach) * 180.0 / PI).toFloat()

        moveTo(x(radius), 0f)
        lineTo(x(bodyX), 0f)
        arc(bodyX, top, radius, -90f, 90f - angle)
        arc(neckX, top - filletOffset, neckFillet, 180f - angle, 2f * angle - 180f)
        arc(circleX, top, radius, angle - 180f, 90f - angle)
        lineTo(x(width - radius), 0f)
        arc(width - radius, top, radius, -90f, 90f)
        lineTo(x(width), bottom)
        arc(width - radius, bottom, radius, 0f, 90f)
        lineTo(x(circleX), height)
        arc(circleX, bottom, radius, 90f, 90f - angle)
        arc(neckX, bottom + filletOffset, neckFillet, -angle, 2f * angle - 180f)
        arc(bodyX, bottom, radius, angle, 90f - angle)
        lineTo(x(radius), height)
        arc(radius, bottom, radius, 90f, 90f)
        lineTo(x(0f), top)
        arc(radius, top, radius, 180f, 90f)
        close()
    }
}

internal fun liquidBarSilhouette(
    width: Float,
    height: Float,
    cornerRadius: Float,
    open: Float,
    bridge: Float,
    unit: Float,
    mirrored: Boolean,
): LiquidBarSilhouette {
    fun whole() = LiquidBarSilhouette(width, height, cornerRadius, bodyEnd = width, mirrored = mirrored)

    val travel = width - 2f * height - JellyDetachedGap * unit
    // Not laid out yet, or too narrow to hold two drops.
    if (height <= 0f || travel <= 0f) return whole()

    val apart = height + travel * open.coerceAtLeast(0f)
    val touching = width - height * BridgedOverlap
    val bodyEnd = maxOf(apart, apart + (touching - apart) * bridge.coerceIn(0f, 1f))

    val space = width - height - bodyEnd
    val centers = space + 2f * cornerRadius
    if (centers <= 0f) return whole()

    // Only round ends attract each other from a distance; flat ones simply meet.
    val reach = if (cornerRadius >= height * 0.45f) NeckReach * unit else 0f
    if (space >= reach) return LiquidBarSilhouette(width, height, cornerRadius, bodyEnd, mirrored)

    val halfCenters = centers / 2f
    val neckHalf = if (space > 0f) {
        cornerRadius * NeckAtContact * sqrt(1f - space / reach)
    } else {
        val notch = sqrt((cornerRadius * cornerRadius - halfCenters * halfCenters).coerceAtLeast(0f))
        val merged = 1f - halfCenters / cornerRadius
        notch + (cornerRadius - notch) * (NeckAtContact + (1f - NeckAtContact) * merged)
    }
    // Less than half a pixel of notch left: the drops are one.
    if (cornerRadius - neckHalf < 0.5f) return whole()

    val fillet = (halfCenters * halfCenters + neckHalf * neckHalf - cornerRadius * cornerRadius) /
        (2f * (cornerRadius - neckHalf))
    if (fillet <= 0.01f) return LiquidBarSilhouette(width, height, cornerRadius, bodyEnd, mirrored)
    return LiquidBarSilhouette(
        width = width,
        height = height,
        cornerRadius = cornerRadius,
        bodyEnd = bodyEnd,
        mirrored = mirrored,
        neckX = bodyEnd + space / 2f,
        neckReach = halfCenters,
        neckHalf = neckHalf,
        neckFillet = fillet,
    )
}

/** How close (dp) round ends get before surface tension connects them. Below the resting gap. */
private const val NeckReach = 6f

/** Neck thickness at the moment the drops touch, as a share of their height. */
private const val NeckAtContact = 0.55f

/** Overlap while the selection crosses, as a share of the bar's height. 1 would only just touch. */
private const val BridgedOverlap = 0.92f

/** Kyant's lens for [LiquidBarShape], which its rounded-rectangle shader cannot describe. */
internal fun BackdropEffectScope.liquidBarLens(
    shape: LiquidBarShape,
    refractionHeight: Float,
    refractionAmount: Float,
    depthEffect: Boolean,
    chromaticAberration: Boolean,
) {
    if (!isLiquidRefractionSupported()) return
    if (refractionHeight <= 0f || refractionAmount <= 0f || size.width <= 0f || size.height <= 0f) return
    if (padding > 0f) padding = (padding - refractionHeight).coerceAtLeast(0f)

    val silhouette = shape.silhouette(size, this)
    val shaderOffset = -padding
    runtimeShaderEffect(
        key = if (chromaticAberration) "LiquidBarDispersion" else "LiquidBarRefraction",
        shaderString = if (chromaticAberration) LiquidBarDispersionShader else LiquidBarRefractionShader,
        uniformShaderName = "content",
    ) {
        setSilhouette(silhouette)
        setFloatUniform("offset", shaderOffset, shaderOffset)
        setFloatUniform("refractionHeight", refractionHeight)
        setFloatUniform("refractionAmount", -refractionAmount)
        setFloatUniform("depthEffect", if (depthEffect) 1f else 0f)
    }
}

/**
 * Keeps blurred glass without a lens inside [LiquidBarShape]. [liquidBarLens] does this itself.
 * See [LiquidBarCoverage] for why the layer's clip is not enough.
 */
internal fun BackdropEffectScope.liquidBarMask(shape: LiquidBarShape) {
    if (!isLiquidRefractionSupported()) return
    if (size.width <= 0f || size.height <= 0f) return

    val silhouette = shape.silhouette(size, this)
    val shaderOffset = -padding
    runtimeShaderEffect(
        key = "LiquidBarMask",
        shaderString = LiquidBarMaskShader,
        uniformShaderName = "content",
    ) {
        setSilhouette(silhouette)
        setFloatUniform("offset", shaderOffset, shaderOffset)
    }
}

/** [Highlight.Default], lit along the liquid silhouette. */
internal fun liquidBarHighlight(shape: LiquidBarShape): Highlight =
    Highlight.Default.copy(style = LiquidBarHighlightStyle(shape))

private data class LiquidBarHighlightStyle(private val bar: LiquidBarShape) : HighlightStyle {
    private val base = HighlightStyle.Default

    override val color get() = base.color
    override val blendMode get() = base.blendMode

    override fun DrawScope.createShader(shape: Shape, runtimeShaderCache: RuntimeShaderCache): RuntimeShader? {
        if (!isLiquidRefractionSupported()) return null
        val silhouette = bar.silhouette(size, this)
        return runtimeShaderCache.obtainRuntimeShader("LiquidBarHighlight", LiquidBarHighlightShader).apply {
            setSilhouette(silhouette)
            setColorUniform("color", base.color.copy(alpha = 1f))
            setFloatUniform("angle", base.angle * (PI / 180.0).toFloat())
            setFloatUniform("falloff", base.falloff)
        }
    }
}

private fun RuntimeShader.setSilhouette(silhouette: LiquidBarSilhouette) {
    setFloatUniform("size", silhouette.width, silhouette.height)
    setFloatUniform("bodyEnd", silhouette.bodyEnd)
    setFloatUniform("radius", silhouette.cornerRadius)
    setFloatUniform("mirrored", if (silhouette.mirrored) 1f else 0f)
    setFloatUniform(
        "neck",
        silhouette.neckX,
        silhouette.neckReach,
        silhouette.neckHalf,
        silhouette.neckFillet,
    )
}

private const val LiquidBarUniforms = """
uniform float2 size;
uniform float bodyEnd;
uniform float radius;
uniform float mirrored;
uniform float4 neck;
"""

private const val RoundedRectFunctions = """
float sdRoundedRect(float2 coord, float2 halfSize, float cornerRadius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(cornerRadius));
    float outside = length(max(cornerCoord, 0.0)) - cornerRadius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float cornerRadius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(cornerRadius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}
"""

/**
 * Body of main(): from the bar coordinate `point`, defines `sd` (distance to the silhouette,
 * negative inside), `edge` (its outward direction), and `local` / `extent` (position within, and
 * half size of, the drop the point belongs to).
 */
private const val LiquidBarDistance = """
    if (mirrored > 0.5) {
        point.x = size.x - point.x;
    }
    float2 bodyExtent = float2(bodyEnd, size.y) * 0.5;
    float2 dropExtent = float2(size.y, size.y) * 0.5;
    float2 bodyLocal = point - bodyExtent;
    float2 dropLocal = point - float2(size.x - dropExtent.x, dropExtent.y);
    float bodySd = sdRoundedRect(bodyLocal, bodyExtent, radius);
    float dropSd = sdRoundedRect(dropLocal, dropExtent, radius);

    float sd = bodySd;
    float2 local = bodyLocal;
    float2 extent = bodyExtent;
    if (dropSd < bodySd) {
        sd = dropSd;
        local = dropLocal;
        extent = dropExtent;
    }
    float2 edge = gradSdRoundedRect(local, extent, min(radius * 1.5, min(extent.x, extent.y)));

    float filletOffset = neck.z + neck.w;
    float2 fromFillet = float2(
        point.x - neck.x,
        min(point.y, size.y - point.y) - (radius - filletOffset)
    );
    if (neck.w > 0.0 && fromFillet.y > 0.0 &&
        abs(fromFillet.x) * filletOffset < neck.y * fromFillet.y) {
        if (fromFillet.y <= filletOffset + 0.5) {
            float filletDistance = length(fromFillet);
            sd = neck.w - filletDistance;
            edge = -fromFillet / filletDistance;
            if (point.y > size.y * 0.5) {
                edge.y = -edge.y;
            }
        } else {
            // Between the flat sides of less rounded drops, the neck is solid.
            sd = min(sd, 0.0);
        }
    }
    if (mirrored > 0.5) {
        edge.x = -edge.x;
        local.x = -local.x;
    }
"""

/**
 * After [LiquidBarDistance]: how much of the pixel the silhouette covers.
 *
 * A render effect has no bounds of its own: outside the bar the blur repeats its edge pixels and
 * the lens keeps bending and splitting them, across the whole screen. The layer's path clip hides
 * that, but the clip can go missing when the tabs return from another page. The extra half pixel
 * leaves edge antialiasing to the clip.
 */
private const val LiquidBarCoverage = """
    float coverage = clamp(1.5 - sd, 0.0, 1.0);
    if (coverage <= 0.0) {
        return half4(0.0);
    }
"""

private const val LiquidBarMaskShader = """
uniform shader content;
uniform float2 offset;
$LiquidBarUniforms
$RoundedRectFunctions
half4 main(float2 coord) {
    float2 point = coord + offset;
$LiquidBarDistance
$LiquidBarCoverage
    return content.eval(coord) * half(coverage);
}
"""

private const val LiquidBarLensUniforms = """
uniform shader content;
uniform float2 offset;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
$LiquidBarUniforms
$RoundedRectFunctions
float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}
"""

private const val LiquidBarRefraction = """
    float2 point = coord + offset;
$LiquidBarDistance
$LiquidBarCoverage
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);
    float bend = circleMap(1.0 + sd / refractionHeight) * refractionAmount;
    float2 direction = normalize(edge + depthEffect * normalize(local));
    float2 refractedCoord = coord + bend * direction;
"""

private const val LiquidBarRefractionShader = """
$LiquidBarLensUniforms
half4 main(float2 coord) {
$LiquidBarRefraction
    return content.eval(refractedCoord) * half(coverage);
}
"""

private const val LiquidBarDispersionShader = """
$LiquidBarLensUniforms
half4 main(float2 coord) {
$LiquidBarRefraction
    float dispersion = (local.x * local.y) / (extent.x * extent.y);
    float2 spread = bend * direction * dispersion;

    half4 red = content.eval(refractedCoord + spread);
    half4 orange = content.eval(refractedCoord + spread * (2.0 / 3.0));
    half4 yellow = content.eval(refractedCoord + spread * (1.0 / 3.0));
    half4 green = content.eval(refractedCoord);
    half4 cyan = content.eval(refractedCoord - spread * (1.0 / 3.0));
    half4 blue = content.eval(refractedCoord - spread * (2.0 / 3.0));
    half4 purple = content.eval(refractedCoord - spread);

    half4 color = half4(0.0);
    color.r = (red.r + orange.r + yellow.r) / 3.5 + purple.r / 7.0;
    color.g = orange.g / 7.0 + (yellow.g + green.g + cyan.g) / 3.5;
    color.b = (cyan.b + blue.b + purple.b) / 3.0;
    color.a = (red.a + orange.a + yellow.a + green.a + cyan.a + blue.a + purple.a) / 7.0;
    return color * half(coverage);
}
"""

private const val LiquidBarHighlightShader = """
$LiquidBarUniforms
layout(color) uniform half4 color;
uniform float angle;
uniform float falloff;
$RoundedRectFunctions
half4 main(float2 coord) {
    float2 point = coord;
$LiquidBarDistance
    float2 light = float2(cos(angle), sin(angle));
    float intensity = pow(abs(dot(edge, light)), falloff);
    return color * intensity;
}
"""
