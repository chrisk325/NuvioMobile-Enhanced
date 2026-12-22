package com.nuvio.app.features.player.dolbyvision

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.NalUnitUtil
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SniffFailure
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.DolbyVisionMatroskaExtractor
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.TsExtractor
import com.nuvio.app.features.player.RewrappableExtractor
import java.io.EOFException

/**
 * Carries out a [DolbyVisionPlan] on what [delegate]'s extractors read from Matroska, MP4 and
 * MPEG-TS files, and lets [p5Session] map Profile 5 to HDR10. [delegate] must be Media3's own
 * factory: other wrappers go around this one.
 */
@OptIn(UnstableApi::class)
internal class DolbyVisionExtractorsFactory(
    private val delegate: ExtractorsFactory,
    private val plan: DolbyVisionPlan,
    private val p5Session: DolbyVisionP5Session?,
) : ExtractorsFactory {
    // For the Matroska extractor this factory makes itself; Media3's defaults.
    private var textTranscoding = true
    private var subtitleParserFactory: SubtitleParser.Factory = DefaultSubtitleParserFactory()

    override fun createExtractors(): Array<Extractor> = wrap(delegate.createExtractors())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        wrap(delegate.createExtractors(uri, responseHeaders))

    @Deprecated("Deprecated in Media3")
    override fun experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled: Boolean): ExtractorsFactory {
        textTranscoding = textTrackTranscodingEnabled
        @Suppress("DEPRECATION")
        delegate.experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled)
        return this
    }

    override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory {
        this.subtitleParserFactory = subtitleParserFactory
        delegate.setSubtitleParserFactory(subtitleParserFactory)
        return this
    }

    override fun experimentalSetCodecsToParseWithinGopSampleDependencies(
        codecsToParseWithinGopSampleDependencies: Int,
    ): ExtractorsFactory {
        delegate.experimentalSetCodecsToParseWithinGopSampleDependencies(codecsToParseWithinGopSampleDependencies)
        return this
    }

    private fun wrap(extractors: Array<Extractor>): Array<Extractor> =
        Array(extractors.size) { index -> wrap(extractors[index]) }

    private fun wrap(extractor: Extractor): Extractor = when (extractor) {
        is MatroskaExtractor -> {
            // Its RPUs can be outside the samples, where only the conversion and the mapping miss them.
            val base = if (plan.convert || p5Session != null) {
                val flags = if (textTranscoding) 0 else MatroskaExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA
                DolbyVisionBlockRpuExtractor(
                    DolbyVisionMatroskaExtractor(subtitleParserFactory, flags),
                    withProfile7 = plan.convert,
                )
            } else {
                extractor
            }
            DolbyVisionExtractor(withP5(base), plan, matroska = true)
        }
        is Mp4Extractor, is FragmentedMp4Extractor, is TsExtractor -> {
            val base = withP5(extractor)
            if (plan.rewritesSamples) DolbyVisionExtractor(base, plan, matroska = false) else base
        }
        else -> extractor
    }

    /** Inside the wrapper that rewrites samples, so it reads each RPU before that one can drop it. */
    private fun withP5(extractor: Extractor): Extractor =
        p5Session?.let { DolbyVisionP5Extractor(extractor, it) } ?: extractor
}

/** Rewrites the format and the samples of its extractor's video tracks as [plan] says. */
@OptIn(UnstableApi::class)
internal class DolbyVisionExtractor(
    private val delegate: Extractor,
    private val plan: DolbyVisionPlan,
    private val matroska: Boolean,
) : RewrappableExtractor {
    private val tracks = ArrayList<DolbyVisionTrackOutput>()

    override val wrappedExtractor: Extractor get() = delegate

    override fun rewrap(inner: Extractor): Extractor = DolbyVisionExtractor(inner, plan, matroska)

    override fun init(output: ExtractorOutput) = delegate.init(
        object : ExtractorOutput by output {
            override fun track(id: Int, type: Int): TrackOutput {
                val track = output.track(id, type)
                if (type != C.TRACK_TYPE_VIDEO) return track
                return DolbyVisionTrackOutput(track, plan, matroska).also(tracks::add)
            }
        },
    )

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun getSniffFailureDetails(): List<SniffFailure> = delegate.sniffFailureDetails

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = delegate.read(input, seekPosition)

    override fun seek(position: Long, timeUs: Long) {
        // A half-read sample is dropped by the seek: so are its bytes held here.
        tracks.forEach(DolbyVisionTrackOutput::onSeek)
        delegate.seek(position, timeUs)
    }

    override fun release() = delegate.release()

    override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation
}

