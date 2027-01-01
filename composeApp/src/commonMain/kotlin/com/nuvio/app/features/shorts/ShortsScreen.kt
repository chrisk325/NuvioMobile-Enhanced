package com.nuvio.app.features.shorts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.TrailerPlaybackMode
import com.nuvio.app.core.ui.CardRowItem
import com.nuvio.app.core.ui.CardRowSheen
import com.nuvio.app.core.ui.GlideLazyRow
import com.nuvio.app.core.ui.LocalNuvioProfileAvatarInset
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.cardRowMotion
import com.nuvio.app.core.ui.glass.NuvioBackdrop
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberSoftNuvioBackdrop
import com.nuvio.app.core.ui.nuvioOverlayGlass
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import com.nuvio.app.core.ui.rememberArtworkBlur
import com.nuvio.app.core.ui.rememberCardRowMotion
import com.nuvio.app.features.cinema.offerCinemaDeck
import com.nuvio.app.features.details.HeroTrailerAudioState
import com.nuvio.app.features.details.HeroTrailerSurface
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.components.HeroTrailerPlayerSurface
import com.nuvio.app.features.details.components.ImdbRatingSourceLabel
import com.nuvio.app.features.details.components.ImdbYellow
import com.nuvio.app.features.details.components.RatingsRow
import com.nuvio.app.features.details.resolvePlaybackSource
import com.nuvio.app.features.details.selectHeroTrailer
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.PendingTrackingMembershipRemoval
import com.nuvio.app.features.library.TrackingMembershipRemovalConfirmationHost
import com.nuvio.app.features.library.toLibraryItem
import com.nuvio.app.features.library.toggleLibraryWithFeedback
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.shorts_because_you_liked
import nuvio.composeapp.generated.resources.shorts_because_you_watched
import nuvio.composeapp.generated.resources.shorts_cast
import nuvio.composeapp.generated.resources.shorts_created_by
import nuvio.composeapp.generated.resources.shorts_details
import nuvio.composeapp.generated.resources.shorts_directed_by
import nuvio.composeapp.generated.resources.shorts_empty_message
import nuvio.composeapp.generated.resources.shorts_empty_title
import nuvio.composeapp.generated.resources.shorts_in_library
import nuvio.composeapp.generated.resources.shorts_like
import nuvio.composeapp.generated.resources.shorts_liked
import nuvio.composeapp.generated.resources.shorts_loading
import nuvio.composeapp.generated.resources.shorts_mute
import nuvio.composeapp.generated.resources.shorts_plan_to_watch
import nuvio.composeapp.generated.resources.shorts_popular_pick
import nuvio.composeapp.generated.resources.shorts_retry
import nuvio.composeapp.generated.resources.shorts_swipe_hint
import nuvio.composeapp.generated.resources.shorts_type_movie
import nuvio.composeapp.generated.resources.shorts_type_series
import nuvio.composeapp.generated.resources.shorts_unmute
import nuvio.composeapp.generated.resources.shorts_update_failed
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

private val GlassTint = Color.Black.copy(alpha = 0.30f)
private val PanelShape = RoundedCornerShape(24.dp)
private val PillShape = RoundedCornerShape(50)
private val HeroShape = RoundedCornerShape(26.dp)
private const val StaggerMillis = 70
private const val TrailerStartDelayMillis = 700L

@Composable
fun ShortsScreen(
    scrollToTopRequests: Flow<Unit>,
    onOpenDetails: (MetaPreview) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { ShortsRepository.start() }
    val state by ShortsRepository.uiState.collectAsStateWithLifecycle()
    val items = state.items
    var pendingRemoval by remember { mutableStateOf<PendingTrackingMembershipRemoval?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AnimatedContent(
            targetState = when {
                items.isNotEmpty() -> ShortsContentState.Feed
                state.isLoading || !state.hasLoaded -> ShortsContentState.Loading
                else -> ShortsContentState.Empty
            },
            transitionSpec = { fadeIn(NuvioMotion.standard()) togetherWith fadeOut(NuvioMotion.exit()) },
            label = "shorts_content",
        ) { contentState ->
            when (contentState) {
                ShortsContentState.Loading -> ShortsLoading()
                ShortsContentState.Empty -> ShortsEmpty(onRetry = ShortsRepository::refresh)
                ShortsContentState.Feed -> ShortsFeed(
                    state = state,
                    scrollToTopRequests = scrollToTopRequests,
                    onOpenDetails = onOpenDetails,
                    onRemovalConfirmation = { pendingRemoval = it },
                )
            }
        }
    }

    TrackingMembershipRemovalConfirmationHost(
        pending = pendingRemoval,
        onPendingChange = { pendingRemoval = it },
    )
}

