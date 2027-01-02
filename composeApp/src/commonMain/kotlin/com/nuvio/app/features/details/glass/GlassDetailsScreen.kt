package com.nuvio.app.features.details.glass

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAddCheckCircle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.touchlab.kermit.Logger
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.TrailerPlaybackMode
import com.nuvio.app.core.i18n.localizedEpisodeTitle
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.ArtworkBackdropWarmUp
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.NuvioPosterZoomActionOverlay
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.PosterZoomAnchor
import com.nuvio.app.core.ui.PosterZoomAnchorHolder
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.TrackingListPickerDialog
import com.nuvio.app.core.ui.glass.NuvioBackdrop
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.ui.horizontalGlideScroll
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.rememberArtworkDominantColor
import com.nuvio.app.core.ui.releaseGlideOnTouch
import com.nuvio.app.core.ui.rememberGlideFlingBehavior
import com.nuvio.app.core.ui.rememberHeroStretchState
import com.nuvio.app.core.ui.rememberLookAheadLazyListState
import com.nuvio.app.core.ui.verticalBarWidth
import com.nuvio.app.features.cinema.CinemaCard
import com.nuvio.app.features.cinema.LocalCinemaCard
import com.nuvio.app.features.cinema.cinemaCardList
import com.nuvio.app.features.details.DETAIL_HERO_BLEND_FADE_IN_FRACTION
import com.nuvio.app.features.details.DETAIL_HERO_BLEND_FADE_OUT
import com.nuvio.app.features.details.DetailPageBuild
import com.nuvio.app.features.details.DetailPageSection
import com.nuvio.app.features.details.DetailsLoadingPlaceholder
import com.nuvio.app.features.details.HeroTrailerAudioState
import com.nuvio.app.features.details.HeroTrailerSurface
import com.nuvio.app.features.details.MetaCompany
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaEpisodeCardStyle
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.MetaScreenBackgroundMode
import com.nuvio.app.features.details.MetaScreenSectionItem
import com.nuvio.app.features.details.MetaScreenSectionKey
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.details.MetaScreenSettingsUiState
import com.nuvio.app.features.details.MetaTrailer
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.MoreLikeThisSource
import com.nuvio.app.features.details.SeriesPrimaryAction
import com.nuvio.app.features.details.components.CommentDetailSheet
import com.nuvio.app.features.details.components.EpisodeDescriptionOverlay
import com.nuvio.app.features.details.components.EpisodeNavigatorState
import com.nuvio.app.features.details.components.EpisodeWatchedActionSheet
import com.nuvio.app.features.details.components.SeasonWatchedActionSheet
import com.nuvio.app.features.details.components.TabletDetailBackdrop
import com.nuvio.app.features.details.components.TrailerPlayerPopup
import com.nuvio.app.features.details.components.hasEpisodeRatingMap
import com.nuvio.app.features.details.components.rememberEpisodeNavigatorState
import com.nuvio.app.features.details.detailHeroBlendBrush
import com.nuvio.app.features.details.detailTabletContentMaxWidth
import com.nuvio.app.features.details.detailsContentReveal
import com.nuvio.app.features.details.dominantBackdropBlendColor
import com.nuvio.app.features.details.playLabel
import com.nuvio.app.features.details.playsInApp
import com.nuvio.app.features.details.rememberDetailPageBuild
import com.nuvio.app.features.details.rememberDetailsHeldBack
import com.nuvio.app.features.details.resolvePlaybackSource
import com.nuvio.app.features.details.selectHeroTrailer
import com.nuvio.app.features.details.seriesPrimaryAction
import com.nuvio.app.features.details.youtubePlaybackUrl
import com.nuvio.app.features.downloads.DownloadsSettingsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryDisplaySettingsRepository
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.PendingTrackingMembershipRemoval
import com.nuvio.app.features.library.TrackingMembershipRemovalConfirmationHost
import com.nuvio.app.features.library.executeTrackingMembershipOperation
import com.nuvio.app.features.library.showTrackingMembershipRewriteFeedback
import com.nuvio.app.features.library.toLibraryItem
import com.nuvio.app.features.library.toggleLibraryWithFeedback
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.ratings.UserRatingSheet
import com.nuvio.app.features.ratings.UserRatingSheetRequest
import com.nuvio.app.features.ratings.episodeUserRatingTarget
import com.nuvio.app.features.ratings.rememberCanRate
import com.nuvio.app.features.ratings.rememberUserRating
import com.nuvio.app.features.ratings.seasonUserRatingTarget
import com.nuvio.app.features.ratings.userRatingTarget
import com.nuvio.app.features.servers.ServerFavoriteResult
import com.nuvio.app.features.servers.ServerFavorites
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.shuffle.EpisodeShuffleRepository
import com.nuvio.app.features.shuffle.EpisodeShuffleSheet
import com.nuvio.app.features.shuffle.ShuffleSurface
import com.nuvio.app.features.shuffle.rememberShuffleSave
import com.nuvio.app.features.shuffle.shufflePrimaryAction
import com.nuvio.app.features.streams.StreamAutoPlayPolicy
import com.nuvio.app.features.streams.rememberPlaybackAvailability
import com.nuvio.app.features.thememusic.rememberThemeMusic
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tracking.TrackingLibraryTab
import com.nuvio.app.features.tracking.TrackingMembershipApplyResult
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.tracking.providerId
import com.nuvio.app.features.tracking.toggleTrackingLibraryMembership
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import com.nuvio.app.features.trakt.TraktAuthRepository
import com.nuvio.app.features.trakt.TraktCommentReview
import com.nuvio.app.features.trakt.TraktCommentsRepository
import com.nuvio.app.features.trakt.TraktCommentsSettings
import com.nuvio.app.features.trakt.TraktConnectionMode
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watched.previousReleasedEpisodesBefore
import com.nuvio.app.features.watched.releasedEpisodesForSeason
import com.nuvio.app.features.watched.releasedPlayableEpisodes
import com.nuvio.app.features.watched.watchedItemKey
import com.nuvio.app.features.watching.application.WatchingActions
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import com.nuvio.app.isIos
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.*
import nuvio.composeapp.generated.resources.episode_mark_previous_seasons_watched
import nuvio.composeapp.generated.resources.user_rating_rate_season
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private val watchedMarkerDiagnosticLog = Logger.withTag("WatchedMarkerDiag")

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
fun GlassDetailsScreen(
    type: String,
    id: String,
    initialSeasonNumber: Int? = null,
    initialEpisodeNumber: Int? = null,
    onBack: () -> Unit,
    onPlay: ((type: String, videoId: String, parentMetaId: String, parentMetaType: String, title: String, logo: String?, poster: String?, background: String?, seasonNumber: Int?, episodeNumber: Int?, episodeTitle: String?, episodeThumbnail: String?, pauseDescription: String?, resumePositionMs: Long?) -> Unit)? = null,
    onPlayManually: ((type: String, videoId: String, parentMetaId: String, parentMetaType: String, title: String, logo: String?, poster: String?, background: String?, seasonNumber: Int?, episodeNumber: Int?, episodeTitle: String?, episodeThumbnail: String?, pauseDescription: String?, resumePositionMs: Long?) -> Unit)? = null,
    onDownload: ((type: String, videoId: String, parentMetaId: String, parentMetaType: String, title: String, logo: String?, poster: String?, background: String?, seasonNumber: Int?, episodeNumber: Int?, episodeTitle: String?, episodeThumbnail: String?, pauseDescription: String?, resumePositionMs: Long?) -> Unit)? = null,
    onPlayExternally: ((type: String, videoId: String, parentMetaId: String, parentMetaType: String, title: String, logo: String?, poster: String?, background: String?, seasonNumber: Int?, episodeNumber: Int?, episodeTitle: String?, episodeThumbnail: String?, pauseDescription: String?, resumePositionMs: Long?) -> Unit)? = null,
    onPlayFromStart: ((type: String, videoId: String, parentMetaId: String, parentMetaType: String, title: String, logo: String?, poster: String?, background: String?, seasonNumber: Int?, episodeNumber: Int?, episodeTitle: String?, episodeThumbnail: String?, pauseDescription: String?, resumePositionMs: Long?) -> Unit)? = null,
    onOpenMeta: ((MetaPreview) -> Unit)? = null,
    onOpenMoreLikeThis: ((MetaDetails) -> Unit)? = null,
    onCastClick: ((MetaPerson, String?) -> Unit)? = null,
    onCompanyClick: ((MetaCompany, String) -> Unit)? = null,
    /** Holding a poster on the page, which offers what holding one anywhere else does. */
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier,
) {
    val playbackAvailability = rememberPlaybackAvailability()
    val shuffleProfile by remember {
        EpisodeShuffleRepository.ensureLoaded()
        EpisodeShuffleRepository.uiState
    }.collectAsStateWithLifecycle()
    val shuffleProfileId = ProfileRepository.activeProfileId
    var shuffleVisit by remember(type, id, shuffleProfileId) { mutableStateOf(WatchProgressClock.nowEpochMs()) }
    var shuffleWasInactive by remember(type, id, shuffleProfileId) { mutableStateOf(false) }
    var showShuffle by remember(type, id, shuffleProfileId) { mutableStateOf(false) }
    ScreenActivityEffect(type, id, shuffleProfileId) { active ->
        if (active && shuffleWasInactive) shuffleVisit += 1
        shuffleWasInactive = !active
    }
    val uiState by MetaDetailsRepository.uiState.collectAsStateWithLifecycle()
    val displayedMeta = uiState.meta?.takeIf { it.type == type && it.id == id }
        ?: MetaDetailsRepository.peek(type, id)
    // The card the title was opened from stands in while its details load.
    val listedPreview = remember(type, id) { MetaDetailsRepository.listedPreview(type, id) }
    var listedPlaceholderShown by remember(type, id) { mutableStateOf(false) }
    val cinemaCard = LocalCinemaCard.current
    // A card has landed by the time it builds its page; any other page is made while it comes in.
    val pageTransition = animatedVisibilityScope.takeIf { cinemaCard == null }
    val detailsHeldBack = rememberDetailsHeldBack(type, id, ready = displayedMeta != null, scope = pageTransition)
    val pageBuild = rememberDetailPageBuild(
        type = type,
        id = id,
        ready = displayedMeta != null && !detailsHeldBack,
        sectionsAhead = 1,
        scope = pageTransition,
    )
    val overscanBottom = cinemaCard?.overscanBottom ?: 0.dp
    // In a card the page is see-through until its hero has artwork to show, then fades in over the
    // stand-in the card draws below it. Saved, so that a page returned to is there at once.
    var cardPageRevealed by rememberSaveable(type, id) { mutableStateOf(false) }
    var cardPageFading by remember(type, id) {
        mutableStateOf(cinemaCard != null && !(cardPageRevealed && displayedMeta != null))
    }
    var cardHeroLoaded by remember(type, id) { mutableStateOf(false) }
    val cardReveal = remember(type, id) { Animatable(if (cardPageFading) 0f else 1f) }
    val metaScreenSettingsUiState by remember {
        MetaScreenSettingsRepository.ensureLoaded()
        MetaScreenSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val mdbListSettings by remember {
        MdbListSettingsRepository.ensureLoaded()
        MdbListSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val traktAuthUiState by remember {
        TraktAuthRepository.ensureLoaded()
        TraktAuthRepository.uiState
    }.collectAsStateWithLifecycle()
    val trackingSettingsUiState by remember {
        TrackingSettingsRepository.ensureLoaded()
        TrackingSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val tmdbSettingsUiState by remember {
        TmdbSettingsRepository.ensureLoaded()
        TmdbSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val libraryUiState by remember {
        LibraryRepository.ensureLoaded()
        LibraryRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val watchProgressUiState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val progressByVideoId = remember(watchProgressUiState.entries, id) {
        watchProgressUiState.byVideoIdForContent(id)
    }
    val playerSettingsUiState by remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val networkStatusUiState by NetworkStatusRepository.uiState.collectAsStateWithLifecycle()
    var autoLoadAttempted by remember(type, id) { mutableStateOf(false) }
    var observedOfflineState by remember(type, id) { mutableStateOf(false) }
    var selectedEpisodeForActions by remember(type, id) { mutableStateOf<MetaVideo?>(null) }
    var selectedEpisodeZoomAnchor by remember(type, id) { mutableStateOf<PosterZoomAnchor?>(null) }
    var selectedEpisodeForDescription by remember(type, id) { mutableStateOf<MetaVideo?>(null) }
    // A person, trailer, comment or company that was held, whose menu is open.
    var heldItem by remember(type, id) { mutableStateOf<DetailHoldTarget?>(null) }
    var pageAccent by remember(type, id) { mutableStateOf<Color?>(null) }
    // The page's blocks while they are being arranged.
    var arrangedBlocks by remember(type, id) { mutableStateOf<List<DetailPageBlock>?>(null) }
    val episodeOverlayBackdrop = rememberNuvioBackdrop()
    val frostBackdrop = rememberNuvioBackdrop()
    val heroGlassBackdrop = rememberNuvioBackdrop()
    var selectedSeasonForActions by remember(type, id) { mutableStateOf<Int?>(null) }
    var selectedSeasonZoomAnchor by remember(type, id) { mutableStateOf<PosterZoomAnchor?>(null) }
    var userRatingSheetRequest by remember(type, id) { mutableStateOf<UserRatingSheetRequest?>(null) }
    val commentsEnabled by remember {
        TraktCommentsSettings.ensureLoaded()
        TraktCommentsSettings.enabled
    }.collectAsStateWithLifecycle()
    var comments by remember(type, id) { mutableStateOf<List<TraktCommentReview>>(emptyList()) }
    var commentsCurrentPage by remember(type, id) { mutableIntStateOf(0) }
    var commentsPageCount by remember(type, id) { mutableIntStateOf(0) }
    var isCommentsLoading by remember(type, id) { mutableStateOf(false) }
    var isCommentsLoadingMore by remember(type, id) { mutableStateOf(false) }
    var commentsError by remember(type, id) { mutableStateOf<String?>(null) }
    var selectedComment by remember(type, id) { mutableStateOf<TraktCommentReview?>(null) }
    val detailsScope = rememberCoroutineScope()
    var showLibraryListPicker by remember(type, id) { mutableStateOf(false) }
    var pickerTabs by remember(type, id) { mutableStateOf<List<TrackingLibraryTab>>(emptyList()) }
    var pickerMembership by remember(type, id) { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var pickerPending by remember(type, id) { mutableStateOf(false) }
    var pickerError by remember(type, id) { mutableStateOf<String?>(null) }
    var pendingTrackingRemoval by remember(type, id) {
        mutableStateOf<PendingTrackingMembershipRemoval?>(null)
    }
    val trackingListsUpdateFailedMessage = stringResource(Res.string.tracking_lists_update_failed)
    var deferredMetaWorkAllowed by remember(type, id) { mutableStateOf(false) }

    LaunchedEffect(
        displayedMeta?.id,
        displayedMeta?.type,
        displayedMeta?.name,
        displayedMeta?.videos,
        watchedUiState.items,
        watchedUiState.isLoaded,
        watchedUiState.hasLoadedRemoteItems,
        fullyWatchedSeriesKeys,
        watchProgressUiState.entries,
        trackingSettingsUiState.watchProgressSource,
    ) {
        val meta = displayedMeta ?: return@LaunchedEffect
        val posterKey = watchedItemKey(meta.type, meta.id)
        val expectedEpisodeKeys = meta.videos.map { episode ->
            watchedItemKey(meta.type, meta.id, episode.season, episode.episode)
        }
        val matchedEpisodeKeys = expectedEpisodeKeys.filter(watchedUiState.watchedKeys::contains)
        val completedProgressMatches = meta.videos.count { episode ->
            val videoId = buildPlaybackVideoId(
                parentMetaId = meta.id,
                seasonNumber = episode.season,
                episodeNumber = episode.episode,
                fallbackVideoId = episode.id,
            )
            progressByVideoId[videoId]?.isEffectivelyCompleted == true
        }
        val directItemKeys = watchedUiState.items
            .asSequence()
            .filter { item -> item.id == meta.id }
            .take(10)
            .joinToString(separator = ",") { item ->
                watchedItemKey(item.type, item.id, item.season, item.episode)
            }
        val titleCandidateKeys = watchedUiState.items
            .asSequence()
            .filter { item -> item.name.equals(meta.name, ignoreCase = true) }
            .take(10)
            .joinToString(separator = ",") { item ->
                watchedItemKey(item.type, item.id, item.season, item.episode)
            }
        watchedMarkerDiagnosticLog.i {
            "marker state requestedSource=${trackingSettingsUiState.watchProgressSource} " +
                "content=${meta.type}:${meta.id} repositoryLoaded=${watchedUiState.isLoaded} " +
                "remoteLoaded=${watchedUiState.hasLoadedRemoteItems} repositoryItems=${watchedUiState.items.size} " +
                "posterKey=$posterKey posterInWatched=${posterKey in watchedUiState.watchedKeys} " +
                "posterInFullyWatched=${posterKey in fullyWatchedSeriesKeys} videos=${meta.videos.size} " +
                "episodeMarkerMatches=${matchedEpisodeKeys.size} completedProgressMatches=$completedProgressMatches " +
                "directItemKeys=[$directItemKeys] titleCandidateKeys=[$titleCandidateKeys] " +
                "expectedEpisodeKeys=[${expectedEpisodeKeys.take(10).joinToString(",")}] " +
                "repositoryKeySample=[${watchedUiState.watchedKeys.take(10).joinToString(",")}]"
        }
    }

    val shouldShowComments = commentsEnabled &&
        traktAuthUiState.mode == TraktConnectionMode.CONNECTED &&
        displayedMeta != null &&
        displayedMeta.type.lowercase().let { it == "movie" || it == "series" || it == "show" || it == "tv" }

    LaunchedEffect(displayedMeta?.id) {
        deferredMetaWorkAllowed = false
        if (displayedMeta != null) {
            delay(250)
            snapshotFlow { pageBuild.isComplete }.first { it }
            deferredMetaWorkAllowed = true
        }
    }

    LaunchedEffect(displayedMeta?.id, shouldShowComments, deferredMetaWorkAllowed) {
        if (displayedMeta == null || !shouldShowComments) {
            comments = emptyList()
            commentsCurrentPage = 0
            commentsPageCount = 0
            commentsError = null
            return@LaunchedEffect
        }
        if (!deferredMetaWorkAllowed) return@LaunchedEffect
        isCommentsLoading = true
        commentsError = null
        try {
            val result = TraktCommentsRepository.getCommentsPage(displayedMeta, page = 1)
            comments = result.items
            commentsCurrentPage = result.currentPage
            commentsPageCount = result.pageCount
        } catch (e: Exception) {
            commentsError = e.message ?: getString(Res.string.details_comments_load_failed)
        }
        isCommentsLoading = false
    }

    LaunchedEffect(type, id, displayedMeta, uiState.isLoading, autoLoadAttempted) {
        if (!autoLoadAttempted && displayedMeta == null && !uiState.isLoading) {
            autoLoadAttempted = true
            MetaDetailsRepository.load(type, id)
        }
    }

    LaunchedEffect(
        type,
        id,
        displayedMeta?.id,
        uiState.isLoading,
        trackingSettingsUiState.moreLikeThisSource,
        traktAuthUiState.mode,
        tmdbSettingsUiState.enabled,
        tmdbSettingsUiState.useMoreLikeThis,
        tmdbSettingsUiState.useEpisodeRatings,
        tmdbSettingsUiState.language,
        mdbListSettings,
    ) {
        if (displayedMeta != null && !uiState.isLoading) {
            MetaDetailsRepository.load(type, id)
        }
    }

    LaunchedEffect(networkStatusUiState.condition, displayedMeta, uiState.isLoading, type, id) {
        when (networkStatusUiState.condition) {
            NetworkCondition.NoInternet,
            NetworkCondition.ServersUnreachable,
            -> {
                observedOfflineState = true
            }

            NetworkCondition.Online -> {
                if (!observedOfflineState) return@LaunchedEffect
                observedOfflineState = false
                if (displayedMeta == null && !uiState.isLoading) {
                    MetaDetailsRepository.load(type, id)
                }
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }
    }

    val detailsReady = displayedMeta != null
    val detailsFailed = displayedMeta == null && uiState.errorMessage != null
    val pageOpaque = cinemaCard == null || detailsFailed || (detailsReady && !cardPageFading)
    if (cinemaCard != null) {
        LaunchedEffect(type, id, detailsReady, detailsFailed) {
            when {
                detailsFailed -> {
                    cardReveal.snapTo(1f)
                    cardPageFading = false
                }

                // Loading, also when it is tried again after a failure.
                !detailsReady -> {
                    cardReveal.snapTo(0f)
                    cardPageFading = true
                }

                cardPageFading -> {
                    withTimeoutOrNull(CARD_HERO_WAIT_MS) {
                        snapshotFlow { cardHeroLoaded }.first { it }
                        // The hero frames its artwork just after loading it.
                        delay(CARD_HERO_FRAMING_MS)
                        snapshotFlow { pageBuild.isComplete }.first { it }
                    }
                    cardReveal.animateTo(1f, NuvioMotion.standard())
                    cardPageFading = false
                    cardPageRevealed = true
                }
            }
        }
        DisposableEffect(cinemaCard, pageOpaque) {
            cinemaCard.isPageShown = pageOpaque
            onDispose { cinemaCard.isPageShown = false }
        }
    }

    val pageBackground = if (pageOpaque) Modifier.background(MaterialTheme.colorScheme.background) else Modifier
    val overlayOpen = selectedEpisodeZoomAnchor != null ||
        selectedSeasonZoomAnchor != null ||
        selectedEpisodeForDescription != null ||
        heldItem != null ||
        arrangedBlocks != null
    if (cinemaCard != null && overlayOpen) {
        DisposableEffect(cinemaCard) {
            cinemaCard.overlayOpen = true
            onDispose { cinemaCard.overlayOpen = false }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(pageBackground),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (overlayOpen) {
                        Modifier.nuvioBackdropSource(episodeOverlayBackdrop)
                    } else {
                        Modifier
                    },
                )
                .then(pageBackground),
        ) {
            when {
            // The card shows its stand-in through the empty page.
            displayedMeta == null && uiState.isLoading && cinemaCard != null -> Unit

            detailsHeldBack || displayedMeta == null && uiState.isLoading -> {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    // Tablets lay their hero out differently, so they keep the plain indicator.
                    val useTabletLayout = minOf(maxWidth, maxHeight) >= 600.dp
                    if (listedPreview != null && !useTabletLayout) {
                        SideEffect { listedPlaceholderShown = true }
                        DetailsLoadingPlaceholder(
                            preview = listedPreview,
                            modifier = Modifier
                                .fillMaxSize()
                                .detailsContentReveal(metaScreenSettingsUiState.posterTransitionEnabled),
                        )
                    } else {
                        NuvioLoadingIndicator(
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }
            }

            displayedMeta == null && uiState.errorMessage != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.details_failed_to_load),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = when (networkStatusUiState.condition) {
                            NetworkCondition.NoInternet -> stringResource(Res.string.details_check_connection)
                            NetworkCondition.ServersUnreachable -> stringResource(Res.string.details_servers_unreachable)
                            else -> uiState.errorMessage.orEmpty()
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = {
                            NetworkStatusRepository.requestRefresh(force = true)
                            MetaDetailsRepository.load(type, id)
                        },
                    ) {
                        Text(stringResource(Res.string.action_retry))
                    }
                }
            }

            displayedMeta != null -> {
                val meta = displayedMeta
                val metaPreview = remember(meta) { meta.toMetaPreview() }
                val todayIsoDate = CurrentDateProvider.todayIsoDate()
                val libraryDisplaySettings by remember {
                    LibraryDisplaySettingsRepository.ensureLoaded()
                    LibraryDisplaySettingsRepository.uiState
                }.collectAsStateWithLifecycle()
                val serversUiState by remember {
                    ServerRepository.ensureLoaded()
                    ServerRepository.uiState
                }.collectAsStateWithLifecycle()
                val serverFavoritesState by ServerFavorites.state.collectAsStateWithLifecycle()
                // With a Jellyfin or Emby server connected, the Library button can stand for the server's favourites.
                val usesServerFavorites = remember(
                    libraryDisplaySettings.libraryButtonUsesServerFavorites,
                    serversUiState.revision,
                    meta.type,
                ) {
                    libraryDisplaySettings.libraryButtonUsesServerFavorites &&
                        ServerFavorites.supportsType(meta.type) &&
                        ServerFavorites.isAvailable()
                }
                LaunchedEffect(usesServerFavorites) {
                    if (usesServerFavorites) ServerFavorites.ensureFresh()
                }
                val isSavedInLibrary = remember(
                    libraryUiState.items,
                    libraryUiState.sections,
                    libraryUiState.sourceMode,
                    meta.id,
                    meta.type,
                ) {
                    LibraryRepository.isSaved(meta.id, meta.type)
                }
                val isServerFavorite = usesServerFavorites &&
                    ServerFavorites.isFavorite(meta.id, meta.type, serverFavoritesState)
                val isSaved = if (usesServerFavorites) isServerFavorite else isSavedInLibrary
                val isWatched = remember(watchedUiState.watchedKeys, fullyWatchedSeriesKeys, metaPreview) {
                    WatchingState.isPosterWatched(
                        watchedKeys = watchedUiState.watchedKeys,
                        item = metaPreview,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    )
                }
                val openLibraryListPicker = remember(meta) {
                    {
                        val libraryItem = meta.toLibraryItem(savedAtEpochMs = 0L)
                        pickerTabs = LibraryRepository.libraryListTabs(libraryItem)
                        pickerMembership = pickerTabs.associate { it.key to false }
                        pickerPending = true
                        pickerError = null
                        showLibraryListPicker = true
                        detailsScope.launch {
                            runCatching {
                                val snapshot = LibraryRepository.getMembershipSnapshot(libraryItem)
                                val tabs = LibraryRepository.libraryListTabs(libraryItem)
                                pickerTabs = tabs
                                pickerMembership = tabs.associate { tab ->
                                    tab.key to (snapshot[tab.key] == true)
                                }
                            }.onFailure { error ->
                                pickerError = error.message ?: getString(Res.string.trakt_lists_load_failed)
                            }
                            pickerPending = false
                        }
                        Unit
                    }
                }
                val toggleServerFavorite = remember(meta, isServerFavorite) {
                    {
                        detailsScope.launch {
                            val result = ServerFavorites.setFavorite(
                                id = meta.id,
                                type = meta.type,
                                favorite = !isServerFavorite,
                                name = meta.name,
                            )
                            val name = ServerFavorites.serverName() ?: getString(Res.string.servers_generic_name)
                            NuvioToastController.show(
                                when (result) {
                                    ServerFavoriteResult.ADDED -> getString(Res.string.servers_favorite_added, name)
                                    ServerFavoriteResult.REMOVED -> getString(Res.string.servers_favorite_removed, name)
                                    ServerFavoriteResult.NOT_FOUND -> getString(Res.string.servers_favorite_not_found)
                                    ServerFavoriteResult.FAILED,
                                    ServerFavoriteResult.UNAVAILABLE -> getString(Res.string.servers_favorite_failed)
                                },
                            )
                        }
                        Unit
                    }
                }
                val toggleLibrarySaved = remember(meta, trackingListsUpdateFailedMessage) {
                    {
                        detailsScope.launch {
                            toggleLibraryWithFeedback(
                                item = meta.toLibraryItem(savedAtEpochMs = 0L),
                                failureMessage = trackingListsUpdateFailedMessage,
                                onRemovalConfirmation = { pending -> pendingTrackingRemoval = pending },
                            )
                        }
                        Unit
                    }
                }
                val toggleSaved: () -> Unit = if (usesServerFavorites) toggleServerFavorite else toggleLibrarySaved
                val toggleWatched = remember(metaPreview) {
                    {
                        detailsScope.launch {
                            WatchingActions.togglePosterWatched(metaPreview)
                        }
                        Unit
                    }
                }
                val titleRatingTarget = remember(meta) { meta.userRatingTarget() }
                val titleUserRating = rememberUserRating(titleRatingTarget)
                val canRateTitle = rememberCanRate(titleRatingTarget)
                val titleRatingSubtitle = stringResource(
                    if (titleRatingTarget.scope == com.nuvio.app.features.tracking.TrackingRatingScope.MOVIE) {
                        Res.string.user_rating_rate_movie
                    } else {
                        Res.string.user_rating_rate_show
                    },
                )
                val openTitleRating: (() -> Unit)? = if (canRateTitle) {
                    {
                        userRatingSheetRequest = UserRatingSheetRequest(
                            target = titleRatingTarget,
                            title = meta.name,
                            subtitle = titleRatingSubtitle,
                        )
                    }
                } else {
                    null
                }
                LaunchedEffect(meta.id, meta.type, watchProgressUiState.hasLoadedRemoteProgress) {
                    if (meta.type.lowercase() in setOf("series", "show", "tv", "tvshow")) {
                        WatchProgressRepository.refreshEpisodeProgress(meta.id)
                    }
                }
                LaunchedEffect(
                    meta.id,
                    meta.type,
                    todayIsoDate,
                    watchedUiState.isLoaded,
                    watchProgressUiState.hasLoadedRemoteProgress,
                    watchedUiState.watchedKeys,
                    watchProgressUiState.entries,
                ) {
                    if (watchedUiState.isLoaded && watchProgressUiState.hasLoadedRemoteProgress) {
                        WatchingActions.reconcileSeriesWatchedState(
                            meta = meta,
                            todayIsoDate = todayIsoDate,
                        )
                    }
                }
                val movieProgress = progressByVideoId[meta.id]
                    ?.takeUnless { it.isCompleted }
                val cwPrefs by ContinueWatchingPreferencesRepository.uiState.collectAsStateWithLifecycle()
                val shuffleSettings = shuffleProfile.settings(meta.id, meta.type)
                val hasShuffleEpisodes = remember(meta.videos) {
                    meta.videos.any { (it.season ?: 0) > 0 && (it.episode ?: 0) > 0 }
                }
                val showShuffleButton = shuffleProfile.available &&
                    meta.type.lowercase() in setOf("series", "tv", "show", "tvshow") &&
                    (shuffleSettings.enabled || hasShuffleEpisodes)
                val saveShuffle = rememberShuffleSave(meta.id, shuffleProfileId, shuffleSettings)
                val onShuffleClick: (() -> Unit)? = if (showShuffleButton) {
                    {
                        if (shuffleSettings.enabled) saveShuffle(shuffleSettings.copy(enabled = false)) else showShuffle = true
                    }
                } else {
                    null
                }
                val seriesAction = remember(watchProgressUiState.entries, watchedUiState.items, meta, todayIsoDate, cwPrefs.upNextFromFurthestEpisode, watchedUiState.watchedKeys, shuffleSettings, shuffleVisit, shuffleProfileId) {
                    if (shuffleSettings.enabled) meta.shufflePrimaryAction(
                        profileId = shuffleProfileId,
                        settings = shuffleSettings,
                        entries = watchProgressUiState.entries,
                        watchedKeys = watchedUiState.watchedKeys,
                        visit = shuffleVisit,
                    ) else {
                        EpisodeShuffleRepository.shuffle.clearSelection(shuffleProfileId, meta.id, ShuffleSurface.DETAIL)
                        meta.seriesPrimaryAction(
                            entries = watchProgressUiState.entries,
                            watchedItems = watchedUiState.items,
                            todayIsoDate = todayIsoDate,
                            preferFurthestEpisode = cwPrefs.upNextFromFurthestEpisode,
                            watchedKeys = watchedUiState.watchedKeys,
                            allowRewatch = true,
                        )
                    }
                }
                val seriesActionVideo = remember(seriesAction, meta.id, meta.videos) {
                    val action = seriesAction ?: return@remember null
                    meta.videos.firstOrNull { video ->
                        if (action.seasonNumber != null && action.episodeNumber != null) {
                            video.season == action.seasonNumber &&
                                video.episode == action.episodeNumber
                        } else {
                            buildPlaybackVideoId(
                                parentMetaId = meta.id,
                                seasonNumber = video.season,
                                episodeNumber = video.episode,
                                fallbackVideoId = video.id,
                            ) == action.videoId || video.id == action.videoId
                        }
                    }
                }
                val seriesPauseDescription = remember(seriesActionVideo) {
                    seriesActionVideo?.overview
                }
                val seriesStreamVideoId = remember(seriesAction, seriesActionVideo) {
                    val action = seriesAction ?: return@remember null
                    seriesActionVideo?.id?.takeIf { it.isNotBlank() } ?: action.videoId
                }
                val hasEpisodes = meta.videos.any { it.season != null || it.episode != null }
                val hasProductionSection = remember(meta) {
                    meta.productionCompanies.isNotEmpty() || meta.networks.isNotEmpty()
                }
                val hasAdditionalInfoSection = remember(meta) {
                    meta.status != null ||
                        meta.releaseInfo != null ||
                        meta.runtime != null ||
                        meta.ageRating != null ||
                        meta.country != null ||
                        meta.language != null
                }
                val hasCollectionSection = remember(meta) {
                    meta.collectionName != null && meta.collectionItems.isNotEmpty()
                }
                val hasMoreLikeThisSection = remember(meta) {
                    meta.moreLikeThis.isNotEmpty()
                }
                val hasTrailersSection = remember(meta) {
                    meta.trailers.isNotEmpty()
                }
                val hasRatingMap = remember(meta) { hasEpisodes && meta.hasEpisodeRatingMap() }
                val uriHandler = LocalUriHandler.current
                val inAppTrailerPlaybackEnabled = AppFeaturePolicy.trailerPlaybackMode == TrailerPlaybackMode.IN_APP
                val trailerScope = rememberCoroutineScope()
                var selectedTrailer by remember(meta.id) { mutableStateOf<MetaTrailer?>(null) }
                var trailerPlaybackSource by remember(meta.id) { mutableStateOf<TrailerPlaybackSource?>(null) }
                var trailerLoading by remember(meta.id) { mutableStateOf(false) }
                var trailerErrorMessage by remember(meta.id) { mutableStateOf<String?>(null) }
                var trailerRequestToken by remember(meta.id) { mutableIntStateOf(0) }
                var isLeavingDetails by remember(meta.id) { mutableStateOf(false) }
                val heroTrailerCandidate = remember(meta.trailers) {
                    selectHeroTrailer(meta.trailers, AppFeaturePolicy.youTubeTrailerPlaybackEnabled)
                }
                val hasDirectTrailers = remember(meta.trailers) {
                    meta.trailers.any { it.isDirect }
                }
                val heroTrailerPlaybackEnabled = AppFeaturePolicy.heroTrailerPlaybackSupported &&
                    inAppTrailerPlaybackEnabled &&
                    metaScreenSettingsUiState.heroTrailerPlayback
                var heroTrailerPlaybackSource by remember(meta.id, heroTrailerCandidate?.id) { mutableStateOf<TrailerPlaybackSource?>(null) }
                var heroTrailerReady by remember(meta.id, heroTrailerCandidate?.id) { mutableStateOf(false) }
                var heroTrailerFinished by remember(meta.id, heroTrailerCandidate?.id) { mutableStateOf(false) }
                val heroTrailerMuted by HeroTrailerAudioState
                    .muted(HeroTrailerSurface.Details)
                    .collectAsStateWithLifecycle()
                val heroTrailerStartUnmuted = metaScreenSettingsUiState.heroTrailerStartUnmuted

                LaunchedEffect(heroTrailerStartUnmuted) {
                    HeroTrailerAudioState.applyStartMuted(
                        HeroTrailerSurface.Details,
                        !heroTrailerStartUnmuted,
                    )
                }
                val trailerAudible = selectedTrailer != null ||
                    (heroTrailerPlaybackSource != null && !heroTrailerFinished && !heroTrailerMuted)
                val themeMusic = rememberThemeMusic(
                    meta = meta,
                    enabled = metaScreenSettingsUiState.themeMusic,
                    ready = deferredMetaWorkAllowed,
                    trailerAudible = trailerAudible,
                )
                val heroTrailerStartDelaySeconds = metaScreenSettingsUiState.heroTrailerStartDelaySeconds
                LaunchedEffect(
                    heroTrailerPlaybackEnabled,
                    heroTrailerCandidate?.id,
                    heroTrailerCandidate?.key,
                    deferredMetaWorkAllowed,
                    heroTrailerStartDelaySeconds,
                ) {
                    heroTrailerPlaybackSource = null
                    heroTrailerReady = false
                    heroTrailerFinished = false
                    if (!deferredMetaWorkAllowed || !heroTrailerPlaybackEnabled || heroTrailerCandidate == null) {
                        return@LaunchedEffect
                    }
                    val resolvedSource = async {
                        runCatching {
                            heroTrailerCandidate.resolvePlaybackSource()
                        }.getOrNull()
                    }
                    if (heroTrailerStartDelaySeconds > 0) {
                        delay(heroTrailerStartDelaySeconds.toLong() * 1000L)
                    }
                    val source = resolvedSource.await()
                    if (heroTrailerStartUnmuted) themeMusic.awaitPlayedThrough()
                    if (source == null) {
                        heroTrailerFinished = true
                    } else {
                        heroTrailerPlaybackSource = source
                    }
                }
                val stopHeroTrailerForNavigation: () -> Unit = {
                    isLeavingDetails = true
                    themeMusic.stop()
                    heroTrailerReady = false
                    heroTrailerFinished = true
                }
                val onBackFromDetails: () -> Unit = {
                    stopHeroTrailerForNavigation()
                    onBack()
                }
                val resolveTrailer: (MetaTrailer) -> Unit = remember(meta.id, inAppTrailerPlaybackEnabled, uriHandler) {
                    { trailer ->
                        if (!trailer.playsInApp()) {
                            runCatching { uriHandler.openUri(trailer.youtubePlaybackUrl()) }
                        } else {
                            selectedTrailer = trailer
                            trailerPlaybackSource = null
                            trailerErrorMessage = null
                            trailerLoading = true
                            trailerRequestToken += 1
                            val currentRequestToken = trailerRequestToken
                            trailerScope.launch {
                                val resolvedSource = runCatching {
                                    trailer.resolvePlaybackSource()
                                }.getOrNull()
                                if (currentRequestToken != trailerRequestToken) {
                                    return@launch
                                }
                                trailerPlaybackSource = resolvedSource
                                trailerErrorMessage = if (resolvedSource == null) {
                                    getString(Res.string.trailer_no_playable_stream)
                                } else {
                                    null
                                }
                                trailerLoading = false
                            }
                        }
                    }
                }
                val primaryVideoId = seriesStreamVideoId ?: seriesAction?.videoId ?: meta.id
                val shufflePoolEmpty = shuffleSettings.enabled && seriesAction == null
                val isPrimaryPlayEnabled = shufflePoolEmpty || playbackAvailability.canPlay(
                    type = meta.type,
                    videoId = primaryVideoId,
                    parentMetaId = meta.id,
                    seasonNumber = seriesAction?.seasonNumber,
                    episodeNumber = seriesAction?.episodeNumber,
                )
                val playText = stringResource(Res.string.action_play)
                val resumeText = stringResource(Res.string.action_resume)
                val watchAgainText = stringResource(Res.string.action_watch_again)
                val isMovieWatched = remember(meta.id, meta.type, hasEpisodes, watchedUiState.watchedKeys) {
                    meta.type != "series" && !hasEpisodes && WatchedRepository.isWatched(
                        id = meta.id,
                        type = meta.type,
                    )
                }
                val chooseEpisodesText = stringResource(Res.string.shuffle_change_selection)
                val playButtonLabel = remember(movieProgress, isMovieWatched, seriesAction, meta.type, hasEpisodes, playText, resumeText, watchAgainText, shufflePoolEmpty, chooseEpisodesText) {
                    when {
                        shufflePoolEmpty -> chooseEpisodesText
                        (meta.type == "series" || hasEpisodes) && seriesAction != null ->
                            seriesAction.label
                        meta.type != "series" && !hasEpisodes && movieProgress != null ->
                            resumeText
                        isMovieWatched ->
                            watchAgainText
                        else -> playText
                    }
                }
                val playInfo = rememberDetailPlayInfo(
                    meta = meta,
                    seriesAction = seriesAction,
                    seriesActionVideo = seriesActionVideo,
                    movieProgress = movieProgress,
                    progressByVideoId = progressByVideoId,
                )
                val onPrimaryPlayClick: () -> Unit = {
                    stopHeroTrailerForNavigation()
                    when {
                        shufflePoolEmpty -> showShuffle = true
                        (meta.type == "series" || hasEpisodes) && seriesAction != null -> {
                            onPlay?.invoke(
                                meta.type,
                                seriesStreamVideoId ?: seriesAction.videoId,
                                meta.id,
                                meta.type,
                                meta.name,
                                meta.logo,
                                meta.poster,
                                meta.background,
                                seriesAction.seasonNumber,
                                seriesAction.episodeNumber,
                                seriesAction.episodeTitle,
                                seriesAction.episodeThumbnail,
                                seriesPauseDescription,
                                seriesAction.resumePositionMs,
                            )
                        }

                        else -> {
                            onPlay?.invoke(
                                meta.type,
                                meta.id,
                                meta.id,
                                meta.type,
                                meta.name,
                                meta.logo,
                                meta.poster,
                                meta.background,
                                null,
                                null,
                                null,
                                null,
                                meta.description,
                                movieProgress?.lastPositionMs,
                            )
                        }
                    }
                }
                fun runPlayAction(
                    handler: ((type: String, videoId: String, parentMetaId: String, parentMetaType: String, title: String, logo: String?, poster: String?, background: String?, seasonNumber: Int?, episodeNumber: Int?, episodeTitle: String?, episodeThumbnail: String?, pauseDescription: String?, resumePositionMs: Long?) -> Unit)?,
                    resumePositionMs: Long?,
                ) {
                    handler ?: return
                    stopHeroTrailerForNavigation()
                    if ((meta.type == "series" || hasEpisodes) && seriesAction != null) {
                        handler(
                            meta.type,
                            seriesStreamVideoId ?: seriesAction.videoId,
                            meta.id,
                            meta.type,
                            meta.name,
                            meta.logo,
                            meta.poster,
                            meta.background,
                            seriesAction.seasonNumber,
                            seriesAction.episodeNumber,
                            seriesAction.episodeTitle,
                            seriesAction.episodeThumbnail,
                            seriesPauseDescription,
                            resumePositionMs,
                        )
                    } else {
                        handler(
                            meta.type,
                            meta.id,
                            meta.id,
                            meta.type,
                            meta.name,
                            meta.logo,
                            meta.poster,
                            meta.background,
                            null,
                            null,
                            null,
                            null,
                            meta.description,
                            resumePositionMs,
                        )
                    }
                }

                val activeResumePositionMs = if ((meta.type == "series" || hasEpisodes) && seriesAction != null) {
                    seriesAction.resumePositionMs
                } else {
                    movieProgress?.lastPositionMs
                }
                val onPlayFromStartClick: (() -> Unit)? = onPlayFromStart
                    ?.takeIf { (activeResumePositionMs ?: 0L) > 0L }
                    ?.let { handler -> { runPlayAction(handler, 0L) } }
                val onPlayExternallyClick: (() -> Unit)? = onPlayExternally
                    ?.let { handler -> { runPlayAction(handler, activeResumePositionMs) } }

                val showDownloadButton by remember {
                    DownloadsSettingsRepository.ensureLoaded()
                    DownloadsSettingsRepository.showDownloadButton
                }.collectAsStateWithLifecycle()
                val downloadHandler = onDownload
                val onDownloadClick: (() -> Unit)? = if (showDownloadButton && downloadHandler != null) {
                    {
                        stopHeroTrailerForNavigation()
                        if ((meta.type == "series" || hasEpisodes) && seriesAction != null) {
                            downloadHandler(
                                meta.type,
                                seriesStreamVideoId ?: seriesAction.videoId,
                                meta.id,
                                meta.type,
                                meta.name,
                                meta.logo,
                                meta.poster,
                                meta.background,
                                seriesAction.seasonNumber,
                                seriesAction.episodeNumber,
                                seriesAction.episodeTitle,
                                seriesAction.episodeThumbnail,
                                seriesPauseDescription,
                                null,
                            )
                        } else {
                            downloadHandler(
                                meta.type,
                                meta.id,
                                meta.id,
                                meta.type,
                                meta.name,
                                meta.logo,
                                meta.poster,
                                meta.background,
                                null,
                                null,
                                null,
                                null,
                                meta.description,
                                null,
                            )
                        }
                    }
                } else {
                    null
                }
                val manualPlayHandler = onPlayManually
                val showManualPlayOption = manualPlayHandler != null && StreamAutoPlayPolicy.isEffectivelyEnabled(playerSettingsUiState)
                val onPrimaryPlayLongClick: (() -> Unit)? = manualPlayHandler
                    ?.takeIf { !shufflePoolEmpty && showManualPlayOption && playbackAvailability.canStream(meta.type, primaryVideoId, meta.id, seriesAction?.seasonNumber, seriesAction?.episodeNumber) }
                    ?.let { manualPlay ->
                        {
                            stopHeroTrailerForNavigation()
                            when {
                                (meta.type == "series" || hasEpisodes) && seriesAction != null -> {
                                    manualPlay(
                                        meta.type,
                                        seriesStreamVideoId ?: seriesAction.videoId,
                                        meta.id,
                                        meta.type,
                                        meta.name,
                                        meta.logo,
                                        meta.poster,
                                        meta.background,
                                        seriesAction.seasonNumber,
                                        seriesAction.episodeNumber,
                                        seriesAction.episodeTitle,
                                        seriesAction.episodeThumbnail,
                                        seriesPauseDescription,
                                        seriesAction.resumePositionMs,
                                    )
                                }

                                else -> {
                                    manualPlay(
                                        meta.type,
                                        meta.id,
                                        meta.id,
                                        meta.type,
                                        meta.name,
                                        meta.logo,
                                        meta.poster,
                                        meta.background,
                                        null,
                                        null,
                                        null,
                                        null,
                                        meta.description,
                                        movieProgress?.lastPositionMs,
                                    )
                                }
                            }
                        }
                    }
                val onEpisodePlayClick: (MetaVideo) -> Unit = { video ->
                    val season = video.season
                    val episode = video.episode
                    val playbackVideoId = buildPlaybackVideoId(
                        parentMetaId = meta.id,
                        seasonNumber = season,
                        episodeNumber = episode,
                        fallbackVideoId = video.id,
                    )
                    val streamVideoId = video.id.takeIf { it.isNotBlank() } ?: playbackVideoId
                    val savedProgress = watchProgressUiState.progressForVideo(
                        videoId = streamVideoId,
                        parentMetaId = meta.id,
                        seasonNumber = season,
                        episodeNumber = episode,
                    )
                        ?.takeUnless { it.isCompleted }
                    stopHeroTrailerForNavigation()
                    onPlay?.invoke(
                        meta.type,
                        streamVideoId,
                        meta.id,
                        meta.type,
                        meta.name,
                        meta.logo,
                        meta.poster,
                        meta.background,
                        season,
                        episode,
                        video.title,
                        video.thumbnail,
                        video.overview,
                        savedProgress?.lastPositionMs,
                    )
                }
                val onEpisodeManualPlayClick: (MetaVideo) -> Unit = { video ->
                    val season = video.season
                    val episode = video.episode
                    val playbackVideoId = buildPlaybackVideoId(
                        parentMetaId = meta.id,
                        seasonNumber = season,
                        episodeNumber = episode,
                        fallbackVideoId = video.id,
                    )
                    val streamVideoId = video.id.takeIf { it.isNotBlank() } ?: playbackVideoId
                    val savedProgress = watchProgressUiState.progressForVideo(
                        videoId = streamVideoId,
                        parentMetaId = meta.id,
                        seasonNumber = season,
                        episodeNumber = episode,
                    )
                        ?.takeUnless { it.isCompleted }
                    stopHeroTrailerForNavigation()
                    onPlayManually?.invoke(
                        meta.type,
                        streamVideoId,
                        meta.id,
                        meta.type,
                        meta.name,
                        meta.logo,
                        meta.poster,
                        meta.background,
                        season,
                        episode,
                        video.title,
                        video.thumbnail,
                        video.overview,
                        savedProgress?.lastPositionMs,
                    )
                }
                if (showShuffle && showShuffleButton) {
                    EpisodeShuffleSheet(
                        meta = meta,
                        settings = shuffleSettings,
                        onSave = saveShuffle,
                        watchedKeys = watchedUiState.watchedKeys,
                        progressEntries = watchProgressUiState.entries,
                        blurUnwatchedEpisodes = metaScreenSettingsUiState.blurUnwatchedEpisodes,
                        onDismiss = { showShuffle = false },
                        onPlay = onEpisodePlayClick,
                        onPlayManually = onEpisodeManualPlayClick.takeIf { showManualPlayOption },
                        onStartFromBeginning = { video ->
                            onPlay?.invoke(meta.type, video.id, meta.id, meta.type, meta.name, meta.logo,
                                meta.poster, meta.background, video.season, video.episode, video.title,
                                video.thumbnail, video.overview, 0L)
                        },
                    )
                }
                val listState = rememberLookAheadLazyListState()
                val episodeNavigator = rememberEpisodeNavigatorState(meta.id)
                val heroStretchState = rememberHeroStretchState(listState)
                DisposableEffect(cinemaCard, listState) {
                    cinemaCard?.attach(listState)
                    onDispose { cinemaCard?.detach(listState) }
                }
                val density = LocalDensity.current
                val safeAreaTopPx = with(density) {
                    WindowInsets.statusBars
                        .asPaddingValues()
                        .calculateTopPadding()
                        .toPx()
                }
                val heroHeightPx = remember(meta.id) { mutableIntStateOf(0) }
                // The play bar is an item of its own between the hero and the sections, on phones.
                val playBarHeightPx = remember(meta.id) { mutableIntStateOf(0) }
                // The content of a card only starts to scroll once the card fills the screen.
                val cardExpandDistance = with(density) { (cinemaCard?.expandDistance ?: 0).toDp() }
                val detailScrollOffsetPx = remember(listState, heroHeightPx, cinemaCard) {
                    {
                        if (listState.firstVisibleItemIndex == 0) {
                            (listState.firstVisibleItemScrollOffset - (cinemaCard?.expandDistance ?: 0))
                                .coerceAtLeast(0)
                                .toFloat()
                        } else {
                            val playBarAbove = if (listState.firstVisibleItemIndex > 1) playBarHeightPx.intValue else 0
                            (heroHeightPx.intValue + playBarAbove + listState.firstVisibleItemScrollOffset).toFloat()
                        }
                    }
                }
                val heroScrollOffset = remember(detailScrollOffsetPx) {
                    { detailScrollOffsetPx().toInt() }
                }
                val heroArtworkOverlapPx = with(density) { HeroArtworkOverlap.toPx() }
                // Its picture reaches below the hero, into the two items after it, and is gone with those.
                val heroArtworkScrollPx = remember(detailScrollOffsetPx, heroArtworkOverlapPx) {
                    {
                        if (listState.firstVisibleItemIndex <= 2) {
                            detailScrollOffsetPx()
                        } else {
                            heroHeightPx.intValue + heroArtworkOverlapPx
                        }
                    }
                }
                val heroArtworkVisible = remember(heroArtworkScrollPx) {
                    derivedStateOf {
                        heroHeightPx.intValue == 0 ||
                            heroArtworkScrollPx() < heroHeightPx.intValue + heroArtworkOverlapPx
                    }
                }
                val isHeroCollapsed = remember(listState, heroHeightPx, safeAreaTopPx) {
                    derivedStateOf {
                        val measuredHeroHeightPx = heroHeightPx.intValue
                        val thresholdPx = (measuredHeroHeightPx - safeAreaTopPx).coerceAtLeast(0f)
                        measuredHeroHeightPx > 0 &&
                            (listState.firstVisibleItemIndex > 0 || detailScrollOffsetPx() > thresholdPx)
                    }
                }
                val heroTrailerSourceUrl = heroTrailerPlaybackSource
                    ?.videoUrl
                    ?.takeIf { it.isNotBlank() && heroTrailerPlaybackEnabled && !heroTrailerFinished && !isLeavingDetails }
                val heroTrailerSourceAudioUrl = heroTrailerPlaybackSource
                    ?.audioUrl
                    ?.takeIf { heroTrailerSourceUrl != null && it.isNotBlank() }

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val colorScheme = MaterialTheme.colorScheme
                    val screenHeight = maxHeight - overscanBottom
                    val useTabletLayout = minOf(maxWidth, screenHeight) >= 600.dp
                    val isTablet = useTabletLayout || maxWidth >= 720.dp
                    val tabletViewportHeight = screenHeight
                    val isTabletLandscape = maxWidth > screenHeight
                    val contentHorizontalPadding = if (isTablet) 32.dp else 18.dp
                    // A phone's panels have padding of their own, so they come closer to the edges.
                    val panelMargin = if (isTablet) contentHorizontalPadding else 12.dp
                    val contentMaxWidth = detailTabletContentMaxWidth(maxWidth, isTablet)
                    val backdropUrl = meta.background ?: meta.poster
                    val backgroundMode = metaScreenSettingsUiState.backgroundMode
                    val cinematicBackground = backgroundMode == MetaScreenBackgroundMode.Cinematic &&
                        !backdropUrl.isNullOrBlank()
                    val pageArtwork = rememberPageArtwork(
                        url = backdropUrl.takeIf { cinematicBackground },
                        enabled = deferredMetaWorkAllowed,
                    )
                    // The streams page opens with it when Play is pressed.
                    ArtworkBackdropWarmUp(backdropUrl, enabled = deferredMetaWorkAllowed)
                    val pageScene = rememberPageScene(
                        url = backdropUrl.takeIf { cinematicBackground },
                        enabled = deferredMetaWorkAllowed,
                    )
                    val dominantColorEnabled = backgroundMode == MetaScreenBackgroundMode.DominantColor &&
                        !backdropUrl.isNullOrBlank()
                    val extractedDominantColor = rememberArtworkDominantColor(
                        url = backdropUrl,
                        enabled = dominantColorEnabled,
                    )
                    val dominantBackdropTargetColor = if (dominantColorEnabled && extractedDominantColor != null) {
                        dominantBackdropBlendColor(extractedDominantColor, colorScheme.background)
                    } else {
                        colorScheme.background
                    }
                    // Read only where it is drawn: the whole page would be composed for each frame of it.
                    val dominantBackdropColor = animateColorAsState(
                        targetValue = dominantBackdropTargetColor,
                        animationSpec = NuvioMotion.emphasized(),
                        label = "detail_dominant_backdrop_color",
                    )
                    val heroGradientColor: () -> Color? = remember(dominantBackdropColor, dominantColorEnabled) {
                        { dominantBackdropColor.value.takeIf { dominantColorEnabled } }
                    }
                    val heroTrailerPlayWhenReady = {
                        heroTrailerSourceUrl != null &&
                            selectedTrailer == null &&
                            !isLeavingDetails &&
                            !isHeroCollapsed.value
                    }
                    var heroBackdropPainter by remember(backdropUrl) { mutableStateOf<Painter?>(null) }
                    val onBackdropLoaded: (Painter, ImageBitmap?) -> Unit = { painter, _ ->
                        heroBackdropPainter = painter
                        cardHeroLoaded = true
                    }
                    val onHeroTrailerReady: () -> Unit = {
                        if (!heroTrailerFinished) {
                            heroTrailerReady = true
                        }
                    }
                    val onHeroTrailerFinished: () -> Unit = {
                        heroTrailerReady = false
                        heroTrailerFinished = true
                    }
                    val isSectionEnabled = { key: MetaScreenSectionKey ->
                        metaScreenSettingsUiState.items.any { it.key == key && it.enabled }
                    }

                    // What the hero, or the play bar below it, shows already.
                    val ownPlaceSectionKeys = if (useTabletLayout) tabletHeroSectionKeys else phonePlayBarSectionKeys
                    val pageSettings = metaScreenSettingsUiState.copy(
                        items = metaScreenSettingsUiState.items.filterNot { it.key in ownPlaceSectionKeys },
                    )
                    val sectionHasContent = { key: MetaScreenSectionKey ->
                        when (key) {
                            MetaScreenSectionKey.ACTIONS,
                            MetaScreenSectionKey.OVERVIEW,
                            -> true
                            MetaScreenSectionKey.PRODUCTION -> hasProductionSection
                            MetaScreenSectionKey.CAST -> meta.cast.isNotEmpty() || meta.crew.isNotEmpty()
                            MetaScreenSectionKey.COMMENTS -> shouldShowComments &&
                                (isCommentsLoading || comments.isNotEmpty() || !commentsError.isNullOrBlank())
                            MetaScreenSectionKey.TRAILERS -> hasTrailersSection
                            MetaScreenSectionKey.EPISODES -> hasEpisodes
                            MetaScreenSectionKey.RATING_MAP ->
                                hasRatingMap && metaScreenSettingsUiState.episodeRatingsVisibility.showRatings
                            MetaScreenSectionKey.DETAILS -> hasAdditionalInfoSection
                            MetaScreenSectionKey.COLLECTION -> !hasEpisodes && hasCollectionSection
                            MetaScreenSectionKey.MORE_LIKE_THIS -> hasMoreLikeThisSection
                        }
                    }
                    val pageBlocks = detailPageBlocks(pageSettings, hasContent = sectionHasContent)
                    val overallRatings = overallRatings(
                        meta = meta,
                        showOverallRatings = metaScreenSettingsUiState.showOverallRatings,
                        isMdbListActive = mdbListSettings.isActive,
                    )
                    val arrangeableBlocks = rememberUpdatedState(
                        detailPageBlocks(pageSettings, includeDisabled = true, hasContent = sectionHasContent),
                    )
                    val arrangePage: (() -> Unit)? = remember(cinemaCard) {
                        {
                            // A page still shown as a card is moved by the same touches that would hold a panel.
                            if (cinemaCard == null || cinemaCard.isFullScreen) arrangedBlocks = arrangeableBlocks.value
                        }
                    }.takeIf { arrangeableBlocks.value.isNotEmpty() }
                    val isRatingMapEpisodeWatched = remember(meta, watchedUiState.watchedKeys, progressByVideoId) {
                        { episode: MetaVideo ->
                            isEpisodeWatchedForActions(
                                meta = meta,
                                episode = episode,
                                watchedKeys = watchedUiState.watchedKeys,
                                progressByVideoId = progressByVideoId,
                            )
                        }
                    }

                    val cinematicGlassEnabled = backgroundMode.usesBackdropBackground
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .then(
                                    if (cinemaCard != null) {
                                        // Fades in together with its background, to cover the stand-in.
                                        Modifier
                                            .graphicsLayer { alpha = cardReveal.value }
                                            .background(colorScheme.background)
                                    } else {
                                        // Already revealed with the placeholder it replaces, so it doesn't fade in again.
                                        Modifier.detailsContentReveal(
                                            metaScreenSettingsUiState.posterTransitionEnabled && !listedPlaceholderShown,
                                        )
                                    },
                                ),
                        ) {
                            DetailPageTheme(
                                posterUrl = meta.poster,
                                artworkUrl = backdropUrl,
                                // Not while the page is still being opened, which a new colour would interrupt.
                                sampleArtwork = deferredMetaWorkAllowed,
                                onAccentChange = { pageAccent = it },
                                glassBackdrop = if (cinematicGlassEnabled) frostBackdrop else null,
                                titleLinks = rememberDetailTitleLinks(meta),
                                onHoldItem = { heldItem = it },
                                onHoldPanel = arrangePage,
                            ) {
                                if (cinematicGlassEnabled) {
                                    PageFrostSource(
                                        backdrop = frostBackdrop,
                                        artwork = pageArtwork,
                                        background = { heroGradientColor() ?: colorScheme.background },
                                    )
                                }
                                if (useTabletLayout) {
                                    Box(modifier = Modifier.fillMaxSize().nuvioBackdropSource(heroGlassBackdrop)) {
                                        TabletDetailBackdrop(
                                            meta = meta,
                                            cinematic = cinematicBackground,
                                            backdropImage = pageScene,
                                            scrollOffsetPx = detailScrollOffsetPx,
                                            heroHeightPx = { heroHeightPx.intValue },
                                            heroTrailerSourceUrl = heroTrailerSourceUrl,
                                            heroTrailerSourceAudioUrl = heroTrailerSourceAudioUrl,
                                            heroTrailerReady = heroTrailerReady,
                                            heroTrailerPlayWhenReady = heroTrailerPlayWhenReady,
                                            heroTrailerMuted = heroTrailerMuted,
                                            heroGradientColor = heroGradientColor,
                                            onBackdropLoaded = onBackdropLoaded,
                                            onHeroTrailerReady = onHeroTrailerReady,
                                            onHeroTrailerFinished = onHeroTrailerFinished,
                                        )
                                    }
                                } else when (backgroundMode) {
                                    MetaScreenBackgroundMode.Normal -> Unit
                                    MetaScreenBackgroundMode.Cinematic -> if (cinematicBackground) {
                                        Box(modifier = Modifier.fillMaxSize().nuvioBackdropSource(heroGlassBackdrop)) {
                                            DetailArtworkBackdrop(image = pageScene, measured = pageArtwork)
                                            DetailHeroArtwork(
                                                meta = meta,
                                                isTablet = isTablet,
                                                scrollOffsetPx = heroArtworkScrollPx,
                                                stretchPx = { heroStretchState.stretchPx },
                                                heroTrailerSourceUrl = heroTrailerSourceUrl,
                                                heroTrailerSourceAudioUrl = heroTrailerSourceAudioUrl,
                                                heroTrailerReady = heroTrailerReady,
                                                heroTrailerPlayWhenReady = heroTrailerPlayWhenReady,
                                                heroTrailerMuted = heroTrailerMuted,
                                                onBackdropLoaded = onBackdropLoaded,
                                                onHeroTrailerReady = onHeroTrailerReady,
                                                onHeroTrailerEnded = onHeroTrailerFinished,
                                                onHeroTrailerError = onHeroTrailerFinished,
                                                // Behind an overlay it rests, as that would have to blur all of the page anew for it.
                                                visible = { heroArtworkVisible.value && !overlayOpen },
                                            )
                                        }
                                    }
                                    MetaScreenBackgroundMode.DominantColor -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .drawBehind { drawRect(dominantBackdropColor.value) },
                                        )
                                    }
                                }
                                val glide = rememberGlideFlingBehavior()
                                LazyColumn(
                                    flingBehavior = glide,
                                    state = listState,
                                    modifier = Modifier
                                        .then(if (cinemaCard != null) Modifier.cinemaCardList(cinemaCard, listState) else Modifier)
                                        .fillMaxSize()
                                        .then(
                                            // Pulling a card down at its top moves the card, not the hero.
                                            if (cinemaCard == null) {
                                                Modifier.nestedScroll(heroStretchState.nestedScrollConnection)
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .zIndex(1f)
                                        .releaseGlideOnTouch(glide) {
                                            // Half open, a held card must not settle on its own under the finger.
                                            cinemaCard == null || cinemaCard.isFullScreen
                                        },
                                ) {
                                    item(key = "detail-hero") {
                                        // Scrolled through while the card grows, above the hero in the same item.
                                        if (cinemaCard != null) Spacer(modifier = Modifier.height(cardExpandDistance))
                                        if (useTabletLayout) {
                                            TabletDetailHero(
                                                meta = meta,
                                                showOverview = isSectionEnabled(MetaScreenSectionKey.OVERVIEW),
                                                ratings = overallRatings,
                                                horizontalPadding = contentHorizontalPadding,
                                                viewportHeight = tabletViewportHeight,
                                                heroTrailerSourceUrl = heroTrailerSourceUrl,
                                                heroTrailerReady = heroTrailerReady,
                                                heroTrailerMuted = heroTrailerMuted,
                                                onHeroTrailerMuteToggle = { HeroTrailerAudioState.toggleMuted(HeroTrailerSurface.Details) },
                                                onHeightChanged = { heroHeightPx.intValue = it },
                                                actions = if (isSectionEnabled(MetaScreenSectionKey.ACTIONS)) {
                                                    {
                                                        TabletDetailHeroActions(
                                                            playLabel = playButtonLabel,
                                                            playEnabled = isPrimaryPlayEnabled,
                                                            isSaved = isSaved,
                                                            isWatched = isWatched,
                                                            shuffleEnabled = shuffleSettings.enabled,
                                                            landscape = isTabletLandscape,
                                                            onPlayClick = onPrimaryPlayClick,
                                                            onPlayLongClick = if (showManualPlayOption) onPrimaryPlayLongClick else null,
                                                            onShuffleClick = onShuffleClick,
                                                            onWatchedClick = toggleWatched,
                                                            onSaveClick = toggleSaved,
                                                            onSaveLongClick = openLibraryListPicker.takeUnless { usesServerFavorites },
                                                            ratings = overallRatings,
                                                            onDownloadClick = onDownloadClick,
                                                            onPlayFromStartClick = onPlayFromStartClick,
                                                            onPlayExternallyClick = onPlayExternallyClick,
                                                            userRating = titleUserRating,
                                                            onRateClick = openTitleRating,
                                                        )
                                                    }
                                                } else {
                                                    null
                                                },
                                            )
                                        } else {
                                            DetailHero(
                                                meta = meta,
                                                isTablet = isTablet,
                                                contentMaxWidth = contentMaxWidth,
                                                scrollOffset = heroScrollOffset,
                                                stretchPx = { heroStretchState.stretchPx },
                                                onHeightChanged = { heroHeightPx.intValue = it },
                                                heroTrailerSourceUrl = heroTrailerSourceUrl,
                                                heroTrailerSourceAudioUrl = heroTrailerSourceAudioUrl,
                                                heroTrailerReady = heroTrailerReady,
                                                heroTrailerPlayWhenReady = heroTrailerPlayWhenReady,
                                                heroTrailerMuted = heroTrailerMuted,
                                                heroGradientColor = heroGradientColor,
                                                cinematicBackground = cinematicBackground,
                                                showGenres = !isSectionEnabled(MetaScreenSectionKey.OVERVIEW),
                                                onBackdropLoaded = onBackdropLoaded,
                                                onHeroTrailerMuteToggle = { HeroTrailerAudioState.toggleMuted(HeroTrailerSurface.Details) },
                                                onHeroTrailerReady = onHeroTrailerReady,
                                                onHeroTrailerEnded = onHeroTrailerFinished,
                                                onHeroTrailerError = onHeroTrailerFinished,
                                            )
                                        }
                                    }

                                    // Always the first thing on the page, whatever order the sections are in.
                                    if (!useTabletLayout) {
                                        item(key = "detail-play") {
                                            Box(modifier = Modifier.onSizeChanged { playBarHeightPx.intValue = it.height }) {
                                                DetailSectionContainer(
                                                    horizontalPadding = panelMargin,
                                                    contentMaxWidth = if (isTablet) contentMaxWidth else Dp.Unspecified,
                                                    panel = false,
                                                ) {
                                                    DetailPlayBar(
                                                        playLabel = playButtonLabel,
                                                        playEnabled = isPrimaryPlayEnabled,
                                                        playInfo = playInfo,
                                                        titleId = meta.id,
                                                        artwork = PlayArtSource(
                                                            still = seriesActionVideo?.thumbnail,
                                                            backdrop = backdropUrl,
                                                            stillHidden = metaScreenSettingsUiState.blurUnwatchedEpisodes &&
                                                                seriesActionVideo != null &&
                                                                !isRatingMapEpisodeWatched(seriesActionVideo),
                                                        ),
                                                        artworkEnabled = deferredMetaWorkAllowed,
                                                        // Else they are in the overview.
                                                        ratings = if (isSectionEnabled(MetaScreenSectionKey.OVERVIEW)) {
                                                            emptyList()
                                                        } else {
                                                            overallRatings
                                                        },
                                                        onPlayClick = onPrimaryPlayClick,
                                                        onPlayLongClick = if (showManualPlayOption) onPrimaryPlayLongClick else null,
                                                        actionsShown = isSectionEnabled(MetaScreenSectionKey.ACTIONS),
                                                        isSaved = isSaved,
                                                        isWatched = isWatched,
                                                        shuffleEnabled = shuffleSettings.enabled,
                                                        onShuffleClick = onShuffleClick,
                                                        onWatchedClick = toggleWatched,
                                                        onSaveClick = toggleSaved,
                                                        onSaveLongClick = openLibraryListPicker.takeUnless { usesServerFavorites },
                                                        onDownloadClick = onDownloadClick,
                                                        onPlayFromStartClick = onPlayFromStartClick,
                                                        onPlayExternallyClick = onPlayExternallyClick,
                                                        userRating = titleUserRating,
                                                        onRateClick = openTitleRating,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    configuredMetaSectionItems(
                                        build = pageBuild,
                                        settings = pageSettings,
                                        blocks = pageBlocks,
                                        isRatingMapEpisodeWatched = isRatingMapEpisodeWatched,
                                        meta = meta,
                                        ratings = overallRatings,
                                        isTablet = isTablet,
                                        contentHorizontalPadding = panelMargin,
                                        contentMaxWidth = if (isTablet && !useTabletLayout) contentMaxWidth else Dp.Unspecified,
                                        preferredEpisodeSeasonNumber = initialSeasonNumber ?: seriesAction?.seasonNumber,
                                        preferredEpisodeNumber = initialEpisodeNumber ?: seriesAction?.episodeNumber,
                                        comments = comments,
                                        isCommentsLoading = isCommentsLoading,
                                        isCommentsLoadingMore = isCommentsLoadingMore,
                                        commentsCurrentPage = commentsCurrentPage,
                                        commentsPageCount = commentsPageCount,
                                        commentsError = commentsError,
                                        onRetryComments = {
                                            detailsScope.launch {
                                                isCommentsLoading = true
                                                commentsError = null
                                                try {
                                                    val result = TraktCommentsRepository.getCommentsPage(meta, page = 1, forceRefresh = true)
                                                    comments = result.items
                                                    commentsCurrentPage = result.currentPage
                                                    commentsPageCount = result.pageCount
                                                } catch (e: Exception) {
                                                    commentsError = e.message ?: getString(Res.string.details_comments_load_failed)
                                                }
                                                isCommentsLoading = false
                                            }
                                        },
                                        onLoadMoreComments = {
                                            detailsScope.launch {
                                                isCommentsLoadingMore = true
                                                try {
                                                    val nextPage = commentsCurrentPage + 1
                                                    val result = TraktCommentsRepository.getCommentsPage(meta, page = nextPage)
                                                    val existingIds = comments.map { it.id }.toSet()
                                                    val newComments = result.items.filter { it.id !in existingIds }
                                                    comments = comments + newComments
                                                    commentsCurrentPage = result.currentPage
                                                    commentsPageCount = result.pageCount
                                                } catch (_: Exception) { }
                                                isCommentsLoadingMore = false
                                            }
                                        },
                                        onCommentClick = { review -> selectedComment = review },
                                        onTrailerClick = resolveTrailer,
                                        progressByVideoId = progressByVideoId,
                                        watchedKeys = watchedUiState.watchedKeys,
                                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                                        blurUnwatchedEpisodes = metaScreenSettingsUiState.blurUnwatchedEpisodes,
                                        onEpisodeClick = onEpisodePlayClick,
                                        onEpisodeLongPress = { video ->
                                            selectedEpisodeZoomAnchor = PosterZoomAnchorHolder.consume()
                                            selectedEpisodeForActions = video
                                        },
                                        onSeasonLongPress = { season ->
                                            selectedSeasonZoomAnchor = PosterZoomAnchorHolder.consume()
                                            selectedSeasonForActions = season
                                        },
                                        onOpenMeta = onOpenMeta,
                                        onOpenMoreLikeThis = onOpenMoreLikeThis,
                                        onPosterLongClick = onPosterLongClick,
                                        onCastClick = onCastClick,
                                        onCompanyClick = onCompanyClick,
                                        sharedTransitionScope = sharedTransitionScope,
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        episodeNavigator = episodeNavigator,
                                        listState = listState,
                                        leadingItemCount = if (useTabletLayout) 1 else 2,
                                    )

                                    arrangePage?.let { arrange ->
                                        item(key = "detail-arrange") {
                                            Box(
                                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                DetailArrangeButton(onClick = arrange)
                                            }
                                        }
                                    }

                                    item(key = "detail-bottom-spacer") {
                                        Spacer(modifier = Modifier.height(nuvioSafeBottomPadding(32.dp) + overscanBottom + cardExpandDistance))
                                    }
                                }

                                if (!useTabletLayout && backgroundMode.usesBackdropBackground && heroHeightPx.intValue > 0) {
                                    val heroEdgePx = heroHeightPx.intValue + if (cinematicBackground) heroArtworkOverlapPx else 0f
                                    val blendFadeInPx = heroHeightPx.intValue * DETAIL_HERO_BLEND_FADE_IN_FRACTION
                                    val blendFadeOutPx = with(density) { DETAIL_HERO_BLEND_FADE_OUT.toPx() }
                                    val blendBandHeight = with(density) { (blendFadeInPx + blendFadeOutPx).toDp() }
                                    // Over blurred artwork the hero dissolves by itself, but not a trailer on iOS,
                                    // whose hard edge still needs the band.
                                    val blendAlpha = animateFloatAsState(
                                        targetValue = if (cinematicBackground && !(isIos && heroTrailerReady)) 0f else 1f,
                                        animationSpec = NuvioMotion.standard(),
                                        label = "detail_hero_blend_alpha",
                                    )
                                    Box(
                                        modifier = Modifier
                                            .zIndex(0.5f)
                                            .fillMaxWidth()
                                            .height(blendBandHeight)
                                            .graphicsLayer {
                                                alpha = blendAlpha.value
                                                translationY = heroEdgePx -
                                                    blendFadeInPx -
                                                    heroArtworkScrollPx()
                                            }
                                            .drawWithCache {
                                                val blendBrush = detailHeroBlendBrush(
                                                    color = heroGradientColor() ?: colorScheme.background,
                                                    peakFraction = blendFadeInPx / (blendFadeInPx + blendFadeOutPx),
                                                )
                                                onDrawBehind { drawRect(blendBrush) }
                                            },
                                    )
                                }
                            }
                        }

                        DetailHeaderOverlay(
                            meta = meta,
                            isSaved = isSaved,
                            isHeroCollapsed = isHeroCollapsed,
                            backgroundColor = heroGradientColor,
                            headerBackground = null,
                            onBack = onBackFromDetails,
                            onToggleSaved = toggleSaved,
                            glassBackdrop = frostBackdrop.takeIf { cinematicGlassEnabled && it.isReady },
                            heroGlassBackdrop = heroGlassBackdrop,
                            cinemaCard = cinemaCard,
                        )

                        selectedEpisodeForActions
                            ?.takeIf { selectedEpisodeZoomAnchor == null }
                            ?.let { selectedEpisode ->
                            val isSelectedEpisodeWatched = remember(meta, selectedEpisode, watchedUiState.watchedKeys, progressByVideoId) {
                                isEpisodeWatchedForActions(
                                    meta = meta,
                                    episode = selectedEpisode,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    progressByVideoId = progressByVideoId,
                                )
                            }
                            val previousEpisodes = remember(meta, selectedEpisode, todayIsoDate) {
                                meta.previousReleasedEpisodesBefore(
                                    target = selectedEpisode,
                                    todayIsoDate = todayIsoDate,
                                )
                            }
                            val seasonEpisodes = remember(meta, selectedEpisode, todayIsoDate) {
                                meta.releasedEpisodesForSeason(
                                    seasonNumber = selectedEpisode.season,
                                    todayIsoDate = todayIsoDate,
                                )
                            }
                            val arePreviousEpisodesWatched = remember(previousEpisodes, watchedUiState.watchedKeys, progressByVideoId) {
                                areEpisodesWatchedForActions(
                                    meta = meta,
                                    episodes = previousEpisodes,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    progressByVideoId = progressByVideoId,
                                )
                            }
                            val isSeasonWatched = remember(seasonEpisodes, watchedUiState.watchedKeys, progressByVideoId) {
                                areEpisodesWatchedForActions(
                                    meta = meta,
                                    episodes = seasonEpisodes,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    progressByVideoId = progressByVideoId,
                                )
                            }
                            val episodeRatingTarget = remember(meta, selectedEpisode) {
                                meta.episodeUserRatingTarget(selectedEpisode)
                            }
                            val canRateEpisode = rememberCanRate(episodeRatingTarget)
                            val episodeUserRating = rememberUserRating(episodeRatingTarget)
                            EpisodeWatchedActionSheet(
                                episode = selectedEpisode,
                                seasonLabel = selectedEpisode.season?.let {
                                    stringResource(Res.string.episodes_season, it)
                                } ?: stringResource(Res.string.episodes_specials),
                                isEpisodeWatched = isSelectedEpisodeWatched,
                                canMarkPreviousEpisodes = previousEpisodes.isNotEmpty(),
                                arePreviousEpisodesWatched = arePreviousEpisodesWatched,
                                isSeasonWatched = isSeasonWatched,
                                onDismiss = { selectedEpisodeForActions = null },
                                onViewDescription = {
                                    selectedEpisodeForDescription = selectedEpisode
                                },
                                onToggleWatched = {
                                    WatchingActions.toggleEpisodeWatched(
                                        meta = meta,
                                        episode = selectedEpisode,
                                        isCurrentlyWatched = isSelectedEpisodeWatched,
                                    )
                                },
                                onTogglePreviousWatched = {
                                    WatchingActions.togglePreviousEpisodesWatched(
                                        meta = meta,
                                        episodes = previousEpisodes,
                                        areCurrentlyWatched = arePreviousEpisodesWatched,
                                    )
                                },
                                onToggleSeasonWatched = {
                                    WatchingActions.toggleSeasonWatched(
                                        meta = meta,
                                        episodes = seasonEpisodes,
                                        areCurrentlyWatched = isSeasonWatched,
                                    )
                                },
                                showPlayManually = showManualPlayOption,
                                onPlayManually = {
                                    onEpisodeManualPlayClick(selectedEpisode)
                                },
                                userRating = episodeUserRating,
                                onRate = if (canRateEpisode && episodeRatingTarget != null) {
                                    {
                                        val request = UserRatingSheetRequest(
                                            target = episodeRatingTarget,
                                            title = selectedEpisode.title.ifBlank { meta.name },
                                            subtitle = listOfNotNull(
                                                meta.name,
                                                localizedSeasonEpisodeCode(selectedEpisode.season, selectedEpisode.episode),
                                            ).joinToString(" · "),
                                        )
                                        detailsScope.launch {
                                            delay(RATING_SHEET_OPEN_DELAY_MS)
                                            userRatingSheetRequest = request
                                        }
                                    }
                                } else {
                                    null
                                },
                            )
                        }

                        selectedSeasonForActions
                            ?.takeIf { selectedSeasonZoomAnchor == null }
                            ?.let { selectedSeason ->
                            val seasonLabel = selectedSeasonLabel(selectedSeason)
                            val seasonEpisodes = remember(meta, selectedSeason, todayIsoDate) {
                                meta.releasedEpisodesForSeason(
                                    seasonNumber = selectedSeason,
                                    todayIsoDate = todayIsoDate,
                                )
                            }
                            val previousSeasonEpisodes = remember(meta, selectedSeason, todayIsoDate) {
                                val normalizedSelectedSeason = selectedSeason.coerceAtLeast(0)
                                meta.releasedPlayableEpisodes(todayIsoDate)
                                    .filter { episode ->
                                        val season = episode.season?.coerceAtLeast(0) ?: 0
                                        season > 0 && season < normalizedSelectedSeason
                                    }
                            }
                            val isSeasonWatched = remember(seasonEpisodes, watchedUiState.watchedKeys, progressByVideoId) {
                                areEpisodesWatchedForActions(
                                    meta = meta,
                                    episodes = seasonEpisodes,
                                    watchedKeys = watchedUiState.watchedKeys,
                                    progressByVideoId = progressByVideoId,
                                )
                            }
                            val canMarkPreviousSeasons = remember(previousSeasonEpisodes, watchedUiState.watchedKeys, progressByVideoId) {
                                previousSeasonEpisodes.any { episode ->
                                    !isEpisodeWatchedForActions(
                                        meta = meta,
                                        episode = episode,
                                        watchedKeys = watchedUiState.watchedKeys,
                                        progressByVideoId = progressByVideoId,
                                    )
                                }
                            }
                            val seasonRatingTarget = remember(meta, selectedSeason) {
                                meta.seasonUserRatingTarget(selectedSeason)
                            }
                            val canRateSeason = rememberCanRate(seasonRatingTarget)
                            val seasonUserRating = rememberUserRating(seasonRatingTarget)
                            SeasonWatchedActionSheet(
                                seasonLabel = seasonLabel,
                                isSeasonWatched = isSeasonWatched,
                                canMarkPreviousSeasons = canMarkPreviousSeasons,
                                onDismiss = { selectedSeasonForActions = null },
                                onToggleSeasonWatched = {
                                    WatchingActions.toggleSeasonWatched(
                                        meta = meta,
                                        episodes = seasonEpisodes,
                                        areCurrentlyWatched = isSeasonWatched,
                                    )
                                },
                                onMarkPreviousSeasonsWatched = {
                                    WatchingActions.togglePreviousEpisodesWatched(
                                        meta = meta,
                                        episodes = previousSeasonEpisodes,
                                        areCurrentlyWatched = false,
                                    )
                                },
                                userRating = seasonUserRating,
                                onRate = if (canRateSeason) {
                                    {
                                        val request = UserRatingSheetRequest(
                                            target = seasonRatingTarget,
                                            title = seasonLabel,
                                            subtitle = meta.name,
                                        )
                                        detailsScope.launch {
                                            delay(RATING_SHEET_OPEN_DELAY_MS)
                                            userRatingSheetRequest = request
                                        }
                                    }
                                } else {
                                    null
                                },
                            )
                        }

                        userRatingSheetRequest?.let { request ->
                            UserRatingSheet(
                                target = request.target,
                                title = request.title,
                                subtitle = request.subtitle,
                                onDismiss = { userRatingSheetRequest = null },
                            )
                        }

                        if (inAppTrailerPlaybackEnabled || hasDirectTrailers) {
                            TrailerPlayerPopup(
                                visible = selectedTrailer != null,
                                trailerTitle = selectedTrailer?.displayName ?: selectedTrailer?.name.orEmpty(),
                                trailerType = selectedTrailer?.type.orEmpty(),
                                contentTitle = meta.name,
                                playbackSource = trailerPlaybackSource,
                                isLoading = trailerLoading,
                                errorMessage = trailerErrorMessage,
                                onDismiss = {
                                    trailerRequestToken += 1
                                    trailerLoading = false
                                    trailerPlaybackSource = null
                                    trailerErrorMessage = null
                                    selectedTrailer = null
                                },
                                onRetry = selectedTrailer?.let { trailer ->
                                    { resolveTrailer(trailer) }
                                },
                            )
                        }

                        TrackingListPickerDialog(
                            visible = showLibraryListPicker,
                            preferredProviderId = libraryUiState.sourceMode.providerId,
                            title = meta.name,
                            glassColor = lerp(MaterialTheme.nuvio.colors.surfaceDialog, Color.White, 0.16f).copy(alpha = 0.80f),
                            tabs = pickerTabs,
                            membership = pickerMembership,
                            isPending = pickerPending,
                            errorMessage = pickerError,
                            onToggle = { listKey ->
                                pickerMembership = toggleTrackingLibraryMembership(
                                    tabs = pickerTabs,
                                    membership = pickerMembership,
                                    key = listKey,
                                )
                            },
                            onDismiss = {
                                if (!pickerPending) {
                                    showLibraryListPicker = false
                                }
                            },
                            onSave = {
                                detailsScope.launch {
                                    pickerPending = true
                                    pickerError = null
                                    val item = meta.toLibraryItem(savedAtEpochMs = 0L)
                                    val desiredMembership = pickerMembership.toMap()
                                    val applyMembership: suspend (Set<TrackingProviderId>) ->
                                        TrackingMembershipApplyResult = { confirmedProviders ->
                                        LibraryRepository.applyMembershipChanges(
                                            item = item,
                                            desiredMembership = desiredMembership,
                                            confirmedRemovalProviders = confirmedProviders,
                                        )
                                    }
                                    val completeMembershipUpdate: suspend (TrackingMembershipApplyResult) -> Unit = { result ->
                                        showTrackingMembershipRewriteFeedback(result)
                                        showLibraryListPicker = false
                                    }
                                    executeTrackingMembershipOperation(
                                        operation = { applyMembership(emptySet()) },
                                        onSuccess = { result ->
                                            if (result.requiresRemovalConfirmation) {
                                                pendingTrackingRemoval = PendingTrackingMembershipRemoval(
                                                    itemTitle = item.name,
                                                    confirmations = result.requiredRemovalConfirmations,
                                                    retry = applyMembership,
                                                    onApplied = completeMembershipUpdate,
                                                    onFailure = { error ->
                                                        pickerError = error.message
                                                            ?: trackingListsUpdateFailedMessage
                                                    },
                                                )
                                            } else {
                                                completeMembershipUpdate(result)
                                            }
                                        },
                                        onFailure = { error ->
                                            pickerError = error.message ?: trackingListsUpdateFailedMessage
                                        },
                                    )
                                    pickerPending = false
                                }
                            },
                        )

                        TrackingMembershipRemovalConfirmationHost(
                            pending = pendingTrackingRemoval,
                            onPendingChange = { pendingTrackingRemoval = it },
                        )

                        selectedComment?.let { comment ->
                            val commentIndex = comments.indexOfFirst { it.id == comment.id }.coerceAtLeast(0)
                            CommentDetailSheet(
                                comment = comment,
                                currentIndex = commentIndex,
                                totalCount = comments.size,
                                canGoBack = commentIndex > 0,
                                canGoForward = commentIndex < comments.size - 1,
                                onPrevious = {
                                    if (commentIndex > 0) {
                                        selectedComment = comments[commentIndex - 1]
                                    }
                                },
                                onNext = {
                                    val nextIndex = commentIndex + 1
                                    if (nextIndex < comments.size) {
                                        selectedComment = comments[nextIndex]
                                    }
                                    if (nextIndex >= comments.size - 3 && commentsCurrentPage < commentsPageCount) {
                                        detailsScope.launch {
                                            isCommentsLoadingMore = true
                                            try {
                                                val nextPage = commentsCurrentPage + 1
                                                val result = TraktCommentsRepository.getCommentsPage(meta, page = nextPage)
                                                val existingIds = comments.map { it.id }.toSet()
                                                val newComments = result.items.filter { it.id !in existingIds }
                                                comments = comments + newComments
                                                commentsCurrentPage = result.currentPage
                                                commentsPageCount = result.pageCount
                                            } catch (_: Exception) { }
                                            isCommentsLoadingMore = false
                                        }
                                    }
                                },
                                onDismiss = { selectedComment = null },
                            )
                        }
                    }
                }
            }
        }

        if ((displayedMeta == null || detailsHeldBack) && (cinemaCard == null || cinemaCard.isFullScreen || detailsFailed)) {
            NuvioBackButton(
                onClick = onBack,
                modifier = Modifier.padding(
                    start = 12.dp,
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp,
                ),
                contentColor = MaterialTheme.colorScheme.onBackground,
            )
        }
        }

        val meta = displayedMeta
        val selectedEpisode = selectedEpisodeForActions
        val zoomAnchor = selectedEpisodeZoomAnchor
        if (meta != null && selectedEpisode != null && zoomAnchor != null) {
            val todayIsoDate = CurrentDateProvider.todayIsoDate()
            val isSelectedEpisodeWatched = remember(meta, selectedEpisode, watchedUiState.watchedKeys, progressByVideoId) {
                isEpisodeWatchedForActions(
                    meta = meta,
                    episode = selectedEpisode,
                    watchedKeys = watchedUiState.watchedKeys,
                    progressByVideoId = progressByVideoId,
                )
            }
            val previousEpisodes = remember(meta, selectedEpisode, todayIsoDate) {
                meta.previousReleasedEpisodesBefore(
                    target = selectedEpisode,
                    todayIsoDate = todayIsoDate,
                )
            }
            val seasonEpisodes = remember(meta, selectedEpisode, todayIsoDate) {
                meta.releasedEpisodesForSeason(
                    seasonNumber = selectedEpisode.season,
                    todayIsoDate = todayIsoDate,
                )
            }
            val arePreviousEpisodesWatched = remember(previousEpisodes, watchedUiState.watchedKeys, progressByVideoId) {
                areEpisodesWatchedForActions(
                    meta = meta,
                    episodes = previousEpisodes,
                    watchedKeys = watchedUiState.watchedKeys,
                    progressByVideoId = progressByVideoId,
                )
            }
            val isSeasonWatched = remember(seasonEpisodes, watchedUiState.watchedKeys, progressByVideoId) {
                areEpisodesWatchedForActions(
                    meta = meta,
                    episodes = seasonEpisodes,
                    watchedKeys = watchedUiState.watchedKeys,
                    progressByVideoId = progressByVideoId,
                )
            }
            val seasonLabel = selectedEpisode.season?.let {
                stringResource(Res.string.episodes_season, it)
            } ?: stringResource(Res.string.episodes_specials)
            val zoomEpisodeRatingTarget = remember(meta, selectedEpisode) {
                meta.episodeUserRatingTarget(selectedEpisode)
            }
            val canRateZoomEpisode = rememberCanRate(zoomEpisodeRatingTarget)
            val zoomEpisodeUserRating = rememberUserRating(zoomEpisodeRatingTarget)
            val rateEpisodeLabel = zoomEpisodeUserRating?.let {
                "${stringResource(Res.string.user_rating_rate_episode)} · ${stringResource(Res.string.user_rating_value, it)}"
            } ?: stringResource(Res.string.user_rating_rate_episode)
            NuvioPosterZoomActionOverlay(
                imageUrl = zoomAnchor.imageUrl ?: selectedEpisode.thumbnail ?: meta.background ?: meta.poster,
                title = selectedEpisode.title,
                isWatched = isSelectedEpisodeWatched,
                blurred = metaScreenSettingsUiState.blurUnwatchedEpisodes && !isSelectedEpisodeWatched,
                depthSurface = NuvioCardDepthSurface.EpisodeCards,
                anchor = zoomAnchor,
                actions = buildList {
                    add(
                        PosterZoomOverlayAction(
                            icon = Icons.Default.Description,
                            label = stringResource(Res.string.episode_view_full_description),
                            onSelected = {
                                selectedEpisodeForDescription = selectedEpisode
                            },
                        ),
                    )
                    add(
                        PosterZoomOverlayAction(
                            icon = Icons.Default.CheckCircle,
                            startsGroup = true,
                            label = if (isSelectedEpisodeWatched) {
                                stringResource(Res.string.episode_mark_unwatched)
                            } else {
                                stringResource(Res.string.episode_mark_watched)
                            },
                            onSelected = {
                                WatchingActions.toggleEpisodeWatched(
                                    meta = meta,
                                    episode = selectedEpisode,
                                    isCurrentlyWatched = isSelectedEpisodeWatched,
                                )
                            },
                        ),
                    )
                    if (previousEpisodes.isNotEmpty()) {
                        add(
                            PosterZoomOverlayAction(
                                icon = Icons.Default.DoneAll,
                                label = if (arePreviousEpisodesWatched) {
                                    stringResource(Res.string.episode_mark_previous_unwatched)
                                } else {
                                    stringResource(Res.string.episode_mark_previous_watched)
                                },
                                onSelected = {
                                    WatchingActions.togglePreviousEpisodesWatched(
                                        meta = meta,
                                        episodes = previousEpisodes,
                                        areCurrentlyWatched = arePreviousEpisodesWatched,
                                    )
                                },
                            ),
                        )
                    }
                    add(
                        PosterZoomOverlayAction(
                            icon = Icons.Default.PlaylistAddCheckCircle,
                            label = if (isSeasonWatched) {
                                stringResource(Res.string.episode_mark_season_unwatched, seasonLabel)
                            } else {
                                stringResource(Res.string.episode_mark_season_watched, seasonLabel)
                            },
                            onSelected = {
                                WatchingActions.toggleSeasonWatched(
                                    meta = meta,
                                    episodes = seasonEpisodes,
                                    areCurrentlyWatched = isSeasonWatched,
                                )
                            },
                        ),
                    )
                    if (canRateZoomEpisode && zoomEpisodeRatingTarget != null) {
                        add(
                            PosterZoomOverlayAction(
                                icon = if (zoomEpisodeUserRating != null) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                label = rateEpisodeLabel,
                                onSelected = {
                                    val request = UserRatingSheetRequest(
                                        target = zoomEpisodeRatingTarget,
                                        title = selectedEpisode.title.ifBlank { meta.name },
                                        subtitle = listOfNotNull(
                                            meta.name,
                                            localizedSeasonEpisodeCode(selectedEpisode.season, selectedEpisode.episode),
                                        ).joinToString(" · "),
                                    )
                                    detailsScope.launch {
                                        delay(RATING_SHEET_OPEN_DELAY_MS)
                                        userRatingSheetRequest = request
                                    }
                                },
                            ),
                        )
                    }
                    if (
                        onPlayManually != null &&
                        StreamAutoPlayPolicy.isEffectivelyEnabled(playerSettingsUiState) &&
                        playbackAvailability.canStream(meta.type, selectedEpisode.id, meta.id, selectedEpisode.season, selectedEpisode.episode)
                    ) {
                        add(
                            PosterZoomOverlayAction(
                                icon = Icons.Default.PlayArrow,
                                label = stringResource(Res.string.play_manually),
                                onSelected = {
                                    val playbackVideoId = buildPlaybackVideoId(
                                        parentMetaId = meta.id,
                                        seasonNumber = selectedEpisode.season,
                                        episodeNumber = selectedEpisode.episode,
                                        fallbackVideoId = selectedEpisode.id,
                                    )
                                    val streamVideoId = selectedEpisode.id.takeIf { it.isNotBlank() } ?: playbackVideoId
                                    val savedProgress = progressByVideoId[streamVideoId]
                                        ?.takeUnless { it.isCompleted }
                                    onPlayManually.invoke(
                                        meta.type,
                                        streamVideoId,
                                        meta.id,
                                        meta.type,
                                        meta.name,
                                        meta.logo,
                                        meta.poster,
                                        meta.background,
                                        selectedEpisode.season,
                                        selectedEpisode.episode,
                                        selectedEpisode.title,
                                        selectedEpisode.thumbnail,
                                        selectedEpisode.overview,
                                        savedProgress?.lastPositionMs,
                                    )
                                },
                            ),
                        )
                    }
                },
                backdrop = episodeOverlayBackdrop,
                bottomInset = overscanBottom,
                onDismissed = {
                    selectedEpisodeForActions = null
                    selectedEpisodeZoomAnchor = null
                },
            )
        }

        val selectedSeason = selectedSeasonForActions
        val seasonAnchor = selectedSeasonZoomAnchor
        if (meta != null && selectedSeason != null && seasonAnchor != null) {
            val todayIsoDate = CurrentDateProvider.todayIsoDate()
            val seasonLabel = selectedSeasonLabel(selectedSeason)
            val seasonEpisodes = remember(meta, selectedSeason, todayIsoDate) {
                meta.releasedEpisodesForSeason(
                    seasonNumber = selectedSeason,
                    todayIsoDate = todayIsoDate,
                )
            }
            val previousSeasonEpisodes = remember(meta, selectedSeason, todayIsoDate) {
                val normalizedSelectedSeason = selectedSeason.coerceAtLeast(0)
                meta.releasedPlayableEpisodes(todayIsoDate)
                    .filter { episode ->
                        val season = episode.season?.coerceAtLeast(0) ?: 0
                        season > 0 && season < normalizedSelectedSeason
                    }
            }
            val isSeasonWatched = remember(seasonEpisodes, watchedUiState.watchedKeys, progressByVideoId) {
                areEpisodesWatchedForActions(
                    meta = meta,
                    episodes = seasonEpisodes,
                    watchedKeys = watchedUiState.watchedKeys,
                    progressByVideoId = progressByVideoId,
                )
            }
            val canMarkPreviousSeasons = remember(previousSeasonEpisodes, watchedUiState.watchedKeys, progressByVideoId) {
                previousSeasonEpisodes.any { episode ->
                    !isEpisodeWatchedForActions(
                        meta = meta,
                        episode = episode,
                        watchedKeys = watchedUiState.watchedKeys,
                        progressByVideoId = progressByVideoId,
                    )
                }
            }
            val seasonRatingTarget = remember(meta, selectedSeason) {
                meta.seasonUserRatingTarget(selectedSeason)
            }
            val canRateSeason = rememberCanRate(seasonRatingTarget)
            val seasonUserRating = rememberUserRating(seasonRatingTarget)
            val rateSeasonLabel = stringResource(Res.string.user_rating_rate_season, seasonLabel)
            NuvioPosterZoomActionOverlay(
                imageUrl = seasonAnchor.imageUrl ?: meta.poster,
                title = seasonLabel,
                anchor = seasonAnchor,
                actions = buildList {
                    add(
                        PosterZoomOverlayAction(
                            icon = Icons.Default.PlaylistAddCheckCircle,
                            label = if (isSeasonWatched) {
                                stringResource(Res.string.episode_mark_season_unwatched, seasonLabel)
                            } else {
                                stringResource(Res.string.episode_mark_season_watched, seasonLabel)
                            },
                            onSelected = {
                                WatchingActions.toggleSeasonWatched(
                                    meta = meta,
                                    episodes = seasonEpisodes,
                                    areCurrentlyWatched = isSeasonWatched,
                                )
                            },
                        ),
                    )
                    if (canMarkPreviousSeasons) {
                        add(
                            PosterZoomOverlayAction(
                                icon = Icons.Default.DoneAll,
                                label = stringResource(Res.string.episode_mark_previous_seasons_watched),
                                onSelected = {
                                    WatchingActions.togglePreviousEpisodesWatched(
                                        meta = meta,
                                        episodes = previousSeasonEpisodes,
                                        areCurrentlyWatched = false,
                                    )
                                },
                            ),
                        )
                    }
                    if (canRateSeason) {
                        add(
                            PosterZoomOverlayAction(
                                icon = if (seasonUserRating != null) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                label = seasonUserRating?.let {
                                    "$rateSeasonLabel · ${stringResource(Res.string.user_rating_value, it)}"
                                } ?: rateSeasonLabel,
                                startsGroup = true,
                                onSelected = {
                                    val request = UserRatingSheetRequest(
                                        target = seasonRatingTarget,
                                        title = seasonLabel,
                                        subtitle = meta.name,
                                    )
                                    detailsScope.launch {
                                        delay(RATING_SHEET_OPEN_DELAY_MS)
                                        userRatingSheetRequest = request
                                    }
                                },
                            ),
                        )
                    }
                },
                backdrop = episodeOverlayBackdrop,
                bottomInset = overscanBottom,
                onDismissed = {
                    selectedSeasonForActions = null
                    selectedSeasonZoomAnchor = null
                },
            )
        }

        val descriptionMeta = displayedMeta
        val descriptionEpisode = selectedEpisodeForDescription
        if (descriptionMeta != null && descriptionEpisode != null) {
            val isDescriptionEpisodeWatched = remember(descriptionMeta, descriptionEpisode, watchedUiState.watchedKeys, progressByVideoId) {
                isEpisodeWatchedForActions(
                    meta = descriptionMeta,
                    episode = descriptionEpisode,
                    watchedKeys = watchedUiState.watchedKeys,
                    progressByVideoId = progressByVideoId,
                )
            }
            EpisodeDescriptionOverlay(
                episode = descriptionEpisode,
                seasonLabel = descriptionEpisode.season?.let {
                    stringResource(Res.string.episodes_season, it)
                } ?: stringResource(Res.string.episodes_specials),
                fallbackImageUrl = descriptionMeta.background ?: descriptionMeta.poster,
                blurArtwork = metaScreenSettingsUiState.blurUnwatchedEpisodes && !isDescriptionEpisodeWatched,
                backdrop = episodeOverlayBackdrop,
                onDismissed = { selectedEpisodeForDescription = null },
                bottomInset = overscanBottom,
            )
        }

        heldItem?.let { held ->
            NuvioPosterZoomActionOverlay(
                imageUrl = held.imageUrl,
                title = held.title,
                anchor = held.anchor,
                actions = held.actions,
                backdrop = episodeOverlayBackdrop,
                bottomInset = overscanBottom,
                onDismissed = { heldItem = null },
            )
        }

        arrangedBlocks?.let { blocks ->
            DetailArrangeOverlay(
                blocks = blocks,
                backdrop = episodeOverlayBackdrop,
                bottomInset = overscanBottom,
                onArranged = { arranged ->
                    MetaScreenSettingsRepository.setShownOrder(
                        arranged.flatMap { block -> block.sections.map { it.key } },
                    )
                },
                onSectionEnabled = MetaScreenSettingsRepository::setEnabled,
                accent = pageAccent,
                onDismissed = { arrangedBlocks = null },
            )
        }

    }
}

/** [DetailFrostSource] for a [background] that is animated, which then composes this alone and not the page. */
@Composable
private fun PageFrostSource(backdrop: NuvioBackdrop, artwork: ImageBitmap?, background: () -> Color) {
    DetailFrostSource(backdrop = backdrop, artwork = artwork, background = background())
}

@Composable
private fun DetailHeaderOverlay(
    meta: MetaDetails,
    isSaved: Boolean,
    isHeroCollapsed: State<Boolean>,
    backgroundColor: () -> Color?,
    headerBackground: (@Composable () -> Unit)?,
    onBack: () -> Unit,
    onToggleSaved: () -> Unit,
    glassBackdrop: NuvioBackdrop? = null,
    /** Holds the hero's picture, which the back button lies over. */
    heroGlassBackdrop: NuvioBackdrop? = null,
    cinemaCard: CinemaCard? = null,
) {
    val fullScreen = cinemaCard == null || cinemaCard.isFullScreen
    val headerTarget = if (fullScreen && isHeroCollapsed.value) 1f else 0f
    val headerProgress = animateFloatAsState(
        targetValue = headerTarget,
        animationSpec = tween(
            durationMillis = if (headerTarget > 0f) 150 else 100,
            easing = LinearOutSlowInEasing,
        ),
        label = "detail_floating_header_progress",
    )

    // A card has no button of its own; it fades in as the card grows to the full screen.
    val backButtonShown by remember(cinemaCard) {
        derivedStateOf { cinemaCard == null || cinemaCard.expansion > CARD_BACK_BUTTON_FADE_START }
    }
    val headerHidden by remember { derivedStateOf { headerProgress.value <= 0.05f } }
    if (headerHidden && backButtonShown) {
        NuvioBackButton(
            onClick = onBack,
            modifier = Modifier
                .then(
                    if (cinemaCard != null) {
                        Modifier.graphicsLayer {
                            alpha = ((cinemaCard.expansion - CARD_BACK_BUTTON_FADE_START) / (1f - CARD_BACK_BUTTON_FADE_START))
                                .coerceIn(0f, 1f)
                        }
                    } else {
                        Modifier
                    },
                )
                .padding(LocalVerticalBarPadding.current)
                .padding(
                    start = 12.dp,
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp,
                )
                .zIndex(2f),
            glassBackdrop = heroGlassBackdrop,
            contentColor = MaterialTheme.colorScheme.onBackground,
        )
    }

    if (verticalBarWidth() == 0.dp) {
        DetailFloatingHeader(
            meta = meta,
            isSaved = isSaved,
            progress = { headerProgress.value },
            backgroundColor = backgroundColor,
            background = headerBackground,
            onBack = onBack,
            onToggleSaved = onToggleSaved,
            modifier = Modifier.zIndex(2f),
            glassBackdrop = glassBackdrop,
        )
    }
}

private const val RATING_SHEET_OPEN_DELAY_MS = 350L

/** How long a card's page waits for its hero artwork before it shows without it. */
private const val CARD_HERO_WAIT_MS = 600L

private const val CARD_HERO_FRAMING_MS = 90L

/** The part of the card's growth after which its back button starts to appear. */
private const val CARD_BACK_BUTTON_FADE_START = 0.6f

@Composable
private fun selectedSeasonLabel(season: Int): String =
    if (season == 0) {
        stringResource(Res.string.episodes_specials)
    } else {
        stringResource(Res.string.episodes_season, season)
    }

private fun isEpisodeWatchedForActions(
    meta: MetaDetails,
    episode: MetaVideo,
    watchedKeys: Set<String>,
    progressByVideoId: Map<String, WatchProgressEntry>,
): Boolean {
    val episodeVideoId = buildPlaybackVideoId(
        parentMetaId = meta.id,
        seasonNumber = episode.season,
        episodeNumber = episode.episode,
        fallbackVideoId = episode.id,
    )
    return progressByVideoId[episodeVideoId]?.isEffectivelyCompleted == true ||
        WatchingState.isEpisodeWatched(
            watchedKeys = watchedKeys,
            metaType = meta.type,
            metaId = meta.id,
            episode = episode,
        )
}

private fun areEpisodesWatchedForActions(
    meta: MetaDetails,
    episodes: Collection<MetaVideo>,
    watchedKeys: Set<String>,
    progressByVideoId: Map<String, WatchProgressEntry>,
): Boolean = episodes.isNotEmpty() && episodes.all { episode ->
    isEpisodeWatchedForActions(
        meta = meta,
        episode = episode,
        watchedKeys = watchedKeys,
        progressByVideoId = progressByVideoId,
    )
}

private fun MetaDetails.toMetaPreview(): MetaPreview =
    MetaPreview(
        id = id,
        type = type,
        name = name,
        poster = poster,
        banner = background,
        logo = logo,
        description = description,
        releaseInfo = releaseInfo,
        imdbRating = imdbRating,
        genres = genres,
    )

private fun LazyListScope.configuredMetaSectionItems(
    build: DetailPageBuild,
    settings: MetaScreenSettingsUiState,
    blocks: List<DetailPageBlock>,
    isRatingMapEpisodeWatched: (MetaVideo) -> Boolean,
    meta: MetaDetails,
    ratings: List<MetaExternalRating>,
    isTablet: Boolean,
    contentHorizontalPadding: Dp,
    contentMaxWidth: Dp,
    preferredEpisodeSeasonNumber: Int?,
    preferredEpisodeNumber: Int?,
    comments: List<TraktCommentReview>,
    isCommentsLoading: Boolean,
    isCommentsLoadingMore: Boolean,
    commentsCurrentPage: Int,
    commentsPageCount: Int,
    commentsError: String?,
    onRetryComments: () -> Unit,
    onLoadMoreComments: () -> Unit,
    onCommentClick: (TraktCommentReview) -> Unit,
    onTrailerClick: (MetaTrailer) -> Unit,
    progressByVideoId: Map<String, WatchProgressEntry>,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String> = emptySet(),
    blurUnwatchedEpisodes: Boolean,
    onEpisodeClick: (MetaVideo) -> Unit,
    onEpisodeLongPress: (MetaVideo) -> Unit,
    onSeasonLongPress: (Int) -> Unit,
    onOpenMeta: ((MetaPreview) -> Unit)?,
    onOpenMoreLikeThis: ((MetaDetails) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onCastClick: ((MetaPerson, String?) -> Unit)?,
    onCompanyClick: ((MetaCompany, String) -> Unit)?,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    episodeNavigator: EpisodeNavigatorState? = null,
    listState: LazyListState? = null,
    leadingItemCount: Int = 0,
) {
    var emittedItemCount = 0

    fun addBlockItem(block: DetailPageBlock) {
        val section = emittedItemCount
        emittedItemCount += 1
        // Sections have little in common: one is only made from what is left of another of its kind.
        item(key = block.itemKey, contentType = block.itemKey) {
            DetailPageSection(build, section) {
                DetailSectionContainer(
                    horizontalPadding = contentHorizontalPadding,
                    contentMaxWidth = contentMaxWidth,
                    panel = true,
                ) {
                    DetailBlockContent(
                        settings = settings,
                        sections = block.sections,
                        isRatingMapEpisodeWatched = isRatingMapEpisodeWatched,
                        meta = meta,
                        ratings = ratings,
                        isTablet = isTablet,
                        horizontalScrollPadding = DetailPanelPadding,
                        preferredEpisodeSeasonNumber = preferredEpisodeSeasonNumber,
                        preferredEpisodeNumber = preferredEpisodeNumber,
                        comments = comments,
                        isCommentsLoading = isCommentsLoading,
                        isCommentsLoadingMore = isCommentsLoadingMore,
                        commentsCurrentPage = commentsCurrentPage,
                        commentsPageCount = commentsPageCount,
                        commentsError = commentsError,
                        onRetryComments = onRetryComments,
                        onLoadMoreComments = onLoadMoreComments,
                        onCommentClick = onCommentClick,
                        onTrailerClick = onTrailerClick,
                        progressByVideoId = progressByVideoId,
                        watchedKeys = watchedKeys,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                        blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                        onEpisodeClick = onEpisodeClick,
                        onEpisodeLongPress = onEpisodeLongPress,
                        onSeasonLongPress = onSeasonLongPress,
                        onOpenMeta = onOpenMeta,
                        onOpenMoreLikeThis = onOpenMoreLikeThis,
                        onPosterLongClick = onPosterLongClick,
                        onCastClick = onCastClick,
                        onCompanyClick = onCompanyClick,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                    )
                }
            }
        }
    }

    fun addLazyEpisodeItems(): Boolean {
        val navigator = episodeNavigator ?: return false
        val state = listState ?: return false
        val emitted = detailEpisodeListItems(
            meta = meta,
            navigator = navigator,
            listState = state,
            firstItemIndex = leadingItemCount + emittedItemCount,
            build = build,
            section = emittedItemCount,
            horizontalPadding = contentHorizontalPadding,
            contentMaxWidth = contentMaxWidth,
            preferredSeasonNumber = preferredEpisodeSeasonNumber,
            progressByVideoId = progressByVideoId,
            watchedKeys = watchedKeys,
            episodeRatingsVisibility = settings.episodeRatingsVisibility,
            blurUnwatchedEpisodes = blurUnwatchedEpisodes,
            onEpisodeClick = onEpisodeClick,
            onEpisodeLongPress = onEpisodeLongPress,
            onSeasonLongPress = onSeasonLongPress,
            horizontal = settings.episodeCardStyle == MetaEpisodeCardStyle.Horizontal,
            preferredEpisodeNumber = preferredEpisodeNumber,
        )
        emittedItemCount += emitted
        return emitted > 0
    }

    blocks.forEach { block ->
        val isEpisodes = block.sections.singleOrNull()?.key == MetaScreenSectionKey.EPISODES
        if (!isEpisodes || !addLazyEpisodeItems()) addBlockItem(block)
    }
}

@Composable
private fun DetailSectionContainer(
    horizontalPadding: Dp,
    contentMaxWidth: Dp,
    panel: Boolean,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .padding(bottom = DetailPanelGap),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (contentMaxWidth == Dp.Unspecified) {
                        Modifier
                    } else {
                        Modifier.widthIn(max = contentMaxWidth)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalVerticalBarPadding provides PaddingValues()) {
                if (panel) DetailGlassPanel { content() } else content()
            }
        }
    }
}

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
private fun DetailBlockContent(
    settings: MetaScreenSettingsUiState,
    sections: List<MetaScreenSectionItem>,
    isRatingMapEpisodeWatched: (MetaVideo) -> Boolean,
    meta: MetaDetails,
    ratings: List<MetaExternalRating>,
    isTablet: Boolean,
    horizontalScrollPadding: Dp,
    preferredEpisodeSeasonNumber: Int?,
    preferredEpisodeNumber: Int?,
    comments: List<TraktCommentReview>,
    isCommentsLoading: Boolean,
    isCommentsLoadingMore: Boolean,
    commentsCurrentPage: Int,
    commentsPageCount: Int,
    commentsError: String?,
    onRetryComments: () -> Unit,
    onLoadMoreComments: () -> Unit,
    onCommentClick: (TraktCommentReview) -> Unit,
    onTrailerClick: (MetaTrailer) -> Unit,
    progressByVideoId: Map<String, WatchProgressEntry>,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String> = emptySet(),
    blurUnwatchedEpisodes: Boolean,
    onEpisodeClick: (MetaVideo) -> Unit,
    onEpisodeLongPress: (MetaVideo) -> Unit,
    onSeasonLongPress: (Int) -> Unit,
    onOpenMeta: ((MetaPreview) -> Unit)?,
    onOpenMoreLikeThis: ((MetaDetails) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onCastClick: ((MetaPerson, String?) -> Unit)?,
    onCompanyClick: ((MetaCompany, String) -> Unit)?,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
) {
    val trailerCategories = rememberTrailerCategories(meta.trailers)

    @Composable
    fun RenderSection(key: MetaScreenSectionKey, showHeader: Boolean = true, selectorBesideTabs: Boolean = false) {
        when (key) {
            // In the play bar on phones, and in the hero on tablets.
            MetaScreenSectionKey.ACTIONS -> Unit
            MetaScreenSectionKey.OVERVIEW -> {
                DetailMetaInfo(meta = meta, ratings = ratings)
            }
            MetaScreenSectionKey.PRODUCTION -> {
                DetailProductionSection(meta = meta, showHeader = showHeader, onCompanyClick = onCompanyClick)
            }
            MetaScreenSectionKey.CAST -> {
                DetailCastSection(
                    cast = meta.cast,
                    crew = meta.crew,
                    showHeader = showHeader,
                    horizontalScrollPadding = horizontalScrollPadding,
                    onCastClick = onCastClick,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                )
            }
            MetaScreenSectionKey.COMMENTS -> {
                DetailCommentsSection(
                    comments = comments,
                    isLoading = isCommentsLoading,
                    isLoadingMore = isCommentsLoadingMore,
                    canLoadMore = commentsCurrentPage < commentsPageCount,
                    error = commentsError,
                    onRetry = onRetryComments,
                    onLoadMore = onLoadMoreComments,
                    onCommentClick = onCommentClick,
                    showHeader = showHeader,
                    horizontalScrollPadding = horizontalScrollPadding,
                )
            }
            MetaScreenSectionKey.TRAILERS -> {
                DetailTrailersSection(
                    trailers = meta.trailers,
                    onTrailerClick = onTrailerClick,
                    showHeader = showHeader,
                    horizontalScrollPadding = horizontalScrollPadding,
                    fallbackThumbnail = meta.background,
                    categories = trailerCategories,
                    showSelector = !selectorBesideTabs,
                )
            }
            MetaScreenSectionKey.EPISODES -> {
                DetailSeriesContent(
                    meta = meta,
                    showHeader = showHeader,
                    horizontalScrollPadding = horizontalScrollPadding,
                    preferredSeasonNumber = preferredEpisodeSeasonNumber,
                    preferredEpisodeNumber = preferredEpisodeNumber,
                    episodeCardStyle = settings.episodeCardStyle,
                    progressByVideoId = progressByVideoId,
                    watchedKeys = watchedKeys,
                    episodeRatings = emptyMap(),
                    episodeRatingsVisibility = settings.episodeRatingsVisibility,
                    blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                    onEpisodeClick = onEpisodeClick,
                    onEpisodeLongPress = onEpisodeLongPress,
                    onSeasonLongPress = onSeasonLongPress,
                )
            }
            MetaScreenSectionKey.RATING_MAP -> {
                DetailEpisodeRatingMap(
                    meta = meta,
                    episodeRatingsVisibility = settings.episodeRatingsVisibility,
                    isEpisodeWatched = isRatingMapEpisodeWatched,
                    onEpisodeClick = onEpisodeClick,
                    onEpisodeLongPress = onEpisodeLongPress,
                    showHeader = showHeader,
                    horizontalScrollPadding = horizontalScrollPadding,
                )
            }
            MetaScreenSectionKey.DETAILS -> {
                DetailAdditionalInfoSection(meta = meta, showHeader = showHeader)
            }
            MetaScreenSectionKey.COLLECTION -> {
                DetailPosterRailSection(
                    panelHeader = true,
                    title = meta.collectionName.orEmpty(),
                    items = meta.collectionItems,
                    watchedKeys = watchedKeys,
                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    showHeader = showHeader,
                    horizontalScrollPadding = horizontalScrollPadding,
                    onPosterClick = onOpenMeta,
                    onPosterLongClick = onPosterLongClick,
                )
            }
            MetaScreenSectionKey.MORE_LIKE_THIS -> {
                val sourceLabel = when (meta.moreLikeThisSource) {
                    MoreLikeThisSource.TMDB -> stringResource(Res.string.detail_more_like_this_powered_by_tmdb)
                    MoreLikeThisSource.TRAKT -> stringResource(Res.string.detail_more_like_this_powered_by_trakt)
                    MoreLikeThisSource.SIMKL -> stringResource(Res.string.detail_more_like_this_powered_by_simkl)
                    null -> null
                }
                DetailPosterRailSection(
                    panelHeader = true,
                    title = stringResource(Res.string.details_more_like_this),
                    items = meta.moreLikeThis,
                    watchedKeys = watchedKeys,
                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    showHeader = showHeader,
                    horizontalScrollPadding = horizontalScrollPadding,
                    sourceLabel = sourceLabel,
                    useAddonArtwork = true,
                    onViewAllClick = onOpenMoreLikeThis
                        ?.takeIf { meta.moreLikeThisHasMore && meta.moreLikeThisSource != null }
                        ?.let { open -> { open(meta) } },
                    onPosterClick = onOpenMeta,
                    onPosterLongClick = onPosterLongClick,
                )
            }
        }
    }

    if (sections.size > 1) {
        // Beside two tabs there is room for what the trailers are filtered by.
        val besideTabs = sections.size == 2 && trailerCategories != null
        TabbedSectionGroup(
            tabs = sections.map { it.key to it.title },
            trailing = if (besideTabs) {
                { activeKey ->
                    if (activeKey == MetaScreenSectionKey.TRAILERS && trailerCategories != null) {
                        TrailerCategorySelector(trailerCategories)
                    }
                }
            } else {
                null
            },
        ) { activeKey ->
            RenderSection(activeKey, showHeader = false, selectorBesideTabs = besideTabs)
        }
    } else {
        sections.forEach { section -> RenderSection(section.key) }
    }
}

/** What the play button is about to play: the episode, how much of it is left and how much was watched. */
@Composable
private fun rememberDetailPlayInfo(
    meta: MetaDetails,
    seriesAction: SeriesPrimaryAction?,
    seriesActionVideo: MetaVideo?,
    movieProgress: WatchProgressEntry?,
    progressByVideoId: Map<String, WatchProgressEntry>,
): DetailPlayInfo {
    val entry = if (seriesAction == null) {
        movieProgress
    } else {
        progressByVideoId[seriesAction.videoId] ?: seriesActionVideo?.let { video ->
            progressByVideoId[
                buildPlaybackVideoId(
                    parentMetaId = meta.id,
                    seasonNumber = video.season,
                    episodeNumber = video.episode,
                    fallbackVideoId = video.id,
                ),
            ]
        }
    }?.takeIf { !it.isEffectivelyCompleted && it.progressFraction > 0f }
    val minutesLeft = entry
        ?.takeIf { it.durationMs > 0L }
        ?.let { ((it.durationMs - it.lastPositionMs).coerceAtLeast(0L) / 60_000L).toInt() }
        ?.takeIf { it > 0 }
    val remaining = minutesLeft?.let { minutes ->
        if (minutes >= 60) {
            stringResource(Res.string.home_continue_watching_hours_minutes_left, minutes / 60, minutes % 60)
        } else {
            stringResource(Res.string.home_continue_watching_minutes_left, minutes)
        }
    }
    val title = seriesAction?.let { action ->
        val name = action.episodeTitle ?: seriesActionVideo?.title
        localizedEpisodeTitle(name.orEmpty(), action.episodeNumber) ?: name
    }?.takeIf(String::isNotBlank)
    return DetailPlayInfo(title = title, remaining = remaining, progress = entry?.progressFraction)
}

/** Opens the page's sections for arranging, at the end of the page. */
@Composable
private fun DetailArrangeButton(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .detailGlassControl()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.SwapVert,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = stringResource(Res.string.details_reorder_title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun TabbedSectionGroup(
    tabs: List<Pair<MetaScreenSectionKey, String>>,
    /** At the end of the tabs' row. Null where they may need all of it. */
    trailing: (@Composable (MetaScreenSectionKey) -> Unit)? = null,
    content: @Composable (MetaScreenSectionKey) -> Unit,
) {
    if (tabs.isEmpty()) return

    // Saved by name: when the page is returned to, its tabs may not all be there yet.
    var selectedTab by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedIndex = tabs.indexOfFirst { it.first.name == selectedTab }.coerceAtLeast(0)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (trailing == null) {
            Box(
                modifier = Modifier
                    .nuvioHorizontalScrollBleed(DetailPanelPadding)
                    .fillMaxWidth()
                    .horizontalGlideScroll(rememberScrollState())
                    .padding(horizontal = DetailPanelPadding),
            ) {
                SectionTabs(tabs, selectedIndex) { selectedTab = it.name }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalGlideScroll(rememberScrollState()),
                ) {
                    SectionTabs(tabs, selectedIndex) { selectedTab = it.name }
                }
                trailing(tabs[selectedIndex].first)
            }
        }

        Crossfade(
            targetState = tabs[selectedIndex].first,
            animationSpec = NuvioMotion.standard(),
            label = "tabbedSectionCrossfade",
        ) { activeKey ->
            content(activeKey)
        }
    }
}

/** The tabs side by side in one shallow track, the selected one raised from it. */
@Composable
private fun SectionTabs(
    tabs: List<Pair<MetaScreenSectionKey, String>>,
    selectedIndex: Int,
    onSelect: (MetaScreenSectionKey) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.20f))
            .padding(4.dp),
    ) {
        tabs.forEachIndexed { index, (key, title) ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onBackground.copy(alpha = if (selected) 0.22f else 0f))
                    .clickable(role = Role.Tab) { onSelect(key) }
                    .semantics { this.selected = selected }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    // The same for all, or the tabs would change width when one is selected.
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (selected) 1f else 0.72f),
                    maxLines = 1,
                )
            }
        }
    }
}

private val phonePlayBarSectionKeys = setOf(MetaScreenSectionKey.ACTIONS)

private val tabletHeroSectionKeys = setOf(
    MetaScreenSectionKey.ACTIONS,
    MetaScreenSectionKey.OVERVIEW,
)
