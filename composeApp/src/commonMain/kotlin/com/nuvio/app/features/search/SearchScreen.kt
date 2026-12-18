package com.nuvio.app.features.search

import androidx.compose.ui.graphics.Color
import com.nuvio.app.core.ui.background.appBackgroundCover
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.mutableIntStateOf
import com.nuvio.app.core.ui.NuvioIconActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.rememberGlideFlingBehavior
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioNetworkOfflineCard
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.nuvioConsumePointerEvents
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.firstEnabledManifestError
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.buildAddonCatalogRefreshSignature
import com.nuvio.app.features.home.components.HomeCatalogRowSection
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.home.components.homeSectionHorizontalPaddingForWidth
import com.nuvio.app.features.home.components.HomeSkeletonRow
import com.nuvio.app.features.home.components.rememberPosterGridColumnCount
import com.nuvio.app.features.home.components.toPosterCacheTargets
import com.nuvio.app.core.cache.CacheType
import com.nuvio.app.core.cache.ImageCachePrefetchEffect
import com.nuvio.app.core.cache.ImageCacheTarget
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.compose_nav_search
import nuvio.composeapp.generated.resources.home_empty_no_sources_title
import nuvio.composeapp.generated.resources.search_empty_no_sources_message
import nuvio.composeapp.generated.resources.compose_search_clear
import nuvio.composeapp.generated.resources.compose_search_discover_title
import nuvio.composeapp.generated.resources.compose_search_empty_failed_message
import nuvio.composeapp.generated.resources.compose_search_empty_failed_title
import nuvio.composeapp.generated.resources.compose_search_empty_no_results_message
import nuvio.composeapp.generated.resources.compose_search_empty_no_results_title
import nuvio.composeapp.generated.resources.compose_search_empty_no_search_catalogs_message
import nuvio.composeapp.generated.resources.compose_search_empty_no_search_catalogs_title
import nuvio.composeapp.generated.resources.compose_search_placeholder
import nuvio.composeapp.generated.resources.compose_search_recent_searches
import nuvio.composeapp.generated.resources.compose_search_remove_recent_search
import org.jetbrains.compose.resources.stringResource

