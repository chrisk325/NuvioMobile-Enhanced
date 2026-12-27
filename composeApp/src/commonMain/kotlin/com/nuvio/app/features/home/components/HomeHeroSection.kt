package com.nuvio.app.features.home.components

import com.nuvio.app.core.ui.NuvioMotion
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.TrailerPlaybackMode
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.ui.ArtworkPageFade
import com.nuvio.app.core.ui.KeepBehindDistance
import com.nuvio.app.core.ui.awaitPageSettled
import com.nuvio.app.core.ui.LocalArtworkPage
import com.nuvio.app.core.ui.LocalDynamicArtworkWash
import com.nuvio.app.core.ui.LocalNuvioProfileAvatarInset
import com.nuvio.app.core.ui.drawArtworkWashFade
import com.nuvio.app.core.ui.rememberArtworkWashFadeAnchor
import com.nuvio.app.core.ui.platformPhysicalTopInset
import com.nuvio.app.core.ui.rememberDynamicArtworkBackgroundEnabled
import com.nuvio.app.core.ui.PrefetchArtworkDominantColors
import com.nuvio.app.core.ui.focusedAlignment
import com.nuvio.app.core.ui.rememberBackdropFocusState
import com.nuvio.app.core.ui.revealAlpha
import com.nuvio.app.core.ui.heroStretchHeight
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.ScreenActivityEffect
import com.nuvio.app.core.ui.heroStretchZoom
import com.nuvio.app.features.cinema.CinemaReturnTarget
import com.nuvio.app.features.details.HeroTrailerAudioState
import com.nuvio.app.isIos
import com.nuvio.app.features.details.HeroTrailerSurface
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.components.DetailHeroMetaBadge
import com.nuvio.app.features.details.components.HeroTrailerPlayerSurface
import com.nuvio.app.features.details.selectHeroTrailer
import com.nuvio.app.features.details.resolvePlaybackSource
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.home.HomeHeroArtworkSource
import com.nuvio.app.features.home.HomeHeroStyle
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.player.MiniPlayerController
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import com.nuvio.app.core.ui.centeredVerticalBarPadding
import com.nuvio.app.core.ui.withVerticalBar
import com.nuvio.app.core.ui.LocalPosterClickAnchor
import com.nuvio.app.core.ui.PosterLiftSource
import com.nuvio.app.core.ui.PosterPlacement
import com.nuvio.app.core.ui.PosterZoomAnchor
import com.nuvio.app.core.ui.collectMappedAsState
import com.nuvio.app.core.ui.heldCard
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

private const val HERO_BACKGROUND_PARALLAX = 0.055f

// Ken Burns drift on the still artwork: a slow zoom with a sideways pan. The pan stays under half
// the extra zoom, so the artwork always covers the hero, also in the card style (scale 1).
private const val HERO_KEN_BURNS_DURATION_MS = 9_000
private const val HERO_KEN_BURNS_ZOOM = 0.18f
private const val HERO_KEN_BURNS_DRIFT = 0.05f
private const val HERO_BACKGROUND_SCALE = 1.14f
private const val HERO_CONTENT_PARALLAX = 0.18f
private const val HERO_SCROLL_PARALLAX = 0.3f
private const val HERO_SCROLL_DOWN_SCALE_MULTIPLIER = 0.0001f
private const val HERO_SCROLL_UP_SCALE_MULTIPLIER = 0.002f
private const val HERO_SCROLL_MAX_SCALE = 1.3f
private const val HERO_SWIPE_THRESHOLD_FRACTION = 0.16f
private const val HERO_SWIPE_VELOCITY_THRESHOLD = 300f
private const val HERO_AUTO_SCROLL_INTERVAL_MS = 6_000L
private const val HERO_AUTO_SCROLL_TRANSITION_MS = 700
private val HERO_THUMBNAIL_HEIGHT = 76.dp
private const val MOBILE_HERO_VIEWPORT_RATIO = 0.82f
private const val MOBILE_PORTRAIT_HERO_WIDTH_RATIO = 1.78f
private const val MOBILE_PORTRAIT_HERO_MIN_WIDTH_RATIO = 1.5f
private const val MOBILE_PORTRAIT_HERO_MAX_VIEWPORT_FRACTION = 0.8f
private const val MOBILE_HERO_MIN_HEIGHT_DP = 360f
private const val MOBILE_HERO_MAX_HEIGHT_DP = 760f
private const val TABLET_LANDSCAPE_HERO_HEIGHT_MULTIPLIER = 1.5f

/** Names the hero's titles as the list a details card was opened from. */
internal const val HomeHeroCinemaSource = "home-hero"

internal object HomeHeroTrailerPlaybackController {
    private var stopCallback: (() -> Unit)? = null

    fun register(stop: () -> Unit) {
        stopCallback = stop
    }

    fun unregister(stop: () -> Unit) {
        if (stopCallback === stop) stopCallback = null
    }

    fun forceStop() {
        stopCallback?.invoke()
    }
}

private object HomeHeroTrailerPlaybackPositionStore {
    private val positions = mutableMapOf<String, Long>()

    fun get(key: String): Long = positions[key] ?: 0L

    fun set(key: String, positionMs: Long) {
        if (positionMs > 0L) positions[key] = positionMs
    }

    fun clear(key: String) {
        positions.remove(key)
    }
}

internal const val TMDB_POSTER_HEIGHT_RATIO = 1.5f

internal const val BACKDROP_HEIGHT_RATIO = 9f / 16f

private const val CARD_WIDE_MAX_VIEWPORT_FRACTION = 0.72f
internal val HERO_CARD_CORNER_RADIUS = 28.dp
internal val HERO_CARD_HORIZONTAL_PADDING = 12.dp
internal val HERO_CARD_TOP_PADDING = 8.dp
internal val HeroProgressLineWidth = 32.dp
internal val HeroProgressLineHeight = 8.dp

/** How far past the hero it goes on to its next title: as far as the list keeps any item built. */
private val HeroNearbyDistance = KeepBehindDistance

internal fun heroUsesWideArtwork(
    maxWidth: Dp,
    viewportHeight: Dp?,
    isTablet: Boolean,
): Boolean = isTablet || (viewportHeight != null && maxWidth > viewportHeight)

internal fun cardHeroHeight(
    maxWidth: Dp,
    viewportHeight: Dp?,
    isTablet: Boolean,
): Dp = if (heroUsesWideArtwork(maxWidth, viewportHeight, isTablet)) {
    val wideHeight = maxWidth * BACKDROP_HEIGHT_RATIO
    if (viewportHeight != null) {
        minOf(wideHeight, viewportHeight * CARD_WIDE_MAX_VIEWPORT_FRACTION)
    } else {
        wideHeight
    }
} else {
    maxWidth * TMDB_POSTER_HEIGHT_RATIO
}

internal data class HomeHeroLayout(
    val isTablet: Boolean,
    val heroHeight: Dp,
    val contentMaxWidth: Dp,
    val contentWidthFraction: Float,
    val contentHorizontalPadding: Dp,
    val contentVerticalPadding: Dp,
    val bottomFadeHeight: Dp,
    val logoWidthFraction: Float,
)

