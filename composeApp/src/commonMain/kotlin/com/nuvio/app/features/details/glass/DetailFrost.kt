package com.nuvio.app.features.details.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import com.nuvio.app.core.ui.glass.NuvioBackdrop
import com.nuvio.app.core.ui.glass.hiddenBackdropSource
import com.nuvio.app.core.ui.prepareArtworkBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * The page's frosted glass. Blurring what is behind each pane anew for every frame is more than a phone
 * can do for a page full of them, so the artwork is blurred once, and every pane shows its part of that.
 */

/** What the page's glass shows: lightly blurred, with the artwork's shapes and colours still in it. */
private val pageFrost = Frost(size = 480, blurDivisor = 90, cached = 12)

/** The page's own background: sharper than what its glass shows, or the glass would have nothing to blur. */
private val pageScene = Frost(size = 960, blurDivisor = 180, cached = 6)

/** Without anything left to make out: for colours, and for stills that are not to be seen yet. */
private val stillFrost = Frost(size = 160, blurDivisor = 22, cached = 80)

/** Soft enough for text to lie on, with the still's shapes in it: what is behind the glass on a card. */
private val glassFrost = Frost(size = 256, blurDivisor = 48, cached = 40)

/** How large artwork is loaded and how much of that is blurred away, with the last ones made. */
private class Frost(val size: Int, val blurDivisor: Int, private val cached: Int) {
    private val images = linkedMapOf<String, ImageBitmap>()

    operator fun get(url: String?): ImageBitmap? = url?.let { images[it] }

    operator fun set(url: String, image: ImageBitmap) {
        images[url] = image
        if (images.size > cached) images.remove(images.keys.first())
    }
}

/** The artwork a page is laid over. Null until it is there. */
@Composable
internal fun rememberPageScene(url: String?, enabled: Boolean = true): ImageBitmap? =
    rememberFrosted(url, pageScene, enabled)

/** The artwork that the glass of a page shows, blurred. Null until it is there. */
@Composable
internal fun rememberPageArtwork(url: String?, enabled: Boolean = true): ImageBitmap? =
    rememberFrosted(url, pageFrost, enabled)

/** The picture at [url] made small and even, for its colours to be read. Null until it is there. */
@Composable
internal fun rememberAccentPicture(url: String?, enabled: Boolean): ImageBitmap? =
    rememberFrosted(url, stillFrost, enabled)

/** The still at [url] for the glass on it, or with [hidden] so blurred that it gives nothing away. */
@Composable
internal fun rememberSoftStill(url: String?, hidden: Boolean): SoftStill? {
    val image = rememberFrosted(url, if (hidden) stillFrost else glassFrost) ?: return null
    return remember(image, url, hidden) { SoftStill(key = "$hidden:$url", image = image) }
}

@Composable
private fun rememberFrosted(url: String?, frost: Frost, enabled: Boolean = true): ImageBitmap? {
    val context = LocalPlatformContext.current
    var image by remember(url, frost) { mutableStateOf(frost[url]) }
    LaunchedEffect(url, frost, enabled, context) {
        if (!enabled || url.isNullOrBlank() || image != null) return@LaunchedEffect
        val frosted = loadFrosted(context, url, frost.size, frost.blurDivisor) ?: return@LaunchedEffect
        frost[url] = frosted
        image = frosted
    }
    return image
}

/** The artwork at [url] as it is, for its pixels to be read. Null if there is none. */
internal suspend fun loadSharpArtwork(context: PlatformContext, url: String): ImageBitmap? =
    loadFrosted(context, url, size = 960, blurDivisor = 0)

private suspend fun loadFrosted(context: PlatformContext, url: String, size: Int, blurDivisor: Int): ImageBitmap? {
    val request = ImageRequest.Builder(context)
        .data(url)
        .size(size)
        .precision(Precision.EXACT)
        .build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
    return withContext(Dispatchers.Default) {
        runCatching { prepareArtworkBackdrop(result.image, blurDivisor) }.getOrNull()
    }
}

/** What the page's glass shows, laid out as the page's own background but never seen itself. */
@Composable
internal fun DetailFrostSource(
    backdrop: NuvioBackdrop,
    artwork: ImageBitmap?,
    background: Color = MaterialTheme.colorScheme.background,
) {
    Box(modifier = Modifier.fillMaxSize().hiddenBackdropSource(backdrop)) {
        DetailArtworkBackdrop(image = artwork, background = background)
    }
}
