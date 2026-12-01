package com.nuvio.app.features.player.aiostreams

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceHolder
import android.util.Log
import android.view.SurfaceView
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Where the video sits on the stage, and the page's `sub-*` options for ASS. */
internal data class AssLayout(
    val stageWidth: Int = 0,
    val stageHeight: Int = 0,
    val video: Rect = Rect(),
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val scale: Double = 1.0,
    /** mpv's `sub-pos`. */
    val position: Double = 100.0,
    val forceMargins: Boolean = false,
    val style: AssStyle = AssStyle(),
)

/** mpv's `sub-ass-override`, and the look it forces on dialogue. Colours are ASS's RGBA. */
internal data class AssStyle(
    val override: Int = SCALE,
    val color: Int = 0xFFFFFF00.toInt(),
    val outlineColor: Int = 0x00000000,
    val backColor: Int = 0x00000050,
    val outlineSize: Double = 1.65,
    val borderStyle: Int = 1,
    val bold: Boolean = false,
    val shadowSize: Double = 0.0,
    /** Drawn in place of the bundled font where the style is forced; null keeps it. */
    val fontFile: String? = null,
) {
    companion object {
        const val NONE = 0
        const val SCALE = 1
        const val FORCE = 2
    }
}

/**
 * libass, drawing ASS into a surface of its own between the video and the
 * page, which the compositor lays over the video without the app drawing. One
 * thread owns libass and the window; the file's reader only queues what it
 * finds for it. Each moment's images become a picture of masks, drawn through
 * GL: by the GPU from the masks, or blended on the CPU into one picture, as
 * [setGpu] picks.
 *
 * Between video frames the thread renders the moments of the frames the
 * extractor has already read ([frameTimes]) into libass's queue, so a frame
 * whose subtitles are heavy to render finds them ready. A frame whose moment
 * isn't queued is rendered then, as it always was.
 */
