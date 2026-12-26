package com.nuvio.app.features.details.glass

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import com.nuvio.app.core.ui.PosterZoomAnchor
import com.nuvio.app.core.ui.PosterZoomAnchorHolder
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import com.nuvio.app.core.ui.heldCard
import com.nuvio.app.core.ui.hold
import com.nuvio.app.core.ui.rememberHeldCard

/** Something on the page that was held, and what its menu offers. */
internal class DetailHoldTarget(
    val title: String,
    val imageUrl: String? = null,
    val anchor: PosterZoomAnchor?,
    val actions: List<PosterZoomOverlayAction>,
)

/** Opens the menu of a held item. Null where the page is only previewed. */
internal val LocalDetailHoldMenu = staticCompositionLocalOf<((DetailHoldTarget) -> Unit)?> { null }

/** Where an item that opens its menu around a picture of its own is on screen. */
internal class DetailHoldPlacement {
    internal var coordinates: LayoutCoordinates? = null

    fun anchor(imageUrl: String?, cornerRadius: Dp): PosterZoomAnchor? =
        coordinates?.takeIf { it.isAttached }?.let { placed ->
            PosterZoomAnchor(
                // Both corners, as the page may be shown scaled down.
                boundsInRoot = Rect(
                    topLeft = placed.localToRoot(Offset.Zero),
                    bottomRight = placed.localToRoot(
                        Offset(placed.size.width.toFloat(), placed.size.height.toFloat()),
                    ),
                ),
                imageUrl = imageUrl,
                cornerRadius = cornerRadius,
            )
        }
}

@Composable
internal fun rememberDetailHoldPlacement(): DetailHoldPlacement = remember { DetailHoldPlacement() }

internal fun Modifier.detailHoldPlacement(placement: DetailHoldPlacement): Modifier =
    onPlaced { placement.coordinates = it }

/** An item that is lifted off the page as it is when held, above a menu with [actions]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.detailHoldable(
    title: String,
    cornerRadius: Dp,
    onClick: (() -> Unit)?,
    actions: List<PosterZoomOverlayAction>,
    /** What is drawn under the ripple: the item's own background and clip. */
    surface: Modifier = Modifier,
): Modifier {
    val openMenu = LocalDetailHoldMenu.current
    val source = rememberHeldCard()
    val haptics = LocalHapticFeedback.current
    return this
        .heldCard(source)
        .then(surface)
        .combinedClickable(
            onClick = { onClick?.invoke() },
            onLongClick = openMenu?.takeIf { actions.isNotEmpty() }?.let { open ->
                {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    source.hold(cornerRadius) {
                        open(
                            DetailHoldTarget(
                                title = title,
                                anchor = PosterZoomAnchorHolder.consume(),
                                actions = actions,
                            ),
                        )
                    }
                }
            },
        )
}
