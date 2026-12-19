package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import com.nuvio.app.AppScreenTab
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.isIos
import com.nuvio.app.navigation.AppRoute
import com.nuvio.app.navigation.CatalogRoute
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.EntityBrowseRoute
import com.nuvio.app.navigation.FolderDetailRoute
import com.nuvio.app.navigation.PersonDetailRoute
import com.nuvio.app.navigation.SettingsDestinationRoute
import com.nuvio.app.navigation.StreamRoute
import com.nuvio.app.navigation.TabsRoute
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** Distance scrolled between two ticks. */
private val ScrollHapticStep = 72.dp

/** Fast flings cover many steps a frame; never tick faster than this. */
private val ScrollHapticMinInterval = 45.milliseconds

/** The groups of pages scroll haptics can be switched off for one by one. */
internal enum class ScrollHapticsPage {
    Home,
    Search,
    Library,
    LiveTv,
    Details,
    Streams,
    Catalogs,
    Settings,
    Other,
    ;

    companion object {
        fun encodeSet(pages: Set<ScrollHapticsPage>): String = pages.joinToString(",") { it.name }

        fun decodeSet(raw: String?): Set<ScrollHapticsPage> =
            raw.orEmpty()
                .split(',')
                .mapNotNull { name -> entries.firstOrNull { it.name == name.trim() } }
                .toSet()
    }
}

/** Which haptics page group the screen on top belongs to. */
internal fun scrollHapticsPageFor(route: AppRoute?, selectedTab: AppScreenTab): ScrollHapticsPage =
    when (route) {
        null, is TabsRoute -> when (selectedTab) {
            AppScreenTab.Home -> ScrollHapticsPage.Home
            AppScreenTab.Search -> ScrollHapticsPage.Search
            AppScreenTab.Shorts -> ScrollHapticsPage.Other
            AppScreenTab.Library -> ScrollHapticsPage.Library
            AppScreenTab.LiveTv -> ScrollHapticsPage.LiveTv
            AppScreenTab.Settings -> ScrollHapticsPage.Settings
        }
        is DetailRoute, is PersonDetailRoute, is EntityBrowseRoute -> ScrollHapticsPage.Details
        is StreamRoute -> ScrollHapticsPage.Streams
        is CatalogRoute, is FolderDetailRoute -> ScrollHapticsPage.Catalogs
        is SettingsDestinationRoute -> ScrollHapticsPage.Settings
        else -> ScrollHapticsPage.Other
    }

/**
 * Light haptic ticks while anything below this node scrolls (Android only), unless the setting is
 * off, or off for [page]. It only watches nested scroll: every Compose list, grid, pager and
 * scrollable column reports what it scrolled to its ancestors, flings included, so one modifier at
 * the root of the app covers every screen. It never consumes scroll, and the overscroll at a list's
 * edge scrolls nothing, so it is silent there. Dialogs and bottom sheets are separate windows and
 * are not covered.
 */
@Composable
internal fun Modifier.scrollHaptics(page: ScrollHapticsPage): Modifier {
    if (isIos) return this
    val enabled by remember {
        ThemeSettingsRepository.ensureLoaded()
        ThemeSettingsRepository.scrollHapticsEnabled
    }.collectAsState()
    val disabledPages by ThemeSettingsRepository.scrollHapticsDisabledPages.collectAsState()
    val active = rememberUpdatedState(enabled && page !in disabledPages)
    val hapticFeedback = LocalHapticFeedback.current
    val stepPx = with(LocalDensity.current) { ScrollHapticStep.toPx() }
    val connection = remember(hapticFeedback, stepPx) { ScrollHapticsConnection(hapticFeedback, stepPx, active) }
    return nestedScroll(connection)
}

private class ScrollHapticsConnection(
    private val hapticFeedback: HapticFeedback,
    private val stepPx: Float,
    private val active: State<Boolean>,
) : NestedScrollConnection {
    private var travelledPx = 0f
    private var lastTick: TimeSource.Monotonic.ValueTimeMark? = null

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (!active.value) {
            travelledPx = 0f
            return Offset.Zero
        }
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