internal class AssSurface(context: Context, small: Boolean, font: () -> File) : SurfaceHolder.Callback {
    val view = SurfaceView(context).apply {
        // Marks this as an overlay so the player's liquid-glass frame grabber never samples it.
        tag = com.nuvio.app.features.player.PlayerOverlaySurfaceTag
        setZOrderMediaOverlay(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        holder.addCallback(this@AssSurface)
    }

    private val thread = HandlerThread("ass").apply { start() }
    private val worker = Handler(thread.looper)
    private val queued = ConcurrentLinkedQueue<Runnable>()
    private val waiting = AtomicInteger()
    private val scheduled = AtomicBoolean(false)
    private val frames = AtomicLong()
    private val late = AtomicLong()
    private val renders = Timings()
    private val blends = Timings()
    private val aheadHits = AtomicLong()
    private val aheadMisses = AtomicLong()
    private val aheadMoments = if (small) SMALL_AHEAD_MOMENTS else AHEAD_MOMENTS
    private val aheadBytes = if (small) SMALL_AHEAD_BYTES else AHEAD_BYTES

    /** The video frames read ahead of the player, whose subtitles are rendered before they show. */
    val frameTimes = VideoFrameTimes()

    /** Counts files, so a file's reader can't reach the next one's tracks. */
    @Volatile
    private var file = 0

    /** The video frame showing, in the player's time, and the subtitle delay taken from it. */
    @Volatile
    private var frameUs = 0L

    @Volatile
    private var delayUs = 0L

    @Volatile
    private var atNanos = 0L

    // Touched on the worker only.
    private var native = 0L
    private val tracks = HashMap<String, Long>()
    private val scripts = HashSet<String>()
    private var shown: String? = null

    /** Each file track's latest lines, which libass gets once the track shows; it holds only the shown one's. */
    private val recent = HashMap<String, ArrayDeque<Line>>()

    /** The file's fonts, those libass has, and the names each track's styles and lines ask for. */
    private var fonts: List<FontFile> = emptyList()
    private val given = HashSet<File>()
    private val wanted = HashMap<String, MutableSet<String>>()
    private var surface: Surface? = null
    private var width = 0
    private var height = 0
    private var layout = AssLayout()
    private var drawn = 0L

    /** Whether the GPU draws the masks, rather than the CPU blending them into one picture. */
    private var gpu = true

    /** A new window, which has nothing on it yet. */
    private var mustDraw = false

    /** What's queued ahead no longer holds: the next draw renders afresh, and ahead starts over. */
    private var stale = false

    /** The last frame rendered ahead, in the player's time, or [NONE]. */
    private var aheadUs = NONE
    private var aheadDelayUs = 0L
    private var aheadScheduled = false

    /** Off for a file whose frames the player shows at times the extractor didn't read them at. */
    private var aheadOn = true
    private var mismatches = 0

    /** The geometry last written to the app's log. */
    private var lastLogged = ""
    private var loggedSurface = -1L

    init {
        worker.post {
            native = AssNative.create(font().path)
            if (native == 0L) Log.e(TAG, "libass is missing from libmpv")
        }
    }

    /** The reader's way in for the file opening now. */
    fun sink(): AssSink {
        val opened = file
        return object : AssSink {
            override fun fonts(fonts: List<FontFile>) = queue(opened) {
                this@AssSurface.fonts = fonts
                giveFonts()
            }

            override fun header(track: String, header: ByteArray) = queue(opened) {
                tracks.getOrPut(track) { AssNative.newTrack(native, header) }
                wanted.getOrPut(track) { HashSet() } += styleFonts(header)
                if (track == shown) {
                    giveFonts()
                    stale = true
                }
            }

            override fun line(track: String, startMs: Long, durationMs: Long, line: ByteArray) = queue(opened) {
                val lines = recent.getOrPut(track) { ArrayDeque() }
                lines += Line(startMs, durationMs, line)
                while (lines.isNotEmpty() && lines.first().endMs < nowMs() - KEPT_MS) lines.removeFirst()
                if (track == shown) {
                    tracks[track]?.let { AssNative.addLine(it, line, startMs, durationMs) }
                    linesFrom(startMs)
                }
                if (overrideFonts(line, wanted.getOrPut(track) { HashSet() }) && track == shown) giveFonts()
            }
        }
    }

    /** Lets go of the last file's tracks and fonts, before the next file's reader queues its own. */
    fun reset() {
        file++
        frameTimes.clear()
        queue {
            aheadOn = true
            mismatches = 0
            freeTracks()
            AssNative.clearFonts(native)
            recent.clear()
            fonts = emptyList()
            given.clear()
            wanted.clear()
            applyLayout()
            shown = null
            redraw()
        }
    }

    /** A whole script from outside the file, which [select] shows as `key`. */
    fun addScript(key: String, script: ByteArray) = queue {
        tracks.remove(key)?.let(AssNative::freeTrack)
        tracks[key] = AssNative.readScript(native, script)
        scripts += key
        if (key == shown) stale = true
    }

    fun removeScript(key: String) = queue {
        if (shown == key) shown = null
        tracks.remove(key)?.let(AssNative::freeTrack)
        scripts -= key
        redraw()
    }

    /** Shows the file's track or the script with `key`, or nothing. */
    fun select(key: String?) = queue {
        if (key != shown) {
            shown?.takeIf { it !in scripts }?.let(tracks::get)?.let(AssNative::flushTrack)
            tracks[key]?.let { track -> recent[key]?.forEach { AssNative.addLine(track, it.bytes, it.startMs, it.durationMs) } }
        }
        shown = key
        giveFonts()
        redraw()
    }

    /** Megabytes of drawn subtitles libass keeps, 0 for its own limit. */
    fun setCacheLimit(mb: Int) = queue { AssNative.setCacheLimit(native, mb) }

    /** Whether the GPU draws the subtitles' masks, rather than the CPU blending them into one picture. */
    fun setGpu(on: Boolean) = worker.post {
        if (on == gpu) return@post
        gpu = on
        if (native == 0L) return@post
        AssNative.setGpu(native, on)
        atNanos = 0
        draw(force = true)
    }

    /** The subtitles' delay: what shows with a frame is the script `delayUs` before it. */
    fun setDelayUs(delayUs: Long) {
        if (delayUs == this.delayUs) return
        this.delayUs = delayUs
        invalidate()
    }

    /**
     * Draws what shows with the video frame at `frameUs` of the player's time, for the screen to
     * show at `atNanos`.
     */
    fun render(frameUs: Long, atNanos: Long) {
        this.frameUs = frameUs
        this.atNanos = atNanos
        frames.incrementAndGet()
        frameTimes.trim(frameUs - KEPT_FRAMES_US)
        // Before the moments being rendered ahead, which wait for it.
        if (scheduled.compareAndSet(false, true)) worker.postAtFrontOfQueue(draw)
    }

    /** Draws the last moment again, as something other than time changed. */
    fun invalidate() {
        atNanos = 0
        redraw()
    }

    fun setLayout(layout: AssLayout) = worker.post {
        this.layout = layout
        applyLayout()
        draw(force = true)
    }

    fun stats() = buildJsonObject {
        put("subtitleFrames", frames.get())
        put("latePosts", late.get())
        put("aheadHits", aheadHits.get())
        put("aheadMisses", aheadMisses.get())
        for ((key, value) in renders.stats()) put(key, value)
        for ((key, value) in blends.stats()) put("blend" + key.replaceFirstChar(Char::uppercase), value)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        // The compositor scales a smaller buffer up for free.
        val scale = sqrt(MAX_PIXELS.toDouble() / (width.toLong() * height)).coerceAtMost(1.0)
        worker.post {
            if (native == 0L) return@post
            surface = holder.surface
            this.width = (width * scale).roundToInt()
            this.height = (height * scale).roundToInt()
            AssNative.setGpu(native, gpu)
            AssNative.setWindow(native, surface, this.width, this.height)
            AssNative.setFrameSize(native, this.width, this.height)
            mustDraw = true
            applyLayout()
            draw(force = true)
        }
    }

    // The surface is gone once this returns, so the window has to be let go of first.
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        val done = CountDownLatch(1)
        worker.post {
            surface = null
            if (native != 0L) AssNative.setWindow(native, null, 0, 0)
            done.countDown()
        }
        done.await(2, TimeUnit.SECONDS)
    }