private enum class ShortsContentState { Loading, Empty, Feed }

@Composable
private fun ShortsFeed(
    state: ShortsUiState,
    scrollToTopRequests: Flow<Unit>,
    onOpenDetails: (MetaPreview) -> Unit,
    onRemovalConfirmation: (PendingTrackingMembershipRemoval) -> Unit,
) {
    val items = state.items
    val pagerState = rememberPagerState(pageCount = { items.size })
    val itemCount by rememberUpdatedState(items.size)
    val scope = rememberCoroutineScope()
    val screenActive = LocalScreenActive.current
    val trailerMuted by remember { HeroTrailerAudioState.muted(HeroTrailerSurface.Shorts) }.collectAsStateWithLifecycle()
    val libraryState by LibraryRepository.uiState.collectAsStateWithLifecycle()
    var libraryTick by remember { mutableIntStateOf(0) }
    val failureMessage = stringResource(Res.string.shorts_update_failed)
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage to itemCount }
            .distinctUntilChanged()
            .collect { (page, count) -> if (count > 0) ShortsRepository.onPageSettled(page) }
    }
    LaunchedEffect(scrollToTopRequests) {
        scrollToTopRequests.collect {
            if (pagerState.currentPage > 0) {
                pagerState.animateScrollToPage(0)
            } else {
                ShortsRepository.refresh()
            }
        }
    }

    VerticalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        beyondViewportPageCount = 1,
        key = { page -> items.getOrNull(page)?.key ?: page },
        flingBehavior = PagerDefaults.flingBehavior(
            state = pagerState,
            snapAnimationSpec = spring(dampingRatio = 0.86f, stiffness = 380f),
        ),
    ) { page ->
        val item = items.getOrNull(page) ?: return@VerticalPager
        val meta = state.metaByKey[item.key]
        val saved = remember(libraryState, libraryTick, item.key) {
            LibraryRepository.isSaved(item.preview.id, item.preview.type)
        }
        ShortsPage(
            item = item,
            meta = meta,
            isCurrent = pagerState.currentPage == page,
            isSettled = pagerState.settledPage == page && !pagerState.isScrollInProgress,
            pageOffset = { (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction },
            liked = item.key in state.likedKeys,
            saved = saved,
            screenActive = screenActive,
            trailerMuted = trailerMuted,
            showSwipeHint = page == 0 && items.size > 1,
            onLike = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                ShortsRepository.toggleLike(item)
            },
            onSave = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch {
                    val libraryItem = meta?.toLibraryItem(savedAtEpochMs = 0L)
                        ?: item.preview.toLibraryItem(savedAtEpochMs = 0L)
                    toggleLibraryWithFeedback(
                        item = libraryItem,
                        failureMessage = failureMessage,
                        onRemovalConfirmation = onRemovalConfirmation,
                    )
                    libraryTick++
                }
            },
            onToggleMute = { HeroTrailerAudioState.toggleMuted(HeroTrailerSurface.Shorts) },
            onOpenDetails = {
                offerCinemaDeck(source = null, opened = item.preview) { items.map { it.preview } }
                onOpenDetails(item.preview)
            },
        )
    }
}

