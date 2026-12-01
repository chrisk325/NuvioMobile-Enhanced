package com.nuvio.app.features.player.aiostreams

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.toArgb
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.player.SubtitleStyleState
import com.nuvio.app.features.player.replaceInnermostExtractor
import `is`.xyz.mpv.Utils
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object Extractors {
    const val ANY_TRACK = "*"
}

internal object AiostreamsAss {
    val isAvailable: Boolean by lazy {
        runCatching {
            System.loadLibrary("mpv")
            System.loadLibrary("aiostreams_ass")
            true
        }.onFailure { Log.w(TAG, "libmpv's libass is unavailable", it) }.getOrDefault(false)
    }

    const val TAG = "AiostreamsAss"
}

@OptIn(UnstableApi::class)
internal class AiostreamsAssEngine(
    context: Context,
    private val tunneling: Boolean,
) : Player.Listener, VideoFrameMetadataListener, ComponentCallbacks2 {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val fontsDir = File(this.context.cacheDir, "attached-fonts")
    private val ass = AssSurface(context, smallDevice(context.applicationContext)) { fallbackFont(this.context) }
    private val noText = object : TextSink {
        override fun track(track: String, parser: SampleParser) = Unit

        override fun sample(track: String, timeUs: Long, data: ByteArray) = Unit
    }
    private val events = object : MatroskaEvents {
        override fun skipping(uri: Uri, position: Long, length: Long) = Unit

        override fun attachments(uri: Uri, position: Long, length: Long?) {
            main.post { loadFonts(uri, position, length) }
        }
    }

    @Volatile
    private var readBack: String? = Extractors.ANY_TRACK

    @Volatile
    private var delayUs = 0L

    @Volatile
    private var lastFrameAtNs = 0L

    @Volatile
    private var shown = false

    private var fontSource: DataSource.Factory? = null
    private var fonts: AttachedFonts? = null
    private var player: ExoPlayer? = null
    private var stage: PlayerView? = null
    private var embeddedKey: String? = null
    private var externalKey: String? = null
    private var layout = AssLayout()
    private var sentLayout: AssLayout? = null
    private var style = SubtitleStyleState.DEFAULT
    private var released = false

    /** The video's display aspect ratio, which places it within the content frame. */
    private var videoAspect = 0f

    /** Whether the decoded frames' format gave the video's size, which the player's video size then doesn't. */
    private var sizedByFrames = false

    /** The last frame format's size, pixel aspect and rotation, checked on the playback thread. */
    @Volatile
    private var frameFormatKey = 0L

    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        stage?.let(::measureStage)
        true
    }

    // The tree observer is the window's: a view attached again, or to another window, needs the listener again.
    private val attachState = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            v.viewTreeObserver.removeOnPreDrawListener(preDraw)
            v.viewTreeObserver.addOnPreDrawListener(preDraw)
            stage?.let(::measureStage)
        }

        override fun onViewDetachedFromWindow(v: View) {
            v.viewTreeObserver.removeOnPreDrawListener(preDraw)
        }
    }

    // Layout changes reach the view itself, whatever window it's in.
    private val layoutChange = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        stage?.let(::measureStage)
    }

    private val clock = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val player = player ?: return
            if (!tunneling || !player.isPlaying) return
            if (System.nanoTime() - lastFrameAtNs > FRAMES_STOPPED_NS) {
                ass.render(player.currentPosition * 1000, frameTimeNanos)
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    init {
        fontsDir.deleteRecursively()
        if (smallDevice(this.context)) ass.setCacheLimit(SMALL_ASS_CACHE_MB)
        this.context.registerComponentCallbacks(this)
    }

    fun reset(fontSource: DataSource.Factory) {
        this.fontSource = fontSource
        // The next file's video may differ; its first frame tells.
        frameFormatKey = 0L
        closeFonts()
        readBack = Extractors.ANY_TRACK
        shown = false
        embeddedKey = null
        externalKey = null
        ass.reset()
    }

    fun extractors(base: ExtractorsFactory): ExtractorsFactory = object : ExtractorsFactory {
        override fun createExtractors(): Array<Extractor> = wrapped(base.createExtractors(), null)

        override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
            wrapped(base.createExtractors(uri, responseHeaders), uri)

        private fun wrapped(extractors: Array<Extractor>, uri: Uri?): Array<Extractor> {
            extractors.forEachIndexed { index, extractor ->
                if (extractor.underlyingImplementation is MatroskaExtractor) {
                    extractors[index] = extractor.replaceInnermostExtractor(
                        MatroskaReader(SubtitleSink(ass.sink(), noText), { readBack }, uri, events, ass.frameTimes),
                    )
                }
            }
            return extractors
        }
    }

    fun scripts(): SubtitleParser.Factory = object : SubtitleParser.Factory {
        private val parsers = DefaultSubtitleParserFactory()

        override fun supportsFormat(format: Format) = isAss(format) || parsers.supportsFormat(format)

        override fun getCueReplacementBehavior(format: Format) =
            if (isAss(format)) Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE else parsers.getCueReplacementBehavior(format)

        override fun create(format: Format): SubtitleParser {
            if (!isAss(format)) return parsers.create(format)
            val key = configKey(format)
            return object : SubtitleParser {
                override fun parse(
                    data: ByteArray,
                    offset: Int,
                    length: Int,
                    outputOptions: SubtitleParser.OutputOptions,
                    output: Consumer<CuesWithTiming>,
                ) {
                    if (length > 0) ass.addScript(key, data.copyOfRange(offset, offset + length))
                }

                override fun getCueReplacementBehavior() = Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE
            }
        }
    }

    fun bind(player: ExoPlayer) {
        if (released) return
        this.player?.let(::unbind)
        this.player = player
        player.setVideoFrameMetadataListener(this)
        player.addListener(this)
        player.videoFormat?.let(::setVideoFormat)
        onVideoSizeChanged(player.videoSize)
        onTracksChanged(player.currentTracks)
        updateClock()
    }

    fun unbind(player: ExoPlayer) {
        if (this.player !== player) return
        Choreographer.getInstance().removeFrameCallback(clock)
        player.clearVideoFrameMetadataListener(this)
        player.removeListener(this)
        this.player = null
    }

    fun attach(view: PlayerView) {
        if (released) return
        if (stage !== view) {
            stage?.let(::unwatchStage)
            stage = view
            view.viewTreeObserver.addOnPreDrawListener(preDraw)
            view.addOnAttachStateChangeListener(attachState)
            view.addOnLayoutChangeListener(layoutChange)
            contentFrame(view)?.addOnLayoutChangeListener(layoutChange)
            ass.view.addOnLayoutChangeListener(layoutChange)
        }
        val overlay = ass.view
        if (overlay.parent !== view) {
            (overlay.parent as? ViewGroup)?.removeView(overlay)
            val index = view.subtitleView?.let(view::indexOfChild)?.takeIf { it >= 0 } ?: view.childCount
            view.addView(overlay, index, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        measureStage(view)
    }

    fun setStyle(style: SubtitleStyleState) {
        if (this.style == style) return
        this.style = style
        updateLayout()
    }

    /** Whether the GPU draws the subtitles, rather than the CPU blending them into one picture. */
    fun setGpu(on: Boolean) {
        if (!released) ass.setGpu(on)
    }

    fun setSubtitleDelayMs(delayMs: Int) {
        val next = delayMs * 1000L
        if (next == delayUs) return
        delayUs = next
        ass.setDelayUs(next)
    }

    suspend fun showExternal(url: String, headers: Map<String, String>): Boolean {
        val body = runCatching {
            withContext(Dispatchers.IO) { httpGetTextWithHeaders(url = url, headers = headers) }
        }.onFailure { Log.w(AiostreamsAss.TAG, "couldn't add the subtitle", it) }.getOrNull() ?: return false
        val text = body.trimStart('﻿', ' ', '\r', '\n')
        if (!text.startsWith("[Script Info]", ignoreCase = true)) return false
        if (released) return false
        ass.addScript(EXTERNAL_KEY, text.toByteArray(Charsets.UTF_8))
        externalKey = EXTERNAL_KEY
        readBack = null
        show()
        return true
    }

    fun clearExternal() {
        if (externalKey == null) return
        externalKey = null
        ass.removeScript(EXTERNAL_KEY)
        show()
    }

    fun release() {
        if (released) return
        player?.let(::unbind)
        stage?.let(::unwatchStage)
        stage = null
        (ass.view.parent as? ViewGroup)?.removeView(ass.view)
        released = true
        context.unregisterComponentCallbacks(this)
        closeFonts()
        ass.release()
    }

    override fun onVideoFrameAboutToBeRendered(
        presentationTimeUs: Long,
        releaseTimeNs: Long,
        format: Format,
        mediaFormat: MediaFormat?,
    ) {
        lastFrameAtNs = System.nanoTime()
        ass.render(presentationTimeUs, releaseTimeNs)
        // With video effects the player reports no video size, and the effects draw the bars themselves
        // into a screen-sized surface: the frames' own format is what tells where the video is.
        val key = formatKey(format)
        if (key != 0L && key != frameFormatKey) {
            frameFormatKey = key
            main.post { if (!released) setVideoFormat(format) }
        }
    }

    override fun onRenderedFirstFrame() {
        shown = true
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        updateClock()
    }

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        if (videoSize.width == 0 || videoSize.height == 0 || sizedByFrames) return
        setVideo(videoSize.width, videoSize.height, videoSize.pixelWidthHeightRatio)
    }

    /** The decoded video's format, before any effects; rotated, it shows the other way round. */
    private fun setVideoFormat(format: Format) {
        if (format.width <= 0 || format.height <= 0) return
        sizedByFrames = true
        val turned = format.rotationDegrees == 90 || format.rotationDegrees == 270
        val ratio = if (format.pixelWidthHeightRatio > 0f) format.pixelWidthHeightRatio else 1f
        if (turned) setVideo(format.height, format.width, 1f / ratio)
        else setVideo(format.width, format.height, ratio)
    }

    private fun setVideo(width: Int, height: Int, pixelRatio: Float) {
        val aspect = width * pixelRatio / height
        if (aspect == videoAspect && layout.videoWidth == width && layout.videoHeight == height) return
        InAppLogger.info(AiostreamsAss.TAG, "video=${width}x$height pixelRatio=$pixelRatio aspect=$aspect")
        videoAspect = aspect
        layout = layout.copy(videoWidth = width, videoHeight = height)
        // The content frame takes the video's shape on its next layout, or never where effects draw the bars.
        stage?.let(::measureStage)
        updateLayout()
    }

    override fun onTracksChanged(tracks: Tracks) {
        val format = tracks.groups.firstNotNullOfOrNull { group ->
            if (group.type != C.TRACK_TYPE_TEXT || !group.isSelected) return@firstNotNullOfOrNull null
            (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat)
        }
        val id = format?.id?.substringAfter(':')
        embeddedKey = when {
            format == null || !isAss(format) -> null
            id.isNullOrEmpty() -> configKey(format)
            else -> id
        }
        if (!tracks.isEmpty) readBack = id?.takeIf { it.isNotEmpty() && externalKey == null }
        show()
    }

    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) ass.setCacheLimit(SHORT_ASS_CACHE_MB)
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        ass.setCacheLimit(SHORT_ASS_CACHE_MB)
    }

    private fun show() {
        ass.select(externalKey ?: embeddedKey)
    }

    private fun updateClock() {
        Choreographer.getInstance().removeFrameCallback(clock)
        if (tunneling && player?.isPlaying == true) Choreographer.getInstance().postFrameCallback(clock)
    }

    private fun loadFonts(uri: Uri, position: Long, length: Long?) {
        if (released || fonts != null) return
        val source = fontSource ?: return
        val dir = File(fontsDir, System.nanoTime().toString())
        fonts = AttachedFonts(source, uri, position, length, ass.sink(), dir, ::fontsMayLoad).also { it.start() }
    }

    private fun closeFonts() {
        fonts?.close()
        fonts = null
        fontsDir.deleteRecursively()
    }

    private fun fontsMayLoad(bytes: Long) = bytes <= SMALL_FONTS_BYTES || shown

    private fun measureStage(view: PlayerView) {
        val frame = contentFrame(view) ?: return
        // libass draws into the overlay's surface, so the video is placed relative to the overlay itself.
        val overlay = ass.view
        val stage: View = if (overlay.parent === view && overlay.width > 0 && overlay.height > 0) overlay else view
        if (stage.width <= 0 || stage.height <= 0 || frame.width <= 0 || frame.height <= 0) return
        val frameAt = IntArray(2).also(frame::getLocationInWindow)
        val stageAt = IntArray(2).also(stage::getLocationInWindow)
        // A location takes in the frame's own scale (a pinch zoom) and its ancestors' offsets.
        val left = (frameAt[0] - stageAt[0]).toFloat()
        val top = (frameAt[1] - stageAt[1]).toFloat()
        val frameBounds = Rect(
            left.roundToInt(),
            top.roundToInt(),
            (left + frame.width * frame.scaleX).roundToInt(),
            (top + frame.height * frame.scaleY).roundToInt(),
        )
        val video = shownVideo(frameBounds, videoAspect, view.resizeMode)
        if (layout.stageWidth == stage.width && layout.stageHeight == stage.height && layout.video == video) return
        InAppLogger.info(
            AiostreamsAss.TAG,
            "stage=${stage.width}x${stage.height} (overlay=${stage === overlay}) player=${view.width}x${view.height} " +
                "contentFrame=${frameBounds.toShortString()} videoAspect=$videoAspect resizeMode=${view.resizeMode} " +
                "video=${video.toShortString()}",
        )
        layout = layout.copy(stageWidth = stage.width, stageHeight = stage.height, video = video)
        updateLayout()
    }

    private fun contentFrame(view: PlayerView): View? =
        view.findViewById(androidx.media3.ui.R.id.exo_content_frame)

    private fun unwatchStage(view: PlayerView) {
        view.viewTreeObserver.removeOnPreDrawListener(preDraw)
        view.removeOnAttachStateChangeListener(attachState)
        view.removeOnLayoutChangeListener(layoutChange)
        contentFrame(view)?.removeOnLayoutChangeListener(layoutChange)
        ass.view.removeOnLayoutChangeListener(layoutChange)
    }

    private fun updateLayout() {
        val next = layout.copy(
            scale = style.fontSizeSp / DEFAULT_FONT_SIZE_SP,
            position = (100.0 - (style.bottomOffset - DEFAULT_BOTTOM_OFFSET) / 10.0).coerceIn(0.0, 150.0),
            forceMargins = false,
            style = assStyle(style),
        )
        layout = next
        if (next == sentLayout) return
        sentLayout = next
        ass.setLayout(next)
    }

    private companion object {
        const val EXTERNAL_KEY = "+external"
        const val FRAMES_STOPPED_NS = 100_000_000L
        const val SMALL_FONTS_BYTES = 8L shl 20
        const val SMALL_ASS_CACHE_MB = 32
        const val SHORT_ASS_CACHE_MB = 8
        const val SMALL_DEVICE_BYTES = 3_400_000_000L
        const val DEFAULT_FONT_SIZE_SP = 18.0
        const val DEFAULT_BOTTOM_OFFSET = 20
        const val ASS_SHADOW_ARGB = 0xB3000000.toInt()

        fun configKey(format: Format) = "cfg:" + (format.label ?: format.language ?: "")

        fun fallbackFont(context: Context): File {
            runCatching { Utils.copyAssets(context) }
            return File(context.filesDir, "subfont.ttf").takeIf { it.isFile } ?: File("/system/fonts/Roboto-Regular.ttf")
        }

        fun smallDevice(context: Context): Boolean {
            val activities = context.getSystemService(ActivityManager::class.java) ?: return false
            val memory = ActivityManager.MemoryInfo().also(activities::getMemoryInfo)
            return activities.isLowRamDevice || memory.totalMem < SMALL_DEVICE_BYTES
        }

        fun assStyle(style: SubtitleStyleState): AssStyle {
            val box = style.backgroundColor.alpha > 0f
            return AssStyle(
                override = AssStyle.SCALE,
                color = assColor(style.textColor.toArgb()),
                outlineColor = assColor(style.outlineColor.toArgb()),
                backColor = assColor(
                    when {
                        box -> style.backgroundColor.toArgb()
                        style.appearance.shadowEnabled -> ASS_SHADOW_ARGB
                        else -> style.outlineColor.toArgb()
                    },
                ),
                outlineSize = if (style.outlineEnabled) style.outlineWidth.toDouble() else 0.0,
                borderStyle = if (box) 4 else 1,
                bold = style.bold,
                shadowSize = if (style.appearance.shadowEnabled) style.appearance.shadowSize.toDouble() else 0.0,
                fontFile = customSubtitleFontPath(style.appearance.fontId),
            )
        }

        fun assColor(argb: Int) =
            (android.graphics.Color.red(argb) shl 24) or
                (android.graphics.Color.green(argb) shl 16) or
                (android.graphics.Color.blue(argb) shl 8) or
                (255 - android.graphics.Color.alpha(argb))
    }
}