    fun release() = worker.post {
        freeTracks()
        AssNative.release(native)
        native = 0L
        thread.quitSafely()
    }

    private fun queue(opened: Int, change: () -> Unit) = queue { if (opened == file) change() }

    private fun queue(change: Runnable) {
        queued += change
        if (waiting.getAndIncrement() == 0) worker.post(::apply)
    }

    private fun freeTracks() {
        tracks.values.forEach(AssNative::freeTrack)
        tracks.clear()
        scripts.clear()
    }

    /** Hands libass the fonts the shown track asks for. */
    private fun giveFonts() {
        val names = shown?.let(wanted::get) ?: return
        val giving = fonts.filter { font -> font.file !in given && font.names?.any(names::contains) != false }
        if (giving.isEmpty()) return
        for (font in giving) {
            runCatching { AssNative.addFont(native, font.file.name, font.file.readBytes()) }
                .onFailure { Log.w(TAG, "couldn't read ${font.file.name}", it) }
            given += font.file
        }
        AssNative.reloadFonts(native)
        applyLayout()
        stale = true
    }

    private fun nowMs() = Math.floorDiv(frameUs - delayUs, 1000L)

    /** Lines of the shown track from `startMs` on came in: what's queued ahead from then on is stale. */
    private fun linesFrom(startMs: Long) {
        if (startMs <= nowMs()) {
            stale = true
            return
        }
        AssNative.dropFrom(native, startMs)
        if (aheadUs != NONE) aheadUs = minOf(aheadUs, startMs * 1000 + delayUs - 1)
    }

    private fun apply() {
        if (native == 0L) return
        while (true) {
            val change = queued.poll() ?: return
            waiting.decrementAndGet()
            change.run()
        }
    }

    private val draw = Runnable {
        scheduled.set(false)
        draw(force = false)
    }

    private fun redraw() {
        worker.post { draw(force = true) }
    }

