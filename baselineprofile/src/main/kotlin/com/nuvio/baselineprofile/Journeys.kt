package com.nuvio.baselineprofile

import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import java.io.File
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
    /** Catalog rows load from the network after the home list itself is on screen. */
    const val CONTENT_TIMEOUT_MS = 20_000L
    /** A cold start on the CI emulator can take this long to show home or sign-in. */
    const val HOME_TIMEOUT_MS = 30_000L
    const val POLL_INTERVAL_MS = 500L
    const val LOG_TAG = "NuvioJourneys"
    const val VERTICAL_FLINGS = 3
    const val MAX_ROWS_PER_SCREEN = 2
    const val DETAIL_VISITS = 2
    const val PAGE_FLINGS = 2
    const val HOME_TAB_LABEL = "Home"
    const val SEARCH_TAB_LABEL = "Search"
    /** The avatar beside the bottom bar, which opens Settings. */
    const val SETTINGS_TAB_LABEL = "Profile"
    const val PROFILE_NAME_PLACEHOLDER = "Profile name"

    /** The bottom bar's labels in the default (English) locale; a tab not found is skipped. */
    val TAB_LABELS = listOf("Search", "Library")

    const val ADDON_MANIFEST_ARG = "addonManifestUrl"
    const val ADDON_INSTALL_WAIT_MS = 8_000L
    const val ONBOARDING_TIMEOUT_MS = 5_000L
    const val CONTINUE_WITHOUT_ACCOUNT = "Continue Without Account"
    const val SIGN_IN_TITLE = "Welcome Back"
    const val SIGN_IN_BUTTON = "Sign In"
    const val WHO_IS_WATCHING = "Who's watching?"
    const val MANAGE_PROFILES = "Manage Profiles"
    const val ADD_PROFILE = "Add Profile"
    const val DONE = "Done"
    const val CREATE_PROFILE = "Create Profile"
    const val PROFILE_NAME = "Profile"
    const val VIEW_ALL = "View All"
    const val EDIT_TEXT_CLASS = "android.widget.EditText"

    /** One attempt per instrumentation run; the installed addon persists across iterations. */
    var addonInstallAttempted = false

    /** Diagnostics already saved this run, so a missing control is captured once, not per iteration. */
    val capturedDiagnostics = mutableSetOf<String>()
}

/**
 * Saves a screenshot and the UI tree (all windows) next to the benchmark results, once per [name],
 * so a control a journey could not find can be diagnosed from the run's artifact.
 */
private fun MacrobenchmarkScope.captureDiagnostics(name: String) {
    if (!Journeys.capturedDiagnostics.add(name)) return
    try {
        val dir = InstrumentationRegistry.getInstrumentation().context.externalMediaDirs
            .firstOrNull { it != null } ?: return
        dir.mkdirs()
        device.dumpWindowHierarchy(File(dir, "missing-$name.xml"))
        device.takeScreenshot(File(dir, "missing-$name.png"))
        Log.w(Journeys.LOG_TAG, "Saved UI diagnostics for $name to $dir")
    } catch (t: Throwable) {
        Log.w(Journeys.LOG_TAG, "Could not save UI diagnostics for $name: $t")
    }
}

