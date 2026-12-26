package com.nuvio.app.core.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import com.nuvio.app.isIos

/** How far past the bottom of the screen a page list builds rows before they scroll in. */
private val LookAheadDistance = 420.dp

/** How far above the screen a page list keeps rows built, so a short scroll back is instant. */
internal val KeepBehindDistance = 200.dp

/** How far past the right edge a horizontal row builds cards: about two posters. */
private val RowLookAheadDistance = 280.dp

/** How far past the left edge a horizontal row keeps cards built. */
private val RowKeepBehindDistance = 120.dp

/**
 * A [LazyListState] that, on Android, prepares rows a little before they scroll into view and keeps
 * the ones just scrolled past. The default prefetch only prepares the next single row once
 * scrolling starts, so a heavy row (a shelf of posters) can cost a frame as it appears; preparing
 * it ahead in idle frame time keeps the scroll even. iOS keeps the default.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberLookAheadLazyListState(): LazyListState {
    if (isIos) return rememberLazyListState()
    val cacheWindow = remember { LazyLayoutCacheWindow(ahead = LookAheadDistance, behind = KeepBehindDistance) }
    return rememberLazyListState(cacheWindow = cacheWindow)
}

/**
 * The horizontal-row version of [rememberLookAheadLazyListState]: cards are built about two posters
 * before they slide in, so a flick along a row does not wait on the next card. iOS keeps the default.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberLookAheadRowState(): LazyListState {
    if (isIos) return rememberLazyListState()
    val cacheWindow = remember { LazyLayoutCacheWindow(ahead = RowLookAheadDistance, behind = RowKeepBehindDistance) }
    return rememberLazyListState(cacheWindow = cacheWindow)
}

/** How far past the bottom of the screen a poster grid builds rows: about two rows of posters. */
private val GridLookAheadDistance = 520.dp

/** How far above the screen a poster grid keeps rows built, so a short scroll back is instant. */
private val GridKeepBehindDistance = 260.dp

/**
 * The grid version of [rememberLookAheadLazyListState], for full-screen poster grids (catalogs,
 * folders). A grid row is several posters at once, which is the heaviest thing to build mid-fling;
 * building the next rows ahead in idle frame time keeps a long fling through a catalog even instead
 * of stuttering each time a new row of artwork appears. iOS keeps the default.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberLookAheadGridState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
): LazyGridState {
    if (isIos) {
        return rememberLazyGridState(
            initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
            initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset,
        )
    }
    val cacheWindow = remember { LazyLayoutCacheWindow(ahead = GridLookAheadDistance, behind = GridKeepBehindDistance) }
    return rememberLazyGridState(
        cacheWindow = cacheWindow,
        initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset,
    )
}
