package com.nuvio.app.features.xray

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.nuvio.app.features.player.toJpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.roundToInt

private const val FaceSizePx = 400
private const val FaceJpegQuality = 85

/** The face at [box] (thousandths of the picture) with a little around it, as a square JPEG. */
internal suspend fun cutOutFace(jpeg: ByteArray, box: List<Int>): ByteArray? = withContext(Dispatchers.Default) {
    val picture = jpeg.decodeToImageBitmap()
    val (left, top, side) = faceSquare(picture.width, picture.height, box)
    val face = ImageBitmap(FaceSizePx, FaceSizePx)
    Canvas(face).drawImageRect(
        image = picture,
        srcOffset = IntOffset(left, top),
        srcSize = IntSize(side, side),
        dstOffset = IntOffset.Zero,
        dstSize = IntSize(FaceSizePx, FaceSizePx),
        paint = Paint().apply { filterQuality = FilterQuality.High },
    )
    face.toJpeg(FaceJpegQuality)
}

/** Left, top and side in pixels of a square one and a half times as large as the face, inside the picture. */
internal fun faceSquare(width: Int, height: Int, box: List<Int>): Triple<Int, Int, Int> {
    val (x, w) = box[0] * width / 1000f to box[2] * width / 1000f
    val (y, h) = box[1] * height / 1000f to box[3] * height / 1000f
    val largest = minOf(width, height)
    val side = (maxOf(w, h) * 1.5f).roundToInt().coerceIn(minOf(8, largest), largest)
    val left = (x + w / 2 - side / 2f).roundToInt().coerceIn(0, width - side)
    val top = (y + h / 2 - side / 2f).roundToInt().coerceIn(0, height - side)
    return Triple(left, top, side)
}
