package com.nuvio.app.features.catalog

import com.nuvio.app.core.ui.rememberLookAheadGridState
import com.nuvio.app.core.ui.releaseGlideOnTouch
import com.nuvio.app.core.ui.rememberGlideFlingBehavior
import com.nuvio.app.features.aiometadata.rememberAioMetadataEverywhere
import com.nuvio.app.features.aiometadata.takesAioArtwork
import com.nuvio.app.features.aiometadata.AioMetadataAddon
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.zIndex
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.glass.liquidGlassButton
import com.nuvio.app.core.ui.nuvioConsumePointerEvents
import com.nuvio.app.core.ui.pageGlassBackdrop
import com.nuvio.app.features.search.PosterWallHeaderBackdrop
import com.nuvio.app.features.search.PosterWallHeaderFade
import com.nuvio.app.features.search.PosterWallMinPosters
import com.nuvio.app.features.search.rememberPosterWallPosters
import com.nuvio.app.core.ui.GlassArtworkPage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import com.nuvio.app.core.ui.NuvioBackButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.rememberAddonArtwork
import com.nuvio.app.core.poster.withAddonArtwork
import com.nuvio.app.core.poster.artworkLookupId
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioNetworkOfflineCard
import com.nuvio.app.core.ui.SkeletonPoster
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import com.nuvio.app.features.cinema.CinemaDeckFeed
import com.nuvio.app.features.cinema.CinemaReturnScrollEffect
import com.nuvio.app.features.cinema.fullyVisibleIndices
import com.nuvio.app.features.cinema.offerCinemaDeck
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.components.PosterGridTile
import com.nuvio.app.features.home.pageArtworkUrl
import com.nuvio.app.features.home.components.landscapeAwareGridColumns
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun CatalogScreen(
    title: String,
    subtitle: String,
    target: CatalogTarget,
    onBack: () -> Unit,
    onPosterClick: ((MetaPreview) -> Unit)? = null,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val homeCatalogSettingsUiState by HomeCatalogSettingsRepository.uiState.collectAsStateWithLifecycle()
    val genres = rememberCatalogGenres(target)
    var genreKey by rememberSaveable(target) { mutableStateOf(target.genreKey) }
    // The catalog that was opened, filtered by the genre picked on this page.
    val shownTarget = remember(target, genreKey) { target.withGenre(genreKey) }
    // With the catalog it is of: the last genre's titles stay until the next one starts loading.
    val loadedState = remember(shownTarget, homeCatalogSettingsUiState.hideUnreleasedContent) {
        CatalogRepository.stateOf(shownTarget).map { state -> shownTarget to state }
    }.collectAsStateWithLifecycle(
        initialValue = remember { shownTarget to CatalogRepository.currentState(shownTarget) },
    )
    val uiState by remember(loadedState) { derivedStateOf { loadedState.value.second } }
    val posterCardStyle = rememberPosterCardStyleUiState()
    val networkStatusUiState by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val initialScrollPosition = remember(
        shownTarget,
        homeCatalogSettingsUiState.hideUnreleasedContent,
    ) {
        CatalogRepository.scrollPosition(
            target = shownTarget,
        )
    }
    val gridState = rememberLookAheadGridState(
        initialFirstVisibleItemIndex = initialScrollPosition.firstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = initialScrollPosition.firstVisibleItemScrollOffset,
    )
    var headerHeightPx by remember { mutableIntStateOf(0) }
    var observedOfflineState by remember { mutableStateOf(false) }
    // Library lists and recommendations come from trackers/TMDB; show the user's addon posters on them.
    // With AIOMetadata used everywhere, every other addon's catalog takes its artwork too.
    val aioEverywhere = rememberAioMetadataEverywhere()
    val addonArtworkScreen = remember(shownTarget, aioEverywhere) {
        when {
            shownTarget is CatalogTarget.Library -> CustomPosterScreen.LIBRARY
            shownTarget is CatalogTarget.MoreLikeThis -> CustomPosterScreen.HOME
            aioEverywhere && shownTarget is CatalogTarget.CollectionSource -> CustomPosterScreen.COLLECTIONS
            aioEverywhere && shownTarget.takesAioArtwork() -> CustomPosterScreen.HOME
            else -> null
        }
    }
    val preserveCustomPoster = remember(addonArtworkScreen) {
        addonArtworkScreen != null && CustomPosterUrlRepository.patternForScreen(addonArtworkScreen).isNotBlank()
    }

    LaunchedEffect(shownTarget, homeCatalogSettingsUiState.hideUnreleasedContent) {
        CatalogRepository.load(
            target = shownTarget,
        )
    }

    // Kept while the page is open, so a refresh, a new order or another genre doesn't change what it lies over.
    var pageArtwork by rememberSaveable(target) { mutableStateOf<String?>(null) }
    LaunchedEffect(target) {
        if (pageArtwork != null) return@LaunchedEffect
        // Loading has begun above, so these are not the titles of the catalog that was open before.
        val loaded = CatalogRepository.uiState.first { !it.isLoading && it.items.isNotEmpty() }
        pageArtwork = loaded.items.firstNotNullOfOrNull { it.pageArtworkUrl() }
    }

    LaunchedEffect(gridState, shownTarget, homeCatalogSettingsUiState.hideUnreleasedContent) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                CatalogRepository.saveScrollPosition(
                    target = shownTarget,
                    firstVisibleItemIndex = index,
                    firstVisibleItemScrollOffset = offset,
                )
            }
    }

    LaunchedEffect(gridState, uiState.canLoadMore, uiState.isLoading) {
        snapshotFlow { gridState.layoutInfo }
            .map { layoutInfo ->
                val visibleItems = layoutInfo.visibleItemsInfo
                val lastVisible = visibleItems.lastOrNull()?.index ?: return@map false
                // Stay several screens ahead so a fast fling never reaches the end before the next page lands.
                val aheadThreshold = maxOf(CATALOG_LOAD_MORE_MIN_AHEAD, visibleItems.size * CATALOG_LOAD_MORE_SCREENS_AHEAD)
                // The last item is the footer's place, which is there whenever more can load.
                lastVisible >= layoutInfo.totalItemsCount - 2 - aheadThreshold
            }
            .distinctUntilChanged()
            .filter { it && uiState.canLoadMore && !uiState.isLoading }
            .collect {
                CatalogRepository.loadMore()
            }
    }

    LaunchedEffect(networkStatusUiState.condition, shownTarget) {
        when (networkStatusUiState.condition) {
            NetworkCondition.NoInternet,
            NetworkCondition.ServersUnreachable,
            -> {
                observedOfflineState = true
            }

            NetworkCondition.Online -> {
                if (!observedOfflineState) return@LaunchedEffect
                observedOfflineState = false
                CatalogRepository.load(
                    target = shownTarget,
                    force = true,
                )
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }
    }

    GlassArtworkPage(artworkUrl = pageArtwork, modifier = modifier) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns = remember(maxWidth, posterCardStyle.catalogLandscapeModeEnabled) {
            landscapeAwareGridColumns(
                columns = catalogGridColumnsForWidth(maxWidth),
                landscape = posterCardStyle.catalogLandscapeModeEnabled,
            )
        }

        val deckSource = remember(shownTarget) { "catalog:$shownTarget" }
        CinemaReturnScrollEffect(source = deckSource, state = gridState, columns = columns) { posterKey ->
            uiState.items.indexOfFirst { it.stableKey() == posterKey }
        }

        val density = LocalDensity.current
        val bottomPadding = nuvioSafeBottomPadding(28.dp)
        val gridPadding = remember(density, bottomPadding) {
            CatalogGridPadding(
                top = { with(density) { headerHeightPx.toDp() } - PosterWallHeaderFade / 4 },
                bottom = bottomPadding,
            )
        }
        val pageHeight = maxHeight
        Box(modifier = Modifier.fillMaxSize()) {
            val isBuiltInAio = (shownTarget as? CatalogTarget.Addon)?.let { AioMetadataAddon.isBuiltInUrl(it.manifestUrl) } == true
            // Ahead of the grid, which is measured with the header's height, but drawn over it.
            CatalogHeader(
                title = title,
                subtitle = subtitle,
                uiState = uiState,
                wallSelection = loadedState.value.first.toString(),
                artworkScreen = addonArtworkScreen,
                pageHeight = pageHeight,
                pageScrolling = remember(gridState) { { gridState.isScrollInProgress } },
                genres = genres,
                genreKey = genreKey,
                onGenreSelected = { key ->
                    if (key != genreKey) {
                        genreKey = key
                        gridState.requestScrollToItem(0)
                    }
                },
                modifier = Modifier
                    .zIndex(1f)
                    .onSizeChanged { headerHeightPx = it.height },
                onBack = onBack,
                // The built-in AIOMetadata catalogs can be fetched again past every cache.
                onRefresh = if (isBuiltInAio) {
                    { CatalogRepository.load(target = shownTarget, force = true) }
                } else {
                    null
                },
                // A refresh clears the grid first; a page loading ahead in the background is not a refresh.
                isRefreshing = uiState.isLoading && uiState.items.isEmpty(),
            )
            // Not in the grid's content, which runs again as each page starts and finishes loading.
            val keyedItems = remember(uiState.items) {
                uiState.items.withDuplicateSafeLazyKeys { item -> item.stableKey() }
            }
            val glide = rememberGlideFlingBehavior()
            LazyVerticalGrid(
                flingBehavior = glide,
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier.fillMaxSize().releaseGlideOnTouch(glide),
                contentPadding = gridPadding,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (uiState.items.isEmpty() && uiState.isLoading) {
                    items(columns * 3, contentType = { CatalogGridItem.Skeleton }) {
                        SkeletonPoster(
                            modifier = Modifier.fillMaxWidth(),
                            aspectRatio = if (posterCardStyle.catalogLandscapeModeEnabled) 1.78f else 0.68f,
                            cornerRadius = posterCardStyle.cornerRadiusDp.dp,
                            showLabels = !posterCardStyle.hideLabelsEnabled,
                        )
                    }
                } else if (uiState.items.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        CatalogEmptyState(
                            errorMessage = uiState.errorMessage,
                            networkCondition = networkStatusUiState.condition,
                            onRetry = {
                                NetworkStatusRepository.requestRefresh(force = true)
                                CatalogRepository.load(
                                    target = shownTarget,
                                    force = true,
                                )
                            },
                        )
                    }
                } else {
                    items(
                        items = keyedItems,
                        key = { item -> item.lazyKey },
                        contentType = { CatalogGridItem.Poster },
                    ) { keyedItem ->
                        val item = keyedItem.value
                        val addonArtwork = rememberAddonArtwork(
                            type = item.type,
                            id = item.artworkLookupId,
                            enabled = addonArtworkScreen != null,
                        )
                        val displayItem = remember(item, addonArtwork, preserveCustomPoster) {
                            item.withAddonArtwork(addonArtwork, preserveCustomPoster = preserveCustomPoster)
                        }
                        PosterGridTile(
                            item = displayItem,
                            cornerRadiusDp = posterCardStyle.cornerRadiusDp,
                            hideLabels = posterCardStyle.hideLabelsEnabled,
                            isWatched = WatchingState.isPosterWatched(
                                watchedKeys = watchedUiState.watchedKeys,
                                item = item,
                                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                            ),
                            onClick = onPosterClick?.let { openTitle ->
                                {
                                    offerCinemaDeck(
                                        source = deckSource,
                                        opened = item,
                                        visible = gridState::fullyVisibleIndices,
                                        feed = ::catalogDeckFeed,
                                    ) { uiState.items }
                                    openTitle(item)
                                }
                            },
                            onLongClick = onPosterLongClick?.let { { it(item) } },
                        )
                    }
                    // Its place is kept between pages: a grid whose number of items changes drops every
                    // row it had built ahead, and pages load in the middle of a fling.
                    if (uiState.isLoading || uiState.canLoadMore) {
                        item(span = { GridItemSpan(maxLineSpan) }, contentType = CatalogGridItem.Footer) {
                            if (uiState.isLoading) CatalogLoadingFooter()
                        }
                    }
                }
            }
        }
    }
    }
}