@OptIn(ExperimentalCoroutinesApi::class)
@Composable
internal fun HomeHeroSection(
    items: List<MetaPreview>,
    modifier: Modifier = Modifier,
    viewportHeight: Dp? = null,
    mobileBelowSectionHeightHint: Dp? = null,
    heroStyle: HomeHeroStyle = HomeHeroStyle.FULL_BLEED,
    listState: LazyListState? = null,
    stretchPx: () -> Float = { 0f },
    trailerPlaybackEnabled: Boolean = false,
    trailerStartDelaySeconds: Int = 0,
    trailerStartUnmuted: Boolean = false,
    showImdbRating: Boolean = true,
    showMdbListRatings: Boolean = false,
    onItemClick: ((MetaPreview) -> Unit)? = null,
    onActiveArtworkChange: ((String?) -> Unit)? = null,
    onTitleShown: ((itemKeys: List<String>, index: Int) -> Unit)? = null,
) {
    if (items.isEmpty()) return

    val pagerState = key(items.size) {
        rememberPagerState(
            initialPage = if (items.size > 1) {
                Int.MAX_VALUE / 2 - (Int.MAX_VALUE / 2) % items.size
            } else {
                0
            },
            pageCount = { if (items.size > 1) Int.MAX_VALUE else 1 },
        )
    }
    // The card of a title swiped to from the hero closes into that title, not the one it was opened on.
    remember(pagerState) {
        val index = CinemaReturnTarget.posterKeyFor(HomeHeroCinemaSource)
            ?.let { posterKey -> items.indexOfFirst { it.stableKey() == posterKey } }
            ?: -1
        if (index >= 0) {
            Snapshot.withoutReadObservation {
                val page = heroPageShowing(index, items.size, pagerState.currentPage)
                if (page != pagerState.currentPage) pagerState.requestScrollToPage(page)
            }
        }
        index
    }
    val pinState = remember { HeroPinState() }
    // Reading the pages here recomposes on every settle, which is what releases a pinned title.
    val displayItems = pinState.resolve(
        items = items,
        currentPage = pagerState.currentPage,
        settledPage = pagerState.settledPage,
    )
    val latestOnTitleShown by rememberUpdatedState(onTitleShown)
    // The titles change while the pager stays, so the effect must not hold on to the ones it started with.
    val latestItems by rememberUpdatedState(items)
    LaunchedEffect(pagerState, items.size) {
        if (items.size <= 1) return@LaunchedEffect
        snapshotFlow { pagerState.settledPage }.collect { page ->
            val shownItems = latestItems
            latestOnTitleShown?.invoke(shownItems.map { item -> item.stableKey() }, page % shownItems.size)
        }
    }
    val coroutineScope = rememberCoroutineScope()
    val autoScrollPage = pagerState.settledPage
    val effectiveTrailerPlaybackEnabled = trailerPlaybackEnabled &&
        AppFeaturePolicy.heroTrailerPlaybackSupported &&
        AppFeaturePolicy.trailerPlaybackMode == TrailerPlaybackMode.IN_APP &&
        !MiniPlayerController.isActive

    LaunchedEffect(pagerState) {
        pagerState.scrollToPage(pagerState.currentPage)
    }

    ScreenActivityEffect(pagerState) { active ->
        if (!active) {
            pagerState.stopScroll(MutatePriority.PreventUserInput)
            pagerState.scrollToPage(pagerState.currentPage)
        }
    }

    // Building the hero is the heaviest work on Home, so the list keeps it while it is scrolled past
    // instead of taking it down and building it again mid-scroll. A trailer's player is let go.
    if (listState != null && !effectiveTrailerPlaybackEnabled) {
        val listItem = LocalPinnableContainer.current
        DisposableEffect(listItem) {
            val pin = listItem?.pin()
            onDispose { pin?.release() }
        }
    }
    val nearbyDistancePx = with(LocalDensity.current) { HeroNearbyDistance.roundToPx() }
    val isHeroNearby by remember(listState, nearbyDistancePx) {
        derivedStateOf {
            listState == null ||
                listState.firstVisibleItemIndex == 0 ||
                (listState.firstVisibleItemIndex == 1 && listState.firstVisibleItemScrollOffset < nearbyDistancePx)
        }
    }

    val autoScrollProgress = remember(pagerState, autoScrollPage) { Animatable(0f) }
    // Without auto-scroll there is no time to show, so the line shows the place in the list instead.
    val positionProgress = animateFloatAsState(
        targetValue = (pagerState.currentPage % displayItems.size + 1f) / displayItems.size,
        animationSpec = NuvioMotion.standard(),
        label = "home_hero_position_progress",
    )
    val indicatorProgress: () -> Float = {
        when {
            effectiveTrailerPlaybackEnabled -> positionProgress.value
            // The next page has settled, but its own progress is not composed yet.
            pagerState.settledPage != autoScrollPage -> 0f
            else -> autoScrollProgress.value
        }
    }
    val indicatorFillAlpha: () -> Float = {
        if (effectiveTrailerPlaybackEnabled) {
            1f
        } else {
            1f - abs(heroPageOffset(pagerState, pagerState.settledPage)).coerceIn(0f, 1f)
        }
    }

    // These scroll with the page as one piece, and change title more slowly than the others.
    val isStyledHero = heroStyle == HomeHeroStyle.FOCUS ||
        heroStyle == HomeHeroStyle.GALLERY ||
        heroStyle == HomeHeroStyle.UP_NEXT

    ScreenActivityEffect(autoScrollPage, displayItems.size, effectiveTrailerPlaybackEnabled, listState, isStyledHero) { active ->
        if (!active || displayItems.size <= 1 || effectiveTrailerPlaybackEnabled) return@ScreenActivityEffect
        val isPageScrolling = { listState?.isScrollInProgress == true }
        // Out of sight the hero stays on its title, and starts its time over once it is back.
        snapshotFlow { isHeroNearby }
            .mapLatest { nearby ->
                autoScrollProgress.snapTo(0f)
                if (!nearby) awaitCancellation()
                coroutineScope {
                    // The delay, not the animation, decides when to move on: with system animations
                    // turned off the animation ends at once.
                    val fill = launch {
                        autoScrollProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(HERO_AUTO_SCROLL_INTERVAL_MS.toInt(), easing = LinearEasing),
                        )
                    }
                    delay(HERO_AUTO_SCROLL_INTERVAL_MS)
                    // The next title also fades the whole page to its artwork, too much to draw mid-scroll.
                    awaitPageSettled(isPageScrolling)
                    while (pagerState.isScrollInProgress) {
                        delay(100L)
                    }
                    fill.cancel()
                }
            }
            .first()

        val nextPage = pagerState.currentPage + 1
        pagerState.animateScrollToPage(
            page = nextPage,
            animationSpec = if (isStyledHero) {
                tween(HERO_STYLED_TRANSITION_MS, easing = HeroStyledTransitionEasing)
            } else {
                tween(HERO_AUTO_SCROLL_TRANSITION_MS, easing = FastOutSlowInEasing)
            },
        )
    }

    val isCardStyle = heroStyle == HomeHeroStyle.CARD
    val statusBarTopPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val useNativeNavigation = LocalUseNativeNavigation.current
    val cardInsetModifier = if (isCardStyle) {
        Modifier.padding(
            top = statusBarTopPadding + HERO_CARD_TOP_PADDING,
            start = HERO_CARD_HORIZONTAL_PADDING,
            end = HERO_CARD_HORIZONTAL_PADDING,
        )
    } else {
        Modifier
    }
    val heroShape = if (isCardStyle) {
        RoundedCornerShape(HERO_CARD_CORNER_RADIUS)
    } else {
        RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)
    }

    // With the cinema layout the details card grows out of the hero and shrinks back into it, as it
    // does with a poster. The hero is recorded with everything on it, and moves as one picture.
    val cinemaLayoutEnabled by remember { MetaScreenSettingsRepository.uiState }
        .collectMappedAsState { it.cinemaLayoutEnabled }
    val onHeroClickAnchor = LocalPosterClickAnchor.current.takeIf { cinemaLayoutEnabled }
    val heroPlacement = remember { PosterPlacement() }
    val heroKey = displayItems[pagerState.currentPage % displayItems.size].stableKey()
    val heroSource = if (onHeroClickAnchor != null) {
        val graphicsContext = LocalGraphicsContext.current
        remember(graphicsContext, heroKey) {
            PosterLiftSource(graphicsContext, heroPlacement, posterKey = heroKey, isHero = true)
        }
    } else {
        null
    }
    val heroCornerRadius = if (isCardStyle) HERO_CARD_CORNER_RADIUS else 0.dp
    val openItem: ((MetaPreview) -> Unit)? = remember(onItemClick, onHeroClickAnchor, heroSource, heroCornerRadius) {
        onItemClick?.let { open ->
            { item: MetaPreview ->
                // While the pages change, the title pressed may not be the one the hero counts as.
                heroSource?.takeIf { it.posterKey == item.stableKey() }?.let { source ->
                    source.bounds?.let { bounds ->
                        onHeroClickAnchor?.invoke(
                            PosterZoomAnchor(bounds, imageUrl = null, cornerRadius = heroCornerRadius)
                                .also { it.source = source },
                        )
                    }
                }
                open(item)
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .then(cardInsetModifier)
                .then(if (heroSource != null) Modifier.heldCard(heroSource) else Modifier)
                .homeHeroPagerGesture(
                    pagerState = pagerState,
                    itemCount = displayItems.size,
                    coroutineScope = coroutineScope,
                )
                .clip(heroShape),
        ) {
            val baseLayout = homeHeroLayout(
                maxWidthDp = maxWidth.value,
                viewportHeightDp = viewportHeight?.value,
                mobileBelowSectionHeightHintDp = mobileBelowSectionHeightHint?.value,
            )
            val layout = if (isCardStyle) {
                baseLayout.copy(
                    heroHeight = cardHeroHeight(
                        maxWidth = maxWidth,
                        viewportHeight = viewportHeight,
                        isTablet = baseLayout.isTablet,
                    ),
                )
            } else {
                baseLayout
            }
            val effectiveArtworkSource = when {
                !isCardStyle -> HomeHeroArtworkSource.BACKDROP
                heroUsesWideArtwork(maxWidth, viewportHeight, baseLayout.isTablet) ->
                    HomeHeroArtworkSource.BACKDROP
                else -> HomeHeroArtworkSource.POSTER
            }
            val isGallery = heroStyle == HomeHeroStyle.GALLERY &&
                !heroUsesWideArtwork(maxWidth, viewportHeight, baseLayout.isTablet)
            val isUpNext = heroStyle == HomeHeroStyle.UP_NEXT
            val isFocus = isStyledHero && !isGallery && !isUpNext
            val artworkParallax = when {
                isCardStyle || isGallery || isUpNext -> 0f
                else -> HERO_BACKGROUND_PARALLAX
            }
            val artworkBaseScale = if (isCardStyle || isGallery) 1f else HERO_BACKGROUND_SCALE
            val artworkFollowsScroll = !isCardStyle && !isStyledHero
            val heroWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
            val heroHeightPx = with(LocalDensity.current) { layout.heroHeight.toPx() }
            val scrollOffsetPx by remember(listState, heroHeightPx) {
                derivedStateOf {
                    when {
                        listState == null -> 0f
                        listState.firstVisibleItemIndex > 0 -> heroHeightPx
                        else -> listState.firstVisibleItemScrollOffset.toFloat()
                    }
                }
            }
            // Read in effects where possible: reading it here recomposes the whole hero mid-scroll.
            val heroScrolledAway = remember(listState, heroHeightPx) {
                derivedStateOf { scrollOffsetPx >= heroHeightPx * 0.6f }
            }
            val contentPadding = if (layout.isTablet) {
                PaddingValues(horizontal = layout.contentHorizontalPadding).withVerticalBar()
            } else {
                centeredVerticalBarPadding(layout.contentHorizontalPadding)
            }
            val galleryLayout = heroGalleryLayout(
                maxWidth = maxWidth,
                heroHeight = layout.heroHeight,
                statusBarHeight = statusBarTopPadding,
            )
            // A small copy of the hero in shape, so that growing into it crops nothing anew.
            val thumbnailWidth = (HERO_THUMBNAIL_HEIGHT * (maxWidth / layout.heroHeight)).coerceIn(40.dp, 136.dp)
            val layoutDirection = LocalLayoutDirection.current
            val thumbnailBounds = with(LocalDensity.current) {
                val width = thumbnailWidth.toPx()
                val height = HERO_THUMBNAIL_HEIGHT.toPx()
                val start = contentPadding.calculateStartPadding(layoutDirection).toPx()
                Rect(
                    offset = Offset(
                        x = if (layoutDirection == LayoutDirection.Rtl) heroWidthPx - start - width else start,
                        y = heroHeightPx - layout.contentVerticalPadding.toPx() - height,
                    ),
                    size = Size(width, height),
                )
            }
            val currentPage = pagerState.currentPage
            val visiblePages = remember(currentPage, pagerState.pageCount, displayItems.size) {
                listOf(
                    (currentPage - 1).coerceAtLeast(0),
                    (currentPage + 1).coerceAtMost(pagerState.pageCount - 1),
                    currentPage,
                ).distinct()
                    .map { page -> HeroPageLayer(page = page, itemIndex = page % displayItems.size) }
            }
            val currentItem = displayItems[currentPage % displayItems.size]

            val activeArtworkUrl = heroArtworkUrl(displayItems[pagerState.targetPage % displayItems.size], effectiveArtworkSource)
            LaunchedEffect(onActiveArtworkChange, activeArtworkUrl) {
                onActiveArtworkChange?.invoke(activeArtworkUrl)
            }
            if (onActiveArtworkChange != null && rememberDynamicArtworkBackgroundEnabled()) {
                val heroArtworkUrls = remember(displayItems, effectiveArtworkSource) {
                    displayItems.mapNotNull { item -> heroArtworkUrl(item, effectiveArtworkSource) }
                }
                PrefetchArtworkDominantColors(heroArtworkUrls)
            }
            // Background cache: download the artwork of every hero item, not just the neighbours
            // (no-op while the background artwork cache is disabled).
            val heroBackgroundCacheTargets = remember(displayItems, effectiveArtworkSource) {
                displayItems.mapNotNull { item ->
                    heroArtworkUrl(item, effectiveArtworkSource)?.let { url ->
                        com.nuvio.app.core.cache.ImageCacheTarget(imageUrl = url)
                    }
                }
            }
            com.nuvio.app.core.cache.ImageCachePrefetchEffect(
                type = com.nuvio.app.core.cache.CacheType.Backgrounds,
                targets = heroBackgroundCacheTargets,
            )
            val heroArtworkImageLoader = com.nuvio.app.core.cache.rememberBackgroundImageLoader()

            val platformContext = LocalPlatformContext.current
            LaunchedEffect(pagerState.settledPage, displayItems, effectiveArtworkSource, heroArtworkImageLoader) {
                val settled = pagerState.settledPage
                val neighbours = listOf(settled + 1, settled - 1)
                    .filter { page -> page >= 0 && displayItems.size > 1 }
                    .map { page -> displayItems[page % displayItems.size] }
                    .distinct()
                val imageLoader = SingletonImageLoader.get(platformContext)
                neighbours.forEach { item ->
                    heroArtworkUrl(item, effectiveArtworkSource)?.let { url ->
                        heroArtworkImageLoader.enqueue(ImageRequest.Builder(platformContext).data(url).build())
                    }
                    item.logo?.takeIf { it.isNotBlank() }?.let { url ->
                        imageLoader.enqueue(ImageRequest.Builder(platformContext).data(url).build())
                    }
                }
                neighbours.forEach { item ->
                    if (MetaDetailsRepository.peek(item.type, item.id) == null) {
                        runCatching { MetaDetailsRepository.fetch(item.type, item.id) }
                    }
                }
            }

            val heroTrailerItemKey = "${currentItem.type}:${currentItem.id}"
            var heroTrailerPlaybackSource by remember(currentItem.type, currentItem.id) {
                mutableStateOf<TrailerPlaybackSource?>(null)
            }
            var heroTrailerReady by remember(currentItem.type, currentItem.id) { mutableStateOf(false) }
            var heroTrailerFinished by remember(currentItem.type, currentItem.id) { mutableStateOf(false) }
            val heroTrailerMuted by HeroTrailerAudioState
                .muted(HeroTrailerSurface.Home)
                .collectAsStateWithLifecycle()

            LaunchedEffect(trailerStartUnmuted) {
                HeroTrailerAudioState.applyStartMuted(HeroTrailerSurface.Home, !trailerStartUnmuted)
            }

            val latestForceStopTrailer = rememberUpdatedState {
                if (heroTrailerPlaybackSource != null || !heroTrailerFinished) {
                    heroTrailerPlaybackSource = null
                    heroTrailerReady = false
                    heroTrailerFinished = true
                }
            }
            DisposableEffect(Unit) {
                val callback: () -> Unit = { latestForceStopTrailer.value.invoke() }
                HomeHeroTrailerPlaybackController.register(callback)
                onDispose { HomeHeroTrailerPlaybackController.unregister(callback) }
            }

            LaunchedEffect(
                effectiveTrailerPlaybackEnabled,
                currentItem.type,
                currentItem.id,
                trailerStartDelaySeconds,
            ) {
                heroTrailerPlaybackSource = null
                heroTrailerReady = false
                heroTrailerFinished = false
                if (!effectiveTrailerPlaybackEnabled) return@LaunchedEffect
                val resolvedSource = async {
                    val meta = runCatching {
                        MetaDetailsRepository.fetch(currentItem.type, currentItem.id)
                    }.getOrNull()
                    val trailer = meta?.trailers
                        ?.let { selectHeroTrailer(it, AppFeaturePolicy.youTubeTrailerPlaybackEnabled) }
                        ?: return@async null
                    runCatching {
                        trailer.resolvePlaybackSource()
                    }.getOrNull()
                }
                if (trailerStartDelaySeconds > 0) {
                    delay(trailerStartDelaySeconds.toLong() * 1000L)
                }
                val source = resolvedSource.await()
                if (source == null) {
                    heroTrailerFinished = true
                } else {
                    heroTrailerPlaybackSource = source
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heroStretchHeight(layout.heroHeight, stretchPx),
            ) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = false,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = 0.01f },
                ) {
                    Box(modifier = Modifier.fillMaxSize())
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val overArtworkPage = !isCardStyle && LocalArtworkPage.current?.showsArtwork == true
                    // A trailer on iOS is a native view behind the canvas, which can be covered but not masked.
                    val meltsIntoPage = (overArtworkPage || isFocus || isUpNext) &&
                        !isGallery &&
                        !(isIos && effectiveTrailerPlaybackEnabled)
                    // In Up Next each layer melts by itself, as one still growing has a bottom edge.
                    val upNextMelt = if (isUpNext && meltsIntoPage) {
                        Modifier.heroMeltIntoPage { scrollOffsetPx }
                    } else {
                        Modifier
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(layout.heroHeight)
                            .heroStretchZoom(stretchPx)
                            .then(
                                if (meltsIntoPage && !isUpNext) {
                                    Modifier.heroMeltIntoPage { scrollOffsetPx }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        // In Up Next a title grows over the one before it, whichever of them is current.
                        val artworkPages = if (isUpNext) visiblePages.sortedBy { it.page } else visiblePages
                        artworkPages.forEach { layer ->
                            val item = displayItems[layer.itemIndex]
                            val artworkUrl = heroArtworkUrl(item, effectiveArtworkSource)
                            val isCurrentLayer = layer.page == currentPage
                            key(effectiveArtworkSource, item.type, item.id, artworkUrl) {
                                val backdropFocus = rememberBackdropFocusState(artworkUrl)
                                val kenBurns = remember { Animatable(0f) }
                                var kenBurnsForward by remember { mutableStateOf(true) }
                                val kenBurnsDirection = remember(item.id) { if ((item.id.hashCode() and 1) == 0) 1f else -1f }
                                ScreenActivityEffect(isCurrentLayer, heroScrolledAway, heroTrailerReady) { active ->
                                    if (!active || !isCurrentLayer || heroTrailerReady) {
                                        return@ScreenActivityEffect
                                    }
                                    snapshotFlow { heroScrolledAway.value }.collectLatest { scrolledAway ->
                                        while (!scrolledAway) {
                                            val target = if (kenBurnsForward) 1f else 0f
                                            val remaining = abs(target - kenBurns.value)
                                            if (remaining > 0f) {
                                                kenBurns.animateTo(
                                                    targetValue = target,
                                                    animationSpec = tween(
                                                        durationMillis = (HERO_KEN_BURNS_DURATION_MS * remaining).toInt().coerceAtLeast(1),
                                                        // Slows into each turn, so that zooming in and out has no jolt.
                                                        easing = EaseInOutSine,
                                                    ),
                                                )
                                            }
                                            kenBurnsForward = !kenBurnsForward
                                        }
                                    }
                                }
                                if (isStyledHero) {
                                    val pageDistance = { abs(heroPageOffset(pagerState, layer.page)).coerceAtMost(1f) }
                                    val growth = { pagerState.heroGrowth(layer.page) }
                                    val layerModifier = when {
                                        isGallery -> Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(top = galleryLayout.top)
                                            .size(width = galleryLayout.width, height = galleryLayout.height)
                                            .heroGalleryPlacement(
                                                spacing = galleryLayout.width * 0.995f,
                                                offset = { -heroPageOffset(pagerState, layer.page) },
                                                visibility = { backdropFocus.revealAlpha },
                                            )
                                            .heroGalleryCard()
                                        isUpNext -> Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                alpha = backdropFocus.revealAlpha *
                                                    pagerState.heroGrowLayerAlpha(layer.page)
                                            }
                                            .then(
                                                if (meltsIntoPage) {
                                                    Modifier.heroMeltIntoPage(
                                                        strength = { heroGrowthMelt(growth()) },
                                                    ) { scrollOffsetPx }
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .heroGrowFrom(thumbnail = thumbnailBounds, growth = growth)
                                        else -> Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                alpha = backdropFocus.revealAlpha *
                                                    heroFocusLayerAlpha(pageDistance(), isFront = isCurrentLayer)
                                            }
                                    }
                                    Box(modifier = layerModifier) {
                                        HeroFocusArtwork(
                                            artworkUrl = artworkUrl,
                                            contentDescription = item.name,
                                            imageLoader = heroArtworkImageLoader,
                                            alignment = backdropFocus.focusedAlignment(
                                                if (layout.isTablet) Alignment.TopCenter else Alignment.Center,
                                            ),
                                            defocus = {
                                                when {
                                                    isGallery -> pageDistance() * 0.45f
                                                    isUpNext -> 0f
                                                    else -> pageDistance() * 2f
                                                }
                                            },
                                            softBottom = {
                                                when {
                                                    isGallery -> 0f
                                                    isUpNext -> heroGrowthMelt(growth())
                                                    else -> 1f
                                                }
                                            },
                                            onSuccess = { state -> backdropFocus.onImageLoaded(state.result.image) },
                                            onError = { backdropFocus.onImageFailed() },
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    val drift = kenBurns.value
                                                    val scale = artworkBaseScale * (1f + HERO_KEN_BURNS_ZOOM * drift)
                                                    translationX = kenBurnsDirection * drift * size.width *
                                                        HERO_KEN_BURNS_DRIFT -
                                                        heroPageOffset(pagerState, layer.page) *
                                                        heroWidthPx * artworkParallax
                                                    scaleX = scale
                                                    scaleY = scale
                                                },
                                        )
                                        if (isGallery) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .graphicsLayer { alpha = 0.42f * pageDistance() }
                                                    .background(Color.Black),
                                            )
                                        }
                                    }
                                } else {
                                    AsyncImage(
                                        model = artworkUrl,
                                        contentDescription = item.name,
                                        imageLoader = heroArtworkImageLoader,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                val offset = heroPageOffset(pagerState, layer.page)
                                                val visibility = (1f - abs(offset)).coerceIn(0f, 1f)
                                                alpha = backdropFocus.revealAlpha * when {
                                                    isCurrentLayer -> visibility
                                                    visibility > 0f -> 1f
                                                    else -> 0f
                                                }
                                                val kenBurnsProgress = kenBurns.value
                                                val kenBurnsScale = 1f + HERO_KEN_BURNS_ZOOM * kenBurnsProgress
                                                translationX = -offset * heroWidthPx * artworkParallax +
                                                    kenBurnsDirection * kenBurnsProgress * heroWidthPx * HERO_KEN_BURNS_DRIFT
                                                translationY = if (artworkFollowsScroll) heroBackgroundScrollTranslationY(scrollOffsetPx) else 0f
                                                scaleX = artworkBaseScale * kenBurnsScale *
                                                    if (artworkFollowsScroll) heroBackgroundScrollScale(scrollOffsetPx) else 1f
                                                scaleY = artworkBaseScale * kenBurnsScale *
                                                    if (artworkFollowsScroll) heroBackgroundScrollScale(scrollOffsetPx) else 1f
                                            },
                                        alignment = backdropFocus.focusedAlignment(
                                            if (layout.isTablet) Alignment.TopCenter else Alignment.Center,
                                        ),
                                        contentScale = ContentScale.Crop,
                                        onSuccess = { state -> backdropFocus.onImageLoaded(state.result.image) },
                                        onError = { backdropFocus.onImageFailed() },
                                    )
                                }
                            }
                        }

                        val heroTrailerSourceUrl = heroTrailerPlaybackSource
                            ?.videoUrl
                            ?.takeIf { it.isNotBlank() && effectiveTrailerPlaybackEnabled && !heroTrailerFinished }
                        if (heroTrailerSourceUrl != null) {
                            val trailerReadyAlpha by animateFloatAsState(
                                targetValue = if (heroTrailerReady) 1f else 0f,
                                animationSpec = NuvioMotion.standard(),
                                label = "home_hero_trailer_alpha",
                            )
                            HeroTrailerPlayerSurface(
                                sourceUrl = heroTrailerSourceUrl,
                                sourceAudioUrl = heroTrailerPlaybackSource?.audioUrl,
                                playWhenReady = !heroTrailerFinished && !heroScrolledAway.value,
                                muted = heroTrailerMuted,
                                startPositionMs = remember(heroTrailerItemKey) {
                                    HomeHeroTrailerPlaybackPositionStore.get(heroTrailerItemKey)
                                },
                                modifier = if (isGallery) {
                                    Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = galleryLayout.top)
                                        .size(width = galleryLayout.width, height = galleryLayout.height)
                                        .heroGalleryPlacement(
                                            spacing = galleryLayout.width * 0.995f,
                                            offset = { -pagerState.currentPageOffsetFraction },
                                            visibility = {
                                                trailerReadyAlpha *
                                                    (1f - abs(pagerState.currentPageOffsetFraction)).coerceIn(0f, 1f)
                                            },
                                        )
                                        .then(if (isIos) Modifier.clip(HeroGalleryCardShape) else Modifier.heroGalleryCard())
                                } else {
                                    Modifier
                                        .fillMaxSize()
                                        .then(upNextMelt)
                                        .graphicsLayer {
                                            val currentPageOffset = pagerState.currentPageOffsetFraction
                                            // Out of the way early in Up Next, where the next title grows beneath it.
                                            val fadeSpeed = if (isUpNext) 4f else 1f
                                            val currentPageVisibility = (1f - abs(currentPageOffset) * fadeSpeed).coerceIn(0f, 1f)
                                            val scrollScale = if (artworkFollowsScroll) heroBackgroundScrollScale(scrollOffsetPx) else 1f
                                            alpha = trailerReadyAlpha * currentPageVisibility
                                            translationX = -currentPageOffset * heroWidthPx * artworkParallax
                                            translationY = if (artworkFollowsScroll) heroBackgroundScrollTranslationY(scrollOffsetPx) else 0f
                                            scaleX = artworkBaseScale * scrollScale
                                            scaleY = artworkBaseScale * scrollScale
                                        }
                                },
                                onReady = {
                                    if (!heroTrailerFinished) heroTrailerReady = true
                                },
                                onEnded = {
                                    heroTrailerReady = false
                                    heroTrailerFinished = true
                                    HomeHeroTrailerPlaybackPositionStore.clear(heroTrailerItemKey)
                                },
                                onError = {
                                    heroTrailerReady = false
                                    heroTrailerFinished = true
                                    HomeHeroTrailerPlaybackPositionStore.clear(heroTrailerItemKey)
                                },
                                onPositionUpdate = { positionMs ->
                                    HomeHeroTrailerPlaybackPositionStore.set(heroTrailerItemKey, positionMs)
                                },
                            )
                        }
                    }

                    if (isGallery || meltsIntoPage) {
                        // Dissolves by itself, whatever the page behind it is.
                    } else if (overArtworkPage) {
                        val bottomFadeStart = 1f - layout.bottomFadeHeight / layout.heroHeight
                        ArtworkPageFade(
                            mask = remember(bottomFadeStart) { heroPageFadeMask(bottomFadeStart) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else if (!isCardStyle) {
                        // Fade into the dynamic artwork gradient (sampled at the hero's on-screen
                        // position so it lines up with the background), or the theme background.
                        val heroFadeWash = LocalDynamicArtworkWash.current
                        val themeBackground = MaterialTheme.colorScheme.background
                        val overlayFadeAnchor = rememberArtworkWashFadeAnchor()
                        val bottomFadeAnchor = rememberArtworkWashFadeAnchor()
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(overlayFadeAnchor.modifier)
                                .drawBehind {
                                    drawArtworkWashFade(
                                        wash = heroFadeWash,
                                        anchor = overlayFadeAnchor,
                                        fallback = themeBackground,
                                        alphas = HeroOverlayFadeAlphas,
                                    )
                                },
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(layout.bottomFadeHeight)
                                .align(Alignment.BottomCenter)
                                .then(bottomFadeAnchor.modifier)
                                .drawBehind {
                                    drawArtworkWashFade(
                                        wash = heroFadeWash,
                                        anchor = bottomFadeAnchor,
                                        fallback = themeBackground,
                                        alphas = HeroBottomFadeAlphas,
                                    )
                                },
                        )
                    }

                    if (isCardStyle) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(enabled = openItem != null) {
                                    openItem?.invoke(currentItem)
                                },
                        )
                    } else if (isFocus || isUpNext) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(enabled = openItem != null) {
                                    openItem?.invoke(currentItem)
                                },
                        )
                        val textModifier = Modifier
                            .widthIn(max = layout.contentMaxWidth)
                            .fillMaxWidth(layout.contentWidthFraction)
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(contentPadding)
                                .padding(vertical = layout.contentVerticalPadding),
                            horizontalAlignment = Alignment.Start,
                        ) {
                            Box(modifier = textModifier, contentAlignment = Alignment.BottomStart) {
                                visiblePages.forEach { layer ->
                                    val layerItem = displayItems[layer.itemIndex]
                                    key(layerItem.stableKey()) {
                                        val content = rememberHeroItemContent(layerItem)
                                        val pageOffset = { heroPageOffset(pagerState, layer.page) }
                                        if (isUpNext) {
                                            HeroUpNextTitle(
                                                content = content,
                                                logoWidthFraction = layout.logoWidthFraction,
                                                showImdbRating = showImdbRating,
                                                showMdbListRatings = showMdbListRatings,
                                                pageOffset = pageOffset,
                                            )
                                        } else {
                                            HeroFocusTitle(
                                                content = content,
                                                logoWidthFraction = layout.logoWidthFraction,
                                                showImdbRating = showImdbRating,
                                                showMdbListRatings = showMdbListRatings,
                                                pageOffset = pageOffset,
                                            )
                                        }
                                    }
                                }
                            }
                            if (isUpNext) {
                                if (displayItems.size > 1) {
                                    Spacer(modifier = Modifier.height(16.dp))
                                    HeroUpNextStrip(
                                        pagerState = pagerState,
                                        items = displayItems,
                                        artworkUrl = { item -> heroArtworkUrl(item, effectiveArtworkSource) },
                                        imageLoader = heroArtworkImageLoader,
                                        thumbnailWidth = thumbnailWidth,
                                        thumbnailHeight = HERO_THUMBNAIL_HEIGHT,
                                        artworkScale = artworkBaseScale,
                                        artworkAlignment = if (layout.isTablet) Alignment.TopCenter else Alignment.Center,
                                        progress = indicatorProgress,
                                        fillAlpha = indicatorFillAlpha,
                                        onSelect = { page ->
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(
                                                    page = page,
                                                    animationSpec = tween(
                                                        HERO_STYLED_TRANSITION_MS,
                                                        easing = HeroStyledTransitionEasing,
                                                    ),
                                                )
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.height(14.dp))
                                HeroFocusProgress(
                                    progress = { if (displayItems.size > 1) indicatorProgress() else 0f },
                                    fillAlpha = indicatorFillAlpha,
                                    modifier = textModifier,
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Box(modifier = textModifier) {
                                    visiblePages.forEach { layer ->
                                        val layerItem = displayItems[layer.itemIndex]
                                        key(layerItem.stableKey()) {
                                            HeroFocusStats(
                                                content = rememberHeroItemContent(layerItem),
                                                showImdbRating = showImdbRating,
                                                showMdbListRatings = showMdbListRatings,
                                                pageOffset = { heroPageOffset(pagerState, layer.page) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(enabled = openItem != null) {
                                    openItem?.invoke(currentItem)
                                },
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(contentPadding)
                                .padding(vertical = layout.contentVerticalPadding),
                            horizontalAlignment = if (layout.isTablet) Alignment.Start else Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(layout.contentWidthFraction)
                                    .widthIn(max = layout.contentMaxWidth),
                                contentAlignment = Alignment.BottomStart,
                            ) {
                                visiblePages.forEach { layer ->
                                    val layerItem = displayItems[layer.itemIndex]
                                    key(layerItem.stableKey()) {
                                    Box(
                                        modifier = Modifier.graphicsLayer {
                                            val offset = heroPageOffset(pagerState, layer.page)
                                            val visibility = (1f - abs(offset)).coerceIn(0f, 1f)
                                            alpha = ((visibility - 0.5f) * 2f).coerceIn(0f, 1f)
                                            translationX = -offset * heroWidthPx * HERO_CONTENT_PARALLAX
                                        },
                                    ) {
                                        HeroContentBlock(
                                            item = layerItem,
                                            layout = layout,
                                            showImdbRating = showImdbRating,
                                            showMdbListRatings = showMdbListRatings,
                                            onItemClick = openItem,
                                        )
                                    }
                                    }
                                }
                            }

                            if (displayItems.size > 1) {
                                Spacer(modifier = Modifier.height(if (layout.isTablet) 16.dp else 18.dp))
                                HeroProgressLine(
                                    progress = indicatorProgress,
                                    fillAlpha = indicatorFillAlpha,
                                )
                            }
                        }
                    }

                    if (heroTrailerReady && heroTrailerPlaybackSource != null) {
                        val muteIconSize = 20.dp
                        val muteTopPadding = when {
                            isCardStyle -> 12.dp
                            useNativeNavigation -> platformPhysicalTopInset() + 8.dp
                            else -> statusBarTopPadding + 12.dp
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(
                                    top = muteTopPadding,
                                    end = (if (layout.isTablet) 32.dp else 18.dp) + LocalNuvioProfileAvatarInset.current,
                                )
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.35f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    HeroTrailerAudioState.toggleMuted(HeroTrailerSurface.Home)
                                }
                                .padding(8.dp),
                        ) {
                            Icon(
                                imageVector = if (heroTrailerMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(muteIconSize),
                            )
                        }
                    }
                }
            }
        }

        if (isCardStyle && displayItems.size > 1) {
            Spacer(modifier = Modifier.height(12.dp))
            HeroProgressLine(
                progress = indicatorProgress,
                fillAlpha = indicatorFillAlpha,
            )
        }
    }
}

/** The page nearest to [currentPage] that shows the title at [index], as the pages repeat the titles. */
internal fun heroPageShowing(index: Int, itemCount: Int, currentPage: Int): Int {
    if (itemCount <= 1) return 0
    val ahead = (index - currentPage % itemCount).mod(itemCount)
    return if (ahead <= itemCount / 2 || currentPage + ahead < itemCount) currentPage + ahead else currentPage + ahead - itemCount
}

/**
 * Keeps the title on screen when the hero gets a new batch of titles while it is showing: the page
 * in view goes on showing the title it had until the pager settles on another page, so a new batch
 * slides in from the next page instead of replacing the title under the viewer.
 */
private class HeroPinState {
    private var keys: List<String> = emptyList()
    private var displayed: List<MetaPreview> = emptyList()
    private var pinnedPage: Int? = null
    private var pinnedItem: MetaPreview? = null
    private var source: List<MetaPreview>? = null
    private var displayedPin: Int? = null

    fun resolve(items: List<MetaPreview>, currentPage: Int, settledPage: Int): List<MetaPreview> {
        val newKeys = items.map { item -> item.stableKey() }
        if (
            pinnedPage == null &&
            keys.isNotEmpty() &&
            newKeys != keys &&
            displayed.size == items.size &&
            items.size > 1
        ) {
            pinnedPage = currentPage
            pinnedItem = displayed[currentPage % items.size]
        }
        keys = newKeys
        val page = pinnedPage
        if (page != null && (settledPage != page || items.size <= 1)) {
            pinnedPage = null
            pinnedItem = null
        }
        val pinned = pinnedItem
        val pinnedAt = pinnedPage
        if (items === source && pinnedAt == displayedPin) return displayed
        source = items
        displayedPin = pinnedAt
        displayed = if (pinned != null && pinnedAt != null) {
            items.toMutableList().also { list -> list[pinnedAt % list.size] = pinned }
        } else {
            items
        }
        return displayed
    }
}

/** A single pill that fills up until the hero moves on. The fill fades out with the page it belongs to. */
@Composable
private fun HeroProgressLine(
    progress: () -> Float,
    fillAlpha: () -> Float,
) {
    val color = MaterialTheme.colorScheme.onBackground
    Box(
        modifier = Modifier
            .size(width = HeroProgressLineWidth, height = HeroProgressLineHeight)
            .clip(CircleShape)
            .drawBehind {
                drawRect(color.copy(alpha = 0.35f))
                // Slides in from the left, so that the leading end stays round at every length.
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x = size.width * (progress().coerceIn(0f, 1f) - 1f), y = 0f),
                    size = size,
                    cornerRadius = CornerRadius(size.height / 2f),
                    alpha = fillAlpha(),
                )
            },
    )
}

