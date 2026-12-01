package com.nuvio.app.features.player.aiostreams

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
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
 * page, which the compositor lays over the video without the app drawing.
 *
 * Two threads share the native handle. The rendering thread owns libass: the
 * file's reader only queues what it finds for it, and it renders the moments of
 * the video frames the extractor has read ([frameTimes]) ahead of the player,
 * into a queue of pictures of masks. The showing thread owns the window: as each
 * video frame comes up it takes that frame's moment, rendered ahead or asked for
 * then, and draws it through GL, by the GPU from the masks or blended on the CPU
 * into one picture, as [setGpu] picks.
 */
internal class AssSurface(context: Context, small: Boolean, font: () -> File) : SurfaceHolder.Callback {
    val view = SurfaceView(context).apply {
        // Marks this as an overlay so the player's liquid-glass frame grabber never samples it.
        tag = com.nuvio.app.features.player.PlayerOverlaySurfaceTag
        setZOrderMediaOverlay(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        holder.addCallback(this@AssSurface)
    }

    /** The video frames read ahead of the player, whose subtitles are rendered before they show. */
    val frameTimes = VideoFrameTimes()

    private val thread = HandlerThread("ass").apply { start() }
    private val worker = Handler(thread.looper)
    private val showThread = HandlerThread("ass-show", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val shower = Handler(showThread.looper)
    private val queued = ConcurrentLinkedQueue<Runnable>()
    private val waiting = AtomicInteger()
    private val stepping = AtomicBoolean(false)
    private val showScheduled = AtomicBoolean(false)
    private val asked = AtomicLong(NONE)
    private val frames = AtomicLong()
    private val late = AtomicLong()
    private val missed = AtomicLong()
    private val skipped = AtomicLong()
    private val renders = Timings()
    private val blends = Timings()
    private val aheadMoments = if (small) SMALL_AHEAD_MOMENTS else AHEAD_MOMENTS
    private val aheadBytes = if (small) SMALL_AHEAD_BYTES else AHEAD_BYTES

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

    @Volatile
    private var native = 0L

    /** Whether a track shows, which the showing thread checks before asking for nothing. */
    @Volatile
    private var showing = false

    // The rendering thread's.
    private val tracks = HashMap<String, Long>()
    private val scripts = HashSet<String>()
    private var shown: String? = null

    /** Each file track's latest lines, which libass gets once the track shows; it holds only the shown one's. */
    private val recent = HashMap<String, ArrayDeque<Line>>()

    /** The file's fonts, those libass has, and the names each track's styles and lines ask for. */
    private var fonts: List<FontFile> = emptyList()
    private val given = HashSet<File>()
    private val wanted = HashMap<String, MutableSet<String>>()
    private var width = 0
    private var height = 0
    private var layout = AssLayout()

    /** What's queued no longer holds: the moment showing is rendered again, and ahead starts over. */
    private var stale = false

    /** The last frame rendered ahead, in the player's time. */
    private var aheadUs = Long.MIN_VALUE
    private var renderedDelayUs = 0L

    // The showing thread's.
    @Volatile
    private var surface: Surface? = null
    private var gpu = true

    /** A new window, which has nothing on it yet. */
    private var mustDraw = false

    /** The moment taken last, and whether what was drawn last showed anything. */
    private var shownMs = NONE
    private var drawnSomething = false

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
            freeTracks()
            AssNative.clearFonts(native)
            recent.clear()
            fonts = emptyList()
            given.clear()
            wanted.clear()
            applyLayout()
            shown = null
            showing = false
            stale = true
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
        if (shown == key) {
            shown = null
            showing = false
        }
        tracks.remove(key)?.let(AssNative::freeTrack)
        scripts -= key
        stale = true
    }

    /** Shows the file's track or the script with `key`, or nothing. */
    fun select(key: String?) = queue {
        if (key != shown) {
            shown?.takeIf { it !in scripts }?.let(tracks::get)?.let(AssNative::flushTrack)
            tracks[key]?.let { track -> recent[key]?.forEach { AssNative.addLine(track, it.bytes, it.startMs, it.durationMs) } }
        }
        shown = key
        showing = key != null
        giveFonts()
        stale = true
    }

    /** Megabytes of drawn subtitles libass keeps, 0 for its own limit. */
    fun setCacheLimit(mb: Int) = queue { AssNative.setCacheLimit(native, mb) }

    /** Whether the GPU draws the subtitles' masks, rather than the CPU blending them into one picture. */
    fun setGpu(on: Boolean) = shower.post {
        if (on == gpu) return@post
        gpu = on
        if (native == 0L) return@post
        AssNative.setGpu(native, on)
        atNanos = 0
        show(force = true)
    }

    /** The subtitles' delay: what shows with a frame is the script `delayUs` before it. */
    fun setDelayUs(delayUs: Long) {
        if (delayUs == this.delayUs) return
        this.delayUs = delayUs
        invalidate()
    }

    /**
     * Shows what shows with the video frame at `frameUs` of the player's time, for the screen to
     * show at `atNanos`. On the playback thread.
     */
    fun render(frameUs: Long, atNanos: Long) {
        this.frameUs = frameUs
        this.atNanos = atNanos
        frames.incrementAndGet()
        frameTimes.trim(frameUs - KEPT_FRAMES_US)
        if (showScheduled.compareAndSet(false, true)) shower.post(showFrame)
        // The frame moved on, which may leave room ahead.
        step(front = false)
    }

    /** Draws the moment showing again, as something other than time changed. */
    fun invalidate() {
        atNanos = 0
        queue { stale = true }
    }

    fun setLayout(layout: AssLayout) = queue {
        this.layout = layout
        applyLayout()
        stale = true
    }

    fun stats() = buildJsonObject {
        put("subtitleFrames", frames.get())
        put("latePosts", late.get())
        put("missedMoments", missed.get())
        put("skippedMoments", skipped.get())
        for ((key, value) in renders.stats()) put(key, value)
        for ((key, value) in blends.stats()) put("blend" + key.replaceFirstChar(Char::uppercase), value)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        // The compositor scales a smaller buffer up for free.
        val scale = sqrt(MAX_PIXELS.toDouble() / (width.toLong() * height)).coerceAtMost(1.0)
        val scaledWidth = (width * scale).roundToInt()
        val scaledHeight = (height * scale).roundToInt()
        val window = holder.surface
        // libass lays out at the buffers' size first, then the window takes them, then what shows is rendered for it.
        worker.post {
            if (native == 0L) return@post
            this.width = scaledWidth
            this.height = scaledHeight
            AssNative.setFrameSize(native, scaledWidth, scaledHeight)
            applyLayout()
            shower.post {
                surface = window
                AssNative.setGpu(native, gpu)
                AssNative.setWindow(native, window, scaledWidth, scaledHeight)
                mustDraw = true
                drawnSomething = false
                queue { stale = true }
            }
        }
    }

    // The surface is gone once this returns, so the window has to be let go of first.
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        val done = CountDownLatch(1)
        shower.post {
            surface = null
            if (native != 0L) AssNative.setWindow(native, null, 0, 0)
            done.countDown()
        }
        done.await(2, TimeUnit.SECONDS)
    }