@Composable
fun SearchScreen(
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    onPosterClick: ((MetaPreview) -> Unit)? = null,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    searchFocusRequestCount: Int = 0,
    scrollToTopRequests: Flow<Unit> = emptyFlow(),
) {
    val focusRequester = remember { FocusRequester() }
    var isSearchFocused by remember { mutableStateOf(false) }
    var isSearchVisible by rememberSaveable { mutableStateOf(false) }
    var searchFocusRequest by remember { mutableIntStateOf(0) }

    ScreenActivityEffect(listState) { screenActive ->
        if (!screenActive) {
            isSearchFocused = false
            listState.stopScroll()
        }
    }

    ScreenActivityEffect(searchFocusRequestCount) { screenActive ->
        if (screenActive && searchFocusRequestCount > 0) {
            isSearchVisible = true
            searchFocusRequest++
        }
    }

    LaunchedEffect(Unit) {
        AddonRepository.initialize()
        WatchedRepository.ensureLoaded()
        SearchHistoryRepository.ensureLoaded()
    }

    val addonsUiState by AddonRepository.uiState.collectAsStateWithLifecycle()
    val uiState by SearchRepository.uiState.collectAsStateWithLifecycle()
    val discoverUiState by SearchRepository.discoverUiState.collectAsStateWithLifecycle()
    val homeCatalogSettingsUiState by remember {
        HomeCatalogSettingsRepository.snapshot()
        HomeCatalogSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val recentSearches by SearchHistoryRepository.uiState.collectAsStateWithLifecycle()
    val watchedUiState by WatchedRepository.uiState.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val networkStatusUiState by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var lastRequestedQuery by rememberSaveable { mutableStateOf<String?>(null) }
    var observedOfflineState by remember { mutableStateOf(false) }
    var tmdbSuggestions by remember { mutableStateOf<Pair<String, List<SearchSuggestion>>>("" to emptyList()) }
    val focusManager = LocalFocusManager.current
    val discoverInFocus by remember(query, listState) {
        derivedStateOf {
            query.isBlank() && listState.firstVisibleItemIndex > 0
        }
    }

    ScreenActivityEffect(scrollToTopRequests) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        scrollToTopRequests.collect {
            listState.animateScrollToItem(0)
        }
    }

    val addonRefreshKey = remember(addonsUiState.addons) {
        buildAddonCatalogRefreshSignature(addonsUiState.addons)
    }
    val addonManifestsLoading = addonsUiState.addons.hasPendingEnabledManifests()

    ScreenActivityEffect(addonRefreshKey, homeCatalogSettingsUiState.hideUnreleasedContent) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        SearchRepository.refreshDiscover(addonsUiState.addons)
    }

    ScreenActivityEffect(query, addonRefreshKey, homeCatalogSettingsUiState.hideUnreleasedContent) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) {
            lastRequestedQuery = null
            SearchRepository.clear()
        } else {
            delay(350)
            lastRequestedQuery = normalizedQuery
            SearchRepository.search(
                query = normalizedQuery,
                addons = addonsUiState.addons,
            )
        }
    }

    // Type-ahead suggestions (TMDB; only with enrichment + its search suggestions module on and a user-provided key), debounced more lightly than the full search.
    val tmdbSettings by TmdbSettingsRepository.uiState.collectAsStateWithLifecycle()
    ScreenActivityEffect(query, tmdbSettings.enabled, tmdbSettings.useSearchSuggestions, tmdbSettings.apiKey) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        val normalizedQuery = query.trim()
        if (normalizedQuery.length < 2 || !tmdbSettings.enabled || !tmdbSettings.useSearchSuggestions || tmdbSettings.apiKey.isBlank()) {
            tmdbSuggestions = "" to emptyList()
            return@ScreenActivityEffect
        }
        delay(180)
        tmdbSuggestions = normalizedQuery to SearchSuggestionRepository.tmdbSuggestions(normalizedQuery)
    }

    ScreenActivityEffect(listState, query, discoverUiState.canLoadMore, discoverUiState.isLoading) { screenActive ->
        if (!screenActive || query.isNotBlank()) return@ScreenActivityEffect

        snapshotFlow { listState.layoutInfo }
            .map { layoutInfo ->
                val visibleItems = layoutInfo.visibleItemsInfo
                val lastVisible = visibleItems.lastOrNull()?.index ?: return@map false
                // Each Discover list item is a row of posters. Stay several screens ahead so a fast
                // fling never reaches the end before the next page lands.
                val aheadThreshold = maxOf(DISCOVER_LOAD_MORE_MIN_ROWS_AHEAD, visibleItems.size * DISCOVER_LOAD_MORE_SCREENS_AHEAD)
                lastVisible >= layoutInfo.totalItemsCount - 1 - aheadThreshold
            }
            .distinctUntilChanged()
            .filter { it && discoverUiState.canLoadMore && !discoverUiState.isLoading }
            .collect {
                SearchRepository.loadMoreDiscover()
            }
    }

    ScreenActivityEffect(query, lastRequestedQuery, uiState.isLoading, uiState.sections) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) return@ScreenActivityEffect
        if (lastRequestedQuery != normalizedQuery) return@ScreenActivityEffect
        if (uiState.isLoading || uiState.sections.isEmpty()) return@ScreenActivityEffect
        SearchHistoryRepository.recordSearch(normalizedQuery)
    }

    ScreenActivityEffect(networkStatusUiState.condition, query, addonRefreshKey) { screenActive ->
        if (!screenActive) return@ScreenActivityEffect
        when (networkStatusUiState.condition) {
            NetworkCondition.NoInternet,
            NetworkCondition.ServersUnreachable,
            -> {
                observedOfflineState = true
            }

            NetworkCondition.Online -> {
                if (!observedOfflineState) return@ScreenActivityEffect
                observedOfflineState = false

                val normalizedQuery = query.trim()
                if (normalizedQuery.isBlank()) {
                    SearchRepository.refreshDiscover(
                        addons = addonsUiState.addons,
                        forceRefresh = true,
                    )
                } else {
                    SearchRepository.search(
                        query = normalizedQuery,
                        addons = addonsUiState.addons,
                        forceRefresh = true,
                    )
                }
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        val posterCardStyle = rememberPosterCardStyleUiState()
        val discoverPosterSize = posterCardStyle.discoverPosterSize
        val discoverColumns = discoverPosterSize.columnsFor(rememberPosterGridColumnCount(maxWidth))
        // Poster cache: download every poster listed in search results and Discover, not just
        // the visible ones (no-op while the poster cache is disabled).
        val searchPosterCacheTargets = remember(uiState.sections, posterCardStyle) {
            uiState.sections.flatMap { section -> section.items }.toPosterCacheTargets(posterCardStyle)
        }
        ImageCachePrefetchEffect(CacheType.Posters, searchPosterCacheTargets)
        val discoverPosterCacheTargets = remember(discoverUiState.items) {
            discoverUiState.items.mapNotNull { item ->
                val poster = item.poster?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ImageCacheTarget(
                    imageUrl = poster,
                    fallbackImageUrl = item.rawPosterUrl?.takeIf { it.isNotBlank() && it != poster },
                )
            }
        }
        ImageCachePrefetchEffect(CacheType.Posters, discoverPosterCacheTargets)
        val homeSectionPadding = remember(maxWidth) {
            homeSectionHorizontalPaddingForWidth(maxWidth.value)
        }
        val searchShown = isSearchVisible || query.isNotBlank()
        val headerTitle = if (searchShown) {
            stringResource(Res.string.compose_nav_search)
        } else {
            stringResource(Res.string.compose_search_discover_title)
        }

        androidx.compose.foundation.layout.Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .appBackgroundCover(MaterialTheme.colorScheme.background),
            ) {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    NuvioScreenHeader(
                        title = headerTitle,
                        modifier = Modifier.padding(horizontal = 16.dp),
                        actions = {
                            NuvioIconActionButton(
                                icon = if (searchShown) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = stringResource(Res.string.compose_nav_search),
                                onClick = {
                                    if (searchShown) {
                                        query = ""
                                        isSearchFocused = false
                                        isSearchVisible = false
                                    } else {
                                        isSearchVisible = true
                                        searchFocusRequest++
                                    }
                                },
                            )
                        },
                    )
                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(6.dp))
                    AnimatedVisibility(
                        visible = searchShown,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                    androidx.compose.foundation.layout.Column {
                    LaunchedEffect(searchFocusRequest) {
                        if (searchFocusRequest > 0) runCatching { focusRequester.requestFocus() }
                    }
                    androidx.compose.foundation.layout.Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        NuvioInputField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = stringResource(Res.string.compose_search_placeholder),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                            shape = RoundedCornerShape(NuvioTokens.Radius.xl),
                            modifier = Modifier
                                .focusRequester(focusRequester)
                                .onFocusChanged { isSearchFocused = it.isFocused },
                            trailingContent = if (query.isNotBlank()) {
                                {
                                    IconButton(onClick = { query = "" }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(Res.string.compose_search_clear),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                        )
                    }
                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(14.dp))
                    }
                    }
                    if (query.isBlank()) {
                        DiscoverFilterRow(
                            state = discoverUiState,
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .padding(top = 8.dp, bottom = 14.dp),
                            onTypeSelected = SearchRepository::selectDiscoverType,
                            onCatalogSelected = SearchRepository::selectDiscoverCatalog,
                            onGenreSelected = SearchRepository::selectDiscoverGenre,
                        )
                    }
                }
            }

            NuvioScreen(
                horizontalPadding = 0.dp,
                topPadding = 0.dp,
                listState = listState,
                autoHidesNativeTabBar = true,
                flingBehavior = rememberGlideFlingBehavior(),
                modifier = Modifier.weight(1f),
            ) {
                if (query.isBlank()) {
                    if (isSearchFocused && recentSearches.isNotEmpty()) {
                        item(key = "recent_searches") {
                            SearchRecentSection(
                                recentSearches = recentSearches,
                                onSearchPress = { recentQuery -> query = recentQuery },
                                onRemoveSearch = SearchHistoryRepository::removeSearch,
                            )
                        }
                    }
                    discoverContent(
                        state = discoverUiState,
                        isSourceLoading = addonManifestsLoading,
                        columns = discoverColumns,
                        networkCondition = networkStatusUiState.condition,
                        onTypeSelected = SearchRepository::selectDiscoverType,
                        onCatalogSelected = SearchRepository::selectDiscoverCatalog,
                        onGenreSelected = SearchRepository::selectDiscoverGenre,
                        onRetry = {
                            NetworkStatusRepository.requestRefresh(force = true)
                            if (addonsUiState.addons.firstEnabledManifestError() != null) {
                                AddonRepository.refreshAll()
                            } else {
                                SearchRepository.refreshDiscover(
                                    addons = addonsUiState.addons,
                                    forceRefresh = true,
                                )
                            }
                        },
                        watchedKeys = watchedUiState.watchedKeys,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                        onPosterClick = onPosterClick,
                        onPosterLongClick = onPosterLongClick,
                    )
                } else {
                    val normalizedQuery = query.trim()
                    val suggestions = SearchSuggestionRepository.merge(
                        query = normalizedQuery,
                        server = SearchSuggestionRepository.serverSuggestions(normalizedQuery, uiState.sections),
                        tmdb = tmdbSuggestions.takeIf { it.first.equals(normalizedQuery, ignoreCase = true) }
                            ?.second
                            .orEmpty(),
                    )
                    if (isSearchFocused && suggestions.isNotEmpty()) {
                        item(key = "search_suggestions") {
                            SearchSuggestionsSection(
                                suggestions = suggestions,
                                onSuggestionPress = { suggestion ->
                                    query = suggestion.title
                                    focusManager.clearFocus()
                                },
                            )
                        }
                    }
                    val isWaitingForSearch = normalizedQuery.isNotBlank() && lastRequestedQuery != normalizedQuery
                    when {
                        isWaitingForSearch -> {
                            items(2) {
                                HomeSkeletonRow(
                                    modifier = Modifier.padding(horizontal = homeSectionPadding),
                                )
                            }
                        }

                        (uiState.isLoading || addonManifestsLoading) && uiState.sections.isEmpty() -> {
                            items(2) {
                                HomeSkeletonRow(
                                    modifier = Modifier.padding(horizontal = homeSectionPadding),
                                )
                            }
                        }

                        uiState.sections.isEmpty() -> {
                            item {
                                SearchEmptyStateCard(
                                    reason = uiState.emptyStateReason,
                                    errorMessage = uiState.errorMessage,
                                    networkCondition = networkStatusUiState.condition,
                                    onRetry = {
                                        if (normalizedQuery.isNotBlank()) {
                                            NetworkStatusRepository.requestRefresh(force = true)
                                            if (addonsUiState.addons.firstEnabledManifestError() != null) {
                                                AddonRepository.refreshAll()
                                            } else {
                                                SearchRepository.search(
                                                    query = normalizedQuery,
                                                    addons = addonsUiState.addons,
                                                    forceRefresh = true,
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.padding(horizontal = homeSectionPadding),
                                )
                            }
                        }

                        else -> {
                            items(
                                items = uiState.sections.withDuplicateSafeLazyKeys { section -> section.key },
                                key = { section -> section.lazyKey },
                            ) { keyedSection ->
                                val section = keyedSection.value
                                HomeCatalogRowSection(
                                    section = section,
                                    modifier = Modifier.padding(bottom = 12.dp),
                                    watchedKeys = watchedUiState.watchedKeys,
                                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                    onPosterClick = onPosterClick,
                                    onPosterLongClick = onPosterLongClick,
                                    usePosterCache = true,
                                )
                            }
                            if (uiState.isLoading) {
                                item(key = "search_loading_more") {
                                    HomeSkeletonRow(
                                        modifier = Modifier.padding(horizontal = homeSectionPadding),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchEmptyStateCard(
    reason: SearchEmptyStateReason?,
    errorMessage: String?,
    networkCondition: NetworkCondition,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (
        reason == SearchEmptyStateReason.RequestFailed &&
        (networkCondition == NetworkCondition.NoInternet || networkCondition == NetworkCondition.ServersUnreachable)
    ) {
        NuvioNetworkOfflineCard(
            condition = networkCondition,
            modifier = modifier,
            onRetry = onRetry,
        )
        return
    }

    val title: String
    val message: String

    when (reason) {
        SearchEmptyStateReason.NoActiveAddons -> {
            title = stringResource(Res.string.home_empty_no_sources_title)
            message = stringResource(Res.string.search_empty_no_sources_message)
        }

        SearchEmptyStateReason.NoSearchCatalogs -> {
            title = stringResource(Res.string.compose_search_empty_no_search_catalogs_title)
            message = stringResource(Res.string.compose_search_empty_no_search_catalogs_message)
        }

        SearchEmptyStateReason.RequestFailed -> {
            title = stringResource(Res.string.compose_search_empty_failed_title)
            message = errorMessage ?: stringResource(Res.string.compose_search_empty_failed_message)
        }

        SearchEmptyStateReason.NoResults, null -> {
            title = stringResource(Res.string.compose_search_empty_no_results_title)
            message = stringResource(Res.string.compose_search_empty_no_results_message)
        }
    }

    HomeEmptyStateCard(
        modifier = modifier,
        title = title,
        message = message,
        actionLabel = if (reason == SearchEmptyStateReason.RequestFailed) {
            stringResource(Res.string.action_retry)
        } else {
            null
        },
        onActionClick = if (reason == SearchEmptyStateReason.RequestFailed) onRetry else null,
    )
}

@Composable
private fun SearchRecentSection(
    recentSearches: List<String>,
    onSearchPress: (String) -> Unit,
    onRemoveSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(Res.string.compose_search_recent_searches),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(4.dp))
        recentSearches.forEach { recentQuery ->
            SearchRecentRow(
                query = recentQuery,
                onSearchPress = { onSearchPress(recentQuery) },
                onRemovePress = { onRemoveSearch(recentQuery) },
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
internal fun SearchRecentRow(
    query: String,
    onSearchPress: () -> Unit,
    onRemovePress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onSearchPress)
            .padding(vertical = 2.dp)
            .background(
                color = MaterialTheme.colorScheme.background,
                shape = RoundedCornerShape(16.dp),
            )
            .padding(start = 2.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = query,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onRemovePress) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(Res.string.compose_search_remove_recent_search),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SearchSuggestionsSection(
    suggestions: List<SearchSuggestion>,
    onSuggestionPress: (SearchSuggestion) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
    ) {
        suggestions.forEach { suggestion ->
            SearchSuggestionRow(
                suggestion = suggestion,
                onClick = { onSuggestionPress(suggestion) },
            )
        }
    }
}

@Composable
private fun SearchSuggestionRow(
    suggestion: SearchSuggestion,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (suggestion.inLibrary) Icons.Rounded.VideoLibrary else Icons.Rounded.Search,
            contentDescription = null,
            tint = if (suggestion.inLibrary) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = suggestion.title,
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        suggestion.year?.let { year ->
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = year,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** Start fetching the next Discover page while at least this many poster rows are still below the viewport. */
private const val DISCOVER_LOAD_MORE_MIN_ROWS_AHEAD = 12

/** ...or while fewer than this many screenfuls are left below, whichever is larger. */
private const val DISCOVER_LOAD_MORE_SCREENS_AHEAD = 3
