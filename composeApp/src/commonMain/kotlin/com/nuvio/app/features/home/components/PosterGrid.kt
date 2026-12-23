package com.nuvio.app.features.home.components

import com.nuvio.app.core.poster.CustomPosterScreen
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.addonArtworkKey
import com.nuvio.app.core.poster.rememberAddonArtworks
import com.nuvio.app.core.poster.withAddonArtwork
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.NuvioPosterWatchedOverlay
import com.nuvio.app.core.ui.SkeletonPoster
import com.nuvio.app.core.ui.nuvioCardDepth
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.cinema.CinemaGridDeck
import com.nuvio.app.features.cinema.offerCinemaDeck
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.core.ui.NuvioPosterShape
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt

@Composable
internal fun rememberPosterGridColumnCount(availableWidth: Dp): Int {
    val windowSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    return remember(availableWidth, windowSize, density) {
        val windowWidth = with(density) { windowSize.width.toDp() }
        val windowHeight = with(density) { windowSize.height.toDp() }
        when {
            windowWidth <= windowHeight -> posterGridColumnCountForWidth(availableWidth)
            minOf(windowWidth, windowHeight) >= 600.dp -> 7
            else -> 6
        }
    }
}

internal fun posterGridColumnCountForWidth(screenWidth: Dp): Int =
    when {
        screenWidth >= 1400.dp -> 7
        screenWidth >= 1200.dp -> 6
        screenWidth >= 1000.dp -> 5
        screenWidth >= 840.dp -> 4
        else -> 3
    }

/**
 * Landscape cards are about 2.6 times as wide for the same height, so a grid shows fewer of
 * them in a row when landscape posters are on.
 */
internal fun landscapeAwareGridColumns(columns: Int, landscape: Boolean): Int =
    if (landscape) (columns * 0.6f).roundToInt().coerceAtLeast(minOf(2, columns)) else columns

internal fun NuvioPosterShape.gridAspectRatio(): Float =
    when (this) {
        NuvioPosterShape.Poster -> 0.68f
        NuvioPosterShape.Square -> 1f
        NuvioPosterShape.Landscape -> 1.78f
    }

