package com.nuvio.app.features.details.glass

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.touchlab.kermit.Logger
import coil3.compose.AsyncImage
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.format.formatCompactReleaseDate
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.i18n.localizedEpisodeTitle
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.time.isEpisodeReleaseAired
import com.nuvio.app.core.ui.CardRowItem
import com.nuvio.app.core.ui.CardRowSheen
import com.nuvio.app.core.ui.NuvioAnimatedWatchedBadge
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.NuvioProgressBar
import com.nuvio.app.core.ui.cardRowMotion
import com.nuvio.app.core.ui.glass.softened
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.core.ui.rememberCardRowMotion
import com.nuvio.app.core.ui.rememberLookAheadRowState
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.core.ui.releaseGlideOnTouch
import com.nuvio.app.core.ui.rememberRowGlideFlingBehavior
import com.nuvio.app.features.details.EpisodeRatingsVisibility
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaEpisodeCardStyle
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.SeasonViewMode
import com.nuvio.app.features.details.SeasonViewModeStorage
import com.nuvio.app.features.details.components.DetailSection
import com.nuvio.app.features.details.components.DetailSectionTitle
import com.nuvio.app.features.details.components.EpisodeAvailabilityBadge
import com.nuvio.app.features.details.components.EpisodeNavigatorState
import com.nuvio.app.features.details.components.episodeJumpHighlight
import com.nuvio.app.features.details.components.episodeMatchStyle
import com.nuvio.app.features.details.components.filteredAndSortedForNavigator
import com.nuvio.app.features.details.components.flashHighlight
import com.nuvio.app.features.details.components.highlightEpisodeMatches
import com.nuvio.app.features.details.components.isEpisodeWatchedForNavigator
import com.nuvio.app.features.details.components.navigatorKey
import com.nuvio.app.features.details.components.rememberEpisodeNavigatorState
import com.nuvio.app.features.details.components.seasonDisplayLabel
import com.nuvio.app.features.details.components.shownImdbRating
import com.nuvio.app.features.details.components.shownTmdbRating
import com.nuvio.app.features.details.formatRuntimeFromMinutes
import com.nuvio.app.features.details.groupedEpisodesForDisplay
import com.nuvio.app.features.details.preferredEpisodeNumberForSeason
import com.nuvio.app.features.details.seasonSortKey
import com.nuvio.app.features.downloads.formatTimeLeft
import com.nuvio.app.features.ratings.episodeUserRatingTarget
import com.nuvio.app.features.ratings.rememberUserRating
import com.nuvio.app.features.tracking.TrackingRatingTarget
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val log = Logger.withTag("SeriesContent")

private const val VerticalEpisodesInitialVisibleCount = 15

