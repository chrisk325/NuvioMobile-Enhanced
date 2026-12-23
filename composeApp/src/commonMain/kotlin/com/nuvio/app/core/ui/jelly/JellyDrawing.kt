package com.nuvio.app.core.ui.jelly

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import kotlin.math.min

internal fun DrawScope.drawJellyGlow(frame: JellyFrame, color: Color) {
    if (frame.glowOpacity <= 0f || color.alpha <= 0f) return
    val alpha = 0.15f * frame.glowOpacity * color.alpha
    drawRect(
        brush = Brush.radialGradient(
            0f to color.copy(alpha = alpha),
            0.45f to color.copy(alpha = alpha * 0.43f),
            1f to color.copy(alpha = 0f),
            center = Offset(frame.originX.dp.toPx(), frame.glowY.dp.toPx()),
            radius = 300.dp.toPx(),
        ),
        topLeft = Offset(-48.dp.toPx(), -16.dp.toPx()),
        size = Size(size.width + 96.dp.toPx(), size.height + 32.dp.toPx()),
    )
}

internal fun DrawScope.jellyPillPath(
    motion: JellyMotion,
    cornerRadiusPercent: Float = 50f,
): Path {
    val frame = motion.frame
    val track = motion.track(size.width, size.height, density)
    val tabWidth = track.slotWidth(frame.position)
    val itemHeight = size.height - 2 * track.inset
    val centerX = track.center(frame.position)
    val visibility = track.visibility(frame.position)
    val scaleX = frame.pillScaleX * visibility
    val scaleY = frame.pillScaleY * visibility
    val halfWidth = tabWidth * scaleX / 2
    val halfHeight = itemHeight * scaleY / 2
    val radius = min(tabWidth, itemHeight) * cornerRadiusPercent.coerceIn(0f, 50f) / 100f
    return Path().apply {
        addRoundRect(
            RoundRect(
                left = centerX - halfWidth,
                top = size.height / 2 - halfHeight,
                right = centerX + halfWidth,
                bottom = size.height / 2 + halfHeight,
                cornerRadius = CornerRadius(radius * scaleX, radius * scaleY),
            ),
        )
    }
}

internal fun DrawScope.drawJellyPill(
    motion: JellyMotion,
    surfaceColor: Color,
    glowColor: Color,
    content: () -> Unit,
) {
    clipPath(jellyPillPath(motion)) {
        drawRect(
            color = surfaceColor,
            topLeft = Offset(-48.dp.toPx(), -16.dp.toPx()),
            size = Size(size.width + 96.dp.toPx(), size.height + 32.dp.toPx()),
        )
        drawJellyGlow(motion.frame, glowColor)
        content()
    }
}
