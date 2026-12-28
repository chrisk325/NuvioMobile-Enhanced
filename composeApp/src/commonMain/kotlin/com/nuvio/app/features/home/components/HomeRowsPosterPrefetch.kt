package com.nuvio.app.features.home.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import coil3.compose.LocalPlatformContext
import com.nuvio.app.core.cache.CacheType
import com.nuvio.app.core.cache.ImageCache
import com.nuvio.app.core.ui.PosterCardStyleUiState
import com.nuvio.app.features.aiometadata.rememberAioMetadataEverywhere
import com.nuvio.app.features.aiometadata.takesAioArtwork
import com.nuvio.app.features.home.HomeCatalogSection
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Downloads the first posters of the catalog rows below the screen, so that they are there by the
 * time Home is scrolled to them. Only downloads, without decoding, so it also runs mid-scroll.
 *
 * [rowKeys] are the lazy keys of Home's rows, in order. [sectionAt] gives the catalog of the row at
 * an index of [rowKeys], or null when it has none.
 */
@Composable
internal fun HomeRowsPosterPrefetchEffect(
    listState: LazyListState,
    rowKeys: List<Any>,
    sections: Map<String, HomeCatalogSection>,
    posterCardStyle: PosterCardStyleUiState,
    sectionAt: (index: Int) -> HomeCatalogSection?,
) {
    val context = LocalPlatformContext.current
    val aioEverywhere = rememberAioMetadataEverywhere()
    LaunchedEffect(context, listState, rowKeys, sections, posterCardStyle, aioEverywhere) {
        val positions = rowKeys.withIndex().associate { (index, key) -> key to index }
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.asReversed().firstNotNullOfOrNull { positions[it.key] } ?: -1
        }
            .distinctUntilChanged()
            .collect { lastVisibleRow ->
                val targets = (lastVisibleRow + 1..rowKeys.lastIndex).asSequence()
                    .mapNotNull(sectionAt)
                    // With AIOMetadata used everywhere, its artwork replaces these rows' own.
                    .filterNot { section -> aioEverywhere && section.target.takesAioArtwork() }
                    .filter { section -> section.items.isNotEmpty() }
                    .take(ROWS_AHEAD)
                    .flatMap { section -> section.items.take(POSTERS_PER_ROW).toPosterCacheTargets(posterCardStyle) }
                    .toList()
                ImageCache.prefetchAhead(CacheType.Posters, context, targets)
            }
    }
}

/** How many catalog rows below the last visible one get their posters early. */
private const val ROWS_AHEAD = 8

/** Enough to fill a phone's row and the start of the next swipe. */
private const val POSTERS_PER_ROW = 8
