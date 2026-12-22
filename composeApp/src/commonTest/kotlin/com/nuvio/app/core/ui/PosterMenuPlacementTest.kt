package com.nuvio.app.core.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PosterMenuPlacementTest {
    private val phone = Rect(16f, 40f, 384f, 760f)
    private val poster = Size(236f, 350f)
    private val menu = Size(280f, 220f)

    private fun place(x: Float, y: Float, area: Rect = phone) =
        placePosterMenu(area, Rect(Offset(x, y), Size(110f, 163f)), poster, menu, gap = 12f)

    @Test
    fun menuOpensAboveLowCardAndBelowHighCard() {
        val low = place(16f, 560f)
        assertEquals(low.poster.top - 12f, low.menu.y + menu.height, 0.01f)
        val high = place(16f, 60f)
        assertEquals(high.poster.bottom + 12f, high.menu.y, 0.01f)
    }

    @Test
    fun cardAndMenuStayInsideWhereverTheCardIs() {
        for (x in -40..360 step 40) for (y in 0..700 step 50) {
            val placed = place(x.toFloat(), y.toFloat())
            assertTrue(placed.poster.left >= phone.left && placed.poster.right <= phone.right + 0.01f)
            assertTrue(placed.poster.top >= phone.top && placed.poster.bottom <= phone.bottom + 0.01f)
            assertTrue(placed.menu.x >= phone.left && placed.menu.x + menu.width <= phone.right + 0.01f)
            assertTrue(placed.menu.y >= phone.top && placed.menu.y + menu.height <= phone.bottom + 0.01f)
        }
    }

    @Test
    fun menuOpensBesideTheCardWhenTheyCannotStack() {
        val placed = place(40f, 100f, area = Rect(16f, 12f, 800f, 380f))
        assertEquals(placed.poster.right + 12f, placed.menu.x, 0.01f)
    }
}