@Composable
fun DetailSeriesContent(
    meta: MetaDetails,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    horizontalScrollPadding: Dp = 0.dp,
    preferredSeasonNumber: Int? = null,
    preferredEpisodeNumber: Int? = null,
    episodeCardStyle: MetaEpisodeCardStyle = MetaEpisodeCardStyle.Horizontal,
    progressByVideoId: Map<String, WatchProgressEntry> = emptyMap(),
    watchedKeys: Set<String> = emptySet(),
    episodeRatings: Map<Pair<Int, Int>, Double> = emptyMap(),
    episodeRatingsVisibility: EpisodeRatingsVisibility = EpisodeRatingsVisibility.SHOW_ALL,
    blurUnwatchedEpisodes: Boolean = false,
    onEpisodeClick: ((MetaVideo) -> Unit)? = null,
    onEpisodeLongPress: ((MetaVideo) -> Unit)? = null,
    onSeasonLongPress: ((Int) -> Unit)? = null,
) {
    val hasVideos = meta.videos.isNotEmpty()
    if (meta.type != "series" && !hasVideos) return

    if (meta.videos.isEmpty()) {
        DetailSection(
            title = stringResource(Res.string.settings_meta_episodes),
            modifier = modifier,
            showHeader = showHeader,
        ) {
            Text(
                text = when {
                    meta.status.equals("Not yet aired", ignoreCase = true) || meta.hasScheduledVideos ->
                        stringResource(Res.string.details_series_unpublished)
                    else ->
                        stringResource(Res.string.details_series_no_metadata)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val groupedEpisodes = remember(meta.videos) {
        log.d { "videos count=${meta.videos.size}, type=${meta.type}" }
        val withSeasonOrEp = meta.videos.filter { it.season != null || it.episode != null }
        log.d { "videos with season/episode=${withSeasonOrEp.size}" }
        if (meta.videos.isNotEmpty() && withSeasonOrEp.isEmpty()) {
            log.w { "All videos lack season/episode fields! First: ${meta.videos.first()}" }
        }
        meta.groupedEpisodesForDisplay()
    }

    if (groupedEpisodes.isEmpty()) {
        if (meta.type == "series") {
            DetailSection(
                title = stringResource(Res.string.settings_meta_episodes),
                modifier = modifier,
                showHeader = showHeader,
            ) {
                Text(
                    text = stringResource(Res.string.details_series_missing_numbers),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val seasons = groupedEpisodes.keys.sortedBy(::seasonSortKey)
    val defaultSeason = preferredSeasonNumber
        ?.takeIf { it in groupedEpisodes }
        ?: seasons.first()
    var selectedSeasonOverride by rememberSaveable(meta.id) { mutableStateOf<Int?>(null) }
    val currentSeason = selectedSeasonOverride
        ?.takeIf { it in groupedEpisodes }
        ?: defaultSeason

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val sizing = seriesContentSizing(maxWidth.value)
        val containerWidthDp = maxWidth.value

        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SeriesSeasonSelector(
                meta = meta,
                seasons = seasons,
                groupedEpisodes = groupedEpisodes,
                currentSeason = currentSeason,
                sizing = sizing,
                horizontalScrollPadding = horizontalScrollPadding,
                onSelect = { selectedSeasonOverride = it },
                onLongPress = onSeasonLongPress,
            )

            AnimatedContent(
                targetState = currentSeason,
                transitionSpec = {
                    val fromIdx = seasons.indexOf(initialState).takeIf { it >= 0 } ?: 0
                    val toIdx = seasons.indexOf(targetState).takeIf { it >= 0 } ?: 0
                    val dir = if (toIdx >= fromIdx) 1 else -1
                    (fadeIn(NuvioMotion.standard()) + slideInHorizontally(NuvioMotion.standard()) { dir * it / 5 })
                        .togetherWith(
                            fadeOut(NuvioMotion.exit()) + slideOutHorizontally(NuvioMotion.exit()) { -dir * it / 5 },
                        )
                },
                label = "season_episodes",
            ) { seasonForContent ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (seasons.size == 1) {
                        DetailSectionTitle(
                            title = if (meta.type != "series" && seasonForContent <= 0) {
                                stringResource(Res.string.details_videos)
                            } else {
                                seasonForContent.label()
                            },
                        )
                    }
                    val seasonEpisodes = groupedEpisodes.getValue(seasonForContent)
                    if (episodeCardStyle == MetaEpisodeCardStyle.Horizontal) {
                        SeasonEpisodeCarousel(
                            meta = meta,
                            season = seasonForContent,
                            seasonEpisodes = seasonEpisodes,
                            navigator = rememberEpisodeNavigatorState(meta.id + ":" + seasonForContent),
                            containerWidthDp = containerWidthDp,
                            horizontalScrollPadding = horizontalScrollPadding,
                            preferredSeasonNumber = preferredSeasonNumber,
                            preferredEpisodeNumber = preferredEpisodeNumber,
                            progressByVideoId = progressByVideoId,
                            watchedKeys = watchedKeys,
                            episodeRatings = episodeRatings,
                            episodeRatingsVisibility = episodeRatingsVisibility,
                            blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                            onEpisodeClick = onEpisodeClick,
                            onEpisodeLongPress = onEpisodeLongPress,
                        )
                    } else {
                        var episodesExpanded by remember(seasonForContent) { mutableStateOf(false) }
                        val visibleEpisodes = if (
                            episodesExpanded || seasonEpisodes.size <= VerticalEpisodesInitialVisibleCount
                        ) {
                            seasonEpisodes
                        } else {
                            seasonEpisodes.take(VerticalEpisodesInitialVisibleCount)
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(sizing.cardGap),
                        ) {
                            visibleEpisodes.forEach { episode ->
                                val episodeVideoId = buildPlaybackVideoId(
                                    parentMetaId = meta.id,
                                    seasonNumber = episode.season,
                                    episodeNumber = episode.episode,
                                    fallbackVideoId = episode.id,
                                )
                                val userRatingTarget = remember(meta, episode) { meta.episodeUserRatingTarget(episode) }
                                EpisodeListCard(
                                    video = episode,
                                    userRating = rememberUserRating(userRatingTarget),
                                    fallbackImage = meta.background ?: meta.poster,
                                    progressEntry = progressByVideoId[episodeVideoId],
                                    tmdbRating = episode.shownTmdbRating(episodeRatings),
                                    imdbRating = episode.shownImdbRating(episodeRatings),
                                    isWatched = progressByVideoId[episodeVideoId]?.isEffectivelyCompleted == true ||
                                        WatchingState.isEpisodeWatched(
                                            watchedKeys = watchedKeys,
                                            metaType = meta.type,
                                            metaId = meta.id,
                                            episode = episode,
                                        ),
                                    episodeRatingsVisibility = episodeRatingsVisibility,
                                    blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                                    sizing = sizing,
                                    onClick = { onEpisodeClick?.invoke(episode) },
                                    onLongPress = { onEpisodeLongPress?.invoke(episode) },
                                )
                            }
                            if (!episodesExpanded && seasonEpisodes.size > VerticalEpisodesInitialVisibleCount) {
                                Text(
                                    text = stringResource(
                                        Res.string.details_show_all_episodes,
                                        seasonEpisodes.size,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { episodesExpanded = true }
                                        .padding(vertical = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A season's episodes side by side, with the bar to search, sort and jump through them. */
@Composable
internal fun ColumnScope.SeasonEpisodeCarousel(
    meta: MetaDetails,
    season: Int,
    seasonEpisodes: List<MetaVideo>,
    navigator: EpisodeNavigatorState,
    containerWidthDp: Float,
    horizontalScrollPadding: Dp,
    preferredSeasonNumber: Int?,
    preferredEpisodeNumber: Int?,
    progressByVideoId: Map<String, WatchProgressEntry>,
    watchedKeys: Set<String>,
    episodeRatings: Map<Pair<Int, Int>, Double>,
    episodeRatingsVisibility: EpisodeRatingsVisibility,
    blurUnwatchedEpisodes: Boolean,
    onEpisodeClick: ((MetaVideo) -> Unit)?,
    onEpisodeLongPress: ((MetaVideo) -> Unit)?,
    /** What the bar lies on, where that isn't a panel already. */
    bar: @Composable (@Composable () -> Unit) -> Unit = { content -> content() },
) {
    val navigatorScope = rememberCoroutineScope()
    val isWatched: (MetaVideo) -> Boolean = { episode ->
        meta.isEpisodeWatchedForNavigator(episode, progressByVideoId, watchedKeys)
    }
    val shownEpisodes = remember(seasonEpisodes, navigator.query, navigator.sort, progressByVideoId, watchedKeys) {
        seasonEpisodes.filteredAndSortedForNavigator(navigator.query, navigator.sort, isWatched)
    }
    val preferredInSeason = preferredEpisodeNumberForSeason(
        displayedSeasonNumber = season,
        preferredSeasonNumber = preferredSeasonNumber,
        preferredEpisodeNumber = preferredEpisodeNumber,
    )
    val rowState = rememberPagerState(
        initialPage = if (preferredInSeason == null) {
            0
        } else {
            shownEpisodes.indexOfFirst { it.episode == preferredInSeason }.coerceAtLeast(0)
        },
    ) { shownEpisodes.size }
    val jumpTo: (MetaVideo) -> Unit = { target ->
        navigatorScope.launch {
            if (shownEpisodes.none { it.navigatorKey() == target.navigatorKey() }) {
                navigator.query = ""
                withFrameNanos { }
                withFrameNanos { }
            }
            val index = seasonEpisodes
                .filteredAndSortedForNavigator(navigator.query, navigator.sort, isWatched)
                .indexOfFirst { it.navigatorKey() == target.navigatorKey() }
            if (index >= 0) {
                rowState.animateScrollToPage(index, animationSpec = RailJumpSpec)
                navigator.flashHighlight(target.navigatorKey())
            }
        }
    }
    var navigatorOrderInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(navigator.sort, navigator.query) {
        if (navigatorOrderInitialized) rowState.scrollToPage(0)
        navigatorOrderInitialized = true
    }
    bar {
        EpisodeNavigatorBar(
            state = navigator,
            shownCount = shownEpisodes.size,
            totalCount = seasonEpisodes.size,
            onSubmitNumber = { number ->
                seasonEpisodes.firstOrNull { it.episode == number }?.let(jumpTo)
            },
        )
    }
    if (navigator.goToSheetVisible) {
        EpisodeGoToSheet(
            seasonLabel = seasonDisplayLabel(meta, season),
            episodes = seasonEpisodes,
            isWatched = isWatched,
            onPick = jumpTo,
            onDismiss = { navigator.goToSheetVisible = false },
        )
    }
    if (navigator.sortSheetVisible) {
        EpisodeSortSheet(
            current = navigator.sort,
            onSelect = { navigator.sort = it },
            onDismiss = { navigator.sortSheetVisible = false },
        )
    }
    if (shownEpisodes.isEmpty()) {
        EpisodeNavigatorEmptyState(query = navigator.query, onClear = { navigator.query = "" })
    } else EpisodeHorizontalRow(
        episodes = shownEpisodes,
        railState = rowState,
        highlightedKey = navigator.highlightedEpisodeKey,
        maxWidthDp = containerWidthDp,
        horizontalScrollPadding = horizontalScrollPadding,
        parentMetaId = meta.id,
        metaType = meta.type,
        watchedKeys = watchedKeys,
        fallbackImage = meta.background ?: meta.poster,
        userRatingTargetFor = meta::episodeUserRatingTarget,
        progressByVideoId = progressByVideoId,
        episodeRatings = episodeRatings,
        episodeRatingsVisibility = episodeRatingsVisibility,
        blurUnwatchedEpisodes = blurUnwatchedEpisodes,
        preferredEpisodeNumber = preferredInSeason,
        onEpisodeClick = onEpisodeClick,
        onEpisodeLongPress = onEpisodeLongPress,
    )
}

@Composable
internal fun DetailSeriesListHeader(
    meta: MetaDetails,
    groupedEpisodes: Map<Int, List<MetaVideo>>,
    seasons: List<Int>,
    currentSeason: Int,
    horizontalScrollPadding: Dp,
    onSeasonSelect: (Int) -> Unit,
    onSeasonLongPress: ((Int) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val sizing = seriesContentSizing(maxWidth.value)
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SeriesSeasonSelector(
                meta = meta,
                seasons = seasons,
                groupedEpisodes = groupedEpisodes,
                currentSeason = currentSeason,
                sizing = sizing,
                horizontalScrollPadding = horizontalScrollPadding,
                onSelect = onSeasonSelect,
                onLongPress = onSeasonLongPress,
            )
            if (seasons.size == 1) {
                DetailSectionTitle(
                    title = if (meta.type != "series" && currentSeason <= 0) {
                        stringResource(Res.string.details_videos)
                    } else {
                        currentSeason.label()
                    },
                )
            }
        }
    }
}

@Composable
internal fun DetailSeriesListEpisode(
    meta: MetaDetails,
    episode: MetaVideo,
    progressByVideoId: Map<String, WatchProgressEntry>,
    watchedKeys: Set<String>,
    episodeRatings: Map<Pair<Int, Int>, Double>,
    episodeRatingsVisibility: EpisodeRatingsVisibility,
    blurUnwatchedEpisodes: Boolean,
    onEpisodeClick: ((MetaVideo) -> Unit)?,
    onEpisodeLongPress: ((MetaVideo) -> Unit)?,
    modifier: Modifier = Modifier,
    highlightQuery: String? = null,
    jumpHighlighted: Boolean = false,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val sizing = seriesContentSizing(maxWidth.value)
        val episodeVideoId = buildPlaybackVideoId(
            parentMetaId = meta.id,
            seasonNumber = episode.season,
            episodeNumber = episode.episode,
            fallbackVideoId = episode.id,
        )
        val userRatingTarget = remember(meta, episode) { meta.episodeUserRatingTarget(episode) }
        EpisodeListCard(
            video = episode,
            userRating = rememberUserRating(userRatingTarget),
            fallbackImage = meta.background ?: meta.poster,
            progressEntry = progressByVideoId[episodeVideoId],
            tmdbRating = episode.shownTmdbRating(episodeRatings),
            imdbRating = episode.shownImdbRating(episodeRatings),
            isWatched = progressByVideoId[episodeVideoId]?.isEffectivelyCompleted == true ||
                WatchingState.isEpisodeWatched(
                    watchedKeys = watchedKeys,
                    metaType = meta.type,
                    metaId = meta.id,
                    episode = episode,
                ),
            episodeRatingsVisibility = episodeRatingsVisibility,
            blurUnwatchedEpisodes = blurUnwatchedEpisodes,
            sizing = sizing,
            modifier = Modifier.episodeJumpHighlight(jumpHighlighted),
            highlightQuery = highlightQuery,
            onClick = { onEpisodeClick?.invoke(episode) },
            onLongPress = { onEpisodeLongPress?.invoke(episode) },
        )
    }
}

@Composable
private fun SeriesSeasonSelector(
    meta: MetaDetails,
    seasons: List<Int>,
    groupedEpisodes: Map<Int, List<MetaVideo>>,
    currentSeason: Int,
    sizing: SeriesContentSizing,
    horizontalScrollPadding: Dp,
    onSelect: (Int) -> Unit,
    onLongPress: ((Int) -> Unit)?,
) {
    if (seasons.size <= 1) return

    var seasonViewMode by remember {
        mutableStateOf(SeasonViewModeStorage.load() ?: SeasonViewMode.Posters)
    }
    val hasSeasonPosters = seasons.any { season ->
        resolveSeasonPoster(
            season = season,
            groupedEpisodes = groupedEpisodes,
            meta = meta,
        ) != null
    }
    Column(
        modifier = Modifier.animateContentSize(animationSpec = NuvioMotion.standard()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.details_seasons),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = sizing.seasonHeaderSize,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (hasSeasonPosters) {
                SeasonViewModeToggle(
                    mode = seasonViewMode,
                    sizing = sizing,
                    onClick = {
                        val next = seasonViewMode.toggled()
                        seasonViewMode = next
                        SeasonViewModeStorage.save(next)
                    },
                )
            }
        }

        if (hasSeasonPosters) {
            Crossfade(
                targetState = seasonViewMode,
                animationSpec = NuvioMotion.standard(),
                label = "season_selector_layout",
            ) { mode ->
                when (mode) {
                    SeasonViewMode.Posters -> SeasonPosterScrollRow(
                        seasons = seasons,
                        groupedEpisodes = groupedEpisodes,
                        meta = meta,
                        currentSeason = currentSeason,
                        sizing = sizing,
                        horizontalScrollPadding = horizontalScrollPadding,
                        onSelect = onSelect,
                        onLongPress = onLongPress,
                    )
                    SeasonViewMode.Text -> SeasonTextChipScrollRow(
                        seasons = seasons,
                        currentSeason = currentSeason,
                        sizing = sizing,
                        horizontalScrollPadding = horizontalScrollPadding,
                        onSelect = onSelect,
                        onLongPress = onLongPress,
                    )
                }
            }
        } else {
            SeasonTextChipScrollRow(
                seasons = seasons,
                currentSeason = currentSeason,
                sizing = sizing,
                horizontalScrollPadding = horizontalScrollPadding,
                onSelect = onSelect,
                onLongPress = onLongPress,
            )
        }
    }
}

@Composable
private fun SeasonViewModeToggle(
    mode: SeasonViewMode,
    sizing: SeriesContentSizing,
    onClick: () -> Unit,
) {
    val isPosters = mode == SeasonViewMode.Posters
    Box(
        modifier = Modifier
            .detailGlassControl(shape = RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (isPosters) {
                stringResource(Res.string.details_season_view_posters)
            } else {
                stringResource(Res.string.details_season_view_text)
            },
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = sizing.seasonToggleTextSize,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeasonTextChipScrollRow(
    seasons: List<Int>,
    currentSeason: Int,
    sizing: SeriesContentSizing,
    horizontalScrollPadding: Dp,
    onSelect: (Int) -> Unit,
    onLongPress: ((Int) -> Unit)?,
) {
    val seasonListState = rememberLookAheadRowState()
    var hasPositionedSeasonRow by remember(seasons) { mutableStateOf(false) }

    LaunchedEffect(seasons, currentSeason) {
        val currentIndex = seasons.indexOf(currentSeason)
        if (currentIndex >= 0) {
            if (hasPositionedSeasonRow) {
                seasonListState.animateScrollToItem(currentIndex)
            } else {
                seasonListState.scrollToItem(currentIndex)
                hasPositionedSeasonRow = true
            }
        }
    }

    val glide = rememberRowGlideFlingBehavior()
    LazyRow(
        flingBehavior = glide,
        state = seasonListState,
        modifier = Modifier
            .nuvioHorizontalScrollBleed(horizontalScrollPadding)
            .fillMaxWidth()
            .releaseGlideOnTouch(glide),
        contentPadding = PaddingValues(horizontal = horizontalScrollPadding),
        horizontalArrangement = Arrangement.spacedBy(sizing.seasonChipGap),
    ) {
        items(seasons, key = { season -> season }) { season ->
            val isSelected = season == currentSeason
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(sizing.seasonChipRadius))
                    .then(
                        if (isSelected) {
                            Modifier.background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.26f))
                        } else {
                            Modifier.background(Color.Transparent)
                        },
                    )
                    .posterCardClickable(
                        onClick = { onSelect(season) },
                        onLongClick = onLongPress?.let { handler -> { handler(season) } },
                        zoomCornerRadius = sizing.seasonChipRadius,
                        opensPoster = false,
                    )
                    .padding(
                        horizontal = sizing.seasonChipHorizontalPadding,
                        vertical = sizing.seasonChipVerticalPadding,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = season.label(),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = sizing.seasonChipTextSize,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                    ),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onBackground
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun SeasonPosterScrollRow(
    seasons: List<Int>,
    groupedEpisodes: Map<Int, List<MetaVideo>>,
    meta: MetaDetails,
    currentSeason: Int,
    sizing: SeriesContentSizing,
    horizontalScrollPadding: Dp,
    onSelect: (Int) -> Unit,
    onLongPress: ((Int) -> Unit)?,
) {
    val seasonListState = rememberLookAheadRowState()
    var hasPositionedSeasonRow by remember(seasons) { mutableStateOf(false) }

    LaunchedEffect(seasons, currentSeason) {
        val currentIndex = seasons.indexOf(currentSeason)
        if (currentIndex >= 0) {
            if (hasPositionedSeasonRow) {
                seasonListState.animateScrollToItem(currentIndex)
            } else {
                seasonListState.scrollToItem(currentIndex)
                hasPositionedSeasonRow = true
            }
        }
    }

    val glide = rememberRowGlideFlingBehavior()
    val motion = rememberCardRowMotion(seasonListState)
    LazyRow(
        flingBehavior = glide,
        state = seasonListState,
        modifier = Modifier
            .nuvioHorizontalScrollBleed(horizontalScrollPadding)
            .fillMaxWidth()
            .releaseGlideOnTouch(glide)
            .cardRowMotion(motion),
        contentPadding = PaddingValues(horizontal = horizontalScrollPadding),
        horizontalArrangement = Arrangement.spacedBy(sizing.seasonChipGap),
    ) {
        itemsIndexed(seasons, key = { _, season -> season }) { index, season ->
            CardRowItem(motion, index) {
                SeasonPosterButton(
                    label = season.label(),
                    imageUrl = resolveSeasonPoster(
                        season = season,
                        groupedEpisodes = groupedEpisodes,
                        meta = meta,
                    )
                        ?: meta.poster
                        ?: meta.background,
                    isSelected = season == currentSeason,
                    sizing = sizing,
                    onClick = { onSelect(season) },
                    onLongClick = onLongPress?.let { handler -> { handler(season) } },
                )
            }
        }
    }
}

private fun resolveSeasonPoster(
    season: Int,
    groupedEpisodes: Map<Int, List<MetaVideo>>,
    meta: MetaDetails,
): String? = groupedEpisodes[season]
    .orEmpty()
    .firstNotNullOfOrNull { episode -> episode.seasonPoster?.takeIf(String::isNotBlank) }
    ?: meta.seasonPosters[season]?.takeIf(String::isNotBlank)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeasonPosterButton(
    label: String,
    imageUrl: String?,
    isSelected: Boolean,
    sizing: SeriesContentSizing,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .width(sizing.seasonPosterWidth)
            .posterCardClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                zoomImageUrl = imageUrl,
                zoomCornerRadius = sizing.seasonPosterRadius,
                opensPoster = false,
            ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(sizing.seasonPosterHeight)
                .clip(RoundedCornerShape(sizing.seasonPosterRadius))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .border(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.White.copy(alpha = 0.1f)
                    },
                    shape = RoundedCornerShape(sizing.seasonPosterRadius),
                ),
        ) {
            if (imageUrl != null) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = label,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.padding(horizontal = 12.dp),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            CardRowSheen()
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = sizing.seasonChipTextSize,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
            ),
            color = if (isSelected) {
                MaterialTheme.colorScheme.onBackground
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** One episode open and the others beside it as strips of their stills; see [EpisodeRailItem]. */
@Composable
private fun EpisodeHorizontalRow(
    episodes: List<MetaVideo>,
    maxWidthDp: Float,
    horizontalScrollPadding: Dp,
    parentMetaId: String,
    metaType: String,
    watchedKeys: Set<String>,
    fallbackImage: String?,
    progressByVideoId: Map<String, WatchProgressEntry>,
    episodeRatings: Map<Pair<Int, Int>, Double>,
    episodeRatingsVisibility: EpisodeRatingsVisibility,
    blurUnwatchedEpisodes: Boolean,
    railState: PagerState,
    userRatingTargetFor: (MetaVideo) -> TrackingRatingTarget? = { null },
    preferredEpisodeNumber: Int? = null,
    highlightedKey: String? = null,
    onEpisodeClick: ((MetaVideo) -> Unit)?,
    onEpisodeLongPress: ((MetaVideo) -> Unit)?,
) {
    // The row starts out at the preferred episode; from then on it only follows it to another one.
    var positionedFor by remember {
        mutableStateOf(preferredEpisodeNumber?.takeIf { number -> episodes.any { it.episode == number } })
    }
    LaunchedEffect(episodes, preferredEpisodeNumber) {
        if (preferredEpisodeNumber == null || positionedFor == preferredEpisodeNumber) return@LaunchedEffect
        val target = episodes.indexOfFirst { it.episode == preferredEpisodeNumber }
        if (target < 0) return@LaunchedEffect
        val isFirst = positionedFor == null
        // Before it moves: a touch on the way there is not to be overruled later.
        positionedFor = preferredEpisodeNumber
        if (isFirst) {
            railState.scrollToPage(target)
        } else {
            railState.animateScrollToPage(target, animationSpec = RailJumpSpec)
        }
    }

    val density = LocalDensity.current
    val metrics = remember(maxWidthDp, episodes.size, density.fontScale) {
        episodeRailMetrics(maxWidthDp, episodes.size, density.fontScale)
    }
    val geometry = rememberEpisodeRailGeometry(metrics, episodes.size)
    val flingBehavior = remember(railState, geometry.step) { EpisodeRailFlingBehavior(railState, geometry.step) }
    val railScope = rememberCoroutineScope()
    val pageWidth = metrics.openWidth + metrics.gap

    HorizontalPager(
        state = railState,
        modifier = Modifier
            .nuvioHorizontalScrollBleed(horizontalScrollPadding)
            .fillMaxWidth(),
        contentPadding = PaddingValues(
            start = horizontalScrollPadding,
            // Enough for the last episode to get to where the open one is.
            end = (horizontalScrollPadding + metrics.width - pageWidth).coerceAtLeast(0.dp),
        ),
        pageSize = PageSize.Fixed(pageWidth),
        beyondViewportPageCount = remember(geometry, horizontalScrollPadding, density) {
            geometry.stripsInView(bleed = with(density) { horizontalScrollPadding.toPx() })
        },
        flingBehavior = flingBehavior,
        key = { index ->
            val episode = episodes.getOrNull(index)
            "${episode?.season}:${episode?.episode}:${episode?.id}#$index"
        },
    ) { page ->
        val episode = episodes.getOrNull(page) ?: return@HorizontalPager
        val episodeVideoId = buildPlaybackVideoId(
            parentMetaId = parentMetaId,
            seasonNumber = episode.season,
            episodeNumber = episode.episode,
            fallbackVideoId = episode.id,
        )
        val userRatingTarget = remember(episode) { userRatingTargetFor(episode) }
        EpisodeHorizontalCard(
            video = episode,
            userRating = rememberUserRating(userRatingTarget),
            fallbackImage = fallbackImage,
            progressEntry = progressByVideoId[episodeVideoId],
            tmdbRating = episode.shownTmdbRating(episodeRatings),
            imdbRating = episode.shownImdbRating(episodeRatings),
            isWatched = progressByVideoId[episodeVideoId]?.isEffectivelyCompleted == true ||
                WatchingState.isEpisodeWatched(
                    watchedKeys = watchedKeys,
                    metaType = metaType,
                    metaId = parentMetaId,
                    episode = episode,
                ),
            episodeRatingsVisibility = episodeRatingsVisibility,
            blurUnwatchedEpisodes = blurUnwatchedEpisodes,
            metrics = metrics,
            rail = remember(railState, page, geometry) { EpisodeRailItem(railState, page, geometry) },
            stripLabel = (episode.episode ?: (page + 1)).toString(),
            isHighlighted = episode.navigatorKey() == highlightedKey,
            onOpenStrip = {
                railScope.launch { railState.animateScrollToPage(page, animationSpec = RailJumpSpec) }
            },
            onClick = { onEpisodeClick?.invoke(episode) },
            onLongPress = { onEpisodeLongPress?.invoke(episode) },
        )
    }
}

@Composable
private fun EpisodeHorizontalCard(
    video: MetaVideo,
    userRating: Int? = null,
    fallbackImage: String?,
    progressEntry: WatchProgressEntry?,
    tmdbRating: Double?,
    imdbRating: Double?,
    isWatched: Boolean,
    episodeRatingsVisibility: EpisodeRatingsVisibility,
    blurUnwatchedEpisodes: Boolean,
    metrics: EpisodeRailMetrics,
    rail: EpisodeRailItem,
    stripLabel: String,
    isHighlighted: Boolean,
    onOpenStrip: () -> Unit,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val showsRating = episodeRatingsVisibility.showRating(isWatched)
    val tmdbRatingLabel = remember(tmdbRating, showsRating) {
        tmdbRating?.takeIf { it > 0.0 && showsRating }?.let(::formatEpisodeRating)
    }
    val imdbRatingLabel = remember(imdbRating, showsRating) {
        imdbRating?.takeIf { it > 0.0 && showsRating }?.let(::formatEpisodeRating)
    }
    val formattedDate = remember(video.released) { video.released?.let { formatCompactReleaseDate(it) } }
    val runtimeLabel = remember(video.runtime) { video.runtime?.takeIf { it > 0 }?.let(::formatEpisodeRuntime) }
    val episodeImage = rememberEpisodeImageState(video.thumbnail, fallbackImage)
    val cornerRadius = rememberPosterCardStyleUiState().cornerRadiusDp.dp
    val cardSize = DpSize(metrics.openWidth, metrics.height)
    EpisodeStillCard(
        video = video,
        titleText = AnnotatedString(localizedEpisodeTitle(video.title, video.episode) ?: video.title),
        overviewText = video.overview?.takeIf(String::isNotBlank)?.let(::AnnotatedString),
        imageUrl = episodeImage.url,
        onImageError = episodeImage.onError,
        blurArtwork = blurUnwatchedEpisodes && !isWatched,
        progressEntry = progressEntry,
        isWatched = isWatched,
        runtime = runtimeLabel,
        date = formattedDate,
        imdbRating = imdbRatingLabel,
        tmdbRating = tmdbRatingLabel,
        userRating = userRating,
        cardSize = cardSize,
        cornerRadius = cornerRadius,
        titleLines = 1,
        rail = rail,
        strip = { still ->
            EpisodeStripContent(
                label = stripLabel,
                isWatched = isWatched,
                still = still,
                cardSize = cardSize,
                stripWidth = metrics.stripWidth,
                modifier = Modifier.railStripContent(rail),
            )
        },
        onClick = onClick,
        onLongPress = onLongPress,
        modifier = Modifier
            .railPlace(rail)
            .opensRailStrip(rail, onOpenStrip)
            .episodeJumpHighlight(isHighlighted, maxOf(cornerRadius, EpisodeStillMinRadius)),
    )
}

/**
 * An episode as its still with glass on it: a pane that tells about it along the bottom, and its number and
 * ratings in the corners. In a row it is let through only as far as it is open, see [EpisodeRailItem].
 */
@Composable
private fun EpisodeStillCard(
    video: MetaVideo,
    titleText: AnnotatedString,
    overviewText: AnnotatedString?,
    imageUrl: String?,
    onImageError: () -> Unit,
    blurArtwork: Boolean,
    progressEntry: WatchProgressEntry?,
    isWatched: Boolean,
    runtime: String?,
    date: String?,
    imdbRating: String?,
    tmdbRating: String?,
    userRating: Int?,
    cardSize: DpSize,
    cornerRadius: Dp,
    titleLines: Int,
    onClick: (() -> Unit)?,
    onLongPress: (() -> Unit)?,
    modifier: Modifier = Modifier,
    rail: EpisodeRailItem? = null,
    strip: (@Composable (SoftStill?) -> Unit)? = null,
) {
    val radius = maxOf(cornerRadius, EpisodeStillMinRadius)
    val stillShape = RoundedCornerShape(radius)
    val soft = rememberSoftStill(imageUrl, hidden = blurArtwork)
    Box(modifier = modifier.size(cardSize)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (rail != null) Modifier.railMask(rail, radius) else Modifier.clip(stillShape))
                .posterCardClickable(
                    onClick = onClick,
                    onLongClick = onLongPress,
                    zoomCornerRadius = radius,
                    opensPoster = false,
                )
                .background(EpisodeStillPlaceholder),
        ) {
            val stillModifier = if (rail != null) Modifier.fillMaxSize().railStill(rail) else Modifier.fillMaxSize()
            if (blurArtwork) {
                // Blurred once instead of by an effect that would be worked out again as the card moves.
                soft?.let {
                    Image(
                        bitmap = it.image,
                        contentDescription = video.title,
                        modifier = stillModifier,
                        contentScale = ContentScale.Crop,
                    )
                }
            } else if (imageUrl != null) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = video.title,
                    modifier = stillModifier,
                    contentScale = ContentScale.Crop,
                    onError = { onImageError() },
                )
            }
            EpisodeOpenContent(
                video = video,
                titleText = titleText,
                overviewText = overviewText,
                still = soft,
                progressEntry = progressEntry,
                isWatched = isWatched,
                runtime = runtime,
                date = date,
                imdbRating = imdbRating,
                tmdbRating = tmdbRating,
                userRating = userRating,
                cardSize = cardSize,
                cardRadius = radius,
                titleLines = titleLines,
                modifier = if (rail != null) Modifier.railOpenContent(rail) else Modifier,
            )
            strip?.invoke(soft)
        }
    }
}

/** The glass on an open card and what is written on it. */
@Composable
private fun EpisodeOpenContent(
    video: MetaVideo,
    titleText: AnnotatedString,
    overviewText: AnnotatedString?,
    still: SoftStill?,
    progressEntry: WatchProgressEntry?,
    isWatched: Boolean,
    runtime: String?,
    date: String?,
    imdbRating: String?,
    tmdbRating: String?,
    userRating: Int?,
    cardSize: DpSize,
    cardRadius: Dp,
    titleLines: Int,
    modifier: Modifier = Modifier,
) {
    val inProgress = progressEntry?.takeIf { !it.isEffectivelyCompleted && it.progressFraction > 0f }
    val isOut = video.available && isEpisodeReleaseAired(video.released) != false
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(EpisodeGlassInset)
                .height(EpisodePillHeight)
                .stillGlass(still, cardSize, CircleShape, radius = EpisodePillHeight / 2, rim = 12.dp)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = video.episodeBadge(),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.sp,
                ),
                color = Color.White,
                maxLines = 1,
            )
        }
        if (imdbRating != null || tmdbRating != null || userRating != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(EpisodeGlassInset)
                    .height(EpisodePillHeight)
                    .stillGlass(still, cardSize, CircleShape, radius = EpisodePillHeight / 2, rim = 12.dp)
                    .padding(horizontal = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                EpisodeRatingBadges(
                    imdbRating = imdbRating,
                    tmdbRating = tmdbRating,
                    userRating = userRating,
                    logoSize = 21.dp,
                    textSize = 13.sp,
                    valueColor = Color.White,
                )
            }
        }
        EpisodeAvailabilityBadge(
            video = video,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = EpisodeGlassInset + 4.dp, top = EpisodeGlassInset + EpisodePillHeight + 8.dp),
        )

        val paneRadius = maxOf(cardRadius - EpisodeGlassInset, 18.dp)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(EpisodeGlassInset)
                .fillMaxWidth()
                .stillGlass(still, cardSize, RoundedCornerShape(paneRadius), radius = paneRadius, rim = 20.dp)
                .padding(start = 15.dp, end = 13.dp, top = 12.dp, bottom = 13.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.sp,
                        ),
                        color = Color.White,
                        maxLines = titleLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val left = inProgress
                        ?.takeIf { it.durationMs > 0L }
                        ?.let { formatTimeLeft((it.durationMs - it.lastPositionMs).coerceAtLeast(0L)) }
                    val about = remember(left, runtime, date) {
                        buildAnnotatedString {
                            if (left != null) {
                                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) { append(left) }
                            } else if (runtime != null) {
                                append(runtime)
                            }
                            if (date != null) {
                                if (length > 0) append(" · ")
                                append(date)
                            }
                        }
                    }
                    if (about.isNotEmpty()) {
                        Text(
                            text = about,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                letterSpacing = 0.sp,
                            ),
                            color = Color.White.copy(alpha = 0.84f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (isOut) EpisodePlayMark(isWatched = isWatched)
            }
            if (overviewText != null) {
                Text(
                    text = overviewText,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        letterSpacing = 0.sp,
                    ),
                    color = Color.White.copy(alpha = 0.90f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 7.dp),
                )
            }
            inProgress?.let {
                NuvioProgressBar(
                    progress = it.progressFraction,
                    modifier = Modifier.padding(top = 10.dp),
                    height = 4.dp,
                    trackColor = Color.White.copy(alpha = 0.26f),
                    fillBrush = accentProgressBrush(),
                )
            }
        }
    }
}

/** Says that a tap plays the episode, or that it has been watched. The whole card takes the tap. */
@Composable
private fun EpisodePlayMark(isWatched: Boolean) {
    Crossfade(targetState = isWatched, label = "episode_play_mark") { watched ->
        Box(
            modifier = Modifier
                .size(42.dp)
                .background(if (watched) Color.White.copy(alpha = 0.20f) else Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (watched) Icons.Rounded.Check else Icons.Rounded.PlayArrow,
                contentDescription = if (watched) stringResource(Res.string.episodes_cd_watched) else null,
                tint = if (watched) Color.White else Color(0xFF0B0D12),
                modifier = Modifier.size(if (watched) 20.dp else 26.dp),
            )
        }
    }
}

/** What is on a card while it is only a strip: its number, and whether it has been watched. */
@Composable
private fun EpisodeStripContent(
    label: String,
    isWatched: Boolean,
    still: SoftStill?,
    cardSize: DpSize,
    stripWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val badgeWidth = stripWidth - EpisodeStripInset * 2
    // A strip shows the middle of its still, so that is what lies behind the badge.
    val stillShift = (stripWidth - cardSize.width) / 2
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The open card says all of this itself.
    Box(modifier = modifier.fillMaxSize().clearAndSetSemantics { }) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.20f)))
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(EpisodeStripInset)
                .width(badgeWidth)
                .stillGlass(
                    still = still,
                    cardSize = cardSize,
                    shape = CircleShape,
                    radius = badgeWidth / 2,
                    rim = 13.dp,
                    stillShift = if (isRtl) -stillShift else stillShift,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(modifier = Modifier.heightIn(min = badgeWidth), contentAlignment = Alignment.Center) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium.copy(
                        // Four digits still have to fit.
                        fontSize = if (label.length <= 2) 16.sp else 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.sp,
                    ),
                    color = Color.White,
                    maxLines = 1,
                )
            }
            if (isWatched) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.padding(bottom = 11.dp).size(17.dp),
                )
            }
        }
    }
}

