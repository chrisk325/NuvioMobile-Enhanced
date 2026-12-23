package com.nuvio.app.features.home.components

import com.nuvio.app.core.ui.rememberLookAheadRowState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.rememberAddonArtwork
import com.nuvio.app.core.poster.withAddonArtwork
import com.nuvio.app.core.poster.artworkLookupId
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.features.aiometadata.rememberAioMetadataEverywhere
import com.nuvio.app.features.aiometadata.takesAioArtwork
import com.nuvio.app.core.ui.rememberRowGlideFlingBehavior
import com.nuvio.app.core.ui.NuvioViewAllPillSize
import com.nuvio.app.core.ui.PosterRowImagePrefetchEffect
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.cinema.CinemaDeckFeed
import com.nuvio.app.features.cinema.CinemaReturnScrollEffect
import com.nuvio.app.features.cinema.fullyVisibleIndices
import com.nuvio.app.features.cinema.offerCinemaDeck
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.watching.application.WatchingState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

@Composable
internal fun HomeCatalogRowSection(
    section: HomeCatalogSection,
    modifier: Modifier = Modifier,
    entries: List<MetaPreview> = section.items,
    watchedKeys: Set<String> = emptySet(),
    fullyWatchedSeriesKeys: Set<String> = emptySet(),
    sectionPadding: Dp? = null,
    onViewAllClick: (() -> Unit)? = null,
    onPosterClick: ((MetaPreview) -> Unit)? = null,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    usePosterCache: Boolean = false,
    onLoadMore: (() -> Unit)? = null,
    onRefreshClick: (() -> Unit)? = null,
    isRefreshing: Boolean = false,
    /** For a row that loads more titles in place: its feed, by its key. Asked for when a title is opened. */
    deckFeed: ((sectionKey: String) -> CinemaDeckFeed?)? = null,
) {
    if (sectionPadding != null) {
        HomeCatalogRowSectionContent(
            section = section,
            entries = entries,
            watchedKeys = watchedKeys,
            fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
            modifier = modifier.fillMaxWidth(),
            sectionPadding = sectionPadding,
            onViewAllClick = onViewAllClick,
            onPosterClick = onPosterClick,
            onPosterLongClick = onPosterLongClick,
            usePosterCache = usePosterCache,
            onLoadMore = onLoadMore,
            onRefreshClick = onRefreshClick,
            isRefreshing = isRefreshing,
            deckFeed = deckFeed,
        )
    } else {
        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            HomeCatalogRowSectionContent(
                section = section,
                entries = entries,
                watchedKeys = watchedKeys,
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                modifier = Modifier.fillMaxWidth(),
                sectionPadding = homeSectionHorizontalPaddingForWidth(maxWidth.value),
                onViewAllClick = onViewAllClick,
                onPosterClick = onPosterClick,
                onPosterLongClick = onPosterLongClick,
                usePosterCache = usePosterCache,
                onLoadMore = onLoadMore,
                onRefreshClick = onRefreshClick,
                isRefreshing = isRefreshing,
                deckFeed = deckFeed,
            )
        }
    }
}