/** Saves a screenshot next to the benchmark results, once per [name], to compare how two builds look. */
internal fun MacrobenchmarkScope.captureScreen(name: String) {
    if (!Journeys.capturedDiagnostics.add("screen-$name")) return
    val dir = InstrumentationRegistry.getInstrumentation().context.externalMediaDirs.firstOrNull { it != null } ?: return
    dir.mkdirs()
    device.takeScreenshot(File(dir, "screen-$name.png"))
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

/**
 * Gets past the sign-in screen as a guest. After a cold start the app can take a while to show
 * either home or sign-in, so this waits for one of them instead of looking once: a journey that
 * gave up early mistook the sign-in page's scroll view for the home list.
 */
private fun MacrobenchmarkScope.passGuestOnboarding() {
    val deadline = SystemClock.uptimeMillis() + Journeys.HOME_TIMEOUT_MS
    var guestAttempts = 0
    var profileAttempts = 0
    while (SystemClock.uptimeMillis() < deadline) {
        if (isOnHome()) return
        when {
            // The profile form (name field and "Create Profile").
            isOnProfileForm() && profileAttempts < MAX_ONBOARDING_ATTEMPTS -> {
                profileAttempts++
                fillProfileForm()
            }
            // "Who's watching?": pick the guest profile, or make one if there is none yet.
            device.hasObject(By.text(Journeys.WHO_IS_WATCHING)) -> pickOrAddProfile()
            isOnSignIn() -> {
                val continueAsGuest = device.findObject(By.text(Journeys.CONTINUE_WITHOUT_ACCOUNT))
                if (continueAsGuest == null) {
                    // On a short screen the guest button is below the fold, and UI Automator only
                    // sees what is on screen: scroll the sign-in page down to bring it into view.
                    scrollDown()
                } else if (guestAttempts < MAX_ONBOARDING_ATTEMPTS) {
                    guestAttempts++
                    clickSafely(continueAsGuest)
                }
            }
        }
        SystemClock.sleep(Journeys.POLL_INTERVAL_MS)
    }
    Log.w(Journeys.LOG_TAG, "Home did not appear after onboarding")
    captureDiagnostics("home-after-onboarding")
}

private fun MacrobenchmarkScope.pickOrAddProfile() {
    device.findObject(By.text(Journeys.PROFILE_NAME))?.let { profile ->
        // In edit mode a tap edits the profile instead of opening it: leave edit mode first.
        device.findObject(By.text(Journeys.DONE))?.let { clickSafely(it) }
        device.findObject(By.text(Journeys.PROFILE_NAME))?.let { clickSafely(it) } ?: clickSafely(profile)
        return
    }
    // No profile yet (a fresh guest): Manage Profiles, then Add Profile opens the profile form.
    val add = device.findObject(By.text(Journeys.ADD_PROFILE))
        ?: device.findObject(By.desc(Journeys.ADD_PROFILE))
    if (add != null) {
        clickSafely(add)
        device.wait(Until.hasObject(By.desc(Journeys.CREATE_PROFILE)), Journeys.UI_TIMEOUT_MS)
        return
    }
    device.findObject(By.text(Journeys.MANAGE_PROFILES))?.let { manage ->
        clickSafely(manage)
        device.wait(Until.hasObject(By.text(Journeys.ADD_PROFILE)), Journeys.ONBOARDING_TIMEOUT_MS)
    }
}

/** The profile form: titled "Add Profile", saved with the "Create Profile" icon in its top bar. */
private fun MacrobenchmarkScope.isOnProfileForm(): Boolean =
    device.hasObject(By.desc(Journeys.CREATE_PROFILE)) ||
        device.hasObject(By.text(Journeys.CREATE_PROFILE)) ||
        (device.hasObject(By.text(Journeys.ADD_PROFILE)) && device.hasObject(By.clazz(Journeys.EDIT_TEXT_CLASS)))

private fun MacrobenchmarkScope.fillProfileForm() {
    try {
        // The name field is at the top of a long form; scroll back up to it.
        repeat(3) {
            device.findObject(By.scrollable(true))?.scroll(Direction.UP, 1f)
        }
        device.waitForIdle()
        val nameField = device.findObject(By.clazz(Journeys.EDIT_TEXT_CLASS).hasDescendant(By.text(Journeys.PROFILE_NAME_PLACEHOLDER)))
            ?: device.findObject(By.clazz(Journeys.EDIT_TEXT_CLASS))
        nameField?.let {
            it.click()
            it.text = Journeys.PROFILE_NAME
        }
        device.waitForIdle()
        // The save action is an icon in the top bar ("Create Profile" is its description), which
        // the keyboard does not cover.
        val create = device.findObject(By.desc(Journeys.CREATE_PROFILE))
            ?: device.findObject(By.text(Journeys.CREATE_PROFILE))
            ?: run {
                device.pressBack() // hide the keyboard
                device.wait(Until.findObject(By.desc(Journeys.CREATE_PROFILE)), Journeys.ONBOARDING_TIMEOUT_MS)
            }
        create?.let { clickSafely(it) }
        device.wait(Until.gone(By.desc(Journeys.CREATE_PROFILE)), Journeys.UI_TIMEOUT_MS)
    } catch (_: StaleObjectException) {
    }
}

private fun MacrobenchmarkScope.clickSafely(target: UiObject2) {
    try {
        target.click()
    } catch (_: StaleObjectException) {
    }
    device.waitForIdle()
}

private fun MacrobenchmarkScope.scrollDown() {
    try {
        device.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 1f)
    } catch (_: StaleObjectException) {
    }
    device.waitForIdle()
}