private val EpisodeStillMinRadius = 30.dp

private val EpisodeStillPlaceholder = Color(0xFF1C1E24)

/** The room between a card's edge and the glass on it. */
private val EpisodeGlassInset = 10.dp

private val EpisodePillHeight = 32.dp

private val EpisodeStripInset = 5.dp

/** Lists wider than this have an episode's still beside what is told about it. */
private val EpisodeStillListMaxWidth = 600.dp

private fun formatEpisodeRuntime(runtimeMinutes: Int): String {
    return formatRuntimeFromMinutes(runtimeMinutes)
}

@Composable
private fun EpisodeCodeBadge(
    text: String,
    textSize: androidx.compose.ui.unit.TextUnit,
    radius: Dp,
    horizontalPadding: Dp,
    verticalPadding: Dp,
    backgroundAlpha: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(radius))
            .background(Color.Black.copy(alpha = backgroundAlpha))
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = textSize,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.sp,
            ),
            color = Color.White.copy(alpha = 0.9f),
            maxLines = 1,
        )
    }
}

@Composable
private fun EpisodeRatingBadges(
    imdbRating: String?,
    tmdbRating: String?,
    logoSize: Dp,
    textSize: androidx.compose.ui.unit.TextUnit,
    modifier: Modifier = Modifier,
    userRating: Int? = null,
    /** The colour of IMDb's and TMDB's numbers, in place of their own. */
    valueColor: Color? = null,
) {
    if (imdbRating == null && tmdbRating == null && userRating == null) return
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        imdbRating?.let { rating ->
            TmdbEpisodeRatingBadge(
                rating = rating,
                isImdb = true,
                logoSize = logoSize,
                textSize = textSize,
                valueColor = valueColor,
            )
        }
        tmdbRating?.let { rating ->
            TmdbEpisodeRatingBadge(
                rating = rating,
                isImdb = false,
                logoSize = logoSize,
                textSize = textSize,
                valueColor = valueColor,
            )
        }
        userRating?.let { rating ->
            UserEpisodeRatingBadge(rating = rating, iconSize = logoSize, textSize = textSize)
        }
    }
}

