package com.nuvio.app.core.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Size
import com.nuvio.app.core.poster.CustomPosterFallbackInterceptor
import com.nuvio.app.core.cache.CacheSettingsRepository
import com.nuvio.app.core.cache.CacheType
import com.nuvio.app.core.cache.ImageCache
import com.nuvio.app.core.cache.ImageCacheTarget
import com.nuvio.app.core.cache.rememberPosterImageLoader
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
internal val ShelfRowCacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.5f, behindFraction = 0.25f)

private const val ShelfImagePrefetchAheadCount = 6

private const val ShelfImagePrefetchSkipCount = 2

/** How many posters past the decoded ones a row being scrolled downloads ahead of time. */
private const val ShelfImageDownloadAheadCount = 36

/** The same for a row that has not been scrolled yet, which may well be left as it is. */
private const val ShelfImageIdleDownloadAheadCount = 6

internal fun posterImageModel(
    platformContext: PlatformContext,
    imageUrl: String,
    fallbackImageUrl: String?,
): Any =
    if (fallbackImageUrl != null) {
        ImageRequest.Builder(platformContext)
            .data(imageUrl)
            .memoryCacheKeyExtras(
                mapOf(CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to fallbackImageUrl),
            )
            .build()
    } else {
        imageUrl
    }

internal data class PosterPrefetchTarget(
    val imageUrl: String,
    val fallbackImageUrl: String?,
    val shape: NuvioPosterShape,
)

@Composable
internal fun PosterRowImagePrefetchEffect(
    state: LazyListState,
    targets: List<PosterPrefetchTarget?>,
    usePosterCache: Boolean = false,
) {
    if (targets.isEmpty()) return
    val platformContext = LocalPlatformContext.current
    val density = LocalDensity.current
    val basePosterWidthDp = rememberPosterCardStyleUiState().widthDp
    val imageLoader = if (usePosterCache) {
        rememberPosterImageLoader()
    } else {
        SingletonImageLoader.get(platformContext)
    }

    val pageScrolling = LocalPageScrolling.current

    LaunchedEffect(state, platformContext, density, basePosterWidthDp, targets, imageLoader, pageScrolling) {
        val enqueued = HashSet<Int>()
        // Decoding posters past the edge of every row passed would compete with the scroll, so only
        // the rows the page comes to rest on load theirs.
        snapshotFlow {
            if (pageScrolling()) -1 else state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        }
            .filter { it >= 0 }
            .distinctUntilChanged()
            .collect { lastVisible ->
                val items = targets
                val from = lastVisible + 1 + ShelfImagePrefetchSkipCount
                val to = min(items.lastIndex, lastVisible + ShelfImagePrefetchSkipCount + ShelfImagePrefetchAheadCount)
                for (index in from..to) {
                    if (!enqueued.add(index)) continue
                    val target = items[index] ?: continue
                    val widthPx = with(density) { target.shape.cardWidth(basePosterWidthDp).toPx() }
                    val heightPx = widthPx / target.shape.aspectRatio
                    if (widthPx <= 0f || heightPx <= 0f) continue
                    val model = posterImageModel(
                        platformContext = platformContext,
                        imageUrl = target.imageUrl,
                        fallbackImageUrl = target.fallbackImageUrl,
                    )
                    val builder = when (model) {
                        is ImageRequest -> model.newBuilder()
                        else -> ImageRequest.Builder(platformContext).data(model)
                    }
                    imageLoader.enqueue(
                        builder
                            .size(Size(widthPx.roundToInt(), heightPx.roundToInt()))
                            .build(),
                    )
                }

                // Only into the disk cache this row's posters are read from.
                if (!usePosterCache && CacheSettingsRepository.isEnabled(CacheType.Posters)) return@collect
                // Further along only the download is done early: decoded, that many posters would
                // push the ones on screen out of the memory cache.
                val downloadCount = if (state.firstVisibleItemIndex > 0) {
                    ShelfImageDownloadAheadCount
                } else {
                    ShelfImageIdleDownloadAheadCount
                }
                val upcoming = (to + 1..min(items.lastIndex, to + downloadCount)).mapNotNull { index ->
                    items[index]?.let { ImageCacheTarget(it.imageUrl, it.fallbackImageUrl) }
                }
                ImageCache.prefetchAhead(CacheType.Posters, platformContext, upcoming)
            }
    }
}
