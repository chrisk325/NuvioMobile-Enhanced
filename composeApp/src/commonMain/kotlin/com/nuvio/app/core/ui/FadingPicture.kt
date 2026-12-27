package com.nuvio.app.core.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.nuvio.app.isIos
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/**
 * Has a large picture fade out towards its lower end by [mask], which is opaque above the [fadeFrom] part of the
 * height and clear below [fadeTo]. A [shade] lies on the picture and fades with it; it is clear above [shadeFrom].
 *
 * A picture that moves is blended again on every frame, so only the part that does fade goes through a layer.
 * The rest is drawn straight to the page, and nothing is drawn below the end of the fade. The top [hiddenTopPx]
 * are above the screen and left out too.
 */
internal fun Modifier.fadeOutBelow(
    fadeFrom: Float,
    fadeTo: Float,
    shade: Brush? = null,
    shadeFrom: Float = 0f,
    hiddenTopPx: () -> Float = { 0f },
    mask: CacheDrawScope.() -> Brush,
): Modifier = graphicsLayer { }.drawWithCache {
    val whole = size
    val fade = mask()
    // Whole pixels, for the two parts to meet without a seam. iOS softens the edge of a clip, which would show one.
    val start = if (isIos) 0f else floor(whole.height * fadeFrom)
    val end = ceil(whole.height * fadeTo).coerceAtMost(whole.height)
    val shadeStart = floor(whole.height * shadeFrom)
    val fadingPart = obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen }
    val fadingSize = IntSize(ceil(whole.width).toInt(), ceil(end - start).toInt())

    fun ContentDrawScope.drawShaded(top: Float, bottom: Float) {
        clipRect(left = 0f, top = top, right = whole.width, bottom = bottom) {
            this@drawShaded.drawContent()
        }
        if (shade != null && bottom > shadeStart) {
            clipRect(left = 0f, top = max(top, shadeStart), right = whole.width, bottom = bottom) {
                drawRect(shade, topLeft = Offset.Zero, size = whole)
            }
        }
    }

    onDrawWithContent {
        val top = hiddenTopPx().coerceAtLeast(0f)
        if (top < start) drawShaded(top, start)
        val fadingTop = max(top, start)
        if (fadingTop < end && fadingSize.width > 0) {
            with(this@drawWithCache) {
                fadingPart.record(size = fadingSize) {
                    translate(left = 0f, top = -start) {
                        this@record.drawShaded(fadingTop, end)
                        clipRect(left = 0f, top = fadingTop, right = whole.width, bottom = end) {
                            drawRect(fade, topLeft = Offset.Zero, size = whole, blendMode = BlendMode.DstIn)
                        }
                    }
                }
            }
            fadingPart.topLeft = IntOffset(0, start.toInt())
            drawLayer(fadingPart)
        }
    }
}