@Composable
private fun HomeCatalogRowSectionContent(
    section: HomeCatalogSection,
    entries: List<MetaPreview>,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    modifier: Modifier,
    sectionPadding: Dp,
    onViewAllClick: (() -> Unit)?,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    usePosterCache: Boolean,
    onLoadMore: (() -> Unit)?,
    onRefreshClick: (() -> Unit)?,
    isRefreshing: Boolean,
    deckFeed: ((sectionKey: String) -> CinemaDeckFeed?)?,
) {
    val posterCardStyle = rememberPosterCardStyleUiState()
    val rowState = rememberLookAheadRowState()
    val sectionKey = section.key
    CinemaReturnScrollEffect(source = sectionKey, state = rowState) { posterKey ->
        entries.indexOfFirst { it.stableKey() == posterKey }
    }
    // Read on click only, so that a page added to the row doesn't recompose the cards it already has.
    val currentEntries by rememberUpdatedState(entries)
    // With AIOMetadata used everywhere, rows from other addons show its artwork.
    val aioEverywhere = rememberAioMetadataEverywhere()
    val useAioArtwork = aioEverywhere && section.target.takesAioArtwork()
    val preserveCustomPoster = remember(useAioArtwork) {
        useAioArtwork && CustomPosterUrlRepository.patternForScreen(CustomPosterScreen.HOME).isNotBlank()
    }
    val prefetchTargets = remember(entries, posterCardStyle, useAioArtwork) {
        // The row's own posters are replaced by AIOMetadata's, so they aren't worth prefetching.
        if (useAioArtwork) return@remember emptyList()
        entries.map { item ->
            item.homePosterImages(posterCardStyle, useLandscapeBackdropMode = posterCardStyle.catalogLandscapeModeEnabled)
                .toPrefetchTarget()
        }
    }
    PosterRowImagePrefetchEffect(state = rowState, targets = prefetchTargets, usePosterCache = usePosterCache)
    if (onLoadMore != null) {
        val currentOnLoadMore by rememberUpdatedState(onLoadMore)
        // Restarts whenever a page is appended (or the cursor moves past a fully filtered page),
        // so a user parked at the end keeps pulling pages.
        LaunchedEffect(rowState, entries.size, section.nextSkip) {
            snapshotFlow {
                // Only rows the user has started scrolling fetch ahead, so idle rows cost nothing.
                val hasScrolled = rowState.firstVisibleItemIndex > 0 || rowState.firstVisibleItemScrollOffset > 0
                if (!hasScrolled) return@snapshotFlow false
                val layoutInfo = rowState.layoutInfo
                val visibleItems = layoutInfo.visibleItemsInfo
                val lastVisibleIndex = visibleItems.lastOrNull()?.index ?: return@snapshotFlow false
                // Stay several screens ahead so a fast fling never reaches the end before the next page lands.
                val aheadThreshold = maxOf(HOME_ROW_LOAD_MORE_MIN_AHEAD, visibleItems.size * HOME_ROW_LOAD_MORE_SCREENS_AHEAD)
                lastVisibleIndex >= layoutInfo.totalItemsCount - 1 - aheadThreshold
            }
                .distinctUntilChanged()
                .filter { nearEnd -> nearEnd }
                .collect { currentOnLoadMore() }
        }
    }

    NuvioShelfSection(
        title = section.title,
        entries = entries,
        modifier = modifier,
        headerHorizontalPadding = sectionPadding,
        rowContentPadding = PaddingValues(horizontal = sectionPadding),
        flingBehavior = rememberRowGlideFlingBehavior(),
        onViewAllClick = onViewAllClick,
        viewAllPillSize = NuvioViewAllPillSize.Compact,
        onRefreshClick = onRefreshClick,
        isRefreshing = isRefreshing,
        key = { item -> item.stableKey() },
        state = rowState,
    ) { item ->
        val aioArtwork = rememberAddonArtwork(type = item.type, id = item.artworkLookupId, enabled = useAioArtwork)
        val displayItem = remember(item, aioArtwork, preserveCustomPoster) {
            item.withAddonArtwork(aioArtwork, preserveCustomPoster = preserveCustomPoster)
        }
        HomePosterCard(
            item = displayItem,
            useLandscapeBackdropMode = posterCardStyle.catalogLandscapeModeEnabled,
            isWatched = WatchingState.isPosterWatched(
                watchedKeys = watchedKeys,
                item = item,
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
            ),
            onClick = onPosterClick?.let { openTitle ->
                {
                    offerCinemaDeck(
                        source = sectionKey,
                        opened = item,
                        visible = rowState::fullyVisibleIndices,
                        feed = deckFeed?.let { feedOf -> { feedOf(sectionKey) } },
                    ) { currentEntries }
                    openTitle(item)
                }
            },
            onLongClick = onPosterLongClick?.let { { it(item) } },
            usePosterCache = usePosterCache,
        )
    }
}

/** Start fetching the next page while at least this many posters are still ahead of the viewport. */
private const val HOME_ROW_LOAD_MORE_MIN_AHEAD = 24

/** ...or while fewer than this many screenfuls of posters are left ahead, whichever is larger. */
private const val HOME_ROW_LOAD_MORE_SCREENS_AHEAD = 4
