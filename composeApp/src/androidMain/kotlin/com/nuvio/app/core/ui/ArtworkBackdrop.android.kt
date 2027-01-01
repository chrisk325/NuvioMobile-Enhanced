package com.nuvio.app.core.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import coil3.Image
import coil3.toBitmap
import com.nuvio.app.core.ui.glass.blurBackdropPixels

internal actual fun prepareArtworkBackdrop(image: Image, blurDivisor: Int): ImageBitmap {
    val bitmap = requireNotNull(image.toBitmap().copy(Bitmap.Config.ARGB_8888, true))
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    blurBackdropPixels(pixels, bitmap.width, bitmap.height, blurDivisor)
    bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return bitmap.asImageBitmap()
}

internal actual fun imageBitmapOf(pixels: IntArray, width: Int, height: Int): ImageBitmap =
    Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
