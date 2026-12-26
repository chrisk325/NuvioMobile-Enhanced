package com.nuvio.app.features.catalog

import com.nuvio.app.core.ui.rememberLookAheadGridState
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

import com.nuvio.app.core.ui.GlassArtworkPage
import com.nuvio.app.core.ui.artworkPageCover
import com.nuvio.app.core.ui.isOnLightGlassPage
import com.nuvio.app.core.ui.pageBackground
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
import androidx.compose.foundation.shape.RoundedCornerShape
import com.nuvio.app.core.ui.NuvioBackButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import coil3.compose.AsyncImage
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioNetworkOfflineCard
import com.nuvio.app.core.ui.NuvioPosterWatchedOverlay
import com.nuvio.app.core.ui.SkeletonPoster
import com.nuvio.app.core.ui.nuvioCardDepth
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.posterCardClickable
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
import com.nuvio.app.core.ui.glass.NuvioBackdrop
import com.nuvio.app.core.ui.glass.SmokedGlassTint
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.lightGlassPane
import com.nuvio.app.core.ui.glass.liquidGlassSurface
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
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
    val uiState by CatalogRepository.uiState.collectAsStateWithLifecycle()
    val homeCatalogSettingsUiState by HomeCatalogSettingsRepository.uiState.collectAsStateWithLifecycle()
    val posterCardStyle = rememberPosterCardStyleUiState()
    val networkStatusUiState by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val initialScrollPosition = remember(
        target,
        homeCatalogSettingsUiState.hideUnreleasedContent,
    ) {
        CatalogRepository.scrollPosition(
            target = target,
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
    val addonArtworkScreen = remember(target, aioEverywhere) {
        when {
            target is CatalogTarget.Library -> CustomPosterScreen.LIBRARY
            target is CatalogTarget.MoreLikeThis -> CustomPosterScreen.HOME
            aioEverywhere && target is CatalogTarget.CollectionSource -> CustomPosterScreen.COLLECTIONS
            aioEverywhere && target.takesAioArtwork() -> CustomPosterScreen.HOME
            else -> null
        }
    }
    val preserveCustomPoster = remember(addonArtworkScreen) {
        addonArtworkScreen != null && CustomPosterUrlRepository.patternForScreen(addonArtworkScreen).isNotBlank()
    }

    LaunchedEffect(target, homeCatalogSettingsUiState.hideUnreleasedContent) {
        CatalogRepository.load(
            target = target,
        )
    }

    // Kept while the page is open, so a refresh or a new order doesn't change what it lies over.
    var pageArtwork by rememberSaveable(target) { mutableStateOf<String?>(null) }
    LaunchedEffect(target) {
        if (pageArtwork != null) return@LaunchedEffect
        // Loading has begun above, so these are not the titles of the catalog that was open before.
        val loaded = CatalogRepository.uiState.first { !it.isLoading && it.items.isNotEmpty() }
        pageArtwork = loaded.items.firstNotNullOfOrNull { it.pageArtworkUrl() }
    }

    LaunchedEffect(gridState, target, homeCatalogSettingsUiState.hideUnreleasedContent) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                CatalogRepository.saveScrollPosition(
                    target = target,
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
                lastVisible >= layoutInfo.totalItemsCount - 1 - aheadThreshold
            }
            .distinctUntilChanged()
            .filter { it && uiState.canLoadMore && !uiState.isLoading }
            .collect {
                CatalogRepository.loadMore()
            }
    }

    LaunchedEffect(networkStatusUiState.condition, target) {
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
                    target = target,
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

        val deckSource = remember(target) { "catalog:$target" }
        CinemaReturnScrollEffect(source = deckSource, state = gridState, columns = columns) { posterKey ->
            uiState.items.indexOfFirst { it.stableKey() == posterKey }
        }

        // The header floats over the grid as frosted glass of the posters scrolling under it.
        val headerBackdrop = rememberNuvioBackdrop()
        val headerGlass = isLiquidGlassSupported()
        Box(modifier = Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                flingBehavior = rememberGlideFlingBehavior(),
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (headerGlass) {
                            Modifier
                                .nuvioBackdropSource(headerBackdrop)
                                .pageBackground(MaterialTheme.colorScheme.background)
                        } else {
                            Modifier
                        },
                    ),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = with(androidx.compose.ui.platform.LocalDensity.current) { headerHeightPx.toDp() } + 12.dp,
                    end = 16.dp,
                    bottom = nuvioSafeBottomPadding(28.dp),
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (uiState.items.isEmpty() && uiState.isLoading) {
                    items(columns * 3) {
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
                                    target = target,
                                    force = true,
                                )
                            },
                        )
                    }
                } else {
                    items(
                        items = uiState.items.withDuplicateSafeLazyKeys { item -> item.stableKey() },
                        key = { item -> item.lazyKey },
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
                    if (uiState.isLoading) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            CatalogLoadingFooter()
                        }
                    }
                }
            }

            val isBuiltInAio = (target as? CatalogTarget.Addon)?.let { AioMetadataAddon.isBuiltInUrl(it.manifestUrl) } == true
            CatalogHeader(
                title = title,
                subtitle = subtitle,
                glassBackdrop = if (headerGlass) headerBackdrop else null,
                modifier = Modifier.onSizeChanged { headerHeightPx = it.height },
                onBack = onBack,
                // The built-in AIOMetadata catalogs can be fetched again past every cache.
                onRefresh = if (isBuiltInAio) {
                    { CatalogRepository.load(target = target, force = true) }
                } else {
                    null
                },
                // A refresh clears the grid first; a page loading ahead in the background is not a refresh.
                isRefreshing = uiState.isLoading && uiState.items.isEmpty(),
            )
        }
    }
    }
}

/** Swiping through the cards of a catalog's titles loads its next page, as scrolling the grid does. */
private fun catalogDeckFeed(): CinemaDeckFeed = CinemaDeckFeed(
    state = CatalogRepository.uiState.map { state ->
        CinemaDeckFeed.State(titles = state.items, nextPage = state.nextSkip.takeIf { !state.isLoading })
    },
    loadMore = CatalogRepository::loadMore,
)

@Composable
private fun CatalogHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    glassBackdrop: NuvioBackdrop? = null,
    onRefresh: (() -> Unit)? = null,
    isRefreshing: Boolean = false,
) {
    if (LocalUseNativeNavigation.current) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .height(44.dp),
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (glassBackdrop != null) {
                    Modifier.liquidGlassSurface(
                        backdrop = glassBackdrop,
                        shape = RectangleShape,
                        tint = if (isOnLightGlassPage()) {
                            SmokedGlassTint
                        } else {
                            MaterialTheme.colorScheme.background.copy(alpha = 0.6f)
                        },
                        fallback = MaterialTheme.colorScheme.background,
                        blurRadius = 28.dp,
                        withHighlight = false,
                    )
                } else {
                    Modifier.artworkPageCover(MaterialTheme.colorScheme.background)
                },
            )
            .padding(horizontal = 16.dp)
            .padding(top = 52.dp, bottom = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NuvioBackButton(
                onClick = onBack,
                modifier = Modifier
                    .size(40.dp),
                contentColor = MaterialTheme.colorScheme.onSurface,
                iconSize = 24.dp,
            )
            Spacer(modifier = Modifier.weight(1f))
            if (onRefresh != null) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        // On the header's glass, which has blurred what is behind it already.
                        .lightGlassPane(CircleShape)
                        .then(if (isRefreshing) Modifier else Modifier.clickable(onClick = onRefresh)),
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
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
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
