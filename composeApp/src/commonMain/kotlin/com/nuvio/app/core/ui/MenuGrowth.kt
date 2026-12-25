package com.nuvio.app.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

/**
 * How far open a pop-up menu is. The panel grows out of the corner next to what opened it, runs a
 * little past its size and springs back, while the rows inside stay where they will rest and are
 * uncovered by it. See [menuGrowth].
 */
@Stable
internal class MenuGrowth(origin: TransformOrigin = TransformOrigin(0.5f, 0f)) {
    private val progress = Animatable(0f)

    /** 0 closed, 1 at rest; passes 1 on the way in. */
    val value: Float get() = progress.value

    /** The point of the panel that it grows out of. */
    var origin by mutableStateOf(origin)

    /** True from the moment the menu opens until it has finished closing. */
    var shown by mutableStateOf(false)
        private set

    // Handed between the two layout steps of menuGrowth, which always run together.
    internal var constraints = Constraints()
    internal var fullSize = IntSize.Zero

    suspend fun open() {
        shown = true
        progress.animateTo(1f, NuvioMotion.menuOpen())
    }

    suspend fun close() {
        if (!shown) return
        progress.animateTo(0f, NuvioMotion.exit(MenuCloseMillis))
        shown = false
    }

    /** How far the panel still sits towards what opened it, before it has slid clear. */
    internal fun travel(density: Density): Float = with(density) {
        MenuTravel.toPx() * (1f - value) * (2f * origin.pivotFractionY - 1f)
    }
}

/** Runs a [MenuGrowth] from [open]. Compose the menu while [open] or [MenuGrowth.shown]. */
@Composable
internal fun rememberMenuGrowth(
    open: Boolean,
    origin: TransformOrigin = TransformOrigin(0.5f, 0f),
): MenuGrowth {
    val growth = remember { MenuGrowth(origin) }
    LaunchedEffect(open) { if (open) growth.open() else growth.close() }
    return growth
}

/**
 * Draws a menu at the size [growth] has reached, on [surface] (its glass or fill), while taking up
 * the room of the finished menu plus [room] on each side for the bounce. The surface is really laid
 * out at each size, not scaled, so the glass keeps its corners and bends light at the moving edge.
 */
internal fun Modifier.menuGrowth(
    growth: MenuGrowth,
    shape: Shape,
    surface: Modifier,
    room: IntSize = IntSize.Zero,
): Modifier = this
    .layout { measurable, constraints ->
        growth.constraints = constraints.offset(-2 * room.width, -2 * room.height)
        // Unbounded: the bounce goes past the size the menu itself is held to.
        val panel = measurable.measure(Constraints())
        val full = growth.fullSize
        val density: Density = this
        layout(full.width + 2 * room.width, full.height + 2 * room.height) {
            val left = (full.width - panel.width) * growth.origin.pivotFractionX
            val top = (full.height - panel.height) * growth.origin.pivotFractionY + growth.travel(density)
            panel.place(room.width + left.roundToInt(), room.height + top.roundToInt())
        }
    }
    .graphicsLayer { alpha = (growth.value * 4f).coerceIn(0f, 1f) }
    .then(surface)
    .clip(shape)
    .layout { measurable, _ ->
        val content = measurable.measure(growth.constraints)
        growth.fullSize = IntSize(content.width, content.height)
        val fraction = MenuStartSize + (1f - MenuStartSize) * growth.value
        val width = (content.width * fraction).roundToInt().coerceAtLeast(0)
        val height = (content.height * fraction).roundToInt().coerceAtLeast(0)
        val density: Density = this
        layout(width, height) {
            // Undoes the movement of the panel, so the rows hold still.
            val left = (width - content.width) * growth.origin.pivotFractionX
            val top = (height - content.height) * growth.origin.pivotFractionY - growth.travel(density)
            content.place(left.roundToInt(), top.roundToInt())
        }
    }
    .graphicsLayer { alpha = ((growth.value - 0.2f) / 0.6f).coerceIn(0f, 1f) }

