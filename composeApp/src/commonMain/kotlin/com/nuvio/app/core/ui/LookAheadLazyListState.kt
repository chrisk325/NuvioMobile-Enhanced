package com.nuvio.app.core.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import com.nuvio.app.isIos

/** How far past the bottom of the screen a page list builds rows before they scroll in. */
private val LookAheadDistance = 420.dp

/** How far above the screen a page list keeps rows built, so a short scroll back is instant. */
private val KeepBehindDistance = 200.dp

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
