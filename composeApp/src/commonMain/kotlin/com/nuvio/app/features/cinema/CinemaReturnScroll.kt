package com.nuvio.app.features.cinema

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey

/**
 * Offers the titles of a list to the details page that opening [opened] leads to. Call it from a
 * poster's click handler, before the callback that opens the title.
 *
 * [visible] is what the list shows right now. The list is restored to the same place as the card
 * closes, so it tells whether the poster to return to is on screen already. [feed] is for a list
 * that loads more titles as it is scrolled. None of them is asked for while the cinema layout is off.
 */
internal fun offerCinemaDeck(
    source: String?,
    opened: MetaPreview,
    visible: (() -> IntRange)? = null,
    feed: (() -> CinemaDeckFeed?)? = null,
    previews: () -> List<MetaPreview>,
) {
    if (!MetaScreenSettingsRepository.uiState.value.cinemaLayoutEnabled) return
    CinemaDeckHolder.offer(source, previews(), opened, feed?.invoke())
    if (source != null && visible != null) CinemaListWindows.remember(source, visible(), opened.stableKey())
}

/**
 * Offers a deck that was taken from its slot in the meantime, because the title is opened only
 * later: from the menu of a held poster, or once its id has been looked up.
 */
internal fun CinemaDeck.offerAgain() {
    CinemaDeckHolder.offer(source, items.map { it.preview }, items[initialIndex].preview, feed)
}

/**
 * The deck of a poster grid that is laid out row by row, for the rows to offer when one of their
 * posters is opened. Remember it: the rows recompose for a new one. The lambdas are only called on
 * a click, and should read the grid's state then.
 */
internal class CinemaGridDeck(
    val source: String? = null,
    val visibleRows: (() -> IntRange)? = null,
    val feed: (() -> CinemaDeckFeed?)? = null,
    val titles: () -> List<MetaPreview>,
)

/**
 * What a list shows where it is restored to: the items fully [visible], and the poster it was left
 * by. That one is where it was pressed, so the list stays put for it even if it was cut off.
 */
private class CinemaListWindow(val visible: IntRange, val opened: String?)

/** What each list showed when a title was last opened from it, for the few lists opened last. */
private object CinemaListWindows {
    private const val MaxWindows = 8
    private val windows = LinkedHashMap<String, CinemaListWindow>()

    fun remember(source: String, visible: IntRange, opened: String) {
        windows.remove(source)
        windows[source] = CinemaListWindow(visible, opened)
        while (windows.size > MaxWindows) windows.remove(windows.keys.first())
    }

    fun of(source: String): CinemaListWindow? = windows[source]

    fun forget() {
        for (source in windows.keys.toList()) windows[source] = CinemaListWindow(IntRange.EMPTY, opened = null)
    }
}

/** To call once the screen has another shape: no poster counts as visible then. */
internal fun forgetCinemaListWindows() = CinemaListWindows.forget()

/** The indices of the items that are fully on screen, edge padding included. */
internal fun LazyListState.fullyVisibleIndices(): IntRange {
    val info = layoutInfo
    val shown = info.visibleItemsInfo.filter {
        it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset
    }
    return if (shown.isEmpty()) IntRange.EMPTY else shown.first().index..shown.last().index
}

/**
 * The indices of a column's items that are fully on screen, for a column of poster rows that starts
 * with [headers] other items. A pinned header hides what is under it.
 */
internal fun LazyListState.fullyVisibleRows(headers: Int = 0): IntRange {
    val info = layoutInfo
    val top = info.visibleItemsInfo.filter { it.index < headers }.maxOfOrNull { it.offset + it.size } ?: 0
    val shown = info.visibleItemsInfo.filter {
        it.index >= headers && it.offset >= top && it.offset + it.size <= info.viewportEndOffset
    }
    return if (shown.isEmpty()) IntRange.EMPTY else shown.first().index..shown.last().index
}

/** The indices of the items that are fully on screen, clear of what floats over the grid's top. */
internal fun LazyGridState.fullyVisibleIndices(): IntRange {
    val info = layoutInfo
    val shown = info.visibleItemsInfo.filter {
        it.offset.y >= 0 && it.offset.y + it.size.height <= info.viewportEndOffset
    }
    return if (shown.isEmpty()) IntRange.EMPTY else shown.first().index..shown.last().index
}

/**
 * Brings the title a details card was swiped to into view, so that the closing card has its poster
 * to shrink into. Acts once, as the row is composed again and before it is first measured, and only
 * if the poster was off screen; otherwise the row keeps its restored place.
 *
 * [indexOf] gives the index of the list item that shows a poster, or -1 if there is none.
 */
@Composable
internal fun CinemaReturnScrollEffect(
    source: String,
    state: LazyListState,
    indexOf: (posterKey: String) -> Int,
) {
    remember(state) {
        returnIndex(source, indexOf)?.let { index ->
            // Unobserved: this composition must not be repeated for the position it sets itself.
            // One poster stays ahead of the target, which keeps it off the edge.
            Snapshot.withoutReadObservation { state.requestScrollToItem((index - 1).coerceAtLeast(0)) }
        } != null
    }
}

/** [CinemaReturnScrollEffect] for a grid of [columns] columns that holds nothing before its posters. */
@Composable
internal fun CinemaReturnScrollEffect(
    source: String,
    state: LazyGridState,
    columns: Int,
    indexOf: (posterKey: String) -> Int,
) {
    remember(state) {
        returnIndex(source, indexOf)?.let { index ->
            val row = index / columns.coerceAtLeast(1)
            Snapshot.withoutReadObservation {
                state.requestScrollToItem((row - 1).coerceAtLeast(0) * columns)
            }
        } != null
    }
}

/** The index to scroll to, or null if the list already shows the poster to return to. */
private fun returnIndex(source: String, indexOf: (posterKey: String) -> Int): Int? {
    val posterKey = CinemaReturnTarget.posterKeyFor(source) ?: return null
    val window = CinemaListWindows.of(source) ?: return null
    if (posterKey == window.opened) return null
    val index = indexOf(posterKey).takeIf { it >= 0 && it !in window.visible } ?: return null
    // From here on the list is restored to this place: a back gesture can be let go of and repeated.
    CinemaListWindows.remember(source, index..index, posterKey)
    return index
}
