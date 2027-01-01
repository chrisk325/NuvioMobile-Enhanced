package com.nuvio.app.core.ui.glass

import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * Blurs for pictures that stay as they are, such as the artwork behind a page. Each is worked out once and is then an
 * ordinary picture. For what is on the screen and changes there are glassPane and softened.
 */

/** The radius at which three even averages are as strong as a Gaussian blur of [sigma]. */
internal fun boxBlurRadius(sigma: Float): Int = ((sqrt(1f + 4f * sigma * sigma) - 1f) / 2f).roundToInt()

/** Artwork of ARGB [pixels], blurred by a [blurDivisor]th of its shorter side, or left as it is with 0. */
internal fun blurBackdropPixels(
    pixels: IntArray,
    width: Int,
    height: Int,
    blurDivisor: Int = BackdropBlurDivisor,
) {
    require(width > 0 && height > 0 && pixels.size == width * height)
    if (blurDivisor == 0) return
    softenPicture(pixels, width, height, (minOf(width, height) / blurDivisor).coerceAtLeast(2), keepsBrightness = false)
}

internal const val BackdropBlurDivisor = 36

/** As strong as a blur on the screen of that [radius], for a picture that is to be shown in the place of one. */
internal fun boxBlurPixels(pixels: IntArray, width: Int, height: Int, radius: Int) =
    softenPicture(pixels, width, height, radius, keepsBrightness = true)

/**
 * Three even averages over [radius] pixels to either side, both ways, which come to a Gaussian blur and take as long for
 * any radius. The edges go on past the picture. Averages are rounded where it [keepsBrightness]; cut off, as artwork has
 * always been here, they leave it a touch darker.
 */
internal fun softenPicture(pixels: IntArray, width: Int, height: Int, radius: Int, keepsBrightness: Boolean) {
    if (radius <= 0) return
    val turned = IntArray(pixels.size)
    // Each pass leaves the picture on its side, so that all of them read along a row.
    repeat(3) {
        averageRows(pixels, turned, width, height, radius, keepsBrightness)
        averageRows(turned, pixels, height, width, radius, keepsBrightness)
    }
}

private fun averageRows(
    source: IntArray,
    target: IntArray,
    length: Int,
    rows: Int,
    radius: Int,
    keepsBrightness: Boolean,
) {
    val count = radius * 2 + 1
    val first = if (keepsBrightness) count / 2 else 0
    val margin = radius + 1
    val row = IntArray(length + 2 * margin)
    for (y in 0 until rows) {
        val start = y * length
        row.fill(source[start], 0, margin)
        source.copyInto(row, margin, start, start + length)
        row.fill(source[start + length - 1], margin + length, row.size)
        var alpha = first
        var red = first
        var green = first
        var blue = first
        for (at in 1..count) {
            val pixel = row[at]
            alpha += pixel ushr 24
            red += (pixel ushr 16) and 255
            green += (pixel ushr 8) and 255
            blue += pixel and 255
        }
        var to = y
        for (x in 0 until length) {
            target[to] = ((alpha / count) shl 24) or ((red / count) shl 16) or ((green / count) shl 8) or (blue / count)
            to += rows
            val leaving = row[x + 1]
            val entering = row[x + 1 + count]
            alpha += (entering ushr 24) - (leaving ushr 24)
            red += ((entering ushr 16) and 255) - ((leaving ushr 16) and 255)
            green += ((entering ushr 8) and 255) - ((leaving ushr 8) and 255)
            blue += (entering and 255) - (leaving and 255)
        }
    }
}
