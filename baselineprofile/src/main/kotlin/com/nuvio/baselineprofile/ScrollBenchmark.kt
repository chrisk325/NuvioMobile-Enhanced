package com.nuvio.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Measures frame timing (how long each frame took, and by how much it missed its deadline) while
 * scrolling and moving through the app, so jank can be found per screen instead of guessed at.
 *
 * Each journey runs twice: compiled with the baseline profile (what users get from an install or
 * update) and with no ahead-of-time compilation at all (JIT only). The gap between the two is what
 * the profile is worth; a screen that is janky even with the profile has work to fix in its code.
 *
 * Run on a real phone for numbers that mean something in absolute terms. On a CI emulator the GPU
 * is emulated in software, so compare runs and modes with each other, not with real devices.
 */
@RunWith(Parameterized::class)
class ScrollBenchmark(private val modeName: String) {

    @get:Rule
    val rule = MacrobenchmarkRule()

    private val compilationMode: CompilationMode = when (modeName) {
        MODE_NONE -> CompilationMode.None()
        else -> CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require)
    }

    /** The home page: vertical flings, with a couple of poster rows swiped on the way. */
    @Test
    fun homeScroll() = measure(setup = { launchToHome() }) {
        captureScreen("home")
        scrollHome()
        captureScreen("home-scrolled")
    }

    /** Opening a title (push transition, details page build) then scrolling it and going back. */
    @Test
    fun openDetailsAndScroll() = measure(setup = { launchToHome() }) {
        if (openFirstPoster(rowIndex = 0)) {
            captureScreen("details")
            scrollCurrentPage()
            captureScreen("details-scrolled")
            device.pressBack()
            device.waitForIdle()
        }
    }

    /** A full-screen catalog poster grid, opened from the first home row's "View All". */
    @Test
    fun catalogGridScroll() = measure(setup = { launchToHome(); openFirstCatalogGrid() }) {
        scrollCurrentPage(flings = GRID_FLINGS)
        captureScreen("catalog")
    }

    /** Switching to the Search and Library tabs and scrolling each. */
    @Test
    fun tabsScroll() = measure(setup = { launchToHome() }) {
        Journeys.TAB_LABELS.forEach { label ->
            if (openTab(label)) {
                captureScreen(label)
                scrollCurrentPage()
                captureScreen("$label-scrolled")
            }
        }
    }

    /** The Settings page, which is text and rows rather than artwork. */
    @Test
    fun settingsScroll() = measure(setup = { launchToHome(); openTab(Journeys.SETTINGS_TAB_LABEL) }) {
        scrollCurrentPage()
        captureScreen("settings")
    }

    private fun measure(
        setup: MacrobenchmarkScope.() -> Unit,
        block: MacrobenchmarkScope.() -> Unit,
    ) {
        assumeTrue(modeName in modesToRun())
        rule.measureRepeated(
            packageName = targetPackageName(),
            metrics = listOf(FrameTimingMetric()),
            compilationMode = compilationMode,
            iterations = iterations(),
            setupBlock = setup,
            measureBlock = block,
        )
    }

    private fun modesToRun(): List<String> =
        InstrumentationRegistry.getArguments().getString(MODES_ARG)?.split(',') ?: listOf(MODE_NONE, MODE_BASELINE_PROFILE)

    private fun iterations(): Int =
        InstrumentationRegistry.getArguments().getString(ITERATIONS_ARG)?.toIntOrNull()?.coerceIn(1, 20)
            ?: DEFAULT_ITERATIONS

    companion object {
        private const val MODE_NONE = "None"
        private const val MODE_BASELINE_PROFILE = "BaselineProfile"
        private const val ITERATIONS_ARG = "benchmarkIterations"
        private const val MODES_ARG = "benchmarkModes"
        private const val DEFAULT_ITERATIONS = 5
        private const val GRID_FLINGS = 3

        @JvmStatic
        @Parameterized.Parameters(name = "mode={0}")
        fun modes(): List<Array<Any>> = listOf(arrayOf(MODE_BASELINE_PROFILE), arrayOf(MODE_NONE))
    }
}
