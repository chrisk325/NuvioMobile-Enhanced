package com.nuvio.app.core.ui.glass

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.roundToInt

/*
 * What Nuvio's glass is made of: how strong a blur is, how far a picture can be shrunk before it, and the shaders
 * that bend, tint and light a pane in one go.
 */

/** Whether this platform can blur what is on the screen, and whether it can bend it. */
internal expect val glassCanBlur: Boolean
internal expect val glassCanBend: Boolean

/**
 * Whether a layer keeps the picture it was drawn to. Where it does, a blur is made small, kept, and shared. Where a
 * layer is drawn anew for everyone who shows it, all that is done to it is done at once instead.
 */
internal expect val glassLayersAreKept: Boolean

/** A shader of the platform. Its uniforms are taken over by what is drawn, or made, with it at the time. */
internal expect class GlassProgram(source: String) {
    fun set(name: String, x: Float)
    fun set(name: String, x: Float, y: Float)
    fun set(name: String, x: Float, y: Float, z: Float)
    fun set(name: String, x: Float, y: Float, z: Float, w: Float)

    /** For drawing with it. */
    fun shader(): Shader

    /** For what is in a layer, which it knows as `content`, after [before] has been done to that. */
    fun effect(before: RenderEffect?): RenderEffect
}

/** Whether what is drawn here may be drawn with a [GlassProgram]. A bitmap may not, where the GPU has no part in it. */
internal expect fun DrawScope.takesGlassPrograms(): Boolean

/** [colors] and then a blur of [sigma], which goes on past the edges with what is there. */
internal expect fun glassBlurEffect(sigma: Float, colors: GlassColors): RenderEffect?

/** Has everything that is drawn with this fade out at its edges, by the platform's own blur of this radius. */
internal expect fun Paint.soften(radius: Float)

internal fun glassBlurRadius(sigma: Float): Float = ((sigma - 0.5f) / 0.57735f).coerceAtLeast(0f)

/**
 * How many pixels of the screen go into one of the picture that is blurred, in each direction. The blur hides the
 * difference, and there is that much squared less to draw and to blur.
 */
internal fun glassShrink(sigma: Float, quality: GlassQuality = GlassTuning.current.quality): Int =
    (sigma / quality.sigmaPerPixel).roundToInt().coerceIn(1, quality.mostShrink)

/**
 * What glass does to the colours behind it. A [contrast] below 1 brings the dark ones up and the bright ones down,
 * so that the glass is light over anything and text on it is still readable.
 */
