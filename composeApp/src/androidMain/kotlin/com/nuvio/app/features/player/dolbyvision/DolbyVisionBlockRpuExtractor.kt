package com.nuvio.app.features.player.dolbyvision

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SniffFailure
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.DolbyVisionBlockAdditions
import com.nuvio.app.features.player.RewrappableExtractor

/**
 * Puts the Dolby Vision RPUs a Matroska file stores beside its video blocks into the video samples
 * themselves, where every other container has them (see [DolbyVisionBlockAdditions]).
 *
 * Wrap it directly around the Matroska extractor, so all other wrappers see one complete sample.
 */
@OptIn(UnstableApi::class)
internal class DolbyVisionBlockRpuExtractor(
    private val delegate: Extractor,
    /** Profile 7 RPUs too. A decoder that gets them unconverted would miss the enhancement layer. */
    private val withProfile7: Boolean,
) : RewrappableExtractor {
    private val tracks = ArrayList<BlockRpuTrackOutput>()

    override val wrappedExtractor: Extractor get() = delegate

    override fun rewrap(inner: Extractor): Extractor = DolbyVisionBlockRpuExtractor(inner, withProfile7)

    override fun init(output: ExtractorOutput) {
        // Whichever extractor ended up in here: libass and libmpv subtitles bring their own.
        (delegate.underlyingImplementation as? DolbyVisionBlockAdditions)?.writesRpus = true
        delegate.init(object : ExtractorOutput by output {
            override fun track(id: Int, type: Int): TrackOutput {
                val track = output.track(id, type)
                if (type != C.TRACK_TYPE_VIDEO) return track
                return BlockRpuTrackOutput(track, withProfile7).also(tracks::add)
            }
        })
    }

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun getSniffFailureDetails(): List<SniffFailure> = delegate.sniffFailureDetails

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = delegate.read(input, seekPosition)

    override fun seek(position: Long, timeUs: Long) {
        tracks.forEach(BlockRpuTrackOutput::onSeek)
        delegate.seek(position, timeUs)
    }

    override fun release() = delegate.release()

    override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation
}

@OptIn(UnstableApi::class)
private class BlockRpuTrackOutput(
    private val delegate: TrackOutput,
    private val withProfile7: Boolean,
) : TrackOutput by delegate {
    private var hevc = false
    private var takesRpus = true

    /** How much larger the sample being written is than the extractor knows. */
    private var grownBy = 0

    fun onSeek() {
        grownBy = 0
    }

    // A default method of the Java interface, which delegation leaves out.
    override fun durationUs(durationUs: Long) = delegate.durationUs(durationUs)

    override fun format(format: Format) {
        hevc = format.sampleMimeType == MimeTypes.VIDEO_H265 || format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION
        takesRpus = withProfile7 || format.codecs?.let(PROFILE_7::containsMatchIn) != true
        delegate.format(format)
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        when {
            sampleDataPart == DolbyVisionBlockAdditions.SAMPLE_DATA_PART_RPU -> if (!takesRpus) {
                data.skipBytes(length)
            } else {
                grownBy += length
                delegate.sampleData(data, length, TrackOutput.SAMPLE_DATA_PART_MAIN)
            }
            // Media3 takes any track with block additions for one with supplemental data, and puts the
            // sample's size before it. HEVC has none, and here the size would be wrong.
            hevc && sampleDataPart == TrackOutput.SAMPLE_DATA_PART_SUPPLEMENTAL -> {
                grownBy -= length
                data.skipBytes(length)
            }
            else -> delegate.sampleData(data, length, sampleDataPart)
        }
    }

    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
        val sampleFlags = if (hevc) flags and C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA.inv() else flags
        delegate.sampleMetadata(timeUs, sampleFlags, size + grownBy, offset, cryptoData)
        grownBy = 0
    }

    private companion object {
        val PROFILE_7 = Regex("^dv(?:he|h1)\\.0?7\\.", RegexOption.IGNORE_CASE)
    }
}