/** Where a menu of a given size goes next to its anchor, and the point it grows out of. */
internal fun interface MenuPlacement {
    fun place(
        anchor: IntRect,
        window: IntSize,
        layoutDirection: LayoutDirection,
        menu: IntSize,
    ): Pair<IntOffset, TransformOrigin>
}

/**
 * A menu in a window of its own, opened next to the element it is composed in with the bounce of
 * [menuGrowth]. [surface] is called inside the popup, only while the menu is on screen.
 */
@Composable
internal fun MenuPopup(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    placement: MenuPlacement,
    shape: Shape,
    surface: @Composable () -> Modifier,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val growth = rememberMenuGrowth(expanded)
    if (!expanded && !growth.shown) return

    val room = with(LocalDensity.current) { IntSize(MenuRoomX.roundToPx(), MenuRoomY.roundToPx()) }
    val currentPlacement by rememberUpdatedState(placement)
    val currentDismiss by rememberUpdatedState(onDismissRequest)
    val positionProvider = remember(growth, room) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val menu = IntSize(
                    popupContentSize.width - 2 * room.width,
                    popupContentSize.height - 2 * room.height,
                )
                val (position, origin) = currentPlacement.place(anchorBounds, windowSize, layoutDirection, menu)
                growth.origin = origin
                return IntOffset(position.x - room.width, position.y - room.height)
            }
        }
    }
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        // The room around the menu may hang over the edge of the screen; the menu itself does not.
        properties = PopupProperties(focusable = true, clippingEnabled = false),
    ) {
        // That room belongs to the popup's window, so a tap there has to close the menu too.
        Box(Modifier.pointerInput(Unit) { detectTapGestures { currentDismiss() } }) {
            Column(
                modifier = modifier.menuGrowth(
                    growth = growth,
                    shape = shape,
                    surface = surface().pointerInput(Unit) { detectTapGestures { } },
                    room = room,
                ),
                content = content,
            )
        }
    }
}

/**
 * Below the anchor, or above it where there is more use for it, lined up with the side of the anchor
 * that leaves the menu on screen, and grown out of the corner that touches it.
 */
internal class DropdownPlacement(
    private val offset: IntOffset,
    private val margin: Int,
) : MenuPlacement {
    override fun place(
        anchor: IntRect,
        window: IntSize,
        layoutDirection: LayoutDirection,
        menu: IntSize,
    ): Pair<IntOffset, TransformOrigin> {
        val ltr = layoutDirection == LayoutDirection.Ltr
        val fromLeft = anchor.left + if (ltr) offset.x else -offset.x
        val fromRight = anchor.right - menu.width + if (ltr) offset.x else -offset.x
        val sides = if (ltr) listOf(fromLeft, fromRight) else listOf(fromRight, fromLeft)
        val maxX = window.width - menu.width
        val x = sides.firstOrNull { it in 0..maxX } ?: sides.first().coerceIn(0, maxX.coerceAtLeast(0))

        val below = anchor.bottom + offset.y
        val above = anchor.top - offset.y - menu.height
        val maxY = window.height - margin - menu.height
        val y = when {
            below <= maxY -> below
            above >= margin -> above
            else -> below.coerceIn(minOf(margin, maxY.coerceAtLeast(0)), maxY.coerceAtLeast(margin))
        }
        return IntOffset(x, y) to TransformOrigin(
            pivotFractionX = when (x) {
                fromLeft -> 0f
                fromRight -> 1f
                else -> fractionOf(anchor.center.x, x, menu.width)
            },
            pivotFractionY = when (y) {
                below -> 0f
                above -> 1f
                else -> fractionOf(anchor.center.y, y, menu.height)
            },
        )
    }

    private fun fractionOf(point: Int, start: Int, length: Int): Float =
        if (length <= 0) 0.5f else ((point - start).toFloat() / length).coerceIn(0f, 1f)
}

private const val MenuCloseMillis = 180

/** The part of its final width and height a menu starts from. */
private const val MenuStartSize = 0.2f

/** How far a menu slides away from its anchor while it opens. */
private val MenuTravel = 36.dp

// The spring passes the final size by about 5%, and the menu starts out over its anchor.
private val MenuRoomX = 24.dp
private val MenuRoomY = 44.dp