private data class HeroPageLayer(
    val page: Int,
    val itemIndex: Int,
)

private fun heroArtworkUrl(item: MetaPreview, source: HomeHeroArtworkSource): String? = when (source) {
    HomeHeroArtworkSource.POSTER -> item.poster ?: item.banner
    HomeHeroArtworkSource.BACKDROP -> item.banner ?: item.poster
}

private fun heroPageOffset(
    pagerState: PagerState,
    page: Int,
): Float = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction

@Composable
internal fun HomeHeroReservedSpace(
    modifier: Modifier = Modifier,
    viewportHeight: Dp? = null,
    mobileBelowSectionHeightHint: Dp? = null,
    heroStyle: HomeHeroStyle = HomeHeroStyle.FULL_BLEED,
) {
    val isCardStyle = heroStyle == HomeHeroStyle.CARD
    val statusBarTopPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isCardStyle) {
                    Modifier.padding(
                        top = statusBarTopPadding + HERO_CARD_TOP_PADDING,
                        start = HERO_CARD_HORIZONTAL_PADDING,
                        end = HERO_CARD_HORIZONTAL_PADDING,
                    )
                } else {
                    Modifier
                },
            )
            .clip(
                if (isCardStyle) {
                    RoundedCornerShape(HERO_CARD_CORNER_RADIUS)
                } else {
                    RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)
                },
            ),
    ) {
        val baseLayout = homeHeroLayout(
            maxWidthDp = maxWidth.value,
            viewportHeightDp = viewportHeight?.value,
            mobileBelowSectionHeightHintDp = mobileBelowSectionHeightHint?.value,
        )
        val heroHeight = if (isCardStyle) {
            cardHeroHeight(
                maxWidth = maxWidth,
                viewportHeight = viewportHeight,
                isTablet = baseLayout.isTablet,
            )
        } else {
            baseLayout.heroHeight
        }

        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(heroHeight),
        )
    }
}

