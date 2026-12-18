package com.nuvio.baselineprofile

import android.graphics.Rect
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

/**
 * The user journeys shared by [BaselineProfileGenerator] (which records the code they run) and
 * [ScrollBenchmark] (which measures their frame times), so both cover exactly the same screens.
 * Every step is best-effort: a screen or control that is not there is skipped, never a failure.
 */
internal object Journeys {
    const val DEFAULT_PACKAGE_NAME = "com.nuvio.media"
    const val UI_TIMEOUT_MS = 10_000L
    const val VERTICAL_FLINGS = 3
    const val MAX_ROWS_PER_SCREEN = 2
    const val DETAIL_VISITS = 2
    const val PAGE_FLINGS = 2
    const val HOME_TAB_LABEL = "Home"

    /** The bottom bar's labels in the default (English) locale; a tab not found is skipped. */
    val TAB_LABELS = listOf("Search", "Library")

    const val ADDON_MANIFEST_ARG = "addonManifestUrl"
    const val ADDON_INSTALL_WAIT_MS = 8_000L
    const val ONBOARDING_TIMEOUT_MS = 5_000L
    const val CONTINUE_WITHOUT_ACCOUNT = "Continue Without Account"
    const val CREATE_PROFILE = "Create Profile"
    const val PROFILE_NAME = "Profile"
    const val VIEW_ALL = "View All"
    const val EDIT_TEXT_CLASS = "android.widget.EditText"

    /** One attempt per instrumentation run; the installed addon persists across iterations. */
    var addonInstallAttempted = false
}

internal fun targetPackageName(): String =
    InstrumentationRegistry.getArguments().getString("targetAppId") ?: Journeys.DEFAULT_PACKAGE_NAME

/**
 * Gets a fresh install (an emulator in CI) to a home screen worth exercising: continues as a guest
 * and creates a profile if the app is on its sign-in screen, then, once per run, installs the addon
 * given in the `addonManifestUrl` instrumentation argument so home has catalog rows of posters to
 * scroll and open. On a device that is already set up, both steps find nothing to do.
 */
internal fun MacrobenchmarkScope.prepareApp() {
    passGuestOnboarding()
    installAddonOnce()
}

private fun MacrobenchmarkScope.passGuestOnboarding() {
    val continueAsGuest = device.wait(
        Until.findObject(By.text(Journeys.CONTINUE_WITHOUT_ACCOUNT)),
        Journeys.ONBOARDING_TIMEOUT_MS,
    ) ?: return
    try {
        continueAsGuest.click()
        device.waitForIdle()
        device.wait(Until.findObject(By.clazz(Journeys.EDIT_TEXT_CLASS)), Journeys.UI_TIMEOUT_MS)?.let { nameField ->
            nameField.click()
            nameField.text = Journeys.PROFILE_NAME
            device.pressBack() // hide the keyboard so the create button is on screen
        }
        device.wait(Until.findObject(By.text(Journeys.CREATE_PROFILE)), Journeys.UI_TIMEOUT_MS)?.click()
        device.waitForIdle()
        // If the profile picker shows instead of home, pick the profile just made.
        if (device.wait(Until.findObject(By.scrollable(true)), Journeys.ONBOARDING_TIMEOUT_MS) == null) {
            device.findObject(By.text(Journeys.PROFILE_NAME))?.click()
            device.waitForIdle()
        }
    } catch (_: StaleObjectException) {
    }
}

private fun MacrobenchmarkScope.installAddonOnce() {
    if (Journeys.addonInstallAttempted) return
    Journeys.addonInstallAttempted = true
    val manifestUrl = InstrumentationRegistry.getArguments().getString(Journeys.ADDON_MANIFEST_ARG)
        ?.trim()
        ?.takeIf { it.startsWith("https://") }
        ?: return
    val installLink = "stremio://" + manifestUrl.removePrefix("https://")
    // Not startActivityAndWait: the link opens a trampoline activity that hands off and finishes
    // without drawing, and the library then fails waiting for its first frame.
    device.executeShellCommand("am start -a android.intent.action.VIEW -d $installLink -p $packageName")
    // The link opens Settings > Addons while the addon installs; wait, then go home.
    Thread.sleep(Journeys.ADDON_INSTALL_WAIT_MS)
    device.waitForIdle()
    openTab(Journeys.HOME_TAB_LABEL)
    device.wait(Until.findObject(By.scrollable(true)), Journeys.UI_TIMEOUT_MS)
    Thread.sleep(Journeys.ADDON_INSTALL_WAIT_MS) // let the first catalog rows load their posters
    device.waitForIdle()
}

