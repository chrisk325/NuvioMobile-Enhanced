package com.nuvio.app.core.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest

/**
 * Whether the page around this content is scrolling, so that rows passing by can put off work that
 * would compete with the scroll. It is a function, read inside effects, so that starting and
 * stopping a scroll recomposes nothing.
 */
internal val LocalPageScrolling: ProvidableCompositionLocal<() -> Boolean> = staticCompositionLocalOf { { false } }

/** Suspends until the page is at rest; returns at once if it already is. */
internal suspend fun awaitPageRest(isScrolling: () -> Boolean) {
    snapshotFlow(isScrolling).first { !it }
}

/** Longer than the pause between two flicks of one scroll. */
private const val PageSettleMs = 500L

/**
 * [awaitPageRest] for what would run on into the next flick, such as a long animation: after a
 * scroll, the page also has to stay at rest for a moment. Returns at once if it already is at rest.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun awaitPageSettled(isScrolling: () -> Boolean) {
    if (!isScrolling()) return
    snapshotFlow(isScrolling)
        .mapLatest { scrolling -> if (scrolling) awaitCancellation() else delay(PageSettleMs) }
        .first()
}

/** Suspends until this list is at rest; returns at once if it already is. */
internal suspend fun LazyListState.awaitRest() = awaitPageRest { isScrollInProgress }

/**
 * Holds values back while [isScrolling], then emits only the newest one once the page is at rest.
 * [isUrgent] gets the value last emitted (null at first) and the new one, and lets the new one
 * through mid-scroll.
 */
internal fun <T : Any> Flow<T>.heldWhileScrolling(
    isScrolling: () -> Boolean,
    isUrgent: (shown: T?, next: T) -> Boolean,
): Flow<T> = channelFlow {
    var shown: T? = null
    collectLatest { next ->
        if (!isUrgent(shown, next)) awaitPageRest(isScrolling)
        shown = next
        send(next)
    }
}
