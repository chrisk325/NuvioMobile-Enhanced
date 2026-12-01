package com.nuvio.app.features.player

import android.net.Uri
import android.os.Process
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.nuvio.tv.libass.AssRender
import com.nuvio.tv.libass.media.AssHandler
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.lang.reflect.Field
import java.util.concurrent.locks.ReentrantLock

/** Which Matroska attachments are fonts libass can use. */
internal object LibassFontFiles {
    private val extensions = setOf("ttf", "otf", "ttc", "otc", "woff", "woff2", "pfb", "pfa")

    /**
     * Any type that names a font (`font/ttf`, `font/collection`, `application/x-truetype-font`,
     * `application/vnd.ms-opentype`, `application/x-font-otf`, ...), or a font's file extension, as
     * muxers also store fonts as `application/octet-stream`.
     */
    fun isFont(name: String?, mime: String?): Boolean {
        val type = mime?.lowercase()
        if (type != null && ("font" in type || "truetype" in type || "opentype" in type || "sfnt" in type)) return true
        val extension = name?.substringAfterLast('.', "")?.lowercase() ?: return false
        return extension in extensions
    }
}

/** `libnuvio_libass_fonts.so`: what nuvio-libass doesn't expose of libass. */
internal object LibassFontsNative {
    val loaded: Boolean = runCatching { System.loadLibrary("nuvio_libass_fonts") }.isSuccess

    /** libass picks its fonts again; under the AssRender's lock. False when it can't. */
    @JvmStatic
    external fun reloadFonts(renderer: Long): Boolean
}

/**
 * Lets libass pick fonts again. libass keeps the face it chose for each font name, so a font added
 * after a line has rendered (fonts read from the end of the file, or reached after the first
 * cluster) would otherwise never replace the fallback it got. Runs under the renderer's lock.
 */
internal object LibassFontReload {
    private class Access(val lock: Field, val nativeRender: Field)

    // nuvio-libass keeps AssRender's libass pointer and lock to itself.
    private val access: Access? by lazy {
        runCatching {
            val render = AssRender::class.java
            Access(
                render.getDeclaredField("lock").apply { isAccessible = true },
                render.getDeclaredField("nativeRender").apply { isAccessible = true },
            )
        }.onFailure { Log.w(TAG, "nuvio-libass's AssRender has changed", it) }.getOrNull()
    }

    fun reload(assHandler: AssHandler) {
        if (!LibassFontsNative.loaded) return
        val render = assHandler.render ?: return
        val access = access ?: return
        val lock = access.lock.get(render) as? ReentrantLock ?: return
        lock.lock()
        try {
            if (render.released) return
            val nativeRender = access.nativeRender.getLong(render)
            if (nativeRender != 0L) LibassFontsNative.reloadFonts(nativeRender)
        } catch (e: Exception) {
            Log.w(TAG, "couldn't reload the fonts", e)
        } finally {
            lock.unlock()
        }
    }

    private const val TAG = "LibassFontReload"
}

/**
 * The fonts a Matroska file attaches where the extractor doesn't reach them in order: after the
 * Clusters, as `mkvpropedit` appends them, which only the SeekHead points to. They're read on a
 * connection of their own, so the picture doesn't wait behind them, and handed to libass, which
 * then picks its fonts again. A large set waits for playback to start, so it doesn't take the link
 * from the first frames.
 *
 * One per player: [reset] at each new media item, as the AssHandler clears its fonts then.
 */