    fun release() {
        // The showing thread lets go of the window first; libass's then frees the handle, once neither uses it.
        shower.post {
            surface = null
            if (native != 0L) AssNative.setWindow(native, null, 0, 0)
            worker.post {
                showThread.join(RELEASE_WAIT_MS)
                freeTracks()
                if (native != 0L) AssNative.release(native)
                native = 0L
                thread.quitSafely()
            }
            showThread.quitSafely()
        }
    }

    private fun nowMs() = Math.floorDiv(frameUs - delayUs, 1000L)

    private fun queue(opened: Int, change: () -> Unit) = queue { if (opened == file) change() }

    private fun queue(change: Runnable) {
        queued += change
        if (waiting.getAndIncrement() == 0) step(front = false)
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

    /** The rendering thread's: lines of the shown track from `startMs` on came in, so what's queued from then on is stale. */
    private fun linesFrom(startMs: Long) {
        if (startMs <= nowMs()) {
            stale = true
            return
        }
        AssNative.dropFrom(native, startMs)
        if (aheadUs != Long.MIN_VALUE) aheadUs = minOf(aheadUs, startMs * 1000 + delayUs - 1)
    }

    private fun apply() {
        while (true) {
            val change = queued.poll() ?: return
            waiting.decrementAndGet()
            change.run()
        }
    }

    private val stepRunnable = Runnable {
        stepping.set(false)
        step()
    }

    private val askedRunnable = Runnable { step() }

    /** Runs [step] on libass's thread soon, or before its other work when the showing thread waits. */
    private fun step(front: Boolean) {
        if (front) {
            worker.postAtFrontOfQueue(askedRunnable)
        } else if (stepping.compareAndSet(false, true)) {
            worker.post(stepRunnable)
        }
    }

    /**
     * The rendering thread's: applies what changed, renders the moment showing again when something
     * other than time changed it, a moment the showing thread asked for, then the next frame's ahead
     * if the queue has room.
     */
    private fun step() {
        if (native == 0L) return
        apply()
        if (width == 0) return
        val delay = delayUs
        if (delay != renderedDelayUs) {
            // Moments are kept by script time, so those queued still hold; only where ahead starts moves.
            renderedDelayUs = delay
            aheadUs = Long.MIN_VALUE
        }
        val track = shown?.let(tracks::get) ?: 0L
        val nowUs = frameUs
        if (stale) {
            stale = false
            AssNative.dropFrom(native, Long.MIN_VALUE)
            renderMoment(track, nowMs())
            aheadUs = nowUs
            shower.post { show(force = true) }
        }

        val asked = asked.getAndSet(NONE)
        if (asked != NONE) {
            // What was rendered ahead was elsewhere, as after a seek.
            renderMoment(track, asked)
            aheadUs = nowUs
            step(front = false)
            return
        }

        if (track == 0L || surface == null) return
        // Past the window, as after a seek back: start again from the frame showing.
        if (aheadUs > nowUs + AHEAD_US) aheadUs = Long.MIN_VALUE
        if (!AssNative.room(native, aheadMoments, aheadBytes)) return
        val next = frameTimes.after(maxOf(aheadUs, nowUs - 1)) ?: return
        if (next - nowUs > AHEAD_US) return
        renderMoment(track, Math.floorDiv(next - delay, 1000L))
        aheadUs = next
        step(front = false)
    }

    /** The rendering thread's: queues the moment at `timeMs`. */
    private fun renderMoment(track: Long, timeMs: Long) {
        val start = System.nanoTime()
        AssNative.queue(native, track, timeMs)
        renders.add(System.nanoTime() - start)
    }

    private val showFrame = Runnable {
        showScheduled.set(false)
        show(force = false)
    }

    /** The showing thread's: shows the moment of the frame showing, rendered ahead or asked for now. */
    private fun show(force: Boolean) {
        if (native == 0L || surface == null) return
        val ms = nowMs()
        val redraw = force || mustDraw
        if (ms == shownMs && !redraw) return
        // Nothing shows, nor showed: there's nothing to render or clear.
        if (!showing && !drawnSomething && !redraw) return
        var taken = AssNative.take(native, ms, 0)
        if (taken < 0) {
            missed.incrementAndGet()
            asked.set(ms)
            step(front = true)
            taken = AssNative.take(native, ms, ASK_WAIT_MS)
            // Rendered ahead meanwhile, it needn't be again.
            asked.compareAndSet(ms, NONE)
            if (taken < 0) {
                skipped.incrementAndGet()
                return
            }
        }
        shownMs = ms
        // Taking it made room ahead.
        step(front = false)
        if (taken == 0 && !redraw) return
        mustDraw = false
        drawnSomething = showing
        val at = atNanos
        val start = System.nanoTime()
        if (!AssNative.draw(native)) return
        val drawnTo = AssNative.surfaceSize(native)
        if (drawnTo != loggedSurface) {
            loggedSurface = drawnTo
            com.nuvio.app.core.logging.InAppLogger.info(
                AiostreamsAss.TAG,
                "drawing to ${if (drawnTo == 0L) "the window without GL" else "a ${drawnTo ushr 32}x${drawnTo and 0xffffffffL} GL surface"} " +
                    "gpu=$gpu, rendering up to $aheadMoments moments ahead",
            )
        }
        val now = System.nanoTime()
        blends.add(now - start)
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
        const val NONE = Long.MIN_VALUE

        /** A 1080p picture: subtitles drawn larger only cost more to blend. */
        const val MAX_PIXELS = 1920 * 1080
        const val REFRESH_NANOS = 8_000_000L

        /** Lines a track keeps from before the playhead, for one it shows later; signs can stay up a while. */
        const val KEPT_MS = 30_000L

        /** How far ahead of the frame showing moments are rendered, and how many and how large they may be. */
        const val AHEAD_US = 2_500_000L
        const val AHEAD_MOMENTS = 64
        const val AHEAD_BYTES = 48L shl 20
        const val SMALL_AHEAD_MOMENTS = 32
        const val SMALL_AHEAD_BYTES = 16L shl 20

        /** How long the showing thread waits for a moment it asked for. */
        const val ASK_WAIT_MS = 1000

        /** Frames kept from before the one showing, for a short seek back. */
        const val KEPT_FRAMES_US = 5_000_000L
        const val RELEASE_WAIT_MS = 2500L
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