/** What the grid's items are, so that a poster is only built out of a poster that scrolled away. */
private enum class CatalogGridItem { Poster, Skeleton, Footer }

/** Swiping through the cards of a catalog's titles loads its next page, as scrolling the grid does. */
private fun catalogDeckFeed(): CinemaDeckFeed = CinemaDeckFeed(
    state = CatalogRepository.uiState.map { state ->
        CinemaDeckFeed.State(titles = state.items, nextPage = state.nextSkip.takeIf { !state.isLoading })
    },
    loadMore = CatalogRepository::loadMore,
)

/** The grid's padding. Its top follows the header, and is read as the grid is measured rather than composed. */
private class CatalogGridPadding(private val top: () -> Dp, private val bottom: Dp) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = 16.dp
    override fun calculateTopPadding(): Dp = top().coerceAtLeast(0.dp)
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = 16.dp
    override fun calculateBottomPadding(): Dp = bottom
}

/** The pinned header: a drifting wall of the catalog's posters that melts into the title and the grid below. */
@Composable
private fun CatalogHeader(
    title: String,
    subtitle: String,
    uiState: CatalogUiState,
    /** Changes with the titles the wall is made of. */
    wallSelection: String,
    /** The screen whose addon artwork the grid shows, null if it shows the catalog's own. */
    artworkScreen: CustomPosterScreen?,
    pageHeight: Dp,
    pageScrolling: () -> Boolean,
    genres: CatalogGenres,
    genreKey: String?,
    onGenreSelected: (String?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRefresh: (() -> Unit)? = null,
    isRefreshing: Boolean = false,
) {
    val wallPosters = rememberPosterWallPosters(
        selection = wallSelection,
        items = uiState.items,
        isLoading = uiState.isLoading,
        useAioArtwork = artworkScreen != null,
        screen = artworkScreen ?: CustomPosterScreen.HOME,
    )
    // Known as soon as the titles are, a frame before the wall itself, so that its room doesn't twitch.
    val fillsWall = remember(uiState.items) {
        uiState.items.asSequence()
            .filter { !it.poster.isNullOrBlank() }
            .distinctBy { it.stableKey() }
            .take(PosterWallMinPosters)
            .count() == PosterWallMinPosters
    }
    val isOpening = uiState.isLoading && uiState.items.isEmpty()
    val wallRoom = animateDpAsState(
        targetValue = if (pageHeight >= 480.dp && (isOpening || fillsWall || wallPosters.isNotEmpty())) {
            (pageHeight * 0.08f).coerceAtMost(72.dp)
        } else {
            0.dp
        },
        label = "catalogWallRoom",
    )
    Box(modifier = modifier.fillMaxWidth()) {
        PosterWallHeaderBackdrop(
            posters = wallPosters,
            showWall = true,
            pageScrolling = pageScrolling,
            modifier = Modifier.matchParentSize(),
        )
        // Touches on the header stay there; its faded edge leaves them to the posters.
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(bottom = PosterWallHeaderFade)
                .nuvioConsumePointerEvents(),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = PosterWallHeaderFade),
        ) {
            if (LocalUseNativeNavigation.current) {
                // The system's own bar has the title and the buttons.
                Spacer(
                    modifier = Modifier
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .height(44.dp),
                )
                CatalogWallRoom { wallRoom.value }
            } else {
                CatalogHeaderButtons(
                    onBack = onBack,
                    onRefresh = onRefresh,
                    isRefreshing = isRefreshing,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .padding(top = 52.dp),
                )
                CatalogWallRoom { wallRoom.value }
                Column(modifier = Modifier.padding(horizontal = 16.dp).padding(top = 16.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = genres.options.isNotEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                CatalogGenrePill(
                    genres = genres,
                    genreKey = genreKey,
                    onSelected = onGenreSelected,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 12.dp),
                )
            }
        }
    }
}