@Composable
private fun ShortsPage(
    item: ShortsItem,
    meta: MetaDetails?,
    isCurrent: Boolean,
    isSettled: Boolean,
    pageOffset: () -> Float,
    liked: Boolean,
    saved: Boolean,
    screenActive: Boolean,
    trailerMuted: Boolean,
    showSwipeHint: Boolean,
    onLike: () -> Unit,
    onSave: () -> Unit,
    onToggleMute: () -> Unit,
    onOpenDetails: () -> Unit,
) {
    val preview = item.preview
    val backdropUrl = meta?.background?.takeIf { it.isNotBlank() }
        ?: preview.banner?.takeIf { it.isNotBlank() }
        ?: preview.landscapePoster?.takeIf { it.isNotBlank() }
        ?: meta?.poster
        ?: preview.poster
    val glass = rememberSoftNuvioBackdrop()
    var revealed by remember(item.key) { mutableStateOf(false) }
    LaunchedEffect(isCurrent) { if (isCurrent) revealed = true }

    // Double tap anywhere off the controls likes the title, with a heart where the finger was.
    val heartScale = remember { Animatable(0f) }
    var heartPosition by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    val latestLiked by rememberUpdatedState(liked)
    val latestOnLike by rememberUpdatedState(onLike)

    Box(
        modifier = Modifier
            .fillMaxSize()
            // Each card draws only inside its own page: its scaled, parallaxed backdrop would
            // otherwise spill onto the card above and cover it while the pager is at rest.
            .clipToBounds()
            .pointerInput(item.key) {
                detectTapGestures(
                    onDoubleTap = { position ->
                        heartPosition = position
                        if (!latestLiked) latestOnLike()
                        scope.launch {
                            heartScale.snapTo(0f)
                            heartScale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 500f))
                            delay(350)
                            heartScale.animateTo(0f, NuvioMotion.exit())
                        }
                    },
                )
            },
    ) {
        ShortsBackground(
            imageUrl = backdropUrl,
            pageOffset = pageOffset,
            animate = isCurrent && screenActive,
            modifier = Modifier
                .fillMaxSize()
                .nuvioBackdropSource(glass),
        )

        val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val offset = pageOffset()
                    val distance = abs(offset).coerceIn(0f, 1f)
                    alpha = 1f - distance * 0.55f
                    val scale = 1f - distance * 0.06f
                    scaleX = scale
                    scaleY = scale
                }
                .padding(top = topInset + 12.dp, bottom = nuvioSafeBottomPadding(12.dp)),
        ) {
            ShortsReasonPill(
                reason = item.reason,
                backdrop = glass,
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .padding(end = LocalNuvioProfileAvatarInset.current)
                    .shortsReveal(revealed, order = 0),
            )
            Spacer(Modifier.height(14.dp))
            // The info below takes the room it needs; the trailer card fills what's left at the
            // top, full width on tall screens and smaller (still 16:9) on short ones.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                ShortsHeroMedia(
                    itemKey = item.key,
                    imageUrl = backdropUrl,
                    meta = meta,
                    playTrailer = isSettled && screenActive,
                    muted = trailerMuted,
                    backdrop = glass,
                    onToggleMute = onToggleMute,
                    onClick = onOpenDetails,
                    modifier = Modifier.shortsReveal(revealed, order = 1, rise = 40.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                ShortsInfo(
                    preview = preview,
                    meta = meta,
                    revealed = revealed,
                    backdrop = glass,
                    onOpenDetails = onOpenDetails,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                ShortsActionRail(
                    liked = liked,
                    saved = saved,
                    backdrop = glass,
                    onLike = onLike,
                    onSave = onSave,
                    onOpenDetails = onOpenDetails,
                    modifier = Modifier.shortsReveal(revealed, order = 3, rise = 0.dp, fromEnd = true),
                )
            }
            AnimatedVisibility(
                visible = showSwipeHint && revealed,
                enter = fadeIn(tween(NuvioMotion.EmphasizedMillis, delayMillis = 900)),
                exit = fadeOut(NuvioMotion.exit()),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                ShortsSwipeHint()
            }
        }

        val heartShown by remember { derivedStateOf { heartScale.value > 0.01f } }
        if (heartShown) {
            val density = LocalDensity.current
            val half = with(density) { 48.dp.roundToPx() }
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = null,
                tint = Color(0xFFFF3B6B),
                modifier = Modifier
                    .offset { IntOffset(heartPosition.x.toInt() - half, heartPosition.y.toInt() - half) }
                    .size(96.dp)
                    .graphicsLayer {
                        val heart = heartScale.value
                        scaleX = heart
                        scaleY = heart
                        alpha = heart.coerceIn(0f, 1f)
                        rotationZ = (1f - heart) * -18f
                    },
            )
        }
    }
}

