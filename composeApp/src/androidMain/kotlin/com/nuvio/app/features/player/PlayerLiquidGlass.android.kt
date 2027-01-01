package com.nuvio.app.features.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import androidx.media3.ui.PlayerView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalView
import coil3.ImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.nuvio.app.core.ui.glass.BakedGlass
import com.nuvio.app.core.ui.glass.BakedGlassBackdrop
import com.nuvio.app.core.ui.glass.GlassPixels
import com.nuvio.app.core.ui.glass.glassGrid
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.looksDifferentThroughGlass
import com.nuvio.app.core.ui.glass.vibrantGlassPixels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.nio.IntBuffer
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.math.roundToInt

// 480px wide keeps the glass crisp enough for a "light blur" look.
private const val VideoFrameCaptureWidth = 480

/** How often glass on the screen looks whether the video behind it still is what it shows. */
private const val VideoFrameCheckMs = 500L

/** The same once the picture has not changed for [VideoFrameQuietChecks] in a row: paused, or a still shot. */
private const val VideoFrameQuietCheckMs = 1_000L
private const val VideoFrameQuietChecks = 4

/** After a capture that is of no use. */
private const val VideoFrameRetryMs = 125L
private const val VideoFrameMaxLumaDrop = 0.45f
private const val VideoFrameMaxRejectedInRow = 6

/** About two seconds of all-black captures means PixelCopy can't read this video (DRM/tunneling/device). */
private const val BlackFrameLimit = 15

/** View tag carried by SurfaceViews that sit over the video (e.g. the libass subtitle layer). */
internal const val PlayerOverlaySurfaceTag = "nuvio:player-overlay-surface"

/** Up to Android 13 PixelCopy holds up the thread that asks for it until the copy is there. */
private val captureDispatcher by lazy {
    Executors.newSingleThreadExecutor { Thread(it, "nuvio-glass").apply { isDaemon = true } }.asCoroutineDispatcher()
}

@Composable
internal actual fun rememberVideoFrameBackdrop(enabled: Boolean): BakedGlassBackdrop? {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val view = LocalView.current
    val glass = remember { BakedGlass() }
    LaunchedEffect(glass) { glass.bakeOnRequest() }
    LaunchedEffect(glass, view) {
        val watcher = VideoGlassWatcher(glass, view)
        snapshotFlow { glass.consumers > 0 }
            .distinctUntilChanged()
            .collectLatest { onScreen -> if (onScreen) watcher.watch() }
    }
    return glass
}

/** The stills of the pause screen, at this size and around the middle of their slow push in. */
private const val SceneGlassZoom = 1.11f

@Composable
internal actual fun rememberSceneGlassBackdrop(
    still: String?,
    boundsOnScreen: Rect,
    imageLoader: ImageLoader,
): BakedGlassBackdrop? {
    if (still == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !isLiquidGlassSupported()) return null
    val context = LocalPlatformContext.current
    val glass = remember { BakedGlass() }
    LaunchedEffect(glass) { glass.bakeOnRequest() }
    LaunchedEffect(glass, still, boundsOnScreen, imageLoader) {
        if (boundsOnScreen.isEmpty) return@LaunchedEffect
        val request = ImageRequest.Builder(context)
            .data(still)
            .size(VideoFrameCaptureWidth)
            .allowHardware(false)
            .build()
        val image = (imageLoader.execute(request) as? SuccessResult)?.image ?: return@LaunchedEffect
        val pixels = withContext(Dispatchers.Default) {
            runCatching { vibrantGlassPixels(image.toBitmap().toGlassPixels(VideoFrameCaptureWidth)) }.getOrNull()
        } ?: return@LaunchedEffect
        // Cropped to the screen as the still is, which overhangs it by its zoom.
        val scale = SceneGlassZoom *
            maxOf(boundsOnScreen.width / pixels.width, boundsOnScreen.height / pixels.height)
        val width = pixels.width * scale
        val height = pixels.height * scale
        val center = boundsOnScreen.center
        glass.show(
            pixels = pixels,
            boundsOnScreen = Rect(Offset(center.x - width / 2f, center.y - height / 2f), Size(width, height)),
        )
    }
    return glass
}