    private fun draw(force: Boolean) {
        apply()
        if (native == 0L || surface == null) return
        val track = shown?.let(tracks::get) ?: 0L
        val redraw = force || mustDraw || stale || track != drawn
        // Nothing shows, nor showed: there's nothing to render or clear.
        if (track == 0L && drawn == 0L && !redraw) return
        if (redraw || delayUs != aheadDelayUs) {
            // Something other than time changed: nothing rendered ahead holds.
            stale = false
            aheadDelayUs = delayUs
            aheadUs = NONE
            AssNative.dropFrom(native, Long.MIN_VALUE)
        }
        val ms = nowMs()
        val at = atNanos
        val start = System.nanoTime()
        var taken = if (redraw) -1 else AssNative.take(native, ms, 0)
        if (taken >= 0) {
            aheadHits.incrementAndGet()
            mismatches = 0
        } else {
            if (!redraw) missed()
            // Rendered now into a picture of masks, which shows at once.
            AssNative.queue(native, track, ms)
            taken = AssNative.take(native, ms, 0)
            renders.add(System.nanoTime() - start)
        }
        val rendered = System.nanoTime()
        drawn = track
        scheduleAhead()
        if (taken < 0 || (taken == 0 && !redraw)) return
        mustDraw = false
        if (!AssNative.draw(native)) return
        val drawnTo = AssNative.surfaceSize(native)
        if (drawnTo != loggedSurface) {
            loggedSurface = drawnTo
            com.nuvio.app.core.logging.InAppLogger.info(
                AiostreamsAss.TAG,
                "drawing to ${if (drawnTo == 0L) "the window without GL" else "a ${drawnTo ushr 32}x${drawnTo and 0xffffffffL} GL surface"} " +
                    "for a ${width}x$height frame, gpu=$gpu",
            )
        }
        val now = System.nanoTime()
        blends.add(now - rendered)
        if (AssNative.stamped(native)) {
            // The compositor holds it for the video frame's time.
            if (at != 0L && now > at) late.incrementAndGet()
        } else {
            // Posted a refresh ahead of the video frame, so both show together.
            val wait = at - now - REFRESH_NANOS
            if (wait > 0) SystemClock.sleep(wait / 1_000_000)
            else if (at != 0L && wait < -REFRESH_NANOS) late.incrementAndGet()
        }
        AssNative.post(native, at)
    }

    /** A frame's moment wasn't queued: after a seek, or because the player's frame times aren't the extractor's. */
    private fun missed() {
        aheadMisses.incrementAndGet()
        if (aheadUs == NONE || frameTimes.contains(frameUs)) {
            mismatches = 0
            return
        }
        // Rendered ahead for frames that never show: the work is wasted, so it stops for this file.
        if (++mismatches >= MAX_MISMATCHES && aheadOn) {
            aheadOn = false
            AssNative.dropFrom(native, Long.MIN_VALUE)
            com.nuvio.app.core.logging.InAppLogger.info(AiostreamsAss.TAG, "frame times don't match the player's; not rendering ahead")
        }
    }

    private val ahead = Runnable {
        aheadScheduled = false
        renderAhead()
    }

    private fun scheduleAhead() {
        if (!aheadOn || aheadScheduled) return
        aheadScheduled = true
        worker.post(ahead)
    }

    /** Renders the next frame's moment ahead, one per message, so a frame's draw never waits long behind them. */
    private fun renderAhead() {
        apply()
        if (native == 0L || surface == null || stale || !aheadOn) return
        val track = shown?.let(tracks::get) ?: 0L
        if (track == 0L || track != drawn || delayUs != aheadDelayUs) return
        val nowUs = frameUs
        // Past the window, as after a seek back: start again from the frame showing.
        if (aheadUs != NONE && aheadUs > nowUs + AHEAD_US) aheadUs = NONE
        if (!AssNative.room(native, aheadMoments, aheadBytes)) return
        val next = frameTimes.after(maxOf(aheadUs, nowUs)) ?: return
        if (next - nowUs > AHEAD_US) return
        val start = System.nanoTime()
        AssNative.queue(native, track, Math.floorDiv(next - delayUs, 1000L))
        renders.add(System.nanoTime() - start)
        aheadUs = next
        scheduleAhead()
    }

    // mpv's configure_ass(): its own options reach ASS only as far as the override allows.
    private fun applyLayout() {
        val stage = layout
        if (native == 0L || stage.stageWidth == 0 || width == 0) return
        val sx = width.toDouble() / stage.stageWidth
        val sy = height.toDouble() / stage.stageHeight
        val style = stage.style
        val force = style.override == AssStyle.FORCE
        val useMargins = force || stage.forceMargins
        var fontScale = if (style.override == AssStyle.NONE) 1.0 else stage.scale
        if (force) {
            // Sized to the screen rather than the video, as mpv's sub-scale-with-window does.
            val videoWidth = stage.video.width() * sx
            val videoHeight = stage.video.height() * sy
            if (videoWidth >= 1) fontScale *= height / minOf(height.toDouble(), width / videoWidth * videoHeight)
        }
        val top = (stage.video.top * sy).roundToInt()
        val bottom = ((stage.stageHeight - stage.video.bottom) * sy).roundToInt()
        val left = (stage.video.left * sx).roundToInt()
        val right = ((stage.stageWidth - stage.video.right) * sx).roundToInt()
        val logged = "frame=${width}x$height storage=${stage.videoWidth}x${stage.videoHeight} " +
            "margins(t,b,l,r)=$top,$bottom,$left,$right useMargins=$useMargins"
        if (logged != lastLogged) {
            lastLogged = logged
            com.nuvio.app.core.logging.InAppLogger.info(AiostreamsAss.TAG, logged)
        }
        AssNative.setLayout(
            native, stage.videoWidth, stage.videoHeight, top, bottom, left, right,
            useMargins, fontScale.toFloat(), if (style.override == AssStyle.NONE) 0.0 else 100 - stage.position,
        )
        AssNative.setStyle(
            native, style.override, style.color, style.outlineColor, style.backColor,
            style.outlineSize, style.borderStyle, style.bold, style.shadowSize,
            style.fontFile.takeIf { force },
        )
    }

