package com.nuvio.app.features.player.aiostreams

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.TrackOutput
import java.util.concurrent.ConcurrentSkipListSet

/**
 * The times of the video frames the extractor has read, ahead of the player, so the subtitles can
 * be rendered before their frames show. In the time Media3's frame callbacks give, as the
 * extractor's sample times are.
 */
internal class VideoFrameTimes {
    private val times = ConcurrentSkipListSet<Long>()

    /** The extractor's thread's. */
    private var added = 0

    fun add(timeUs: Long) {
        times.add(timeUs)
        // Nothing trims them while the player doesn't show frames; keep a bound all the same. The
        // set counts itself by walking, so only now and then.
        if (++added % CHECK_EVERY == 0) {
            var over = times.size - MAX_TIMES
            while (over-- > 0) times.pollFirst() ?: break
        }
    }

    /** The first frame after `timeUs`, or null if none is read yet. */
    fun after(timeUs: Long): Long? = times.higher(timeUs)

    fun contains(timeUs: Long) = times.contains(timeUs)

    /** Forgets the frames before `timeUs`. */
    fun trim(timeUs: Long) = times.headSet(timeUs).clear()

    fun clear() = times.clear()

    private companion object {
        /** About 20 minutes of 24 fps video. */
        const val MAX_TIMES = 30_000
        const val CHECK_EVERY = 1024
    }
}

/** Notes the times of the video samples that reach [output]. */
@OptIn(UnstableApi::class)
internal class VideoTimesOutput(
    private val output: ExtractorOutput,
    private val times: VideoFrameTimes,
) : ExtractorOutput by output {
    override fun track(id: Int, type: Int): TrackOutput {
        val track = output.track(id, type)
        if (type != C.TRACK_TYPE_VIDEO) return track
        return object : TrackOutput by track {
            override fun sampleMetadata(
                timeUs: Long,
                flags: Int,
                size: Int,
                offset: Int,
                cryptoData: TrackOutput.CryptoData?,
            ) {
                times.add(timeUs)
                track.sampleMetadata(timeUs, flags, size, offset, cryptoData)
            }
        }
    }
}