@Immutable
internal data class GlassColors(
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
) {
    /** For red, green and blue, with the share each of them has in the brightness of a colour. */
    fun matrix(): ColorMatrix {
        val own = contrast * saturation
        val grey = contrast * (1f - saturation)
        val red = 0.213f * grey
        val green = 0.715f * grey
        val blue = 0.072f * grey
        val shift = ((1f - contrast) / 2f + brightness) * 255f
        return ColorMatrix(
            floatArrayOf(
                red + own, green, blue, 0f, shift,
                red, green + own, blue, 0f, shift,
                red, green, blue + own, 0f, shift,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
    }

    companion object {
        val Plain = GlassColors()
        val Vibrant = GlassColors(saturation = 1.5f)
    }
}

/** How a pane of glass looks. Two equal ones draw the same, so composing it again redraws nothing. */
@Immutable
internal data class GlassLook(
    val shape: Shape,
    val blurRadius: Dp = 0.dp,
    val colors: GlassColors = GlassColors.Plain,
    /** How much there is left of what is behind it. */
    val opacity: Float = 1f,
    val tint: Color = Color.Transparent,
    /** Over how much of the pane its edge is curved, and how far that bends what is behind it. */
    val bendDepth: Dp = 0.dp,
    val bend: Dp = 0.dp,
    /** Whether the curve may go on past the middle of the pane, and doesn't end there at the latest. */
    val bendsPastMiddle: Boolean = false,
    /** Curved towards its middle, as a lens is, and not just away from its edge. */
    val domed: Boolean = false,
    /** Whether the corners split colours, as a prism does, and how much all of the edge does. */
    val prism: Boolean = false,
    val rainbow: Float = 0f,
    /** How much there is of the light that falls on the edge, and of the thin line around it. */
    val light: Float = 0f,
    val rim: Float = 0f,
    /** How much there is of the shadow around the pane, and of the one on it. */
    val shadow: Float = 0f,
    val innerShadow: Float = 0f,
)

internal val GlassLook.bends: Boolean
    get() = glassCanBend && bendDepth > 0.dp && bend > 0.dp

/** Whether there is anything to a pane that a shader has to draw, or draws best. */
internal val GlassLook.needsOptics: Boolean
    get() = glassCanBend && (bends || light > 0f || rim > 0f || innerShadow > 0f || shape is LiquidBarShape)

/** The corners of a pane, clockwise from the top left. Any shape but a rounded rectangle counts as fully round. */
internal fun glassCorners(
    shape: Shape,
    size: Size,
    direction: LayoutDirection,
    density: Density,
    /** How large the pane is that they are for, with this one being 1. */
    part: Float = 1f,
): FloatArray {
    val largest = size.minDimension / 2f
    val corners = when (val outline = shape.createOutline(size, direction, density)) {
        is Outline.Rectangle -> FloatArray(4)
        is Outline.Rounded -> with(outline.roundRect) {
            floatArrayOf(
                topLeftCornerRadius.x.coerceAtMost(largest),
                topRightCornerRadius.x.coerceAtMost(largest),
                bottomRightCornerRadius.x.coerceAtMost(largest),
                bottomLeftCornerRadius.x.coerceAtMost(largest),
            )
        }
        is Outline.Generic -> FloatArray(4) { largest }
    }
    for (index in corners.indices) corners[index] *= part
    return corners
}

/** How bright the edge of a pane is where the light falls on it, and how wide and how soft that is. */
internal const val GlassLight = 0.5f
private val LightWidth = 0.5.dp
private val LightBlur = 0.25.dp

internal fun Density.glassLightWidth(size: Size): Float = ceil(LightWidth.toPx().coerceAtMost(size.minDimension / 2f))

internal fun Density.glassLightSoftness(): Float = 1.6f * glassBlurSigma(LightBlur.toPx())

/** The line around a pane: how strong it is at its top and at its bottom, and how wide. */
internal const val GlassRimTop = 0.27f
internal const val GlassRimBottom = 0.02f
internal val GlassRimWidth = 0.75.dp

/** The shadow around a pane, and the one that its upper edge throws on it. */
private const val ShadowDarkness = 0.10f
private val ShadowRadius = 24.dp
private val ShadowDrop = 4.dp
private const val InnerShadowDarkness = 0.15f
private val InnerShadowRadius = 8.dp

internal class GlassShadowMeasures(
    val darkness: Float,
    val radius: Float,
    val drop: Float,
    /** Further out than this there is less of it than one step of a colour. */
    val reach: Float,
)

internal fun Density.glassShadow(strength: Float): GlassShadowMeasures {
    val radius = ShadowRadius.toPx()
    return GlassShadowMeasures(
        darkness = (ShadowDarkness * strength).coerceAtMost(1f),
        radius = radius,
        drop = ShadowDrop.toPx(),
        reach = ceil(radius * 1.3f),
    )
}

/**
 * Where a point lies in a pane: how deep in it, and which way its nearest edge is, which most points never need. Around
 * a corner that turns more gently than the corner itself does, or the bend would show a crease there. `dropAt` is the
 * part of the pane that the point belongs to: the point from the middle of that, and half its size.
 */
private const val RoundedGeometry = """
float depthIn(float2 fromMiddle, float2 extent, float corner) {
    float2 past = abs(fromMiddle) - extent + corner;
    return corner - length(max(past, 0.0)) - min(max(past.x, past.y), 0.0);
}

float2 edgeIn(float2 fromMiddle, float2 extent, float corner) {
    float2 past = abs(fromMiddle) - extent + min(1.5 * corner, min(extent.x, extent.y));
    float2 way = max(past, 0.0);
    if (way.x + way.y <= 0.0) {
        way = past.x < past.y ? float2(0.0, 1.0) : float2(1.0, 0.0);
    }
    return normalize(way) * float2(fromMiddle.x < 0.0 ? -1.0 : 1.0, fromMiddle.y < 0.0 ? -1.0 : 1.0);
}
"""

internal const val PaneGeometry = """
uniform float2 size;
uniform float4 corners;
$RoundedGeometry
float4 dropAt(float2 at) {
    return float4(at - 0.5 * size, 0.5 * size);
}

float cornerAt(float2 fromMiddle) {
    float2 pair = fromMiddle.y < 0.0 ? corners.xy : corners.wz;
    return fromMiddle.x < 0.0 ? pair.x : pair.y;
}

float depthAt(float2 at) {
    float2 fromMiddle = at - 0.5 * size;
    return depthIn(fromMiddle, 0.5 * size, cornerAt(fromMiddle));
}

float2 edgeAt(float2 at) {
    float2 fromMiddle = at - 0.5 * size;
    return edgeIn(fromMiddle, 0.5 * size, cornerAt(fromMiddle));
}
"""

/**
 * The same for a [LiquidBarShape]: two drops, and the neck between them while they touch. That is what two circles
 * above and two below it leave, so that it goes over into the drops without a corner.
 */
internal const val BarGeometry = """
uniform float2 size;
uniform float corner;
uniform float bodyEnd;
uniform float mirrored;
uniform float4 neck;
$RoundedGeometry
float4 dropAt(float2 at) {
    float x = mirrored > 0.5 ? size.x - at.x : at.x;
    float2 body = 0.5 * float2(bodyEnd, size.y);
    float2 ball = 0.5 * size.yy;
    float2 fromBody = float2(x, at.y) - body;
    float2 fromBall = float2(x - size.x + ball.x, at.y - ball.y);
    float4 drop = depthIn(fromBall, ball, corner) > depthIn(fromBody, body, corner)
        ? float4(fromBall, ball) : float4(fromBody, body);
    return mirrored > 0.5 ? float4(-drop.x, drop.yzw) : drop;
}

// From the middle of the hollow above or below the neck, and 1 for its distance if its curve is what is nearest.
float3 hollowAt(float2 at) {
    float x = mirrored > 0.5 ? size.x - at.x : at.x;
    float apart = neck.z + neck.w;
    float2 away = float2(x - neck.x, min(at.y, size.y - at.y) - corner + apart);
    bool between = neck.w > 0.0 && away.y > 0.0 && abs(away.x) * apart < neck.y * away.y;
    return float3(away, between ? (away.y <= apart + 0.5 ? 1.0 : 2.0) : 0.0);
}

float depthAt(float2 at) {
    float4 drop = dropAt(at);
    float depth = depthIn(drop.xy, drop.zw, corner);
    float3 hollow = hollowAt(at);
    return hollow.z == 1.0 ? length(hollow.xy) - neck.w : (hollow.z == 2.0 ? max(depth, 0.0) : depth);
}

float2 edgeAt(float2 at) {
    float3 hollow = hollowAt(at);
    if (hollow.z == 1.0) {
        return -normalize(hollow.xy) * float2(mirrored > 0.5 ? -1.0 : 1.0, at.y < 0.5 * size.y ? 1.0 : -1.0);
    }
    float4 drop = dropAt(at);
    return edgeIn(drop.xy, drop.zw, corner);
}
"""

/** The optics: a rim curved like a quarter of a circle, a tint, a line around it, and light from two corners. */
internal const val GlassFinish = """
uniform float2 bend;
uniform float rainbow;
uniform float4 tint;
uniform float3 light;

float2 bentBy(float depth, float2 way) {
    if (depth >= bend.x) {
        return float2(0.0);
    }
    float slope = 1.0 - max(depth, 0.0) / bend.x;
    return -bend.y * (1.0 - sqrt(max(1.0 - slope * slope, 0.0))) * way;
}

half4 lit(half4 color, float depth, float2 edge) {
    float near = 1.0 - smoothstep(light.y - light.z, light.y + light.z, depth);
    return min(color + half4(half(light.x * near * abs(edge.x + edge.y) * 0.70710678)), half4(1.0));
}
"""

/** Everything a pane does to what lies in its layer, in the one pass that the layer needs anyway. */
private const val PaneMain = """
uniform shader content;

// Richer colours can come in here brighter than there is, when no blur has been done to them in between.
half4 behind(float2 at) {
    return clamp(content.eval(at), 0.0, 1.0);
}
uniform float2 origin;
uniform float opacity;
uniform float slack;
uniform float domed;
uniform float prism;
uniform float3 rim;
uniform float2 inner;

float under(float depth, float sigma) {
    return 1.0 / (1.0 + exp(-1.7 * depth / sigma));
}

// The colours of the rainbow, from red at 1 to violet at -1, and what each of them adds to red, green and blue.
half4 split(float2 at, float2 apart) {
    half4 sum = half4(0.0);
    for (int i = 0; i < 7; i++) {
        float hue = 1.0 - float(i) / 3.0;
        half4 seen = behind(at + apart * hue);
        half3 share = half3(
            hue > 0.2 ? 0.2857143 : (hue < -0.9 ? 0.1428571 : 0.0),
            hue > 0.9 || hue < -0.5 ? 0.0 : (hue > 0.5 ? 0.1428571 : 0.2857143),
            hue < -0.2 ? 0.3333333 : 0.0);
        sum += half4(seen.rgb * share, seen.a * 0.1428571);
    }
    return sum;
}

half4 main(float2 coord) {
    float2 at = coord - origin;
    float depth = depthAt(at);
    // Most of a pane is flat, and lies far from everything that there is at its edge.
    if (depth > max(bend.x, max(light.y + light.z, rim.z + 0.5)) && inner.x <= 0.0) {
        return half4(tint) + behind(coord) * half(opacity * (1.0 - tint.a));
    }
    half shown = half(clamp(depth + slack, 0.0, 1.0));
    if (shown <= 0.0) {
        return half4(0.0);
    }
    half4 color;
    float2 edge = edgeAt(at);
    if (depth < bend.x) {
        float2 way = edge;
        float4 drop = float4(0.0, 0.0, 1.0, 1.0);
        if (domed + prism > 0.0) {
            drop = dropAt(at);
        }
        if (domed > 0.0) {
            way = normalize(edge + drop.xy / max(length(drop.xy), 0.0001));
        }
        float2 bent = bentBy(depth, way);
        float2 apart = bent * (prism * drop.x * drop.y / (drop.z * drop.w) - rainbow);
        color = prism + rainbow > 0.0 ? split(coord + bent, apart) : behind(coord + bent);
    } else {
        color = behind(coord);
    }
    color = half4(tint) + color * half(opacity * (1.0 - tint.a));
    if (rim.z > 0.0) {
        float line = mix(rim.x, rim.y, clamp(at.y / size.y, 0.0, 1.0)) * clamp(rim.z + 0.5 - depth, 0.0, 1.0);
        color = half4(half(line)) + color * half(1.0 - line);
    }
    color = lit(color, depth, edge);
    if (inner.x > 0.0) {
        float dark = inner.x * max(under(depth, inner.y * 0.57735) - under(depthAt(at - float2(0.0, inner.y)), inner.y * 0.57735), 0.0);
        color.rgb *= half(1.0 - dark);
        color.a = color.a + half(dark) * (1.0 - color.a);
    }
    return color * shown;
}
"""

/** The light on the edge alone, to be added to what is there. */
private const val LightMain = """
half4 main(float2 at) {
    float depth = depthAt(at);
    if (depth > light.y + light.z || depth < -0.5) {
        return half4(0.0);
    }
    return lit(half4(0.0), depth, edgeAt(at)) * half(clamp(depth + 0.5, 0.0, 1.0));
}
"""

/**
 * A shadow is as dark as it lies deep under the pane. It is worked out for a small picture, of which each pixel stands
 * for `shadow.w` of the screen's. For a pane that it would be seen through it leaves out what lies under that.
 */
private const val ShadowMain = """
uniform float4 shadow;
uniform float3 place;
half4 main(float2 coord) {
    float2 at = coord * shadow.w - place.xy;
    float dark = shadow.x / (1.0 + exp(-1.7 * depthAt(at - float2(0.0, shadow.z)) / shadow.y));
    return half4(0.0, 0.0, 0.0, half(place.z > 0.5 ? dark * clamp(0.5 - depthAt(at), 0.0, 1.0) : dark));
}
"""

/** The programs for one of the two geometries. What is drawn takes their uniforms over, so one of each does for all. */
internal class GlassPrograms private constructor(private val forBar: Boolean) {
    private val geometry = if (forBar) BarGeometry else PaneGeometry
    private val pane by lazy(LazyThreadSafetyMode.NONE) { GlassProgram(geometry + GlassFinish + PaneMain) }
    private val lightOnly by lazy(LazyThreadSafetyMode.NONE) { GlassProgram(geometry + GlassFinish + LightMain) }
    private val shadowOnly by lazy(LazyThreadSafetyMode.NONE) { GlassProgram(geometry + ShadowMain) }

    /** [before] and then the glass of [look], for a layer that starts [margin] outside the pane. */
    fun pane(
        look: GlassLook,
        size: Size,
        direction: LayoutDirection,
        density: Density,
        margin: Float,
        clipped: Boolean,
        before: RenderEffect?,
        /** Those of the shape itself, unless these are given. */
        corners: FloatArray? = null,
    ): RenderEffect = with(density) {
        pane.setShape(look.shape, size, direction, density, corners)
        pane.setFinish(look, size, density)
        pane.set("origin", margin, margin)
        pane.set("opacity", look.opacity)
        // A clip draws the edge itself, and only needs this to go a little further than that.
        pane.set("slack", if (clipped) 1.5f else 0.5f)
        pane.set("domed", if (look.domed) 1f else 0f)
        pane.set("prism", if (look.prism) 1f else 0f)
        pane.set(
            "rim",
            GlassRimTop * look.rim,
            GlassRimBottom * look.rim,
            if (look.rim > 0f) GlassRimWidth.toPx() else 0f,
        )
        // It grows along with its strength.
        pane.set(
            "inner",
            (InnerShadowDarkness * look.innerShadow).coerceAtMost(1f),
            (InnerShadowRadius.toPx() * look.innerShadow.coerceAtMost(1f)).coerceAtLeast(1f),
        )
        pane.effect(before)
    }

    fun light(look: GlassLook, size: Size, direction: LayoutDirection, density: Density): Shader {
        lightOnly.setShape(look.shape, size, direction, density)
        lightOnly.setFinish(look, size, density)
        return lightOnly.shader()
    }

    fun shadow(
        look: GlassLook,
        size: Size,
        direction: LayoutDirection,
        density: Density,
        measures: GlassShadowMeasures,
        shrink: Float,
        hollow: Boolean,
    ): Shader {
        shadowOnly.setShape(look.shape, size, direction, density)
        shadowOnly.set("shadow", measures.darkness, glassBlurSigma(measures.radius), measures.drop, shrink)
        shadowOnly.set("place", measures.reach, measures.reach, if (hollow) 1f else 0f)
        return shadowOnly.shader()
    }

    private fun GlassProgram.setShape(
        shape: Shape,
        size: Size,
        direction: LayoutDirection,
        density: Density,
        given: FloatArray? = null,
    ) {
        set("size", size.width, size.height)
        if (forBar) {
            val bar = (shape as LiquidBarShape).silhouette(size, density)
            set("corner", bar.cornerRadius)
            set("bodyEnd", bar.bodyEnd)
            set("mirrored", if (bar.mirrored) 1f else 0f)
            set("neck", bar.neckX, bar.neckReach, bar.neckHalf, bar.neckFillet)
        } else {
            val corners = given ?: glassCorners(shape, size, direction, density)
            set("corners", corners[0], corners[1], corners[2], corners[3])
        }
    }

    companion object {
        private val forPanes by lazy(LazyThreadSafetyMode.NONE) { GlassPrograms(forBar = false) }
        private val forBars by lazy(LazyThreadSafetyMode.NONE) { GlassPrograms(forBar = true) }

        fun of(shape: Shape): GlassPrograms = if (shape is LiquidBarShape) forBars else forPanes
    }
}

/** What [GlassFinish] is told of a pane. */
internal fun GlassProgram.setFinish(look: GlassLook, size: Size, density: Density) = with(density) {
    val tint = look.tint
    val most = if (look.bendsPastMiddle) Float.MAX_VALUE else size.minDimension / 2f
    set("bend", if (look.bends) look.bendDepth.toPx().coerceAtMost(most) else 0f, look.bend.toPx())
    set("rainbow", look.rainbow)
    set("tint", tint.red * tint.alpha, tint.green * tint.alpha, tint.blue * tint.alpha, tint.alpha)
    set("light", GlassLight * look.light, glassLightWidth(size), glassLightSoftness())
}
