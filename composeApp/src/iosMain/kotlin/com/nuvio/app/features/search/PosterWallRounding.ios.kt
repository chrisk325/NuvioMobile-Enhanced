package com.nuvio.app.features.search

import coil3.size.Size
import coil3.size.pxOrElse
import coil3.transform.Transformation
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Image
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import kotlin.math.max

internal actual fun posterWallRounding(radius: Float): Transformation = SkiaRoundedCrop(radius)

/** Coil's own rounding exists on Android only. */
private class SkiaRoundedCrop(private val radius: Float) : Transformation() {
    override val cacheKey: String = "poster_wall_rounding_$radius"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val width = size.width.pxOrElse { input.width }
        val height = size.height.pxOrElse { input.height }
        // The middle part of the poster that has the shape asked for.
        val scale = max(width / input.width.toFloat(), height / input.height.toFloat())
        val sourceWidth = width / scale
        val sourceHeight = height / scale
        val source = Rect.makeXYWH(
            (input.width - sourceWidth) / 2f,
            (input.height - sourceHeight) / 2f,
            sourceWidth,
            sourceHeight
        )
        val target = Rect.makeWH(width.toFloat(), height.toFloat())

        val output = Bitmap()
        output.allocN32Pixels(width, height)
        val canvas = Canvas(output)
        canvas.clear(0)
        canvas.clipRRect(RRect.makeXYWH(0f, 0f, target.width, target.height, radius), true)
        canvas.drawImageRect(Image.makeFromBitmap(input), source, target, SamplingMode.LINEAR, null, true)
        output.setImmutable()
        return output
    }
}