/**
 * Home is on screen when the bottom bar is: its tabs are labelled for accessibility. Anything else
 * that merely scrolls (sign-in, the profile picker, the profile form) is not home.
 */
private fun MacrobenchmarkScope.isOnHome(): Boolean =
    device.hasObject(By.desc(Journeys.HOME_TAB_LABEL)) || device.hasObject(By.desc(Journeys.SEARCH_TAB_LABEL))

private fun MacrobenchmarkScope.isOnSignIn(): Boolean =
    device.hasObject(By.text(Journeys.CONTINUE_WITHOUT_ACCOUNT)) ||
        device.hasObject(By.text(Journeys.SIGN_IN_TITLE)) ||
        device.hasObject(By.text(Journeys.SIGN_IN_BUTTON))

private const val MAX_ONBOARDING_ATTEMPTS = 3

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
    // The link opens Settings > Addons (no bottom bar) while the addon installs. Wait, then
    // restart the app so it opens on home with the new catalogs.
    Thread.sleep(Journeys.ADDON_INSTALL_WAIT_MS)
    device.waitForIdle()
    startFresh()
    device.wait(Until.findObject(By.scrollable(true)), Journeys.UI_TIMEOUT_MS)
}

/** Starts the app from the launcher and gets it to a ready home screen. */
internal fun MacrobenchmarkScope.launchToHome(): Boolean {
    // A frame benchmark keeps the app process between iterations, so the app would come back on
    // whatever screen the last journey left it (a details page, a tab, Settings). Start it fresh
    // so every iteration begins on home; this is setup, outside the measured block.
    startFresh()
    prepareApp()
    if (!isOnHome() || device.wait(Until.findObject(By.scrollable(true)), Journeys.UI_TIMEOUT_MS) == null) {
        Log.w(Journeys.LOG_TAG, "Home list did not appear")
        return false
    }
    // Wait here, outside the measured block, for the catalog rows: a journey that looked for them
    // straight after launch found none, did nothing and left the benchmark with no frames.
    val rowsReady = awaitHorizontalRows().isNotEmpty()
    if (!rowsReady) {
        Log.w(Journeys.LOG_TAG, "No poster rows appeared on home")
        captureDiagnostics("home-rows")
    }
    device.waitForIdle()
    return true
}

/** Stops the app and starts it again from the launcher, which opens it on home. */
private fun MacrobenchmarkScope.startFresh() {
    pressHome()
    killProcess()
    try {
        startActivityAndWait()
    } catch (_: IllegalStateException) {
        // The splash screen stays up until startup preloading finishes, which on a first launch
        // (or a slow emulator) can outlast the library's wait for the first frame. Wait for the
        // app's own window instead of failing the journey.
        device.wait(Until.hasObject(By.pkg(packageName).depth(0)), APP_WINDOW_TIMEOUT_MS)
    }
    device.waitForIdle()
}

private const val APP_WINDOW_TIMEOUT_MS = 60_000L

