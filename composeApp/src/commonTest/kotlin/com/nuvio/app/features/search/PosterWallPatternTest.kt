package com.nuvio.app.features.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PosterWallPatternTest {
    @Test
    fun everyCellShowsAnExistingPoster() {
        for (count in 1..32) {
            val pattern = PosterWallPattern(count)
            for (column in -3..12) for (row in -40..40) {
                assertTrue(pattern.posterAt(column, row) in 0 until count)
            }
        }
    }

    @Test
    fun columnsRepeatAfterThePeriodSoTheDriftWrapsSeamlessly() {
        for (count in 1..32) {
            val pattern = PosterWallPattern(count)
            for (column in 0..10) for (row in -10..10) {
                assertEquals(pattern.posterAt(column, row), pattern.posterAt(column, row + pattern.period))
            }
        }
    }

    @Test
    fun aPosterIsNeverNextToItselfHoweverFarTheColumnsHaveDrifted() {
        for (count in PosterWallMinPosters..32) {
            val pattern = PosterWallPattern(count)
            for (column in 0..10) for (row in 0..20) {
                val poster = pattern.posterAt(column, row)
                assertNotEquals(poster, pattern.posterAt(column, row + 1))
                for (other in 0..20) assertNotEquals(poster, pattern.posterAt(column + 1, other))
            }
        }
    }
}