@Composable
private fun ShortsBackground(
    imageUrl: String?,
    pageOffset: () -> Float,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    // A slow drift on the blurred art keeps the screen alive between trailers.
    val drift = remember { Animatable(0f) }
    LaunchedEffect(animate) {
        if (animate) {
            drift.animateTo(
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Reverse),
            )
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    val placement = Modifier
        .fillMaxSize()
        .graphicsLayer {
            val offset = pageOffset()
            val scale = 1.35f + drift.value * 0.12f
            scaleX = scale
            scaleY = scale
            translationY = offset * size.height * 0.35f
            translationX = (drift.value - 0.5f) * size.width * 0.06f
        }
    Box(modifier = modifier.clipToBounds().background(Color.Black)) {
        if (isLiquidGlassAvailable()) {
            // Blurred once: it never stops drifting, and a blur on it would be made anew for every frame.
            val blur = rememberArtworkBlur(56.dp)
            val sharp = rememberArtworkBackdrop(imageUrl, blurDivisor = 0)
            var art by remember(sharp, blur) { mutableStateOf(sharp?.let(blur::cached)) }
            LaunchedEffect(sharp, blur) {
                if (art == null && sharp != null) art = blur.of(sharp)
            }
            art?.let {
                Image(
                    bitmap = it,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = placement,
                )
            }
        } else {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = placement,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.28f), Color.Transparent),
                        center = Offset(0f, 0f),
                        radius = 1400f,
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.55f),
                        0.28f to Color.Black.copy(alpha = 0.20f),
                        0.55f to Color.Black.copy(alpha = 0.45f),
                        1f to Color.Black.copy(alpha = 0.92f),
                    ),
                ),
        )
    }
}

