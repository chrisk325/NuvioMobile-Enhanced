package com.nuvio.app.features.details.glass

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EpisodeRailTest {
    private val geometry = EpisodeRailGeometry(viewport = 336f, open = 264f, strip = 48f, gap = 8f, count = 10)

    private fun left(page: Int, position: Float) = geometry.left(page - position) + geometry.shift(position)

    @Test
    fun cardsStayTheSameDistanceApartHoweverFarTheRowIs() {
        var position = 0f
        while (position <= 9f) {
            for (page in 0 until 9) {
                val end = left(page, position) + geometry.width(page - position)
                assertEquals(geometry.gap, left(page + 1, position) - end, 0.01f, "page $page at $position")
            }
            position += 0.05f
        }
    }

    @Test
    fun theOpenEpisodeIsAtTheStartAndTheLastOneAtTheEnd() {
        assertEquals(0f, left(0, 0f))
        assertEquals(0f, left(4, 4f))
        assertEquals(336f, left(9, 9f) + geometry.open, 0.01f)
        // Those passed show beside the last one.
        assertEquals(336f - 264f - 8f - 48f, left(8, 9f), 0.01f)
    }

    @Test
    fun aSeasonThatFitsDoesNotMoveAway() {
        val two = EpisodeRailGeometry(viewport = 336f, open = 280f, strip = 48f, gap = 8f, count = 2)
        assertEquals(0f, two.shift(0f))
        assertEquals(0f, two.left(-1f) + two.shift(1f))
    }

    @Test
    fun rightToLeftIsMirrored() {
        val rtl = geometry.copy(rtl = true)
        assertEquals(-geometry.translation(1.4f, 3.6f), rtl.translation(1.4f, 3.6f))
    }

    @Test
    fun aFlickOpensTheNextEpisodeAndAFastOneGoesFurther() {
        assertEquals(0, railTarget(0.3f, 0f, 10))
        assertEquals(1, railTarget(0.6f, 0f, 10))
        assertEquals(1, railTarget(0.1f, 3f, 10))
        assertEquals(0, railTarget(0.9f, -3f, 10))
        assertTrue(railTarget(0.2f, 12f, 10) >= 3)
        assertEquals(9, railTarget(8.5f, 40f, 10))
        assertEquals(0, railTarget(0.5f, -40f, 10))
    }

    @Test
    fun itSettlesWithoutOvershooting() {
        for (velocity in listOf(200f, 900f, 2500f, 6000f)) {
            val start = 0.35f
            val distance = (railTarget(start, velocity / geometry.step, 10) - start) * geometry.step
            val rate = railSettleRate(distance, velocity)
            assertTrue(velocity <= rate * abs(distance) + 0.01f, "velocity $velocity over $distance at $rate")
        }
    }

    @Test
    fun glassIsOpaqueAndDarkEnoughForWhiteTextOnAnyStill() {
        val lens = StillLens("still", 264, 312, 10, 180, 244, 122, 20, 20)
        for (grey in listOf(0, 128, 255)) {
            val still = IntArray(256 * 144) { (255 shl 24) or (grey shl 16) or (grey shl 8) or grey }
            val pixels = lensPixels(still, 256, 144, lens)
            assertEquals(244 * 122, pixels.size)
            assertTrue(pixels.all { it ushr 24 == 255 && ((it ushr 8) and 255) <= 100 }, "over $grey")
        }
    }
}
