package com.nuvio.app.features.profiles

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupPositionProvider

internal class ProfilePopupPositionProvider(
    private val margin: Int,
    private val gap: Int,
    /** Empty space at the left and right of the popup, which may lie in the [margin]. */
    private val room: Int,
    private val preferBelow: Boolean,
    private val onPositioned: (opensBelow: Boolean, availableHeight: Int) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val spaceAbove = anchorBounds.top - gap - margin
        val spaceBelow = windowSize.height - anchorBounds.bottom - gap - margin
        val opensBelow = when {
            spaceBelow > spaceAbove -> true
            spaceAbove > spaceBelow -> false
            else -> preferBelow
        }
        onPositioned(opensBelow, (if (opensBelow) spaceBelow else spaceAbove).coerceAtLeast(0))
        val y = if (opensBelow) {
            anchorBounds.bottom + gap
        } else {
            anchorBounds.top - gap - popupContentSize.height
        }
        val x = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.right - popupContentSize.width + room
        } else {
            anchorBounds.left - room
        }
        return IntOffset(
            x.coerceIn(
                margin - room,
                (windowSize.width - popupContentSize.width - margin + room).coerceAtLeast(margin - room),
            ),
            y.coerceIn(margin, (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin)),
        )
    }
}
