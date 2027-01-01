package com.nuvio.app.core.ui.glass

import android.annotation.SuppressLint
import android.graphics.BlurMaskFilter
import android.graphics.ColorMatrixColorFilter
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.nativePaint
import android.graphics.RenderEffect as PlatformEffect

@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
internal actual val glassCanBlur: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
internal actual val glassCanBend: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

internal actual val glassLayersAreKept: Boolean get() = true

/** Only used where [glassCanBend] says so. */
@SuppressLint("NewApi")
internal actual class GlassProgram actual constructor(source: String) {
    private val shader = RuntimeShader(source)

    actual fun set(name: String, x: Float) = shader.setFloatUniform(name, x)

    actual fun set(name: String, x: Float, y: Float) = shader.setFloatUniform(name, x, y)

    actual fun set(name: String, x: Float, y: Float, z: Float) = shader.setFloatUniform(name, x, y, z)

    actual fun set(name: String, x: Float, y: Float, z: Float, w: Float) = shader.setFloatUniform(name, x, y, z, w)

    actual fun shader(): Shader = shader

    actual fun effect(before: RenderEffect?): RenderEffect {
        val own = PlatformEffect.createRuntimeShaderEffect(shader, "content")
        return if (before == null) {
            own
        } else {
            PlatformEffect.createChainEffect(own, before.asAndroidRenderEffect())
        }.asComposeRenderEffect()
    }

    /** The shader itself, for what only this platform gives it. */
    val platformShader: RuntimeShader get() = shader
}

internal actual fun DrawScope.takesGlassPrograms(): Boolean =
    glassCanBend && drawContext.canvas.nativeCanvas.isHardwareAccelerated

/** Only used where [glassCanBlur] says so. */
@SuppressLint("NewApi")
internal actual fun glassBlurEffect(sigma: Float, colors: GlassColors): RenderEffect? {
    val coloured = if (colors == GlassColors.Plain) {
        null
    } else {
        PlatformEffect.createColorFilterEffect(ColorMatrixColorFilter(colors.matrix().values))
    }
    val radius = glassBlurRadius(sigma)
    val blurred = when {
        radius <= 0f -> coloured
        coloured == null -> PlatformEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.CLAMP)
        else -> PlatformEffect.createBlurEffect(radius, radius, coloured, android.graphics.Shader.TileMode.CLAMP)
    }
    return blurred?.asComposeRenderEffect()
}

internal actual fun Paint.soften(radius: Float) {
    nativePaint.maskFilter = if (radius > 0f) BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL) else null
}
