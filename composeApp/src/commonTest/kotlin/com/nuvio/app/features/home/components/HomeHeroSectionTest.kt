package com.nuvio.app.features.home.components

import com.nuvio.app.features.watchprogress.ContinueWatchingSectionStyle
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeHeroSectionTest {

    @Test
    fun `mobile portrait hero is capped by the viewport height`() {
        val layout = homeHeroLayout(
            maxWidthDp = 390f,
            viewportHeightDp = 844f,
        )

        assertEquals(false, layout.isTablet)
        assertEquals(675.2f, layout.heroHeight.value, 0.001f)
    }

    @Test
    fun `mobile portrait hero follows the width on a tall screen`() {
        val layout = homeHeroLayout(maxWidthDp = 390f, viewportHeightDp = 900f)

        assertEquals(694.2f, layout.heroHeight.value, 0.001f)
    }

    @Test
    fun `tablet hero height remains width driven even with viewport height`() {
        val layout = homeHeroLayout(
            maxWidthDp = 840f,
            viewportHeightDp = 1200f,
        )

        assertEquals(true, layout.isTablet)
        assertEquals(386.4f, layout.heroHeight.value, 0.001f)
    }

    @Test
    fun `mobile hero height leaves room for continue watching card section`() {
        val viewportHeight = 844f
        val continueWatchingLayout = rememberContinueWatchingLayout(maxWidthDp = 390f)
        val continueWatchingHeight = continueWatchingSectionHeightEstimate(
            style = ContinueWatchingSectionStyle.Card,
            layout = continueWatchingLayout,
            basePosterWidthDp = 110,
        )
        val reserveHeight = continueWatchingHeroViewportReserveHeight(
            style = ContinueWatchingSectionStyle.Card,
            layout = continueWatchingLayout,
            basePosterWidthDp = 110,
        )
        val layout = homeHeroLayout(
            maxWidthDp = 390f,
            viewportHeightDp = viewportHeight,
            mobileBelowSectionHeightHintDp = reserveHeight.value,
        )

        assertEquals(24f, viewportHeight - layout.heroHeight.value - continueWatchingHeight.value, 0.001f)
    }

    @Test
    fun `mobile hero can shrink below default minimum to fit short viewport`() {
        val layout = homeHeroLayout(
            maxWidthDp = 390f,
            viewportHeightDp = 568f,
            mobileBelowSectionHeightHintDp = 300f,
        )

        assertEquals(false, layout.isTablet)
        assertEquals(268f, layout.heroHeight.value, 0.001f)
    }

    @Test
    fun `hero returns to a title over the fewest pages`() {
        assertEquals(1_000, heroPageShowing(index = 0, itemCount = 10, currentPage = 1_000))
        assertEquals(1_003, heroPageShowing(index = 3, itemCount = 10, currentPage = 1_000))
        assertEquals(998, heroPageShowing(index = 8, itemCount = 10, currentPage = 1_000))
        assertEquals(1_001, heroPageShowing(index = 1, itemCount = 10, currentPage = 999))
        assertEquals(8, heroPageShowing(index = 8, itemCount = 10, currentPage = 0))
        assertEquals(0, heroPageShowing(index = 0, itemCount = 1, currentPage = 0))
    }
}