/** Path of an imported subtitle font (SubtitleFontStorage keeps them in filesDir/subtitle-fonts). */
private fun customSubtitleFontPath(fontId: String): String? {
    if (!fontId.startsWith("custom-")) return null
    val context = com.nuvio.app.features.player.PlayerSettingsStorage.applicationContext() ?: return null
    return java.io.File(context.filesDir, "subtitle-fonts").resolve(fontId).takeIf { it.isFile }?.path
}

/**
 * Where the video shows within the content frame's bounds. The frame normally takes the video's shape
 * itself; until it has, or where something else sizes it, the video is fitted (or, zoomed, made to cover
 * it) by its display aspect ratio, as AspectRatioFrameLayout would. libass clips to this rectangle, so
 * a frame left the stage's size would let typesetting spill into the bars.
 */
internal fun shownVideo(frame: Rect, aspect: Float, resizeMode: Int): Rect {
    if (frame.isEmpty || aspect <= 0f || !aspect.isFinite() || resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FILL) {
        return Rect(frame)
    }
    val frameAspect = frame.width().toFloat() / frame.height()
    // AspectRatioFrameLayout leaves the frame as it is within this much, stretching the video over it.
    if (abs(aspect / frameAspect - 1f) <= ASPECT_TOLERANCE) return Rect(frame)
    val cover = resizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    val widthLimited = (aspect > frameAspect) != cover
    val width = if (widthLimited) frame.width().toFloat() else frame.height() * aspect
    val height = if (widthLimited) frame.width() / aspect else frame.height().toFloat()
    val left = frame.left + (frame.width() - width) / 2f
    val top = frame.top + (frame.height() - height) / 2f
    return Rect(left.roundToInt(), top.roundToInt(), (left + width).roundToInt(), (top + height).roundToInt())
}

private const val ASPECT_TOLERANCE = 0.01f

/** A frame format's display shape as one number; 0 when it has no size. */
private fun formatKey(format: Format): Long {
    if (format.width <= 0 || format.height <= 0) return 0L
    return (format.width.toLong() shl 40) or (format.height.toLong() shl 16) or
        ((format.rotationDegrees / 90 and 3).toLong() shl 12) or
        ((format.pixelWidthHeightRatio * 1000).roundToInt().toLong() and 0xfff)
}