@Composable
private fun UserEpisodeRatingBadge(
    rating: Int,
    iconSize: Dp,
    textSize: androidx.compose.ui.unit.TextUnit,
) {
    val color = MaterialTheme.nuvio.colors.accent
    val description = stringResource(Res.string.user_rating_action_rated, rating)
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Star,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(iconSize + 2.dp),
        )
        Text(
            text = rating.toString(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = textSize,
                fontWeight = FontWeight.SemiBold,
            ),
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
private fun TmdbEpisodeRatingBadge(
    rating: String,
    isImdb: Boolean,
    logoSize: Dp,
    textSize: androidx.compose.ui.unit.TextUnit,
    valueColor: Color? = null,
) {
    val ratingColor = if (isImdb) Color(0xFFF5C518) else Color(0xFF01B4E4)
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isImdb && !AppFeaturePolicy.imdbRatingLogoEnabled) {
            Text(
                text = stringResource(Res.string.source_imdb),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = textSize,
                    fontWeight = FontWeight.Bold,
                ),
                color = ratingColor,
                maxLines = 1,
            )
        } else {
            Image(
                painter = painterResource(if (isImdb) Res.drawable.rating_imdb else Res.drawable.rating_tmdb),
                contentDescription = stringResource(if (isImdb) Res.string.source_imdb else Res.string.source_tmdb),
                modifier = Modifier.size(logoSize),
                contentScale = ContentScale.Fit,
            )
        }
        Text(
            text = rating,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = textSize,
                fontWeight = FontWeight.SemiBold,
            ),
            color = valueColor ?: ratingColor,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeListCard(
    video: MetaVideo,
    userRating: Int? = null,
    fallbackImage: String?,
    progressEntry: WatchProgressEntry?,
    tmdbRating: Double?,
    imdbRating: Double?,
    isWatched: Boolean,
    episodeRatingsVisibility: EpisodeRatingsVisibility,
    blurUnwatchedEpisodes: Boolean,
    sizing: SeriesContentSizing,
    modifier: Modifier = Modifier,
    highlightQuery: String? = null,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    val matchStyle = episodeMatchStyle()
    // Localized title from upstream, with the fork's search-match highlighting on top.
    val displayTitle = localizedEpisodeTitle(video.title, video.episode) ?: video.title
    val titleText = remember(displayTitle, highlightQuery, matchStyle) {
        highlightEpisodeMatches(displayTitle, highlightQuery, matchStyle)
    }
    val overviewText = remember(video.overview, highlightQuery, matchStyle) {
        video.overview?.let { highlightEpisodeMatches(it, highlightQuery, matchStyle) }
    }
    val cornerRadius = rememberPosterCardStyleUiState().cornerRadiusDp.dp
    val cardShape = RoundedCornerShape(cornerRadius)
    val showsRating = episodeRatingsVisibility.showRating(isWatched)
    val tmdbRatingLabel = remember(tmdbRating, showsRating) {
        tmdbRating?.takeIf { it > 0.0 && showsRating }?.let(::formatEpisodeRating)
    }
    val imdbRatingLabel = remember(imdbRating, showsRating) {
        imdbRating?.takeIf { it > 0.0 && showsRating }?.let(::formatEpisodeRating)
    }
    val hasAnyRating = tmdbRatingLabel != null || imdbRatingLabel != null || userRating != null
    val formattedDate = remember(video.released) { video.released?.let { formatReleaseDateForDisplay(it) } }
    if (sizing.stillWidth != null) {
        val episodeImage = rememberEpisodeImageState(video.thumbnail, fallbackImage)
        EpisodeStillCard(
            video = video,
            titleText = titleText,
            overviewText = overviewText?.takeIf { it.isNotBlank() },
            imageUrl = episodeImage.url,
            onImageError = episodeImage.onError,
            blurArtwork = blurUnwatchedEpisodes && !isWatched,
            progressEntry = progressEntry,
            isWatched = isWatched,
            runtime = remember(video.runtime) { video.runtime?.takeIf { it > 0 }?.let(::formatEpisodeRuntime) },
            date = formattedDate,
            imdbRating = imdbRatingLabel,
            tmdbRating = tmdbRatingLabel,
            userRating = userRating,
            cardSize = DpSize(
                sizing.stillWidth,
                episodeCardHeight(sizing.stillWidth.value * 0.95f, LocalDensity.current.fontScale, max = 400f),
            ),
            cornerRadius = cornerRadius,
            titleLines = 2,
            onClick = onClick,
            onLongPress = onLongPress,
            modifier = modifier,
        )
        return
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(sizing.cardHeight)
            .clip(cardShape)
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.11f))
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.1f),
                shape = cardShape,
            )
            .posterCardClickable(
                onClick = onClick,
                onLongClick = onLongPress,
                zoomCornerRadius = cornerRadius,
                opensPoster = false,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .width(sizing.imageWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = cornerRadius, bottomStart = cornerRadius)),
            ) {
                val episodeImage = rememberEpisodeImageState(video.thumbnail, fallbackImage)
                val imageUrl = episodeImage.url
                val shouldBlurArtwork = blurUnwatchedEpisodes && !isWatched
                if (imageUrl != null) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = video.title,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (shouldBlurArtwork) Modifier.softened(18.dp) else Modifier),
                        contentScale = ContentScale.Crop,
                        onError = { episodeImage.onError() },
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface),
                    )
                }

                EpisodeCodeBadge(
                    text = video.episodeBadge(),
                    textSize = sizing.badgeTextSize,
                    radius = sizing.badgeRadius,
                    horizontalPadding = sizing.badgeHorizontalPadding,
                    verticalPadding = sizing.badgeVerticalPadding,
                    backgroundAlpha = 0.85f,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 8.dp, top = 8.dp),
                )

                NuvioAnimatedWatchedBadge(
                    isVisible = isWatched,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                )

                EpisodeAvailabilityBadge(
                    video = video,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(
                            start = 8.dp,
                            end = 8.dp,
                            bottom = if (progressEntry != null && progressEntry.durationMs > 0L && !progressEntry.isCompleted) {
                                24.dp
                            } else {
                                8.dp
                            },
                        ),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(1f)
                    .padding(
                        start = sizing.contentHorizontalPadding,
                        end = sizing.contentHorizontalPadding,
                        top = sizing.contentVerticalPadding,
                        bottom = sizing.contentVerticalPadding,
                    ),
                verticalArrangement = Arrangement.spacedBy(sizing.contentSpacing),
            ) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = sizing.titleTextSize,
                        fontWeight = FontWeight.Bold,
                        lineHeight = sizing.titleLineHeight,
                        letterSpacing = 0.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = sizing.titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )

                if (formattedDate != null || hasAnyRating) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        formattedDate?.let { date ->
                            Text(
                                text = date,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = sizing.metaTextSize,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        EpisodeRatingBadges(
                            imdbRating = imdbRatingLabel,
                            tmdbRating = tmdbRatingLabel,
                            userRating = userRating,
                            logoSize = 12.dp,
                            textSize = sizing.metaTextSize,
                        )
                    }
                }

                if (!video.overview.isNullOrBlank() && overviewText != null) {
                    Text(
                        text = overviewText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = sizing.bodyTextSize,
                            lineHeight = sizing.bodyLineHeight,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = sizing.overviewMaxLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        progressEntry
            ?.takeIf { it.progressFraction > 0f && !it.isEffectivelyCompleted }
            ?.let { entry ->
                NuvioProgressBar(
                    progress = entry.progressFraction,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .width(sizing.imageWidth - 24.dp)
                        .padding(start = 12.dp, bottom = 10.dp),
                    height = 5.dp,
                    trackColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.14f),
                    fillColor = MaterialTheme.colorScheme.primary,
                )
            }
    }
}