@Composable
internal fun PosterGridRow(
    items: List<MetaPreview>,
    columns: Int,
    modifier: Modifier = Modifier,
    watchedKeys: Set<String> = emptySet(),
    fullyWatchedSeriesKeys: Set<String> = emptySet(),
    onPosterClick: ((MetaPreview) -> Unit)? = null,
    onPosterLongClick: ((MetaPreview) -> Unit)? = null,
    usePosterCache: Boolean = false,
    /** Show AIOMetadata's artwork instead of the items' own (see [com.nuvio.app.features.aiometadata.AioMetadataIntegration]). */
    useAioArtwork: Boolean = false,
    /** The screen whose custom poster URL pattern, when set, keeps its posters. */
    aioArtworkScreen: CustomPosterScreen = CustomPosterScreen.SEARCH,
    /** The titles of the whole grid this row belongs to. */
    deck: CinemaGridDeck? = null,
) {
    val posterCardStyle = rememberPosterCardStyleUiState()
    val aioArtwork = rememberAddonArtworks(items, enabled = useAioArtwork)
    val preserveCustomPoster = remember(useAioArtwork, aioArtworkScreen) {
        useAioArtwork && CustomPosterUrlRepository.patternForScreen(aioArtworkScreen).isNotBlank()
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        items.forEach { item ->
            val displayItem = if (useAioArtwork) {
                item.withAddonArtwork(aioArtwork[item.addonArtworkKey()], preserveCustomPoster = preserveCustomPoster)
            } else {
                item
            }
            PosterGridTile(
                item = displayItem,
                cornerRadiusDp = posterCardStyle.cornerRadiusDp,
                hideLabels = posterCardStyle.hideLabelsEnabled,
                modifier = Modifier.weight(1f),
                isWatched = WatchingState.isPosterWatched(
                    watchedKeys = watchedKeys,
                    item = item,
                    fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                ),
                onClick = onPosterClick?.let { openTitle ->
                    {
                        offerCinemaDeck(
                            source = deck?.source,
                            opened = item,
                            visible = deck?.visibleRows,
                            feed = deck?.feed,
                            previews = deck?.titles ?: { items },
                        )
                        openTitle(item)
                    }
                },
                onLongClick = onPosterLongClick?.let { { it(item) } },
                usePosterCache = usePosterCache,
            )
        }
        repeat(columns - items.size) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
internal fun PosterGridSkeletonRow(
    columns: Int,
    modifier: Modifier = Modifier,
) {
    val posterCardStyle = rememberPosterCardStyleUiState()

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(columns) {
            SkeletonPoster(
                modifier = Modifier.weight(1f),
                aspectRatio = if (posterCardStyle.catalogLandscapeModeEnabled) 1.78f else 0.68f,
                cornerRadius = posterCardStyle.cornerRadiusDp.dp,
                showLabels = !posterCardStyle.hideLabelsEnabled,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PosterGridTile(
    item: MetaPreview,
    cornerRadiusDp: Int,
    hideLabels: Boolean,
    modifier: Modifier = Modifier,
    isWatched: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    usePosterCache: Boolean = false,
) {
    val posterCardStyle = rememberPosterCardStyleUiState()
    val isLandscapeMode = posterCardStyle.catalogLandscapeModeEnabled
    val images = remember(item, posterCardStyle) {
        item.homePosterImages(posterCardStyle, useLandscapeBackdropMode = isLandscapeMode)
    }
    val imageUrl = images.imageUrl
    val fallbackImageUrl = images.fallbackImageUrl
    // Without landscape artwork of its own, a backdrop carries the title's logo, as on Home.
    val effectiveLandscapePoster = if (posterCardStyle.alwaysShowLandscapeClearlogo) null else item.landscapePoster
    val overlayLogoUrl = item.logo?.takeIf {
        isLandscapeMode && effectiveLandscapePoster.isNullOrBlank() && it.isNotBlank()
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(images.shape.gridAspectRatio())
                .clip(RoundedCornerShape(cornerRadiusDp.dp))
                .background(MaterialTheme.colorScheme.surface)
                .nuvioCardDepth(
                    shape = RoundedCornerShape(cornerRadiusDp.dp),
                    surface = NuvioCardDepthSurface.Posters,
                )
                .posterCardClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                    zoomImageUrl = imageUrl,
                    zoomCornerRadius = cornerRadiusDp.dp,
                    // A card opens its title's page, so its details start loading as it is pressed.
                    onPress = if (onClick != null) {
                        { com.nuvio.app.features.details.MetaDetailsRepository.prefetch(item) }
                    } else {
                        null
                    },
                    posterKey = item.stableKey(),
                ),
        ) {
            if (imageUrl != null) {
                val platformContext = coil3.compose.LocalPlatformContext.current
                val hasFallback = !fallbackImageUrl.isNullOrBlank() && fallbackImageUrl != imageUrl
                val imageModel = remember(imageUrl, fallbackImageUrl, platformContext) {
                    if (hasFallback) {
                        coil3.request.ImageRequest.Builder(platformContext)
                            .data(imageUrl)
                            .memoryCacheKeyExtras(
                                mapOf(com.nuvio.app.core.poster.CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to fallbackImageUrl!!)
                            )
                            .build()
                    } else {
                        imageUrl
                    }
                }
                val imageLoader = if (usePosterCache) {
                    com.nuvio.app.core.cache.rememberPosterImageLoader()
                } else {
                    coil3.SingletonImageLoader.get(platformContext)
                }
                AsyncImage(
                    model = imageModel,
                    contentDescription = item.name,
                    imageLoader = imageLoader,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            if (overlayLogoUrl != null) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .drawWithCache {
                            val gradient = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.58f to Color.Transparent,
                                    1.0f to Color.Black.copy(alpha = 0.75f),
                                ),
                            )
                            onDrawBehind { drawRect(gradient) }
                        },
                )
                AsyncImage(
                    model = overlayLogoUrl,
                    contentDescription = item.name,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .fillMaxWidth(0.55f)
                        .aspectRatio(3.6f),
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                )
            }
            NuvioPosterWatchedOverlay(isWatched = isWatched)
        }
        if (!hideLabels) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = if (isLandscapeMode) null else item.releaseInfo?.let { formatReleaseDateForDisplay(it) }
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