private fun Bitmap.toGlassPixels(targetWidth: Int): GlassPixels {
    val targetHeight = (height * targetWidth / width.toFloat()).roundToInt().coerceAtLeast(1)
    val scaled = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
    Canvas(scaled).drawBitmap(
        this,
        null,
        android.graphics.Rect(0, 0, targetWidth, targetHeight),
        Paint(Paint.FILTER_BITMAP_FLAG),
    )
    return GlassPixels(targetWidth, targetHeight, IntArray(targetWidth * targetHeight))
        .also { scaled.copyPixelsToBuffer(IntBuffer.wrap(it.pixels)) }
}

/**
 * Keeps [glass] over the video in [view] up to date, and no more than that: a capture that would look the
 * same through the glass is dropped, so that nothing on the screen is drawn again for it.
 */
@RequiresApi(Build.VERSION_CODES.S)
private class VideoGlassWatcher(
    private val glass: BakedGlass,
    private val view: View,
) {
    private class Capture(val pixels: GlassPixels, val grid: IntArray, val luma: Float, val isBlank: Boolean)

    private val handler = Handler(Looper.getMainLooper())

    /** Only touched on [captureDispatcher]. */
    private var bitmap: Bitmap? = null
    private var buffer: IntArray? = null

    private var shownGrid: IntArray? = null
    private var shownBounds: Rect? = null
    private var blankInRow = 0
    private var rejectedInRow = 0
    private var unchangedInRow = 0
    private var lastLuma = -1f

    suspend fun watch() {
        // Glass that just came up has to catch up with the video first.
        unchangedInRow = 0
        while (true) delay(check())
    }

    /** Looks at the video once. Returns how long to wait before the next time. */
    private suspend fun check(): Long {
        val surface = view.rootView.findVideoSurfaceView() ?: return VideoFrameCheckMs
        val width = VideoFrameCaptureWidth
        val height = (width * surface.height / surface.width.toFloat()).roundToInt().coerceIn(1, width * 4)
        val capture = withContext(captureDispatcher) { surface.capture(width, height) } ?: return VideoFrameRetryMs
        if (capture.isBlank) {
            // Never paint a failed (black) capture into the glass; after a run of them fall
            // back to the clear fallback style instead of showing a dark blob.
            blankInRow += 1
            if (blankInRow < BlackFrameLimit) return VideoFrameRetryMs
            if (shownGrid != null) {
                glass.clear()
                shownGrid = null
            }
            return VideoFrameCheckMs
        }
        blankInRow = 0
        val suddenDrop = lastLuma > 0f && capture.luma < lastLuma * (1f - VideoFrameMaxLumaDrop)
        if (suddenDrop && rejectedInRow < VideoFrameMaxRejectedInRow) {
            rejectedInRow += 1
            return VideoFrameRetryMs
        }
        rejectedInRow = 0
        lastLuma = capture.luma

        val location = IntArray(2)
        surface.getLocationOnScreen(location)
        val bounds = Rect(
            left = location[0].toFloat(),
            top = location[1].toFloat(),
            right = (location[0] + surface.width).toFloat(),
            bottom = (location[1] + surface.height).toFloat(),
        )
        val shown = shownGrid
        if (shown != null && bounds == shownBounds && !looksDifferentThroughGlass(shown, capture.grid)) {
            unchangedInRow += 1
            return if (unchangedInRow >= VideoFrameQuietChecks) VideoFrameQuietCheckMs else VideoFrameCheckMs
        }
        unchangedInRow = 0
        val pixels = withContext(captureDispatcher) { vibrantGlassPixels(capture.pixels) }
        glass.show(pixels, bounds)
        shownGrid = capture.grid
        shownBounds = bounds
        return VideoFrameCheckMs
    }

    private suspend fun SurfaceView.capture(width: Int, height: Int): Capture? {
        val target = bitmap?.takeIf { it.width == width && it.height == height }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap = it }
        if (!copyFrameInto(target, handler)) return null
        val into = buffer?.takeIf { it.size == width * height } ?: IntArray(width * height).also { buffer = it }
        target.copyPixelsToBuffer(IntBuffer.wrap(into))
        val pixels = GlassPixels(width, height, into)
        return Capture(
            pixels = pixels,
            grid = glassGrid(pixels),
            luma = target.averageLuma(),
            isBlank = target.isBlankCapture(),
        )
    }
}