private data class SeriesContentSizing(
    /** How wide an episode's still is where it takes the list's whole width. */
    val stillWidth: Dp? = null,
    val seasonHeaderSize: androidx.compose.ui.unit.TextUnit,
    val seasonToggleTextSize: androidx.compose.ui.unit.TextUnit,
    val seasonChipGap: Dp,
    val seasonChipRadius: Dp,
    val seasonChipHorizontalPadding: Dp,
    val seasonChipVerticalPadding: Dp,
    val seasonChipTextSize: androidx.compose.ui.unit.TextUnit,
    val seasonPosterWidth: Dp,
    val seasonPosterHeight: Dp,
    val seasonPosterRadius: Dp,
    val cardHeight: Dp,
    val imageWidth: Dp,
    val cardGap: Dp,
    val contentHorizontalPadding: Dp,
    val contentVerticalPadding: Dp,
    val contentSpacing: Dp,
    val titleTextSize: androidx.compose.ui.unit.TextUnit,
    val titleLineHeight: androidx.compose.ui.unit.TextUnit,
    val titleMaxLines: Int,
    val bodyTextSize: androidx.compose.ui.unit.TextUnit,
    val bodyLineHeight: androidx.compose.ui.unit.TextUnit,
    val overviewMaxLines: Int,
    val metaTextSize: androidx.compose.ui.unit.TextUnit,
    val badgeTextSize: androidx.compose.ui.unit.TextUnit,
    val badgeRadius: Dp,
    val badgeHorizontalPadding: Dp,
    val badgeVerticalPadding: Dp,
)