/** Room for the poster wall. Its height is read as it is laid out, so animating it recomposes nothing. */
@Composable
private fun CatalogWallRoom(height: () -> Dp) {
    Spacer(
        modifier = Modifier.layout { _, constraints ->
            layout(constraints.minWidth, height().roundToPx().coerceAtLeast(0)) {}
        },
    )
}

@Composable
private fun CatalogHeaderButtons(
    onBack: () -> Unit,
    onRefresh: (() -> Unit)?,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NuvioBackButton(
            onClick = onBack,
            modifier = Modifier.size(40.dp),
            contentColor = MaterialTheme.colorScheme.onSurface,
            iconSize = 24.dp,
        )
        if (onRefresh != null) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .liquidGlassButton(backdrop = pageGlassBackdrop(), shape = CircleShape)
                    .clip(CircleShape)
                    .clickable(enabled = !isRefreshing, onClick = onRefresh),
                contentAlignment = Alignment.Center,
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(Res.string.catalog_refresh),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

/** The same glass pill Discover picks its genre with. */
@Composable
private fun CatalogGenrePill(
    genres: CatalogGenres,
    genreKey: String?,
    onSelected: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val allGenres = stringResource(Res.string.discover_all_genres)
    val options = remember(genres, allGenres) {
        buildList {
            if (!genres.required) add(NuvioDropdownOption(key = "", label = allGenres))
            genres.options.mapTo(this) { NuvioDropdownOption(key = it.key, label = it.name) }
        }
    }
    NuvioDropdownChip(
        title = stringResource(Res.string.discover_select_genre),
        label = genreKey?.let { key -> genres.options.firstOrNull { it.key == key }?.name ?: key } ?: allGenres,
        selectedKey = genreKey.orEmpty(),
        options = options,
        onSelected = { option -> onSelected(option.key.ifBlank { null }) },
        modifier = modifier,
    )
}

@Composable
private fun CatalogEmptyState(
    errorMessage: String?,
    networkCondition: NetworkCondition,
    onRetry: (() -> Unit)? = null,
) {
    if (
        !errorMessage.isNullOrBlank() &&
        (networkCondition == NetworkCondition.NoInternet || networkCondition == NetworkCondition.ServersUnreachable)
    ) {
        NuvioNetworkOfflineCard(
            condition = networkCondition,
            onRetry = onRetry,
        )
        return
    }

    val loadFailed = !errorMessage.isNullOrBlank()
    HomeEmptyStateCard(
        title = stringResource(
            if (loadFailed) Res.string.catalog_load_failed_title else Res.string.catalog_empty_title,
        ),
        message = errorMessage ?: stringResource(Res.string.catalog_empty_message),
        actionLabel = if (loadFailed) stringResource(Res.string.action_retry) else null,
        onActionClick = if (loadFailed) onRetry else null,
    )
}

@Composable
private fun CatalogLoadingFooter() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        NuvioLoadingIndicator(
            modifier = Modifier.size(22.dp),
        )
    }
}

private fun catalogGridColumnsForWidth(screenWidth: Dp): Int =
    when {
        screenWidth >= 1400.dp -> 7
        screenWidth >= 1200.dp -> 6
        screenWidth >= 1000.dp -> 5
        screenWidth >= 840.dp -> 4
        else -> 3
    }

/** Start fetching the next page while at least this many posters are still below the viewport. */
private const val CATALOG_LOAD_MORE_MIN_AHEAD = 36

/** ...or while fewer than this many screenfuls of posters are left below, whichever is larger. */
private const val CATALOG_LOAD_MORE_SCREENS_AHEAD = 3
