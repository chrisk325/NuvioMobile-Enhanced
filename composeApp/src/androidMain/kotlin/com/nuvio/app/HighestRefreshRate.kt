package com.nuvio.app

import android.app.Activity
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display

/**
 * Upper bound for the refresh rate [requestHighestRefreshRate] picks, or 0 for none. Anime motion
 * smoothing sets it to 60 while it plays, so interpolated frames land on every vsync.
 */
internal object DisplayRefreshCap {
    @Volatile
    var capHz: Float = 0f
}

/**
 * Asks the system to run this window at the display's highest refresh rate (e.g. 120/144 Hz)
 * at the current resolution, or at the highest one under [DisplayRefreshCap] while a cap is set.
 * Many OEM skins keep apps at 60 Hz unless they ask, which makes scrolling look less fluid.
 * Safe to call repeatedly; it only updates the window when the preferred mode actually changes
 * (e.g. after a fold/unfold or display switch).
 */
internal fun Activity.requestHighestRefreshRate() {
    val display = currentDisplayOrNull() ?: return
    val best = preferredDisplayMode(display, DisplayRefreshCap.capHz) ?: return
    val attributes = window.attributes
    if (attributes.preferredDisplayModeId == best.modeId) return
    attributes.preferredDisplayModeId = best.modeId
    window.attributes = attributes
}

/** Caps the window's refresh rate at [capHz] (0 lifts the cap) and applies it right away. */
internal fun Activity.setDisplayRefreshCap(capHz: Float) {
    DisplayRefreshCap.capHz = capHz
    requestHighestRefreshRate()
}

/**
 * The refresh rate the window runs at under a cap of [maxFps]: the frame rate motion smoothing
 * interpolates to. Never above [maxFps].
 */
internal fun Context.cappedDisplayRefreshRate(maxFps: Float): Float {
    val display = runCatching {
        getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
    }.getOrNull() ?: return maxFps
    val rate = preferredDisplayMode(display, maxFps)?.refreshRate ?: display.refreshRate
    return if (rate > 0f) minOf(rate, maxFps) else maxFps
}

private fun preferredDisplayMode(display: Display, capHz: Float): Display.Mode? {
    val current = display.mode
    val sameSize = display.supportedModes
        .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
    if (capHz > 0f) {
        sameSize.filter { it.refreshRate <= capHz + REFRESH_RATE_TOLERANCE }
            .maxByOrNull { it.refreshRate }
            ?.let { return it }
    }
    return sameSize.maxByOrNull { it.refreshRate }
}

private const val REFRESH_RATE_TOLERANCE = 0.5f

private fun Activity.currentDisplayOrNull(): Display? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        display
    } else {
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay
    }
}.getOrNull()
