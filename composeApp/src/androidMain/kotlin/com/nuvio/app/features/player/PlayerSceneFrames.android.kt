package com.nuvio.app.features.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

internal actual fun ImageBitmap.toJpeg(quality: Int): ByteArray? = asAndroidBitmap().toJpeg(quality)

private fun Bitmap.toJpeg(quality: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    return if (compress(Bitmap.CompressFormat.JPEG, quality, out)) out.toByteArray() else null
}

private const val VideoFrameWaitMs = 10_000L
private const val VideoFramePollMs = 100L

/** Waits until [isUp] says that the player's picture is the one of its position. False when that takes too long. */
internal suspend fun awaitVideoFrame(isUp: suspend () -> Boolean): Boolean = withTimeoutOrNull(VideoFrameWaitMs) {
    while (!isUp()) delay(VideoFramePollMs)
    true
} ?: false

/**
 * What this video surface shows, as a JPEG at most [maxWidthPx] wide. Only the surface's own buffer is
 * read, so nothing drawn over it is in the picture. Null for protected video, which reads as black.
 */
internal suspend fun View.captureVideoJpeg(maxWidthPx: Int): ByteArray? {
    val bitmap = withContext(Dispatchers.Main) {
        if (width <= 0 || height <= 0) return@withContext null
        val targetHeight = (maxWidthPx * height / width.toFloat()).roundToInt().coerceAtLeast(1)
        when (val view = this@captureVideoJpeg) {
            is SurfaceView -> {
                val target = Bitmap.createBitmap(maxWidthPx, targetHeight, Bitmap.Config.ARGB_8888)
                target.takeIf { view.copyFrameInto(it, Handler(Looper.getMainLooper())) }
            }
            is TextureView -> view.getBitmap(maxWidthPx, targetHeight)
            else -> null
        }
    } ?: return null
    return withContext(Dispatchers.Default) {
        try {
            if (bitmap.isBlankCapture()) null else bitmap.toJpeg(SceneFrameJpegQuality)
        } finally {
            bitmap.recycle()
        }
    }
}

/** Reads a picture file, usually a full 4K frame, down to at most [maxWidthPx] wide. */
internal fun File.readScaledJpeg(maxWidthPx: Int): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (bounds.outWidth / (inSampleSize * 2) >= maxWidthPx) inSampleSize *= 2
    }
    val decoded = BitmapFactory.decodeFile(path, options) ?: return null
    val scaled = if (decoded.width <= maxWidthPx) {
        decoded
    } else {
        val height = (maxWidthPx * decoded.height / decoded.width.toFloat()).roundToInt().coerceAtLeast(1)
        Bitmap.createScaledBitmap(decoded, maxWidthPx, height, true)
    }
    return if (scaled.isBlankCapture()) null else scaled.toJpeg(SceneFrameJpegQuality)
}
