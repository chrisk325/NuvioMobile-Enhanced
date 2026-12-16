package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.isIos
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** Distance scrolled between two ticks. */
private val ScrollHapticStep = 72.dp

/** Fast flings cover many steps a frame; never tick faster than this. */
private val ScrollHapticMinInterval = 45.milliseconds

/**
 * Light haptic ticks while anything below this node scrolls (Android only, and only while the
 * setting is on). It only watches nested scroll: every Compose list, grid, pager and scrollable
 * column reports what it scrolled to its ancestors, flings included, so one modifier at the root of
 * the app covers every screen. It never consumes scroll, and the overscroll at a list's edge
 * scrolls nothing, so it is silent there. Dialogs and bottom sheets are separate windows and are
 * not covered.
 */
@Composable
internal fun Modifier.scrollHaptics(): Modifier {
    if (isIos) return this
    val enabled by remember {
        ThemeSettingsRepository.ensureLoaded()
        ThemeSettingsRepository.scrollHapticsEnabled
    }.collectAsState()
    val hapticFeedback = LocalHapticFeedback.current
    val stepPx = with(LocalDensity.current) { ScrollHapticStep.toPx() }
    val connection = remember(hapticFeedback, stepPx) { ScrollHapticsConnection(hapticFeedback, stepPx) }
    return if (enabled) nestedScroll(connection) else this
}

private class ScrollHapticsConnection(
    private val hapticFeedback: HapticFeedback,
    private val stepPx: Float,
) : NestedScrollConnection {
    private var travelledPx = 0f
    private var lastTick: TimeSource.Monotonic.ValueTimeMark? = null

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val distance = abs(consumed.x) + abs(consumed.y)
        if (distance <= 0f || stepPx <= 0f) return Offset.Zero
        travelledPx += distance
        if (travelledPx >= stepPx) {
            travelledPx %= stepPx
            val last = lastTick
            if (last == null || last.elapsedNow() >= ScrollHapticMinInterval) {
                lastTick = TimeSource.Monotonic.markNow()
                hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            }
        }
        return Offset.Zero
    }
}