@OptIn(UnstableApi::class)
private class DolbyVisionTrackOutput(
    private val delegate: TrackOutput,
    private val plan: DolbyVisionPlan,
    private val matroska: Boolean,
) : TrackOutput {
    private var track = DolbyVisionTrack()
    private val rewritten = DoviBridge.RewrittenSample()
    private val av1Output by lazy { ReusableOutputStream() }

    /** Whether Profile 5's data goes: only where its base layer turns out to be plain HDR10. */
    private var stripProfile5: Boolean? = null
    private var profile5SamplesChecked = 0
    private var conversionLogged = false

    // The main data since the last committed sample, held back while the track is rewritten.
    private var held = ByteArray(0)
    private var heldLength = 0

    /** Bytes since the last committed sample that went straight on: encryption data, or data before the format. */
    private var forwarded = 0
    private val scratch = ParsableByteArray()

    fun onSeek() {
        heldLength = 0
        forwarded = 0
    }

    override fun durationUs(durationUs: Long) = delegate.durationUs(durationUs)

    override fun format(format: Format) {
        track = DolbyVisionTrack.of(format, plan, matroska)
        if (track.format !== format) {
            Log.i(
                TAG,
                "Track ${format.sampleMimeType} ${format.codecs} plays as ${track.format?.sampleMimeType} " +
                    "${track.format?.codecs} convert=${track.conversionMode} strip=${track.stripRpu}",
            )
        }
        if (heldLength > 0 && !track.rewrites) {
            // What follows goes straight on, so what is held must go first.
            forward(held, heldLength)
            forwarded += heldLength
            heldLength = 0
        }
        delegate.format(track.format ?: format)
    }

    override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
        if (!track.rewrites || sampleDataPart != TrackOutput.SAMPLE_DATA_PART_MAIN) {
            val read = delegate.sampleData(input, length, allowEndOfInput, sampleDataPart)
            if (read > 0) forwarded += read
            return read
        }
        reserve(length)
        val read = input.read(held, heldLength, length)
        if (read == C.RESULT_END_OF_INPUT) {
            if (allowEndOfInput) return C.RESULT_END_OF_INPUT
            throw EOFException()
        }
        heldLength += read
        return read
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        if (!track.rewrites || sampleDataPart != TrackOutput.SAMPLE_DATA_PART_MAIN) {
            forwarded += length
            delegate.sampleData(data, length, sampleDataPart)
            return
        }
        reserve(length)
        data.readBytes(held, heldLength, length)
        heldLength += length
    }

    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
        // [offset] bytes at the end already belong to the next sample.
        val sampleEnd = heldLength - offset
        if (heldLength == 0 || sampleEnd < 0 || cryptoData != null) {
            if (heldLength > 0) forward(held, heldLength)
            heldLength = 0
            forwarded = offset
            delegate.sampleMetadata(timeUs, flags, size, offset, cryptoData)
            return
        }
        val written = rewrite(sampleEnd)
        val sampleSize = if (written > 0) written else sampleEnd
        forward(if (written > 0) output else held, sampleSize)
        delegate.sampleMetadata(timeUs, flags, forwarded + sampleSize, 0, null)
        if (offset > 0) System.arraycopy(held, sampleEnd, held, 0, offset)
        heldLength = offset
        forwarded = 0
    }

    /** Where [rewrite] left the sample. */
    private var output = held

    /** Rewrites the first [length] held bytes. Returns the new size, or 0 to send them as they are. */
    private fun rewrite(length: Int): Int {
        if (track.av1) {
            av1Output.reset()
            val written = Av1Hdr10PlusStripper.stripHdr10PlusObus(held, length, av1Output)
            output = av1Output.array()
            return written.coerceAtLeast(0)
        }
        val stripRpu = track.stripRpu && (track.profile != 5 || stripsProfile5(length))
        val mode = track.conversionMode
        if (!stripRpu && mode == null && !track.stripHdr10Plus) return 0
        var written = process(length, mode, stripRpu)
        if (mode == 2 && plan.preferMode2 && rewritten.convertedRpus < rewritten.rpus) {
            // Some RPUs only convert with mode 1.
            written = process(length, 1, stripRpu)
        }
        if (mode != null && !conversionLogged && rewritten.rpus > 0) {
            conversionLogged = true
            Log.i(TAG, "Converting Profile ${track.profile} mode=$mode: ${rewritten.convertedRpus} of ${rewritten.rpus} RPUs in the first sample")
        }
        output = rewritten.data
        return written
    }

    private fun process(length: Int, mode: Int?, stripRpu: Boolean): Int =
        DoviBridge.processVideoSample(held, length, rewritten, mode, track.profile, stripRpu, track.stripHdr10Plus)

    private fun stripsProfile5(length: Int): Boolean {
        stripProfile5?.let { return it }
        val found = HevcHdr10Sei.isIn(held, length)
        if (found || ++profile5SamplesChecked >= PROFILE_5_SAMPLES) stripProfile5 = found
        return found
    }

    private fun forward(data: ByteArray, length: Int) {
        scratch.reset(data, length)
        delegate.sampleData(scratch, length, TrackOutput.SAMPLE_DATA_PART_MAIN)
    }

    private fun reserve(length: Int) {
        val needed = heldLength + length
        if (held.size >= needed) return
        var size = maxOf(held.size, 256 * 1024)
        while (size < needed) size *= 2
        held = held.copyOf(size)
    }

    private companion object {
        const val TAG = "DolbyVision"

        /** Static HDR10 data is often sent with keyframes only. */
        const val PROFILE_5_SAMPLES = 15
    }
}

