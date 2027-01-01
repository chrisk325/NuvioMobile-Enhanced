package com.nuvio.app.core.ui.glass

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How finely the glass is worked out, against how much there is to do for it. */
enum class GlassQuality(
    /** How wide a blur is, in pixels of the picture that it is made of, and how much that is shrunk at the most. */
    internal val sigmaPerPixel: Float,
    internal val mostShrink: Int,
) {
    LIGHT(5f, 10),
    BALANCED(3.5f, 6),
    FINE(2.5f, 3),
}

/**
 * What the user has made of the app's glass. All of it goes through the engine, so all of the app follows. Every
 * number is a factor of how each surface is designed: at 1 it looks just like that.
 */
@Immutable
@Serializable
data class GlassTuning(
    val quality: GlassQuality = GlassQuality.BALANCED,
    val blur: Float = 1f,
    /** How far the edge of a pane bends what is behind it. */
    val bend: Float = 1f,
    /** How wide that edge is. */
    val edge: Float = 1f,
    /** How much further blue is bent than red: 0 for not at all, which is how most glass is designed. */
    val rainbow: Float = 0f,
    val colour: Float = 1f,
    val tint: Float = 1f,
    val light: Float = 1f,
    val shadow: Float = 1f,
) {
    fun sanitized(): GlassTuning = copy(
        blur = blur.within(MostFactor, 1f),
        bend = bend.within(MostFactor, 1f),
        edge = edge.within(MostFactor, 1f),
        rainbow = rainbow.within(1f, 0f),
        colour = colour.within(MostFactor, 1f),
        tint = tint.within(MostFactor, 1f),
        light = light.within(MostFactor, 1f),
        shadow = shadow.within(MostFactor, 1f),
    )

    companion object {
        const val MostFactor = 2f
        val Default = GlassTuning()

        /** Read by the glass while it draws. */
        var current: GlassTuning by mutableStateOf(Default)
    }
}

private fun Float.within(most: Float, otherwise: Float): Float = if (isFinite()) coerceIn(0f, most) else otherwise

/** How far apart red and blue come at the most, as a part of the bend. */
private const val MostRainbow = 0.35f

internal fun GlassTuning.tinted(color: Color): Color =
    if (tint == 1f || color.alpha <= 0f) color else color.copy(alpha = (color.alpha * tint).coerceAtMost(1f))

internal fun GlassTuning.lit(strength: Float): Float = (strength * light).coerceAtMost(1f)

internal fun GlassLook.tuned(by: GlassTuning): GlassLook =
    if (by == GlassTuning.Default) {
        this
    } else {
        copy(
            blurRadius = blurRadius * by.blur,
            colors = colors.copy(saturation = colors.saturation * by.colour),
            tint = by.tinted(tint),
            bendDepth = bendDepth * by.edge,
            bend = bend * by.bend,
            rainbow = (rainbow + by.rainbow * MostRainbow).coerceAtMost(MostRainbow),
            light = by.lit(light),
            rim = by.lit(rim),
            shadow = (shadow * by.shadow).coerceAtMost(MostShadow),
            innerShadow = (innerShadow * by.shadow).coerceAtMost(MostShadow),
        )
    }

private const val MostShadow = 2f

private val glassTuningJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

internal fun encodeGlassTuning(tuning: GlassTuning): String =
    glassTuningJson.encodeToString(GlassTuning.serializer(), tuning.sanitized())

internal fun decodeGlassTuning(encoded: String?): GlassTuning =
    if (encoded.isNullOrBlank()) {
        GlassTuning.Default
    } else {
        runCatching { glassTuningJson.decodeFromString(GlassTuning.serializer(), encoded).sanitized() }
            .getOrDefault(GlassTuning.Default)
    }