private fun seriesContentSizing(maxWidthDp: Float): SeriesContentSizing =
    when {
        maxWidthDp >= 1440f -> SeriesContentSizing(
            seasonHeaderSize = 28.sp,
            seasonToggleTextSize = 16.sp,
            seasonChipGap = 20.dp,
            seasonChipRadius = 24.dp,
            seasonChipHorizontalPadding = 20.dp,
            seasonChipVerticalPadding = 16.dp,
            seasonChipTextSize = 16.sp,
            seasonPosterWidth = 140.dp,
            seasonPosterHeight = 210.dp,
            seasonPosterRadius = 16.dp,
            cardHeight = 200.dp,
            imageWidth = 200.dp,
            cardGap = 20.dp,
            contentHorizontalPadding = 20.dp,
            contentVerticalPadding = 18.dp,
            contentSpacing = 8.dp,
            titleTextSize = 18.sp,
            titleLineHeight = 24.sp,
            titleMaxLines = 3,
            bodyTextSize = 15.sp,
            bodyLineHeight = 22.sp,
            overviewMaxLines = 4,
            metaTextSize = 13.sp,
            badgeTextSize = 13.sp,
            badgeRadius = 6.dp,
            badgeHorizontalPadding = 8.dp,
            badgeVerticalPadding = 4.dp,
        )
        maxWidthDp >= 1024f -> SeriesContentSizing(
            seasonHeaderSize = 26.sp,
            seasonToggleTextSize = 15.sp,
            seasonChipGap = 18.dp,
            seasonChipRadius = 24.dp,
            seasonChipHorizontalPadding = 18.dp,
            seasonChipVerticalPadding = 14.dp,
            seasonChipTextSize = 15.sp,
            seasonPosterWidth = 130.dp,
            seasonPosterHeight = 195.dp,
            seasonPosterRadius = 14.dp,
            cardHeight = 180.dp,
            imageWidth = 180.dp,
            cardGap = 18.dp,
            contentHorizontalPadding = 18.dp,
            contentVerticalPadding = 16.dp,
            contentSpacing = 8.dp,
            titleTextSize = 17.sp,
            titleLineHeight = 22.sp,
            titleMaxLines = 3,
            bodyTextSize = 14.sp,
            bodyLineHeight = 20.sp,
            overviewMaxLines = 4,
            metaTextSize = 12.sp,
            badgeTextSize = 12.sp,
            badgeRadius = 5.dp,
            badgeHorizontalPadding = 7.dp,
            badgeVerticalPadding = 3.dp,
        )
        maxWidthDp >= 768f -> SeriesContentSizing(
            seasonHeaderSize = 24.sp,
            seasonToggleTextSize = 14.sp,
            seasonChipGap = 16.dp,
            seasonChipRadius = 24.dp,
            seasonChipHorizontalPadding = 16.dp,
            seasonChipVerticalPadding = 12.dp,
            seasonChipTextSize = 17.sp,
            seasonPosterWidth = 120.dp,
            seasonPosterHeight = 180.dp,
            seasonPosterRadius = 12.dp,
            cardHeight = 160.dp,
            imageWidth = 160.dp,
            cardGap = 16.dp,
            contentHorizontalPadding = 16.dp,
            contentVerticalPadding = 14.dp,
            contentSpacing = 6.dp,
            titleTextSize = 16.sp,
            titleLineHeight = 20.sp,
            titleMaxLines = 3,
            bodyTextSize = 14.sp,
            bodyLineHeight = 20.sp,
            overviewMaxLines = 3,
            metaTextSize = 12.sp,
            badgeTextSize = 11.sp,
            badgeRadius = 4.dp,
            badgeHorizontalPadding = 6.dp,
            badgeVerticalPadding = 2.dp,
        )
        else -> SeriesContentSizing(
            stillWidth = maxWidthDp.dp.takeIf { maxWidthDp <= EpisodeStillListMaxWidth.value },
            seasonHeaderSize = 20.sp,
            seasonToggleTextSize = 12.sp,
            seasonChipGap = 16.dp,
            seasonChipRadius = 24.dp,
            seasonChipHorizontalPadding = 16.dp,
            seasonChipVerticalPadding = 12.dp,
            seasonChipTextSize = 15.sp,
            seasonPosterWidth = 100.dp,
            seasonPosterHeight = 150.dp,
            seasonPosterRadius = 8.dp,
            cardHeight = 120.dp,
            imageWidth = 120.dp,
            cardGap = 16.dp,
            contentHorizontalPadding = 12.dp,
            contentVerticalPadding = 12.dp,
            contentSpacing = 4.dp,
            titleTextSize = 15.sp,
            titleLineHeight = 18.sp,
            titleMaxLines = 2,
            bodyTextSize = 13.sp,
            bodyLineHeight = 18.sp,
            overviewMaxLines = 2,
            metaTextSize = 12.sp,
            badgeTextSize = 11.sp,
            badgeRadius = 4.dp,
            badgeHorizontalPadding = 6.dp,
            badgeVerticalPadding = 2.dp,
        )
    }