private class ReusableOutputStream : java.io.ByteArrayOutputStream(256 * 1024) {
    fun array(): ByteArray = buf
}

/** What [DolbyVisionPlan] means for one video track. */
@OptIn(UnstableApi::class)
internal data class DolbyVisionTrack(
    /** The format to play it with. */
    val format: Format? = null,
    val profile: Int? = null,
    val conversionMode: Int? = null,
    val stripRpu: Boolean = false,
    val stripHdr10Plus: Boolean = false,
    val av1: Boolean = false,
) {
    val rewrites: Boolean get() = conversionMode != null || stripRpu || stripHdr10Plus

    companion object {
        private val CODECS = Regex("^(dvhe|dvh1)\\.(\\d+)\\.(\\d+)", RegexOption.IGNORE_CASE)

        /** HEVC Main 10, level 5.1, for a base layer that doesn't say what it is. */
        private const val HEVC_MAIN10 = "hvc1.2.4.L153.B0"

        private fun baseLayerCodecs(format: Format): String =
            runCatching { NalUnitUtil.getH265BaseLayerCodecsString(format.initializationData) }.getOrNull() ?: HEVC_MAIN10

        fun of(format: Format, plan: DolbyVisionPlan, matroska: Boolean): DolbyVisionTrack {
            val codecs = format.codecs?.trim()?.let(CODECS::find)
            val dolbyVision = format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION && codecs != null
            val profile = codecs?.takeIf { dolbyVision }?.groupValues?.get(2)?.toIntOrNull()
            val hevc = dolbyVision || format.sampleMimeType == MimeTypes.VIDEO_H265
            val av1 = format.sampleMimeType == MimeTypes.VIDEO_AV1 || format.codecs?.startsWith("dav1") == true
            // Re-encodes to SDR can keep the Dolby Vision header of their source without its data.
            // Profile 5 stays: its files often carry wrong colour tags, and it needs its data.
            val stale = matroska && dolbyVision && profile != 5 &&
                format.colorInfo?.colorTransfer == C.COLOR_TRANSFER_SDR
            val baseLayer = dolbyVision && (stale || (plan.baseLayer && (profile != 5 || plan.baseLayerForProfile5)))
            val converts = dolbyVision && !baseLayer && plan.converts(profile)
            val played = when {
                baseLayer -> format.buildUpon()
                    .setSampleMimeType(MimeTypes.VIDEO_H265)
                    .setCodecs(baseLayerCodecs(format))
                    .build()
                converts -> format.buildUpon()
                    .setCodecs("${codecs!!.groupValues[1]}.08.${codecs.groupValues[3]}")
                    .build()
                else -> format
            }
            return DolbyVisionTrack(
                format = played,
                profile = profile,
                conversionMode = if (converts) plan.conversionMode(profile) else null,
                stripRpu = baseLayer && plan.baseLayer,
                stripHdr10Plus = plan.stripHdr10Plus && (hevc || av1),
                av1 = av1,
            )
        }
    }
}

/** Finds static HDR10 metadata in an HEVC sample with Annex-B start codes. */
internal object HevcHdr10Sei {
    private const val NAL_PREFIX_SEI = 39
    private const val SEI_MASTERING_DISPLAY = 137
    private const val SEI_CONTENT_LIGHT_LEVEL = 144

    fun isIn(data: ByteArray, length: Int): Boolean {
        var i = 0
        while (i + 5 < length) {
            // A byte above 1 can't be part of a start code: none starts at i, i+1 or i+2.
            if ((data[i + 2].toInt() and 0xFF) > 1) {
                i += 3
            } else if (data[i].toInt() == 0 && data[i + 1].toInt() == 0 && data[i + 2].toInt() == 1) {
                val payload = data[i + 5].toInt() and 0xFF
                if ((data[i + 3].toInt() shr 1) and 0x3F == NAL_PREFIX_SEI &&
                    (payload == SEI_MASTERING_DISPLAY || payload == SEI_CONTENT_LIGHT_LEVEL)
                ) {
                    return true
                }
                i += 3
            } else {
                i++
            }
        }
        return false
    }
}