@OptIn(UnstableApi::class)
internal class LibassFontSession(
    private val assHandler: AssHandler,
    private val dataSourceFactory: DataSource.Factory,
) {
    @Volatile
    var firstFrameShown = false

    @Volatile
    private var generation = 0

    private val claimed = HashSet<String>()

    /** A new media item: loads in flight stop, and its files' fonts may be read again. */
    @Synchronized
    fun reset() {
        generation++
        claimed.clear()
        firstFrameShown = false
    }

    /** The player is gone: loads in flight stop. */
    @Synchronized
    fun close() {
        generation++
    }

    /**
     * Reads the Attachments element at `position` of `uri`, unless this media item's fonts from
     * there are read already (an extractor made again after a load error asks again).
     */
    fun fetch(uri: Uri, position: Long) {
        val started: Int
        synchronized(this) {
            if (!claimed.add("$uri@$position")) return
            started = generation
        }
        Thread({ load(uri, position, started) }, TAG).apply { isDaemon = true }.start()
    }

    private fun current(started: Int) = generation == started

    private fun load(uri: Uri, position: Long, started: Int) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        try {
            val content = read(uri, position, HEADER_BYTES) { input ->
                if (input.id() != ID_ATTACHMENTS) return@read null
                val size = input.size()
                input.at until input.at + size
            } ?: run {
                Log.w(TAG, "no Attachments element at $position")
                return
            }
            val bytes = content.last + 1 - content.first
            // No connection stays open meanwhile, which the server would fill.
            while (bytes > SMALL_FONTS_BYTES && !firstFrameShown) {
                if (!current(started)) return
                Thread.sleep(WAIT_MS)
            }
            if (!current(started)) return
            var added = 0
            read(uri, content.first, bytes) { input ->
                while (input.at <= content.last && current(started)) {
                    val id = input.id()
                    val size = input.size()
                    if (id == ID_ATTACHED_FILE) {
                        if (attachedFile(input, input.at + size, started)) added++
                    } else {
                        input.skip(size)
                    }
                }
            }
            if (added == 0 || !current(started)) return
            LibassFontReload.reload(assHandler)
            Log.i(TAG, "added $added fonts from the end of the file ($bytes bytes)")
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: Exception) {
            if (current(started)) Log.w(TAG, "couldn't read the attached fonts", e)
        }
    }

    /** Hands the attachment to libass if it's a font; true when it was. */
    private fun attachedFile(input: Input, end: Long, started: Int): Boolean {
        var name: String? = null
        var mime: String? = null
        var data: ByteArray? = null
        while (input.at < end) {
            val id = input.id()
            val size = input.size()
            when (id) {
                ID_FILE_NAME -> name = input.text(size)
                ID_FILE_MIME_TYPE -> mime = input.text(size)
                // Read only once it's known to be a font; the name and type come first.
                ID_FILE_DATA -> if (data == null && size <= MAX_FONT_BYTES && LibassFontFiles.isFont(name, mime)) {
                    data = input.bytes(size)
                } else {
                    input.skip(size)
                }
                else -> input.skip(size)
            }
        }
        val font = data ?: return false
        if (!current(started)) return false
        assHandler.addFont(name ?: "attachment", font)
        return true
    }

    private fun <T> read(uri: Uri, position: Long, length: Long, block: (Input) -> T): T {
        val source = dataSourceFactory.createDataSource()
        try {
            source.open(DataSpec.Builder().setUri(uri).setPosition(position).setLength(length).build())
            return block(Input(source, position))
        } finally {
            runCatching { source.close() }
        }
    }

    /** EBML read in order off the connection. */
    private class Input(private val source: DataSource, var at: Long) {
        private val buffer = ByteArray(64 * 1024)
        private var filled = 0
        private var next = 0

        fun id(): Int = vint(keepMarker = true).let { if (it > Int.MAX_VALUE) -1 else it.toInt() }

        fun size(): Long = vint(keepMarker = false).also {
            if (it == UNKNOWN_SIZE) throw IOException("an attachment of unknown size")
        }

        fun text(size: Long) = String(bytes(size), Charsets.UTF_8).trimEnd('\u0000')

        fun bytes(size: Long): ByteArray {
            if (size > MAX_FONT_BYTES) throw IOException("an attachment too large to hold: $size bytes")
            val out = ByteArray(size.toInt())
            var copied = 0
            while (copied < out.size) {
                if (next == filled) fill()
                val n = minOf(out.size - copied, filled - next)
                System.arraycopy(buffer, next, out, copied, n)
                copied += n
                next += n
                at += n
            }
            return out
        }

        fun skip(size: Long) {
            var left = size
            while (left > 0) {
                if (next == filled) fill()
                val n = minOf(left, (filled - next).toLong()).toInt()
                next += n
                at += n
                left -= n
            }
        }

        private fun byte(): Int {
            if (next == filled) fill()
            at++
            return buffer[next++].toInt() and 0xFF
        }

        private fun vint(keepMarker: Boolean): Long {
            val first = byte()
            val length = Integer.numberOfLeadingZeros(first) - 23
            if (length !in 1..8) throw IOException("not a Matroska number")
            var value = (if (keepMarker) first else first and (0xFF ushr length)).toLong()
            repeat(length - 1) { value = (value shl 8) or byte().toLong() }
            if (!keepMarker && value == (1L shl (7 * length)) - 1) return UNKNOWN_SIZE
            return value
        }

        private fun fill() {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val n = source.read(buffer, 0, buffer.size)
            if (n == C.RESULT_END_OF_INPUT) throw EOFException()
            filled = n
            next = 0
        }
    }

    companion object {
        private const val TAG = "LibassAttachedFonts"

        const val ID_ATTACHMENTS = 0x1941A469
        private const val ID_ATTACHED_FILE = 0x61A7
        private const val ID_FILE_NAME = 0x466E
        private const val ID_FILE_MIME_TYPE = 0x4660
        private const val ID_FILE_DATA = 0x465C

        /** An element's id and size. */
        private const val HEADER_BYTES = 12L
        private const val UNKNOWN_SIZE = -1L

        /** Fonts read at once; a larger set waits for the first frame. */
        private const val SMALL_FONTS_BYTES = 8L shl 20
        private const val MAX_FONT_BYTES = 64L shl 20
        private const val WAIT_MS = 250L
    }
}