/** Starts the app from the launcher and gets it to a ready home screen. */
internal fun MacrobenchmarkScope.launchToHome(): Boolean {
    pressHome()
    try {
        startActivityAndWait()
    } catch (_: IllegalStateException) {
        // The splash screen stays up until startup preloading finishes, which on a first launch
        // (or a slow emulator) can outlast the library's wait for the first frame. Wait for the
        // app's own window instead of failing the journey.
        device.wait(Until.hasObject(By.pkg(packageName).depth(0)), APP_WINDOW_TIMEOUT_MS)
    }
    device.waitForIdle()
    prepareApp()
    return device.wait(Until.findObject(By.scrollable(true)), Journeys.UI_TIMEOUT_MS) != null
}

private const val APP_WINDOW_TIMEOUT_MS = 60_000L

/** Flings the home page down (swiping a couple of poster rows on the way) and back up. */
internal fun MacrobenchmarkScope.scrollHome() {
    val list = device.wait(Until.findObject(By.scrollable(true)), Journeys.UI_TIMEOUT_MS) ?: return
    repeat(Journeys.VERTICAL_FLINGS) {
        flingSafely(list, Direction.DOWN)
        flingHorizontalRows()
    }
    repeat(Journeys.VERTICAL_FLINGS) { flingSafely(list, Direction.UP) }
    device.waitForIdle()
}

private fun MacrobenchmarkScope.flingHorizontalRows() {
    horizontalRows().take(Journeys.MAX_ROWS_PER_SCREEN).forEach { row ->
        flingSafely(row, Direction.RIGHT)
        flingSafely(row, Direction.LEFT)
    }
}

private fun MacrobenchmarkScope.horizontalRows(): List<UiObject2> = try {
    device.findObjects(By.scrollable(true)).filter { it.visibleBounds.isHorizontalRow() }
} catch (_: StaleObjectException) {
    emptyList()
}

/** Taps the first poster of the [rowIndex]-th horizontal row on screen and waits for the page. */
internal fun MacrobenchmarkScope.openFirstPoster(rowIndex: Int): Boolean {
    val rows = horizontalRows()
    if (rows.isEmpty()) return false
    val row = rows[rowIndex % rows.size]
    return try {
        val poster = row.findObject(By.clickable(true)) ?: return false
        poster.click()
        device.waitForIdle()
        device.wait(Until.findObject(By.scrollable(true)), Journeys.UI_TIMEOUT_MS) != null
    } catch (_: StaleObjectException) {
        false
    }
}

/** Opens the first home row's "View All" catalog grid, if the row has one. */
internal fun MacrobenchmarkScope.openFirstCatalogGrid(): Boolean {
    val viewAll = device.findObject(By.text(Journeys.VIEW_ALL))
        ?: device.findObject(By.desc(Journeys.VIEW_ALL))
        ?: return false
    return try {
        viewAll.click()
        device.waitForIdle()
        device.wait(Until.findObject(By.scrollable(true)), Journeys.UI_TIMEOUT_MS) != null
    } catch (_: StaleObjectException) {
        false
    }
}

internal fun MacrobenchmarkScope.openTab(label: String): Boolean {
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
internal fun MacrobenchmarkScope.scrollCurrentPage(flings: Int = Journeys.PAGE_FLINGS) {
    val list = try {
        device.findObjects(By.scrollable(true))
            .filterNot { it.visibleBounds.isHorizontalRow() }
            .maxByOrNull { it.visibleBounds.height() }
    } catch (_: StaleObjectException) {
        null
    } ?: return
    repeat(flings) { flingSafely(list, Direction.DOWN) }
    repeat(flings) { flingSafely(list, Direction.UP) }
}

internal fun MacrobenchmarkScope.flingSafely(target: UiObject2, direction: Direction) {
    try {
        target.setGestureMargin(device.displayWidth / 5)
        target.fling(direction)
    } catch (_: StaleObjectException) {
    }
    device.waitForIdle()
}

private fun Rect.isHorizontalRow(): Boolean = width() > height() * 2