@Composable
private fun HeroContentBlock(
    item: MetaPreview,
    layout: HomeHeroLayout,
    showImdbRating: Boolean,
    showMdbListRatings: Boolean,
    onItemClick: ((MetaPreview) -> Unit)?,
) {
    var logoLoadError by remember(item.type, item.id, item.logo) {
        mutableStateOf(false)
    }
    val logoUrl = item.logo?.takeIf { it.isNotBlank() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        horizontalAlignment = if (layout.isTablet) Alignment.Start else Alignment.CenterHorizontally,
    ) {
        if (logoUrl != null && !logoLoadError) {
            AsyncImage(
                model = logoUrl,
                contentDescription = item.name,
                modifier = Modifier
                    .fillMaxWidth(layout.logoWidthFraction)
                    .aspectRatio(2.6f)
                    .clickable(enabled = onItemClick != null) {
                        onItemClick?.invoke(item)
                    },
                alignment = if (layout.isTablet) Alignment.CenterStart else Alignment.Center,
                contentScale = ContentScale.Fit,
                onError = { logoLoadError = true },
            )
        } else {
            Text(
                text = item.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = onItemClick != null) {
                        onItemClick?.invoke(item)
                    },
                style = if (layout.isTablet) {
                    MaterialTheme.typography.displaySmall
                } else {
                    MaterialTheme.typography.displaySmall
                },
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Black,
                textAlign = if (layout.isTablet) TextAlign.Start else TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val content = rememberHeroItemContent(item)
        val synopsis = content.synopsis

        Spacer(modifier = Modifier.height(12.dp))
        HomeHeroMetaRows(
            item = content.item,
            isTablet = layout.isTablet,
            showImdbRating = showImdbRating,
            showMdbListRatings = showMdbListRatings,
        )

        if (synopsis != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = synopsis,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
                textAlign = if (layout.isTablet) TextAlign.Start else TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal fun homeHeroLayout(
    maxWidthDp: Float,
    viewportHeightDp: Float? = null,
    mobileBelowSectionHeightHintDp: Float? = null,
): HomeHeroLayout {
    val isLandscapeViewport = viewportHeightDp?.let { maxWidthDp > it } == true
    val shortestViewportSideDp = viewportHeightDp?.let { minOf(maxWidthDp, it) } ?: maxWidthDp
    val shouldBoostTabletLandscapeHero = isLandscapeViewport && shortestViewportSideDp >= 600f

    return when {
        maxWidthDp >= 1200f -> HomeHeroLayout(
            isTablet = true,
            heroHeight = tabletHeroHeight(
                baseHeight = (maxWidthDp * 0.42f).dp.coerceIn(360.dp, 440.dp),
                boostForLandscape = shouldBoostTabletLandscapeHero,
            ),
            contentMaxWidth = 640.dp,
            contentWidthFraction = 0.56f,
            contentHorizontalPadding = 56.dp,
            contentVerticalPadding = 22.dp,
            bottomFadeHeight = 190.dp,
            logoWidthFraction = 0.58f,
        )
        maxWidthDp >= 840f -> HomeHeroLayout(
            isTablet = true,
            heroHeight = tabletHeroHeight(
                baseHeight = (maxWidthDp * 0.46f).dp.coerceIn(340.dp, 420.dp),
                boostForLandscape = shouldBoostTabletLandscapeHero,
            ),
            contentMaxWidth = 560.dp,
            contentWidthFraction = 0.62f,
            contentHorizontalPadding = 40.dp,
            contentVerticalPadding = 20.dp,
            bottomFadeHeight = 180.dp,
            logoWidthFraction = 0.56f,
        )
        maxWidthDp >= 600f -> HomeHeroLayout(
            isTablet = true,
            heroHeight = tabletHeroHeight(
                baseHeight = (maxWidthDp * 0.58f).dp.coerceIn(320.dp, 380.dp),
                boostForLandscape = shouldBoostTabletLandscapeHero,
            ),
            contentMaxWidth = 520.dp,
            contentWidthFraction = 0.72f,
            contentHorizontalPadding = 32.dp,
            contentVerticalPadding = 18.dp,
            bottomFadeHeight = 170.dp,
            logoWidthFraction = 0.54f,
        )
        else -> HomeHeroLayout(
            isTablet = false,
            heroHeight = mobileHeroHeight(
                maxWidthDp = maxWidthDp,
                viewportHeightDp = viewportHeightDp,
                mobileBelowSectionHeightHintDp = mobileBelowSectionHeightHintDp,
            ),
            contentMaxWidth = 480.dp,
            contentWidthFraction = 1f,
            contentHorizontalPadding = 24.dp,
            contentVerticalPadding = 16.dp,
            bottomFadeHeight = 220.dp,
            logoWidthFraction = 0.62f,
        )
    }
}

private fun tabletHeroHeight(
    baseHeight: Dp,
    boostForLandscape: Boolean,
): Dp {
    if (!boostForLandscape) return baseHeight

    return (baseHeight.value * TABLET_LANDSCAPE_HERO_HEIGHT_MULTIPLIER).dp
}

private fun mobileHeroHeight(
    maxWidthDp: Float,
    viewportHeightDp: Float?,
    mobileBelowSectionHeightHintDp: Float?,
): Dp {
    val isPortraitViewport = viewportHeightDp?.let { it >= maxWidthDp } != false

    if (isPortraitViewport) {
        // Short screens keep a part of the first row in view below the hero.
        val tallHeightDp = maxWidthDp * MOBILE_PORTRAIT_HERO_WIDTH_RATIO
        val viewportCapDp = viewportHeightDp?.let { it * MOBILE_PORTRAIT_HERO_MAX_VIEWPORT_FRACTION } ?: tallHeightDp
        return minOf(tallHeightDp, viewportCapDp)
            .coerceAtLeast(maxWidthDp * MOBILE_PORTRAIT_HERO_MIN_WIDTH_RATIO)
            .dp
    }

    val viewportDrivenHeight = viewportHeightDp?.let { (it * MOBILE_HERO_VIEWPORT_RATIO).dp }
    val widthFallbackHeight = (maxWidthDp * 1.16f).dp
    val baseHeight = viewportDrivenHeight ?: widthFallbackHeight

    val maxAllowedFromViewportDp = if (viewportHeightDp != null && mobileBelowSectionHeightHintDp != null) {
        viewportHeightDp - mobileBelowSectionHeightHintDp
    } else {
        null
    }
    val cappedHeight = if (maxAllowedFromViewportDp != null) {
        val maxAllowedFromViewport = maxAllowedFromViewportDp.dp
        baseHeight.coerceAtMost(maxAllowedFromViewport)
    } else {
        baseHeight
    }
    val minHeight = if (maxAllowedFromViewportDp != null) {
        minOf(MOBILE_HERO_MIN_HEIGHT_DP, maxAllowedFromViewportDp.coerceAtLeast(0f)).dp
    } else {
        MOBILE_HERO_MIN_HEIGHT_DP.dp
    }

    return cappedHeight.coerceIn(minHeight, MOBILE_HERO_MAX_HEIGHT_DP.dp)
}

private fun heroBackgroundScrollScale(scrollOffsetPx: Float): Float {
    val scaleIncrease = if (scrollOffsetPx < 0f) {
        abs(scrollOffsetPx) * HERO_SCROLL_UP_SCALE_MULTIPLIER
    } else {
        scrollOffsetPx * HERO_SCROLL_DOWN_SCALE_MULTIPLIER
    }
    return (1f + scaleIncrease).coerceAtMost(HERO_SCROLL_MAX_SCALE)
}

private fun heroBackgroundScrollTranslationY(scrollOffsetPx: Float): Float {
    return scrollOffsetPx * HERO_SCROLL_PARALLAX
}

private fun Modifier.homeHeroPagerGesture(
    pagerState: PagerState,
    itemCount: Int,
    coroutineScope: CoroutineScope,
): Modifier {
    if (itemCount <= 1) return this

    return pointerInput(pagerState, itemCount) {
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            val widthPx = size.width.toFloat().takeIf { it > 0f } ?: return@awaitEachGesture
            val velocityTracker = VelocityTracker().apply {
                addPosition(down.uptimeMillis, down.position)
            }
            val startPage = pagerState.currentPage
            var totalDx = 0f
            var totalDy = 0f
            var dragging = false

            while (true) {
                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                velocityTracker.addPosition(change.uptimeMillis, change.position)

                if (!change.pressed) {
                    if (dragging) {
                        val targetPage = resolveHeroTargetPage(
                            startPage = startPage,
                            pageCount = pagerState.pageCount,
                            totalDx = totalDx,
                            velocityX = velocityTracker.calculateVelocity().x,
                            widthPx = widthPx,
                        )
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(targetPage)
                        }
                    }
                    break
                }

                val delta = change.position - change.previousPosition
                totalDx += delta.x
                totalDy += delta.y

                if (!dragging) {
                    val horizontalDrag =
                        abs(totalDx) > viewConfiguration.touchSlop && abs(totalDx) > abs(totalDy)
                    val verticalDrag =
                        abs(totalDy) > viewConfiguration.touchSlop && abs(totalDy) > abs(totalDx)

                    when {
                        verticalDrag -> break
                        horizontalDrag -> dragging = true
                        else -> continue
                    }
                }

                pagerState.dispatchRawDelta(-delta.x)
                change.consume()
            }
        }
    }
}

private fun resolveHeroTargetPage(
    startPage: Int,
    pageCount: Int,
    totalDx: Float,
    velocityX: Float,
    widthPx: Float,
): Int {
    val thresholdPassed = abs(totalDx) > widthPx * HERO_SWIPE_THRESHOLD_FRACTION ||
        abs(velocityX) > HERO_SWIPE_VELOCITY_THRESHOLD
    if (!thresholdPassed) return startPage

    val currentPage = startPage.coerceIn(0, pageCount - 1)
    return when {
        totalDx > 0f -> (currentPage - 1).coerceAtLeast(0)
        totalDx < 0f -> (currentPage + 1).coerceAtMost(pageCount - 1)
        else -> currentPage
    }
}

private val HeroOverlayFadeAlphas = floatArrayOf(0.02f, 0.12f, 0.34f, 0.78f)
private val HeroBottomFadeAlphas = floatArrayOf(0f, 1f)
private const val HeroPageFadeSamples = 24

/** Gone just before the hero ends, so that neither its edge nor its rounded corners show. */
private const val HeroMeltFrom = 0.58f
private const val HeroMeltTo = 0.98f
private val HeroMeltMask = heroRamp(from = HeroMeltFrom, to = HeroMeltTo, startAlpha = 1f, endAlpha = 0f)

/**
 * Keeps the title readable over light artwork. It fades out with the artwork it is drawn on, and is
 * light enough not to leave a dark band above the brighter page.
 */
private val HeroMeltScrim = heroRamp(from = 0.38f, to = 0.84f, startAlpha = 0f, endAlpha = 0.38f)

/** A vertical gradient of black that eases in and out, as a straight one shows a line where it starts and ends. */
internal fun heroRamp(from: Float, to: Float, startAlpha: Float, endAlpha: Float): Brush = Brush.verticalGradient(
    *Array(HeroPageFadeSamples) { sample ->
        val t = sample / (HeroPageFadeSamples - 1f)
        val eased = t * t * t * (t * (t * 6f - 15f) + 10f)
        (from + (to - from) * t) to Color.Black.copy(alpha = startAlpha + (endAlpha - startAlpha) * eased)
    },
)

/**
 * The page behind shows this artwork blurred; fading the sharp one out lets the two become one picture.
 *
 * The artwork moves within the hero as the page scrolls, so all of this is blended again on every
 * frame. The top [hiddenTopPx] are above the screen by then, and are left out.
 */
internal fun Modifier.heroMeltIntoPage(
    /** 0 leaves the artwork whole down to its edge, 1 melts it fully. */
    strength: () -> Float = { 1f },
    hiddenTopPx: () -> Float,
): Modifier = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithContent {
    val hiddenTop = hiddenTopPx().coerceAtLeast(0f)
    if (hiddenTop >= size.height) return@drawWithContent
    clipRect(top = hiddenTop) {
        this@drawWithContent.drawContent()
        val melt = strength().coerceIn(0f, 1f)
        if (melt > 0f) {
            drawRect(HeroMeltScrim, alpha = melt)
            val mask = if (melt >= 1f) {
                HeroMeltMask
            } else {
                heroRamp(from = HeroMeltFrom, to = HeroMeltTo, startAlpha = 1f, endAlpha = 1f - melt)
            }
            drawRect(mask, blendMode = BlendMode.DstIn)
        }
    }
}

/** [HeroOverlayFadeAlphas] with [HeroBottomFadeAlphas] on top from [bottomFadeStart] down, as one mask. */
private fun heroPageFadeMask(bottomFadeStart: Float): Brush {
    val start = bottomFadeStart.coerceIn(0f, 0.99f)
    return Brush.verticalGradient(
        *Array(HeroPageFadeSamples) { sample ->
            val fraction = sample / (HeroPageFadeSamples - 1f)
            val position = fraction * (HeroOverlayFadeAlphas.size - 1)
            val index = position.toInt().coerceAtMost(HeroOverlayFadeAlphas.size - 2)
            val overlay = HeroOverlayFadeAlphas[index] +
                (HeroOverlayFadeAlphas[index + 1] - HeroOverlayFadeAlphas[index]) * (position - index)
            val bottom = ((fraction - start) / (1f - start)).coerceIn(0f, 1f)
            fraction to Color.Black.copy(alpha = 1f - (1f - overlay) * (1f - bottom))
        },
    )
}