@Composable
private fun ShortsReasonPill(
    reason: ShortsReason,
    backdrop: NuvioBackdrop,
    modifier: Modifier = Modifier,
) {
    val text = when (reason.kind) {
        ShortsReasonKind.Watched -> reason.sourceTitle?.let { stringResource(Res.string.shorts_because_you_watched, it) }
        ShortsReasonKind.Liked -> reason.sourceTitle?.let { stringResource(Res.string.shorts_because_you_liked, it) }
        ShortsReasonKind.Popular -> null
    } ?: stringResource(Res.string.shorts_popular_pick)
    Row(
        modifier = modifier
            .nuvioOverlayGlass(backdrop = backdrop, shape = PillShape, containerColor = GlassTint)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ShortsHeroMedia(
    itemKey: String,
    imageUrl: String?,
    meta: MetaDetails?,
    playTrailer: Boolean,
    muted: Boolean,
    backdrop: NuvioBackdrop,
    onToggleMute: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val trailersSupported = AppFeaturePolicy.heroTrailerPlaybackSupported &&
        AppFeaturePolicy.trailerPlaybackMode == TrailerPlaybackMode.IN_APP
    var trailerSource by remember(itemKey) { mutableStateOf<TrailerPlaybackSource?>(null) }
    var trailerReady by remember(itemKey) { mutableStateOf(false) }
    var trailerEnded by remember(itemKey) { mutableStateOf(false) }

    LaunchedEffect(itemKey, meta, playTrailer, trailersSupported) {
        if (!playTrailer || !trailersSupported || meta == null || trailerSource != null || trailerEnded) return@LaunchedEffect
        // Wait for the swipe to come to rest before spending data on a trailer.
        delay(TrailerStartDelayMillis)
        val trailer = selectHeroTrailer(meta.trailers, AppFeaturePolicy.youTubeTrailerPlaybackEnabled)
            ?: return@LaunchedEffect
        val source = runCatching { trailer.resolvePlaybackSource() }.getOrNull()
        if (source == null) trailerEnded = true else trailerSource = source
    }
    LaunchedEffect(playTrailer) { if (!playTrailer) trailerReady = false }

    val trailerAlpha by animateFloatAsState(
        targetValue = if (trailerReady && playTrailer) 1f else 0f,
        animationSpec = NuvioMotion.standard(),
        label = "shorts_trailer_alpha",
    )
    Box(
        modifier = modifier
            // No fillMaxWidth: the ratio alone lets the card shrink when height runs short.
            .aspectRatio(16f / 9f)
            .shadow(elevation = 24.dp, shape = HeroShape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(HeroShape)
            .background(Color.White.copy(alpha = 0.06f))
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = imageUrl,
            contentDescription = meta?.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        val sourceUrl = trailerSource?.videoUrl?.takeIf { it.isNotBlank() && !trailerEnded }
        if (sourceUrl != null && playTrailer) {
            HeroTrailerPlayerSurface(
                sourceUrl = sourceUrl,
                sourceAudioUrl = trailerSource?.audioUrl,
                playWhenReady = playTrailer,
                muted = muted,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = trailerAlpha },
                onReady = { trailerReady = true },
                onEnded = {
                    trailerReady = false
                    trailerEnded = true
                },
                onError = {
                    trailerReady = false
                    trailerEnded = true
                },
            )
        }
        // A soft inner edge so the card sits in the blurred art instead of on top of it.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.6f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.45f),
                    ),
                ),
        )
        AnimatedVisibility(
            visible = trailerReady && playTrailer,
            enter = fadeIn(NuvioMotion.standard()) + scaleIn(NuvioMotion.standard(), initialScale = 0.8f),
            exit = fadeOut(NuvioMotion.exit()) + scaleOut(NuvioMotion.exit(), targetScale = 0.8f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .nuvioOverlayGlass(backdrop = backdrop, shape = CircleShape, containerColor = GlassTint)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleMute),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = stringResource(if (muted) Res.string.shorts_unmute else Res.string.shorts_mute),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ShortsInfo(
    preview: MetaPreview,
    meta: MetaDetails?,
    revealed: Boolean,
    backdrop: NuvioBackdrop,
    onOpenDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = meta?.name ?: preview.name
    val logo = meta?.logo?.takeIf { it.isNotBlank() } ?: preview.logo?.takeIf { it.isNotBlank() }
    val genres = (meta?.genres?.takeIf { it.isNotEmpty() } ?: preview.genres).take(3)
    val description = meta?.description?.takeIf { it.isNotBlank() } ?: preview.description
    val isSeries = normalizeShortsType(preview.type) == "series"
    val facts = listOfNotNull(
        stringResource(if (isSeries) Res.string.shorts_type_series else Res.string.shorts_type_movie),
        (meta?.releaseInfo ?: preview.releaseInfo)?.takeIf { it.isNotBlank() },
        (meta?.runtime ?: preview.runtime)?.takeIf { it.isNotBlank() },
        (meta?.ageRating ?: preview.ageRating)?.takeIf { it.isNotBlank() },
    )
    val ratings = meta?.externalRatings?.takeIf { it.isNotEmpty() } ?: preview.externalRatings
    val imdbRating = (meta?.imdbRating ?: preview.imdbRating)
        ?.takeIf { it.isNotBlank() && it.toDoubleOrNull()?.let { value -> value > 0.0 } == true }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .shortsReveal(revealed, order = 2)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpenDetails,
                ),
        ) {
            AnimatedContent(
                targetState = logo,
                transitionSpec = { fadeIn(NuvioMotion.standard()) togetherWith fadeOut(NuvioMotion.exit()) },
                label = "shorts_logo",
            ) { logoUrl ->
                if (logoUrl != null) {
                    AsyncImage(
                        model = logoUrl,
                        contentDescription = name,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                        modifier = Modifier
                            .heightIn(max = 72.dp)
                            .widthIn(max = 260.dp),
                    )
                } else {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.shortsReveal(revealed, order = 3),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = facts.joinToString("  •  "),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }

        if (ratings.isNotEmpty() || imdbRating != null) {
            Box(modifier = Modifier.shortsReveal(revealed, order = 4)) {
                if (ratings.isNotEmpty()) {
                    RatingsRow(ratings = ratings, maxItems = 4)
                } else if (imdbRating != null) {
                    val style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ImdbRatingSourceLabel(storeTextStyle = style)
                        Spacer(Modifier.width(5.dp))
                        Text(text = imdbRating, style = style, color = ImdbYellow)
                    }
                }
            }
        }

        if (genres.isNotEmpty()) {
            Row(
                modifier = Modifier.shortsReveal(revealed, order = 5),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                genres.forEach { genre ->
                    Text(
                        text = genre,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier
                            .nuvioOverlayGlass(backdrop = backdrop, shape = PillShape, containerColor = GlassTint)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }

        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                color = Color.White.copy(alpha = 0.82f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .shortsReveal(revealed, order = 6)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onOpenDetails,
                    ),
            )
        }

        if (meta != null) {
            ShortsPeoplePanel(
                meta = meta,
                backdrop = backdrop,
                modifier = Modifier.shortsReveal(revealed, order = 7),
            )
        }
    }
}

@Composable
private fun ShortsPeoplePanel(
    meta: MetaDetails,
    backdrop: NuvioBackdrop,
    modifier: Modifier = Modifier,
) {
    val creators = meta.director.ifEmpty {
        meta.crew.filter { person -> person.role?.contains("creator", ignoreCase = true) == true }.map { it.name }
    }.distinct()
    val directedLabel = if (meta.director.isNotEmpty()) Res.string.shorts_directed_by else Res.string.shorts_created_by
    val creatorPhoto = creators.firstOrNull()?.let { first ->
        meta.crew.firstOrNull { it.name.equals(first, ignoreCase = true) && !it.photo.isNullOrBlank() }?.photo
    }
    val cast = meta.cast.take(12)
    if (creators.isEmpty() && cast.isEmpty()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .nuvioOverlayGlass(backdrop = backdrop, shape = PanelShape, containerColor = GlassTint)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (creators.isNotEmpty()) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PersonAvatar(name = creators.first(), photo = creatorPhoto, avatarSize = 26.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(directedLabel, creators.take(2).joinToString(", ")),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (cast.isNotEmpty()) {
            Text(
                text = stringResource(Res.string.shorts_cast),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = 14.dp),
            )
            val rowState = rememberLazyListState()
            val motion = rememberCardRowMotion(rowState)
            GlideLazyRow(
                modifier = Modifier.cardRowMotion(motion),
                state = rowState,
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(cast) { index, person ->
                    CardRowItem(motion, index) { CastMember(person) }
                }
            }
        }
    }
}

@Composable
private fun CastMember(person: MetaPerson) {
    Column(
        modifier = Modifier.width(58.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PersonAvatar(name = person.name, photo = person.photo, avatarSize = 50.dp)
        Spacer(Modifier.height(5.dp))
        Text(
            text = person.name,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 2,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PersonAvatar(
    name: String,
    photo: String?,
    avatarSize: androidx.compose.ui.unit.Dp,
) {
    Box(
        modifier = Modifier
            .size(avatarSize)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() },
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.8f),
        )
        if (!photo.isNullOrBlank()) {
            AsyncImage(
                model = photo,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        CardRowSheen()
    }
}

@Composable
private fun ShortsActionRail(
    liked: Boolean,
    saved: Boolean,
    backdrop: NuvioBackdrop,
    onLike: () -> Unit,
    onSave: () -> Unit,
    onOpenDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ShortsActionButton(
            icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            label = stringResource(if (liked) Res.string.shorts_liked else Res.string.shorts_like),
            active = liked,
            activeTint = Color(0xFFFF3B6B),
            backdrop = backdrop,
            onClick = onLike,
        )
        ShortsActionButton(
            icon = if (saved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
            label = stringResource(if (saved) Res.string.shorts_in_library else Res.string.shorts_plan_to_watch),
            active = saved,
            activeTint = MaterialTheme.colorScheme.primary,
            backdrop = backdrop,
            onClick = onSave,
        )
        ShortsActionButton(
            icon = Icons.Rounded.Info,
            label = stringResource(Res.string.shorts_details),
            active = false,
            activeTint = Color.White,
            backdrop = backdrop,
            onClick = onOpenDetails,
        )
    }
}

@Composable
private fun ShortsActionButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeTint: Color,
    backdrop: NuvioBackdrop,
    onClick: () -> Unit,
) {
    // A pop on each change of state, so a tap reads as done without looking.
    val pop = remember { Animatable(1f) }
    var lastActive by remember { mutableStateOf(active) }
    LaunchedEffect(active) {
        if (active != lastActive) {
            lastActive = active
            pop.snapTo(0.7f)
            pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 600f))
        }
    }
    Column(
        modifier = Modifier.width(64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                }
                .nuvioOverlayGlass(backdrop = backdrop, shape = CircleShape, containerColor = GlassTint)
                .clip(CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = icon,
                transitionSpec = {
                    (fadeIn(NuvioMotion.quick()) + scaleIn(NuvioMotion.quick(), initialScale = 0.6f)) togetherWith
                        (fadeOut(NuvioMotion.exit()) + scaleOut(NuvioMotion.exit(), targetScale = 0.6f))
                },
                label = "shorts_action_icon",
            ) { target ->
                Icon(
                    imageVector = target,
                    contentDescription = label,
                    tint = if (active) activeTint else Color.White,
                    modifier = Modifier.size(25.dp),
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ShortsSwipeHint() {
    val bob = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        bob.animateTo(1f, infiniteRepeatable(tween(900, easing = NuvioMotion.StandardEasing), RepeatMode.Reverse))
    }
    Row(
        modifier = Modifier
            .padding(top = 8.dp)
            .graphicsLayer { translationY = -bob.value * 6.dp.toPx() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowUp,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = stringResource(Res.string.shorts_swipe_hint),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.7f),
        )
    }
}

@Composable
private fun ShortsLoading() {
    val shimmer = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        shimmer.animateTo(1f, infiniteRepeatable(tween(1_100, easing = LinearEasing), RepeatMode.Reverse))
    }
    val accent = MaterialTheme.colorScheme.primary
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.22f), Color.Black),
                    center = Offset(0f, 0f),
                    radius = 1600f,
                ),
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topInset + 12.dp, bottom = nuvioSafeBottomPadding(12.dp)),
        ) {
            val skeleton = Modifier.drawBehind { drawRect(Color.White.copy(alpha = 0.06f + shimmer.value * 0.06f)) }
            Box(
                Modifier
                    .padding(horizontal = 20.dp)
                    .size(width = 200.dp, height = 32.dp)
                    .clip(PillShape)
                    .then(skeleton),
            )
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(HeroShape)
                    .then(skeleton),
            )
            Spacer(Modifier.weight(1f))
            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(width = 220.dp, height = 44.dp).clip(RoundedCornerShape(12.dp)).then(skeleton))
                Box(Modifier.size(width = 160.dp, height = 14.dp).clip(PillShape).then(skeleton))
                Box(Modifier.fillMaxWidth(0.8f).height(14.dp).clip(PillShape).then(skeleton))
                Box(Modifier.fillMaxWidth(0.6f).height(14.dp).clip(PillShape).then(skeleton))
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(Res.string.shorts_loading),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.7f),
                )
            }
        }
    }
}

