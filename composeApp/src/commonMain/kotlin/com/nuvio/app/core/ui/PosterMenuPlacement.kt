package com.nuvio.app.core.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin

/** Where an enlarged card and its menu come to rest, in the coordinates of the overlay. */
internal class PosterMenuPlacement(
    val poster: Rect,
    val menu: Offset,
    /** The corner of the menu nearest the card, which it grows out of. */
    val menuOrigin: TransformOrigin,
)

/**
 * Enlarges the card about its own centre, moved only as far as [area] requires, and opens the menu
 * above or below it, wherever there is more room. Where the two are too tall to stack, as on a phone
 * held sideways, the menu opens beside the card.
 */
internal fun placePosterMenu(
    area: Rect,
    anchor: Rect?,
    poster: Size,
    menu: Size,
    gap: Float,
): PosterMenuPlacement {
    val centre = anchor?.center ?: area.center
    val tooTall = poster.height + gap + menu.height > area.height
    return if (tooTall && poster.width + gap + menu.width <= area.width) {
        placeMenuBeside(area, centre, poster, menu, gap)
    } else {
        val fit = if (tooTall) {
            ((area.height - gap - menu.height) / poster.height).coerceIn(MinimumPosterFit, 1f)
        } else {
            1f
        }
        placeMenuStacked(area, centre, Size(poster.width * fit, poster.height * fit), menu, gap)
    }
}

private fun placeMenuStacked(
    area: Rect,
    centre: Offset,
    poster: Size,
    menu: Size,
    gap: Float,
): PosterMenuPlacement {
    val left = clamp(centre.x - poster.width / 2f, area.left, area.right - poster.width)
    var top = clamp(centre.y - poster.height / 2f, area.top, area.bottom - poster.height)
    val roomAbove = top - gap - area.top
    val roomBelow = area.bottom - (top + poster.height) - gap
    val below = roomBelow >= roomAbove
    if (below && roomBelow < menu.height) {
        top = (area.bottom - menu.height - gap - poster.height).coerceAtLeast(area.top)
    } else if (!below && roomAbove < menu.height) {
        top = (area.top + menu.height + gap).coerceAtMost(area.bottom - poster.height)
    }
    // The menu shares the edge of the card that faces the side of the screen.
    val alignLeft = centre.x <= area.center.x
    val menuLeft = clamp(
        if (alignLeft) left else left + poster.width - menu.width,
        area.left,
        area.right - menu.width,
    )
    return PosterMenuPlacement(
        poster = Rect(Offset(left, top), poster),
        menu = Offset(menuLeft, if (below) top + poster.height + gap else top - gap - menu.height),
        menuOrigin = TransformOrigin(if (alignLeft) 0f else 1f, if (below) 0f else 1f),
    )
}

private fun placeMenuBeside(
    area: Rect,
    centre: Offset,
    poster: Size,
    menu: Size,
    gap: Float,
): PosterMenuPlacement {
    var left = clamp(centre.x - poster.width / 2f, area.left, area.right - poster.width)
    val top = clamp(centre.y - poster.height / 2f, area.top, area.bottom - poster.height)
    val roomLeft = left - gap - area.left
    val roomRight = area.right - (left + poster.width) - gap
    val onRight = roomRight >= roomLeft
    if (onRight && roomRight < menu.width) {
        left = area.right - menu.width - gap - poster.width
    } else if (!onRight && roomLeft < menu.width) {
        left = area.left + menu.width + gap
    }
    val menuTop = clamp(top + (poster.height - menu.height) / 2f, area.top, area.bottom - menu.height)
    return PosterMenuPlacement(
        poster = Rect(Offset(left, top), poster),
        menu = Offset(if (onRight) left + poster.width + gap else left - gap - menu.width, menuTop),
        menuOrigin = TransformOrigin(if (onRight) 0f else 1f, 0.5f),
    )
}

/** Unlike coerceIn, accepts a range that is empty because the content is larger than the space. */
private fun clamp(value: Float, min: Float, max: Float): Float = value.coerceAtMost(max).coerceAtLeast(min)

private const val MinimumPosterFit = 0.3f
