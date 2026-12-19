@file:OptIn(UnstableApi::class)

package com.nuvio.app.features.player

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SharedMemory
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

private const val MB = 1024L * 1024L
private const val READ_AHEAD_BLOCK_BYTES = 16 shl 20

internal fun isProgressivePlaybackSource(
    url: String,
    responseHeaders: Map<String, String>,
    streamType: String?,
): Boolean = Util.inferContentTypeForUriAndMimeType(
    Uri.parse(url),
    playbackMediaItemFromUrl(url, responseHeaders, streamType).localConfiguration?.mimeType,
) == C.CONTENT_TYPE_OTHER

internal fun PlayerSettingsUiState.buildPlaybackLoadControl(localFileSource: Boolean = false): DefaultLoadControl {
    val heapLimitBytes = PlaybackMemoryInfo.javaHeapBufferLimitMb() * MB
    val builder = DefaultLoadControl.Builder()
    when {
        // Downloaded files are read from disk, so a long buffer only wastes memory: keep it small
        // and let the byte cap win over the time thresholds (upstream offline playback fix).
        localFileSource && !customPlaybackBuffersEnabled -> builder
            .setBackBuffer(0, false)
            .setBufferDurationsMs(
                LOCAL_FILE_MIN_BUFFER_MS,
                LOCAL_FILE_MAX_BUFFER_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
            )
            .setTargetBufferBytes(minOf(LOCAL_FILE_TARGET_BUFFER_MB * MB, heapLimitBytes).toInt())
            .setPrioritizeTimeOverSizeThresholds(false)
        customPlaybackBuffersEnabled -> {
            val startMs = playbackStartBufferSeconds * 1000
            val rebufferMs = playbackRebufferSeconds * 1000
            val minMs = maxOf(playbackMinBufferSeconds * 1000, startMs, rebufferMs)
            val maxMs = maxOf(playbackMaxBufferSeconds * 1000, minMs)
            builder
                .setBackBuffer(playbackBackBufferSeconds * 1000, true)
                .setBufferDurationsMs(minMs, maxMs, startMs, rebufferMs)
                .setTargetBufferBytes(minOf(playbackTargetBufferMb * MB, heapLimitBytes).toInt())
        }
        exoNativeMemoryEnabled -> builder
            .setBackBuffer(10_000, true)
            .setBufferDurationsMs(
                120_000,
                600_000,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
            .setTargetBufferBytes(heapLimitBytes.toInt())
        else -> builder
            .setBackBuffer(10_000, true)
            .setBufferDurationsMs(
                DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                50_000,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
    }
    return builder.build()
}

private fun PlayerSettingsUiState.nativeReadAheadBytes(): Long = when {
    !exoNativeMemoryEnabled -> 0L
    customPlaybackBuffersEnabled ->
        playbackTargetBufferMb.coerceAtMost(PlaybackMemoryInfo.safeBufferLimitMb()) * MB
    else -> PlaybackMemoryInfo.safeBufferLimitMb() / 2 * MB
}

/**
 * [bufferedUrls] get the VOD disk cache and native read-ahead. [readAheadOnlyUrls] get only the
 * native read-ahead: a local engine (Usenet) already caches what it downloads and gives each
 * session a new URL, so a disk cache could never be reused, but its own read-ahead is small
 * (a few tens of MB), so without ours the custom buffer above the Java heap cap never fills.
 */
internal fun DataSource.Factory.withPlaybackBuffering(
    context: Context,
    settings: PlayerSettingsUiState,
    bufferedUrls: Set<String>,
    readAheadOnlyUrls: Set<String> = emptySet(),
    diskReadAheadUrl: String? = null,
): DataSource.Factory {
    val readAheadBytes = settings.nativeReadAheadBytes()
    val fullUrls = if (settings.vodDiskCacheEnabled || readAheadBytes > 0L) bufferedUrls else emptySet()
    val readAheadUrls = if (readAheadBytes > 0L) readAheadOnlyUrls - bufferedUrls else emptySet()
    if (fullUrls.isEmpty() && readAheadUrls.isEmpty()) return this
    val plainFactory = this
    val cacheDirectory = context.cacheDir
    fun withReadAhead(upstream: DataSource.Factory): DataSource.Factory =
        if (readAheadBytes <= 0L) {
            upstream
        } else {
            DataSource.Factory {
                NativeReadAheadDataSource(upstream.createDataSource(), readAheadBytes, cacheDirectory)
            }
        }
    // The disk read-ahead writes the cache for this URL, so the player's source for it only reads
    // it (see VodReadAhead); every other URL keeps the plain write-through cache.
    val diskReadAheadRoute = diskReadAheadUrl?.takeIf { it in fullUrls && diskReadAheadEnabled(context, settings) }
    val diskReadAheadFactory: DataSource.Factory? = diskReadAheadRoute?.let {
        val readOnlyCache = CacheDataSource.Factory()
            .setCache(PlaybackDiskCache.get(context, settings))
            .setCacheWriteDataSinkFactory(null)
            .setUpstreamDataSourceFactory(plainFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        withReadAhead(DataSource.Factory { ReadFrontierDataSource(readOnlyCache.createDataSource()) })
    }
    val fullFactory: DataSource.Factory? = if (fullUrls.isEmpty()) {
        null
    } else {
        val cached = if (settings.vodDiskCacheEnabled) {
            CacheDataSource.Factory()
                .setCache(PlaybackDiskCache.get(context, settings))
                .setUpstreamDataSourceFactory(plainFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else {
            plainFactory
        }
        withReadAhead(cached)
    }
    val readAheadFactory: DataSource.Factory? = if (readAheadUrls.isEmpty()) null else withReadAhead(plainFactory)
    return DataSource.Factory {
        SelectiveBufferedDataSource(
            plain = plainFactory.createDataSource(),
            routes = buildList {
                if (diskReadAheadRoute != null && diskReadAheadFactory != null) {
                    add(setOf(diskReadAheadRoute) to diskReadAheadFactory.createDataSource())
                }
                fullFactory?.let { add(fullUrls to it.createDataSource()) }
                readAheadFactory?.let { add(readAheadUrls to it.createDataSource()) }
            },
        )
    }
}

/**
 * Whether the disk read-ahead can run: the disk cache is on and large enough to hold a useful lead
 * once what is kept behind the playhead is set aside.
 */
internal fun diskReadAheadEnabled(context: Context, settings: PlayerSettingsUiState): Boolean =
    settings.vodDiskCacheEnabled && settings.readAheadEnabled &&
        diskReadAheadLeadCapBytes(PlaybackDiskCache.maxBytes(context, settings)) >= VodReadAhead.MIN_LEAD_CAP_BYTES

/** Starts the disk read-ahead for [url]; the caller stops it with [VodReadAhead.stop]. */
internal fun startDiskReadAhead(
    owner: Any,
    context: Context,
    settings: PlayerSettingsUiState,
    upstreamFactory: DataSource.Factory,
    url: String,
) {
    val maxBytes = PlaybackDiskCache.maxBytes(context, settings)
    VodReadAhead.start(
        sessionOwner = owner,
        cache = PlaybackDiskCache.get(context, settings),
        upstreamFactory = upstreamFactory,
        uri = Uri.parse(url),
        key = url,
        leadCapBytes = diskReadAheadLeadCapBytes(maxBytes),
        retainBehindBytes = diskReadAheadRetainBehindBytes(maxBytes),
        workers = settings.readAheadConnections,
        startBufferSeconds = settings.readAheadStartBufferSeconds,
    )
}

// A small cache would otherwise spend half of itself on what is behind the playhead.
private fun diskReadAheadRetainBehindBytes(cacheMaxBytes: Long): Long =
    (cacheMaxBytes / 4L).coerceIn(128L * MB, 1_024L * MB)

// What the read-ahead may hold ahead of the player: the cache, less what is kept behind the
// playhead and a margin for the trim to lag. Beyond that the LRU evictor would drop the oldest
// writes, which are the ones nearest the playhead.
private fun diskReadAheadLeadCapBytes(cacheMaxBytes: Long): Long =
    (cacheMaxBytes - diskReadAheadRetainBehindBytes(cacheMaxBytes) - 64L * MB - 256L * MB)
        .coerceIn(0L, 24_576L * MB)

private object PlaybackDiskCache {
    private var cache: SimpleCache? = null
    private var cacheMaxBytes = 0L

    @Synchronized
    fun get(context: Context, settings: PlayerSettingsUiState): SimpleCache =
        cache ?: run {
            val maxBytes = maxBytes(context, settings)
            SimpleCache(
                directory(context),
                LeastRecentlyUsedCacheEvictor(maxBytes),
                StandaloneDatabaseProvider(context.applicationContext),
            ).also { cacheMaxBytes = maxBytes }
        }.also { cache = it }

    /** The cap of the live cache, or the one it would be created with. */
    @Synchronized
    fun maxBytes(context: Context, settings: PlayerSettingsUiState): Long {
        if (cache != null) return cacheMaxBytes
        return if (settings.vodDiskCacheAutoSize) {
            (directory(context).usableSpace / 5L).coerceIn(256L * MB, 10_240L * MB)
        } else {
            settings.vodDiskCacheSizeMb * MB
        }
    }

    private fun directory(context: Context): File =
        File(context.cacheDir, "vod_playback_cache").apply { mkdirs() }
}

/**
 * Stock [LoadControl] with fewer, longer pauses on a link that cannot keep up. After the first stall
 * in a while, each further stall refills for 10, 20, then 30 seconds before resuming, instead of
 * the stock few seconds that play briefly and stall again. The refill also ends as soon as the
 * delegate stops loading, since the buffer is then as full as its time and memory limits allow.
 */
internal class RebufferEscalationLoadControl(private val delegate: LoadControl) : LoadControl {

    // All of it runs on the playback thread.
    private val rebufferStartsMs = ArrayDeque<Long>()
    private var inRebuffer = false
    private var delegateWantsMore = true

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val stockSays = delegate.shouldStartPlayback(parameters)
        if (!parameters.rebuffering) return stockSays
        val now = SystemClock.elapsedRealtime()
        if (!inRebuffer) {
            inRebuffer = true
            rebufferStartsMs.addLast(now)
        }
        while (rebufferStartsMs.isNotEmpty() && now - rebufferStartsMs.first() > REBUFFER_WINDOW_MS) {
            rebufferStartsMs.removeFirst()
        }
        if (!stockSays) return false
        val requiredUs = when (rebufferStartsMs.size) {
            0, 1 -> return true
            2 -> 10_000_000L
            3 -> 20_000_000L
            else -> 30_000_000L
        }
        return parameters.bufferedDurationUs >= requiredUs || !delegateWantsMore
    }

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        // Playback has resumed since the last stall (stall starts are told apart by this flag).
        if (!parameters.rebuffering) inRebuffer = false
        return delegate.shouldContinueLoading(parameters).also { delegateWantsMore = it }
    }

    override fun onPrepared(playerId: PlayerId) = delegate.onPrepared(playerId)

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = delegate.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onStopped(playerId: PlayerId) {
        delegateWantsMore = true
        delegate.onStopped(playerId)
    }

    override fun onReleased(playerId: PlayerId) = delegate.onReleased(playerId)

    override fun getAllocator(): Allocator = delegate.allocator

    override fun getBackBufferDurationUs(playerId: PlayerId): Long = delegate.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean =
        delegate.retainBackBufferFromKeyframe(playerId)

    override fun shouldContinuePreloading(
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
    ): Boolean = delegate.shouldContinuePreloading(timeline, mediaPeriodId, bufferedDurationUs)

    private companion object {
        // Stalls further apart than this are unrelated, so the next one starts the count again.
        const val REBUFFER_WINDOW_MS = 3L * 60L * 1000L
    }
}

private class SelectiveBufferedDataSource(
    private val plain: DataSource,
    private val routes: List<Pair<Set<String>, DataSource>>,
) : DataSource {
    private var active: DataSource = plain

    override fun addTransferListener(transferListener: TransferListener) {
        plain.addTransferListener(transferListener)
        routes.forEach { (_, source) -> source.addTransferListener(transferListener) }
    }

    override fun open(dataSpec: DataSpec): Long {
        val url = dataSpec.uri.toString()
        active = routes.firstOrNull { (urls, _) -> url in urls }?.second ?: plain
        return active.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        active.read(buffer, offset, length)

    override fun getUri(): Uri? = active.uri

    override fun getResponseHeaders(): Map<String, List<String>> = active.responseHeaders

    override fun close() {
        active.close()
    }
}

private class NativeBlock(val buffer: ByteBuffer, private val onFree: () -> Unit) {
    fun free() = onFree()
}

private fun allocateNativeBlock(directory: File): NativeBlock {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        val memory = SharedMemory.create("nuvio_read_ahead", READ_AHEAD_BLOCK_BYTES)
        val mapped = memory.mapReadWrite()
        return NativeBlock(mapped) {
            SharedMemory.unmap(mapped)
            memory.close()
        }
    }
    val file = File.createTempFile("read_ahead", ".bin", directory)
    val randomAccessFile = RandomAccessFile(file, "rw")
    val mapped = randomAccessFile.channel.map(FileChannel.MapMode.READ_WRITE, 0, READ_AHEAD_BLOCK_BYTES.toLong())
    file.delete()
    return NativeBlock(mapped) { runCatching { randomAccessFile.close() } }
}

private class NativeReadAheadDataSource(
    private val upstream: DataSource,
    private val capacityBytes: Long,
    private val directory: File,
) : DataSource {
    private class Chunk(val block: NativeBlock) {
        var written = 0
        var consumed = 0
    }

    private class Session {
        val lock = Object()
        val chunks = ArrayDeque<Chunk>()
        val freeBlocks = ArrayDeque<NativeBlock>()
        var queuedBytes = 0L
        var ended = false
        var failure: IOException? = null
        var readerDone = false
        var released = false

        @Volatile
        var closed = false

        fun releaseIfIdle() {
            if (!closed || !readerDone || released) return
            released = true
            chunks.forEach { it.block.free() }
            chunks.clear()
            freeBlocks.forEach { it.free() }
            freeBlocks.clear()
            queuedBytes = 0L
        }
    }

    private var session: Session? = null
    private var reader: Thread? = null
    private var openedUri: Uri? = null
    private var openedHeaders: Map<String, List<String>> = emptyMap()

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        session?.let { previous ->
            synchronized(previous.lock) {
                previous.closed = true
                previous.lock.notifyAll()
                previous.releaseIfIdle()
            }
        }
        reader?.let { previousReader ->
            if (previousReader.isAlive) previousReader.join(READER_SHUTDOWN_TIMEOUT_MS)
            if (previousReader.isAlive) {
                throw IOException("Previous read-ahead reader is still shutting down")
            }
        }
        reader = null
        session = null
        val length = upstream.open(dataSpec)
        openedUri = upstream.uri
        openedHeaders = upstream.responseHeaders
        val current = Session()
        session = current
        reader = Thread({ fill(current) }, "nuvio-native-read-ahead").apply {
            isDaemon = true
            start()
        }
        return length
    }

    private fun obtainBlock(current: Session): NativeBlock {
        synchronized(current.lock) { current.freeBlocks.removeLastOrNull() }?.let { return it }
        return try {
            allocateNativeBlock(directory)
        } catch (error: Throwable) {
            throw IOException(error)
        }
    }

    private fun fill(current: Session) {
        val scratch = ByteArray(32 * 1024)
        var tail: Chunk? = null
        try {
            while (!current.closed) {
                synchronized(current.lock) {
                    while (!current.closed && current.queuedBytes >= capacityBytes) current.lock.wait()
                }
                if (current.closed) break
                val read = upstream.read(scratch, 0, scratch.size)
                if (read == C.RESULT_END_OF_INPUT) {
                    synchronized(current.lock) {
                        current.ended = true
                        current.lock.notifyAll()
                    }
                    break
                }
                var offset = 0
                while (offset < read) {
                    var chunk = tail
                    if (chunk == null || chunk.written == READ_AHEAD_BLOCK_BYTES) {
                        val block = obtainBlock(current)
                        val newChunk = Chunk(block)
                        val accepted = synchronized(current.lock) {
                            if (current.closed) {
                                false
                            } else {
                                current.chunks.addLast(newChunk)
                                true
                            }
                        }
                        if (!accepted) {
                            block.free()
                            return
                        }
                        chunk = newChunk
                        tail = newChunk
                    }
                    val target: Chunk = chunk
                    val count = minOf(read - offset, READ_AHEAD_BLOCK_BYTES - target.written)
                    target.block.buffer.duplicate().apply { position(target.written) }.put(scratch, offset, count)
                    synchronized(current.lock) {
                        target.written += count
                        current.queuedBytes += count
                        current.lock.notifyAll()
                    }
                    offset += count
                }
            }
        } catch (_: InterruptedException) {
        } catch (error: Throwable) {
            synchronized(current.lock) {
                if (!current.closed) current.failure = error as? IOException ?: IOException(error)
                current.lock.notifyAll()
            }
        } finally {
            synchronized(current.lock) {
                current.readerDone = true
                current.lock.notifyAll()
                current.releaseIfIdle()
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val current = session ?: return C.RESULT_END_OF_INPUT
        return synchronized(current.lock) {
            var result = Int.MIN_VALUE
            while (result == Int.MIN_VALUE) {
                if (current.closed) throw IOException("Read-ahead source is closed")
                val head = current.chunks.firstOrNull()
                if (head != null && head.consumed < head.written) {
                    val count = minOf(length, head.written - head.consumed)
                    head.block.buffer.duplicate().apply { position(head.consumed) }.get(buffer, offset, count)
                    head.consumed += count
                    current.queuedBytes -= count
                    if (head.consumed == READ_AHEAD_BLOCK_BYTES) {
                        current.chunks.removeFirst()
                        current.freeBlocks.addLast(head.block)
                    }
                    current.lock.notifyAll()
                    result = count
                    continue
                }
                current.failure?.let { throw it }
                if (current.ended || current.readerDone) {
                    result = C.RESULT_END_OF_INPUT
                    continue
                }
                try {
                    current.lock.wait()
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException()
                }
            }
            result
        }
    }

    override fun getUri(): Uri? = openedUri

    override fun getResponseHeaders(): Map<String, List<String>> = openedHeaders

    override fun close() {
        session?.let { current ->
            synchronized(current.lock) {
                current.closed = true
                current.lock.notifyAll()
                current.releaseIfIdle()
            }
        }
        runCatching { upstream.close() }
        reader?.let { if (it.isAlive) it.join(READER_CLOSE_WAIT_MS) }
    }

    private companion object {
        const val READER_SHUTDOWN_TIMEOUT_MS = 5_000L
        const val READER_CLOSE_WAIT_MS = 500L
    }
}

private const val LOCAL_FILE_MIN_BUFFER_MS = 5_000
private const val LOCAL_FILE_MAX_BUFFER_MS = 15_000
private const val LOCAL_FILE_TARGET_BUFFER_MB = 48