@Composable
private fun ShortsEmpty(onRetry: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.18f), Color.Black),
                    center = Offset(0f, 0f),
                    radius = 1600f,
                ),
            )
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(40.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(Res.string.shorts_empty_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(Res.string.shorts_empty_message),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier
                    .clip(PillShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(Res.string.shorts_retry),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                )
            }
        }
    }
}

/**
 * Staggered entrance for a card's parts: each fades in and rises (or slides in from the end)
 * a beat after the one before it, the first time its card comes on screen.
 */
@Composable
private fun Modifier.shortsReveal(
    revealed: Boolean,
    order: Int,
    rise: androidx.compose.ui.unit.Dp = 24.dp,
    fromEnd: Boolean = false,
): Modifier {
    val progress by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = if (revealed) {
            tween(
                durationMillis = NuvioMotion.EmphasizedMillis,
                delayMillis = order * StaggerMillis,
                easing = NuvioMotion.EmphasizedEasing,
            )
        } else {
            snap()
        },
        label = "shorts_reveal",
    )
    val density = LocalDensity.current
    val risePx = with(density) { rise.toPx() }
    val slidePx = with(density) { 36.dp.toPx() }
    return graphicsLayer {
        alpha = progress
        if (fromEnd) {
            translationX = (1f - progress) * slidePx
        } else {
            translationY = (1f - progress) * risePx
        }
    }
}
