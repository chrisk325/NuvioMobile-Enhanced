package com.nuvio.app.features.player

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CinematicSceneCastPlaceTest {
    private fun place(width: Dp, height: Dp, topBar: Dp = 52.dp, skipReach: Dp = 128.dp) =
        cinematicSceneCastPlace(
            screenWidth = width,
            screenHeight = height,
            margin = 24.dp,
            topBarHeight = topBar,
            bottomLift = 147.dp,
            skipReach = skipReach,
        )

    @Test
    fun aPhoneOnItsSideShowsTheRowAndOpensACardOverTheSkipButton() {
        val place = assertNotNull(place(800.dp, 360.dp))
        assertTrue(place.beside)
        assertTrue(place.compact)
        assertEquals(198.dp, place.width)
        assertEquals(326.dp, place.openWidth)
    }

    @Test
    fun aTabletHasRoomForAllOfThePauseScreensCards() {
        val place = assertNotNull(place(1280.dp, 800.dp, skipReach = 144.dp))
        assertTrue(place.beside)
        assertFalse(place.compact)
        assertEquals(place.width, place.openWidth)
    }

    @Test
    fun anUprightPhoneShowsTheRowOverThePlayButton() {
        val place = assertNotNull(place(390.dp, 844.dp, topBar = 90.dp))
        assertFalse(place.beside)
        assertTrue(place.compact)
        assertEquals(342.dp, place.width)
    }

    @Test
    fun aTinyScreenShowsNone() {
        assertNull(place(480.dp, 260.dp))
    }
}
