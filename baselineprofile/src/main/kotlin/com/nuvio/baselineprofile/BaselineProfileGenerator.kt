package com.nuvio.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startupAndHomeScroll() {
        rule.collect(
            packageName = targetPackageName(),
            includeInStartupProfile = true,
        ) {
            launchToHome()
            scrollHome()
        }
    }

    /**
     * Records the code behind moving around the app, not just the home screen: opening a title
     * (details page, its rows and the push transition), going back (pop transition), a catalog
     * grid, and the other tabs with their lists. Without these in the profile, the first visit to
     * each screen runs interpreted/JIT code and drops frames while it compiles; with them, that
     * code is compiled ahead of time at install, the way a native UI is from the start.
     */
    @Test
    fun navigateAndScroll() {
        rule.collect(
            packageName = targetPackageName(),
            includeInStartupProfile = false,
        ) {
            if (!launchToHome()) return@collect
            repeat(Journeys.DETAIL_VISITS) { visit ->
                if (openFirstPoster(rowIndex = visit)) {
                    scrollCurrentPage()
                    device.pressBack()
                    device.waitForIdle()
                }
            }
            if (openFirstCatalogGrid()) {
                scrollCurrentPage()
                device.pressBack()
                device.waitForIdle()
            }
            Journeys.TAB_LABELS.forEach { label ->
                if (openTab(label)) {
                    scrollCurrentPage()
                }
            }
            if (openTab(Journeys.SETTINGS_TAB_LABEL)) {
                scrollCurrentPage()
            }
        }
    }
}