    private companion object {
        const val TAG = "ass"

        /** A 1080p picture: subtitles drawn larger only cost more to blend. */
        const val MAX_PIXELS = 1920 * 1080
        const val REFRESH_NANOS = 8_000_000L

        /** Lines a track keeps from before the playhead, for one it shows later; signs can stay up a while. */
        const val KEPT_MS = 30_000L

        const val NONE = Long.MIN_VALUE

        /** How far ahead of the frame showing moments are rendered, and how many and how large they may be. */
        const val AHEAD_US = 2_500_000L
        const val AHEAD_MOMENTS = 64
        const val AHEAD_BYTES = 48L shl 20
        const val SMALL_AHEAD_MOMENTS = 32
        const val SMALL_AHEAD_BYTES = 16L shl 20

        /** Misses in a row on frames the extractor never read, after which rendering ahead stops. */
        const val MAX_MISMATCHES = 24

        /** Frames kept from before the one showing, for a short seek back. */
        const val KEPT_FRAMES_US = 5_000_000L
    }
}

private class Line(val startMs: Long, val durationMs: Long, val bytes: ByteArray) {
    val endMs get() = startMs + durationMs
}

private fun styleFonts(header: ByteArray): Set<String> {
    val names = HashSet<String>()
    var styles = false
    var column = 1
    for (raw in String(header, Charsets.UTF_8).lineSequence()) {
        val line = raw.trim()
        when {
            line.startsWith("[") -> styles = line.contains("Styles", ignoreCase = true)
            !styles -> {}
            line.startsWith("Format:") -> column = line.substringAfter(':').split(',').indexOfFirst { it.trim().equals("Fontname", ignoreCase = true) }.coerceAtLeast(0)
            line.startsWith("Style:") -> line.substringAfter(':').split(',').getOrNull(column)?.let(::fontKey)?.takeIf { it.isNotEmpty() }?.let(names::add)
        }
    }
    return names
}

/** Adds the fonts a line's `\fn` tags name; true when one was new. */
private fun overrideFonts(line: ByteArray, names: MutableSet<String>): Boolean {
    var added = false
    var i = 0
    while (i + 3 <= line.size) {
        if (line[i] != BACKSLASH || line[i + 1] != 'f'.code.toByte() || line[i + 2] != 'n'.code.toByte()) {
            i++
            continue
        }
        var end = i + 3
        while (end < line.size && line[end] != BACKSLASH && line[end] != '}'.code.toByte()) end++
        val name = fontKey(String(line, i + 3, end - i - 3, Charsets.UTF_8))
        if (name.isNotEmpty() && names.add(name)) added = true
        i = end
    }
    return added
}

private const val BACKSLASH = '\\'.code.toByte()

/** How long renders took, kept for the last few thousand. */
internal class Timings {
    private val samples = LongArray(4096)
    private var count = 0

    @Synchronized
    fun add(nanos: Long) {
        samples[count % samples.size] = nanos
        count++
    }

    @Synchronized
    fun stats(): JsonObject {
        val kept = samples.copyOf(minOf(count, samples.size)).sorted()
        fun ms(nanos: Long) = nanos / 1e6
        return buildJsonObject {
            put("renders", count)
            if (kept.isNotEmpty()) {
                put("renderMedianMs", ms(kept[kept.size / 2]))
                put("renderP95Ms", ms(kept[(kept.size * 95 / 100).coerceAtMost(kept.size - 1)]))
                put("renderMaxMs", ms(kept.last()))
                put("renderMeanMs", ms(kept.sum() / kept.size))
            }
        }
    }
}