private fun Int.label(): String =
    if (this <= 0) {
        runBlocking { getString(Res.string.episodes_specials) }
    } else {
        runBlocking { getString(Res.string.episodes_season, this@label) }
    }

private fun MetaVideo.episodeBadge(): String =
    when {
        episode != null || season != null ->
            localizedSeasonEpisodeCode(seasonNumber = season, episodeNumber = episode).orEmpty()
        else -> runBlocking { getString(Res.string.details_episode_badge_file) }
    }


private fun formatEpisodeRating(rating: Double): String {
    val roundedTenths = (rating * 10.0).roundToInt()
    val whole = roundedTenths / 10
    val tenth = (roundedTenths % 10).absoluteValue
    return "$whole.$tenth"
}

private class EpisodeImageState(
    val url: String?,
    val onError: () -> Unit,
)

@Composable
private fun rememberEpisodeImageState(thumbnail: String?, fallbackImage: String?): EpisodeImageState {
    val primary = thumbnail?.takeIf { it.isNotBlank() }
    val fallback = fallbackImage?.takeIf { it.isNotBlank() }
    var primaryFailed by remember(primary, fallback) { mutableStateOf(false) }
    val url = if (primary != null && !primaryFailed) primary else fallback
    return EpisodeImageState(url) {
        if (primary != null && url == primary && fallback != null && fallback != primary) primaryFailed = true
    }
}