/** Flings the home page down (swiping a couple of poster rows on the way) and back up. */
internal fun MacrobenchmarkScope.scrollHome() {
    val page = awaitMainList()?.visibleBounds ?: return
    repeat(Journeys.VERTICAL_FLINGS) {
        fling(page, Direction.DOWN)
        flingHorizontalRows()
    }
    repeat(Journeys.VERTICAL_FLINGS) { fling(page, Direction.UP) }
    device.waitForIdle()
}

private fun MacrobenchmarkScope.flingHorizontalRows() {
    val rows = try {
        horizontalRows().take(Journeys.MAX_ROWS_PER_SCREEN).map { it.visibleBounds }
    } catch (_: StaleObjectException) {
        emptyList()
    }
    rows.forEach { row ->
        fling(row, Direction.RIGHT)
        fling(row, Direction.LEFT)
    }
}

private fun MacrobenchmarkScope.horizontalRows(): List<UiObject2> = try {
    device.findObjects(By.scrollable(true)).filter { it.visibleBounds.isHorizontalRow() }
} catch (_: StaleObjectException) {
    emptyList()
}

/**
 * Waits up to [timeoutMs] for horizontal poster rows on screen. If none show while the page is
 * loaded, the rows may be below the fold (under a hero), so the main list is scrolled down once.
 */
private fun MacrobenchmarkScope.awaitHorizontalRows(timeoutMs: Long = Journeys.CONTENT_TIMEOUT_MS): List<UiObject2> {
    val deadline = SystemClock.uptimeMillis() + timeoutMs
    var scrolled = false
    while (true) {
        val rows = horizontalRows()
        if (rows.isNotEmpty()) return rows
        val remaining = deadline - SystemClock.uptimeMillis()
        if (remaining <= 0) return emptyList()
        if (!scrolled && remaining < timeoutMs / 2) {
            scrolled = true
            mainList()?.let { list ->
                try {
                    list.setGestureMargin(device.displayWidth / 5)
                    list.scroll(Direction.DOWN, 0.5f)
                } catch (_: StaleObjectException) {
                }
            }
        }
        SystemClock.sleep(Journeys.POLL_INTERVAL_MS)
    }
}

private fun MacrobenchmarkScope.mainList(): UiObject2? = try {
    device.findObjects(By.scrollable(true))
        .filterNot { it.visibleBounds.isHorizontalRow() }
        .maxByOrNull { it.visibleBounds.height() }
} catch (_: StaleObjectException) {
    null
}

/** Taps the first poster of the [rowIndex]-th horizontal row on screen and waits for its details page. */
internal fun MacrobenchmarkScope.openFirstPoster(rowIndex: Int): Boolean {
    awaitHorizontalRows()
    val rows = clearHorizontalRows().ifEmpty {
        // The first row starts beneath the bottom bar, where a tap would land on one of its tabs.
        dragPageUp()
        clearHorizontalRows()
    }
    if (rows.isEmpty()) {
        Log.w(Journeys.LOG_TAG, "openFirstPoster: no poster rows clear of the bottom bar")
        captureDiagnostics("poster-rows")
        return false
    }
    try {
        val poster = rows[rowIndex % rows.size].findObject(By.clickable(true)) ?: run {
            Log.w(Journeys.LOG_TAG, "openFirstPoster: row has no clickable poster")
            return false
        }
        poster.click()
    } catch (_: StaleObjectException) {
        return false
    }
    // A details page has no bottom bar.
    if (device.wait(Until.gone(By.desc(Journeys.HOME_TAB_LABEL)), Journeys.UI_TIMEOUT_MS) != true) {
        Log.w(Journeys.LOG_TAG, "openFirstPoster: still on home")
        captureDiagnostics("details")
        return false
    }
    device.waitForIdle()
    SystemClock.sleep(DETAILS_LOAD_MS)
    return awaitMainList() != null
}

