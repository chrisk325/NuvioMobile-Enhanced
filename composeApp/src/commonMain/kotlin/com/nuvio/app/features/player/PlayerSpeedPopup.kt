package com.nuvio.app.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.MenuPlacement
import com.nuvio.app.core.ui.MenuPopup
import com.nuvio.app.core.ui.nuvio
import kotlin.math.abs
import com.nuvio.app.core.ui.glass.ambientLiquidGlass

internal val PlayerPlaybackSpeedOptions: List<Float> =
    listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

@Composable
internal fun PlayerSpeedPopup(
    visible: Boolean,
    currentSpeed: Float,
    onSpeedSelected: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val gapPx = with(LocalDensity.current) { 8.dp.roundToPx() }
    val placement = remember(gapPx) { AboveAnchorPlacement(gapPx) }
    val accent = MaterialTheme.nuvio.colors.accent
    // The popup is its own window, so the player's controls dim does not reach it.
    val controlsBrightness = LocalPlayerControlsBrightness.current

    MenuPopup(
        expanded = visible,
        onDismissRequest = onDismiss,
        placement = placement,
        shape = SpeedPopupShape,
        surface = {
            Modifier
                .clip(SpeedPopupShape)
                .ambientLiquidGlass(
                    shape = SpeedPopupShape,
                    tint = Color.Black.copy(alpha = 0.45f),
                    fallback = Color.Black.copy(alpha = 0.6f),
                    blurRadius = 16.dp,
                    refractionHeight = 10.dp,
                    refractionAmount = 18.dp,
                )
        },
        modifier = Modifier.playerControlsBrightness(controlsBrightness),
    ) {
        Column(
            modifier = Modifier
                .width(76.dp)
                .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PlayerPlaybackSpeedOptions.asReversed().forEach { speed ->
                val selected = abs(currentSpeed - speed) < 0.01f
                Text(
                    text = formatPlaybackSpeedLabel(speed),
                    color = if (selected) accent else Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable { onSpeedSelected(speed) }
                        .padding(vertical = 6.dp)
                        .width(64.dp),
                )
            }
        }
    }
}

private val SpeedPopupShape = RoundedCornerShape(14.dp)

private class AboveAnchorPlacement(private val gapPx: Int) : MenuPlacement {
    override fun place(
        anchor: IntRect,
        window: IntSize,
        layoutDirection: LayoutDirection,
        menu: IntSize,
    ): Pair<IntOffset, TransformOrigin> {
        val maxX = (window.width - menu.width).coerceAtLeast(0)
        val x = (anchor.center.x - menu.width / 2).coerceIn(0, maxX)
        val above = anchor.top - gapPx - menu.height
        val opensAbove = above >= 0
        val y = if (opensAbove) above else (anchor.bottom + gapPx)
        return IntOffset(x, y) to TransformOrigin(0.5f, if (opensAbove) 1f else 0f)
    }
}
