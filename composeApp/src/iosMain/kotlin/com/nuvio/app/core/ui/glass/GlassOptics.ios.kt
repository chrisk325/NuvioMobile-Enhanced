package com.nuvio.app.core.ui.glass

import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.asSkiaColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaImageFilter
import androidx.compose.ui.graphics.skiaPaint
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

internal actual val glassCanBlur: Boolean get() = true

internal actual val glassCanBend: Boolean get() = true

/** Skia draws a layer with an effect from the start for each of those who show it. */
internal actual val glassLayersAreKept: Boolean get() = false

internal actual class GlassProgram actual constructor(source: String) {
    private val builder = RuntimeShaderBuilder(RuntimeEffect.makeForShader(source))

    actual fun set(name: String, x: Float) = builder.uniform(name, x)

    actual fun set(name: String, x: Float, y: Float) = builder.uniform(name, x, y)

    actual fun set(name: String, x: Float, y: Float, z: Float) = builder.uniform(name, x, y, z)

    actual fun set(name: String, x: Float, y: Float, z: Float, w: Float) = builder.uniform(name, x, y, z, w)

    actual fun shader(): Shader = builder.makeShader().asComposeShader()

    actual fun effect(before: RenderEffect?): RenderEffect =
        ImageFilter.makeRuntimeShader(builder, "content", before?.skiaImageFilter).asComposeRenderEffect()
}

internal actual fun DrawScope.takesGlassPrograms(): Boolean = true

internal actual fun glassBlurEffect(sigma: Float, colors: GlassColors): RenderEffect? {
    val coloured = if (colors == GlassColors.Plain) {
        null
    } else {
        ImageFilter.makeColorFilter(ColorFilter.colorMatrix(colors.matrix()).asSkiaColorFilter(), null, null)
    }
    val blurred = if (glassBlurRadius(sigma) <= 0f) {
        coloured
    } else {
        ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP, coloured, null)
    }
    return blurred?.asComposeRenderEffect()
}

internal actual fun Paint.soften(radius: Float) {
    skiaPaint.maskFilter = if (radius > 0f) MaskFilter.makeBlur(FilterBlurMode.NORMAL, radius) else null
}
