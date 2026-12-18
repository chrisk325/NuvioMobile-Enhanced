package com.nuvio.baselineprofile

import android.graphics.Rect
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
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
            pressHome()
            startActivityAndWait()
            device.waitForIdle()
            scrollHome()
        }
    }

    /**
     * Records the code behind moving around the app, not just the home screen: opening a title
     * (details page, its rows and the push transition), going back (pop transition), and the other
     * tabs with their lists and grids. Without these in the profile, the first visit to each screen
     * runs interpreted/JIT code and drops frames while it compiles; with them, that code is
     * compiled ahead of time at install, the way a native UI is from the start.
     */
    @Test
    fun navigateAndScroll() {
        rule.collect(
            packageName = targetPackageName(),
            includeInStartupProfile = false,
        ) {
            pressHome()
            startActivityAndWait()
            device.waitForIdle()
            device.wait(Until.findObject(By.scrollable(true)), UI_TIMEOUT_MS) ?: return@collect
            repeat(DETAIL_VISITS) { visit ->
                if (openFirstPoster(rowIndex = visit)) {
                    scrollCurrentPage()
                    device.pressBack()
                    device.waitForIdle()
                }
            }
            TAB_LABELS.forEach { label ->
                if (openTab(label)) {
                    scrollCurrentPage()
                }
            }
            openTab(HOME_TAB_LABEL)
        }
    }

    /** Taps the first poster of the [rowIndex]-th horizontal row on screen and waits for the page. */
    private fun MacrobenchmarkScope.openFirstPoster(rowIndex: Int): Boolean {
        val rows = try {
            device.findObjects(By.scrollable(true)).filter { it.visibleBounds.isHorizontalRow() }
        } catch (_: StaleObjectException) {
            emptyList()
        }
        val row = rows.getOrNull(rowIndex % rows.size.coerceAtLeast(1)) ?: return false
        val poster = try {
            row.findObject(By.clickable(true)) ?: return false
        } catch (_: StaleObjectException) {
            return false
        }
        return try {
            poster.click()
            device.waitForIdle()
            device.wait(Until.findObject(By.scrollable(true)), UI_TIMEOUT_MS) != null
        } catch (_: StaleObjectException) {
            false
        }
    }

    private fun MacrobenchmarkScope.openTab(label: String): Boolean {
        val tab = device.findObject(By.desc(label)) ?: device.findObject(By.text(label)) ?: return false
        return try {
            tab.click()
            device.waitForIdle()
            true
        } catch (_: StaleObjectException) {
            false
        }
    }

    /** Flings the tallest scrollable on screen down and back up. */
    private fun MacrobenchmarkScope.scrollCurrentPage() {
        val list = try {
            device.findObjects(By.scrollable(true))
                .filterNot { it.visibleBounds.isHorizontalRow() }
                .maxByOrNull { it.visibleBounds.height() }
        } catch (_: StaleObjectException) {
            null
        } ?: return
        repeat(PAGE_FLINGS) { flingSafely(list, Direction.DOWN) }
        repeat(PAGE_FLINGS) { flingSafely(list, Direction.UP) }
    }

    private fun MacrobenchmarkScope.scrollHome() {
        val list = device.wait(Until.findObject(By.scrollable(true)), UI_TIMEOUT_MS) ?: return
        repeat(VERTICAL_FLINGS) {
            flingSafely(list, Direction.DOWN)
            flingHorizontalRows()
        }
        repeat(VERTICAL_FLINGS) { flingSafely(list, Direction.UP) }
        device.waitForIdle()
    }

    private fun MacrobenchmarkScope.flingHorizontalRows() {
        val rows = try {
            device.findObjects(By.scrollable(true)).filter { it.visibleBounds.isHorizontalRow() }
        } catch (_: StaleObjectException) {
            emptyList()
        }
        rows.take(MAX_ROWS_PER_SCREEN).forEach { row ->
            flingSafely(row, Direction.RIGHT)
            flingSafely(row, Direction.LEFT)
        }
    }

    private fun MacrobenchmarkScope.flingSafely(target: UiObject2, direction: Direction) {
        try {
            target.setGestureMargin(device.displayWidth / 5)
            target.fling(direction)
        } catch (_: StaleObjectException) {
        }
        device.waitForIdle()
    }

    private fun Rect.isHorizontalRow(): Boolean = width() > height() * 2

    private fun targetPackageName(): String =
        InstrumentationRegistry.getArguments().getString("targetAppId") ?: DEFAULT_PACKAGE_NAME

    private companion object {
        const val DEFAULT_PACKAGE_NAME = "com.nuvio.media"
        const val UI_TIMEOUT_MS = 10_000L
        const val VERTICAL_FLINGS = 3
        const val MAX_ROWS_PER_SCREEN = 2
        const val DETAIL_VISITS = 2
        const val PAGE_FLINGS = 2
        const val HOME_TAB_LABEL = "Home"

        /** The bottom bar's labels in the default (English) locale; a tab not found is skipped. */
        val TAB_LABELS = listOf("Search", "Library")
    }
}