/** The rows whose middle is neither beneath the bottom bar nor beneath the status bar. */
private fun MacrobenchmarkScope.clearHorizontalRows(): List<UiObject2> = try {
    val clear = (device.displayHeight * 0.15f).toInt()..(device.displayHeight * 0.75f).toInt()
    horizontalRows().filter { it.visibleBounds.centerY() in clear }
} catch (_: StaleObjectException) {
    emptyList()
}

/** Slowly enough that the page stays about where the finger leaves it. */
private fun MacrobenchmarkScope.dragPageUp() {
    val x = device.displayWidth / 2
    device.swipe(x, (device.displayHeight * 0.7f).toInt(), x, (device.displayHeight * 0.3f).toInt(), DRAG_STEPS)
    device.waitForIdle()
}

private const val DRAG_STEPS = 200
private const val DETAILS_LOAD_MS = 2_500L

/** Opens the first home row's "View All" catalog grid, if the row has one. */
internal fun MacrobenchmarkScope.openFirstCatalogGrid(): Boolean {
    awaitHorizontalRows()
    val viewAll = device.wait(Until.findObject(By.text(Journeys.VIEW_ALL)), Journeys.UI_TIMEOUT_MS)
        ?: device.findObject(By.desc(Journeys.VIEW_ALL))
        ?: run {
            Log.w(Journeys.LOG_TAG, "openFirstCatalogGrid: no View All")
            return false
        }
    return try {
        viewAll.click()
        device.waitForIdle()
        device.wait(Until.findObject(By.scrollable(true)), Journeys.UI_TIMEOUT_MS) != null
    } catch (_: StaleObjectException) {
        false
    }
}

internal fun MacrobenchmarkScope.openTab(label: String): Boolean {
    val tab = device.wait(Until.findObject(By.desc(label)), Journeys.UI_TIMEOUT_MS)
        ?: device.findObject(By.text(label))
        ?: run {
            Log.w(Journeys.LOG_TAG, "openTab: no tab labelled $label")
            captureDiagnostics("tab-$label")
            return false
        }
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
    val page = awaitMainList()?.visibleBounds ?: run {
        Log.w(Journeys.LOG_TAG, "scrollCurrentPage: nothing scrollable")
        return
    }
    repeat(flings) { fling(page, Direction.DOWN) }
    repeat(flings) { fling(page, Direction.UP) }
    device.waitForIdle()
}

private fun MacrobenchmarkScope.awaitMainList(): UiObject2? =
    mainList() ?: device.wait(Until.findObject(By.scrollable(true)), Journeys.UI_TIMEOUT_MS)?.let { mainList() }

/**
 * Flicks a finger across the middle of [area] and gives the page a moment to glide, as one does when
 * looking through a page. By position and not by the list on it: UI Automator loses hold of a list
 * whose items have changed, and every fling after the first was then silently left out.
 */
private fun MacrobenchmarkScope.fling(area: Rect, direction: Direction) {
    val x = area.centerX()
    val y = area.centerY()
    fun across(part: Float) = area.left + (area.width() * part).toInt()
    fun down(part: Float) = area.top + (area.height() * part).toInt()
    when (direction) {
        Direction.DOWN -> device.swipe(x, down(0.75f), x, down(0.35f), FLING_STEPS)
        Direction.UP -> device.swipe(x, down(0.45f), x, down(0.85f), FLING_STEPS)
        Direction.RIGHT -> device.swipe(across(0.8f), y, across(0.2f), y, FLING_STEPS)
        Direction.LEFT -> device.swipe(across(0.2f), y, across(0.8f), y, FLING_STEPS)
    }
    SystemClock.sleep(FLING_GLIDE_MS)
}

/** Of 5 ms each. */
private const val FLING_STEPS = 20
private const val FLING_GLIDE_MS = 900L

/** A row of large posters with their titles is not much wider than it is high; a page is higher than wide. */
private fun Rect.isHorizontalRow(): Boolean = width() > height() * 1.2f