/**
 * Finds the SurfaceView that actually carries decoded video.
 *
 * ExoPlayer's [PlayerView] is asked directly for its video surface. Otherwise (libmpv, whose view is a
 * SurfaceView itself) the largest visible SurfaceView wins. Overlay surfaces tagged with
 * [PlayerOverlaySurfaceTag] (the full-screen, transparent libass layer) are skipped: when the video is
 * letterboxed they are larger than the video surface and used to be picked, which made the glass empty.
 */
private fun View.findVideoSurfaceView(): SurfaceView? {
    var best: SurfaceView? = null
    var bestArea = 0
    var fromPlayerView: SurfaceView? = null
    fun SurfaceView.isUsable(): Boolean =
        isShown && width > 0 && height > 0 && holder.surface?.isValid == true
    fun visit(candidate: View) {
        if (fromPlayerView != null) return
        if (candidate.visibility != View.VISIBLE) return
        if (candidate is PlayerView) {
            val videoSurface = candidate.videoSurfaceView as? SurfaceView
            if (videoSurface != null && videoSurface.isUsable()) {
                fromPlayerView = videoSurface
                return
            }
        }
        if (candidate is SurfaceView) {
            if (candidate.tag == PlayerOverlaySurfaceTag) return
            val area = candidate.width * candidate.height
            if (area > bestArea && candidate.isUsable()) {
                best = candidate
                bestArea = area
            }
        } else if (candidate is ViewGroup) {
            for (index in 0 until candidate.childCount) {
                visit(candidate.getChildAt(index))
            }
        }
    }
    visit(this)
    return fromPlayerView ?: best
}

private fun Bitmap.averageLuma(): Float {
    val stepX = (width / 8).coerceAtLeast(1)
    val stepY = (height / 8).coerceAtLeast(1)
    var total = 0f
    var count = 0
    var y = stepY / 2
    while (y < height) {
        var x = stepX / 2
        while (x < width) {
            val pixel = getPixel(x, y)
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            total += (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
            count += 1
            x += stepX
        }
        y += stepY
    }
    return if (count == 0) 0f else total / count
}

/** True when every sampled pixel is pure black, i.e. the copy returned an empty/protected frame. */
internal fun Bitmap.isBlankCapture(): Boolean {
    val stepX = (width / 8).coerceAtLeast(1)
    val stepY = (height / 8).coerceAtLeast(1)
    var y = stepY / 2
    while (y < height) {
        var x = stepX / 2
        while (x < width) {
            if (getPixel(x, y) and 0x00FFFFFF != 0) return false
            x += stepX
        }
        y += stepY
    }
    return true
}

internal suspend fun SurfaceView.copyFrameInto(bitmap: Bitmap, handler: Handler): Boolean {
    if (width <= 0 || height <= 0 || holder.surface?.isValid != true) return false
    return suspendCancellableCoroutine { continuation ->
        try {
            PixelCopy.request(
                this,
                bitmap,
                { result ->
                    if (continuation.isActive) continuation.resume(result == PixelCopy.SUCCESS)
                },
                handler,
            )
        } catch (_: IllegalArgumentException) {
            if (continuation.isActive) continuation.resume(false)
        } catch (_: IllegalStateException) {
            // The surface went away in between.
            if (continuation.isActive) continuation.resume(false)
        }
    }
}
