@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package androidx.media3.extractor.mkv

import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.SubtitleParser

/**
 * A Matroska extractor that can hand on Dolby Vision RPUs stored beside the video blocks, as
 * BlockAdditional data, which Media3's own extractor drops. Profile 7 remuxes store them so.
 */
internal interface DolbyVisionBlockAdditions {
    /**
     * Writes each such RPU to the video track's output, right before the sample it belongs to is
     * committed, as a [SAMPLE_DATA_PART_RPU]. Set only where the output is made for that.
     */
    var writesRpus: Boolean

    companion object {
        /** An RPU NAL unit with its start code. Not a Media3 part: only [writesRpus] outputs know it. */
        const val SAMPLE_DATA_PART_RPU = 0x44564D
    }
}

/** Media3's Matroska extractor with [DolbyVisionBlockAdditions]. */
internal class DolbyVisionMatroskaExtractor(
    subtitleParserFactory: SubtitleParser.Factory,
    flags: Int,
) : MatroskaExtractor(subtitleParserFactory, flags), DolbyVisionBlockAdditions {
    override var writesRpus = false

    override fun handleBlockAdditionalData(
        track: MatroskaExtractor.Track,
        blockAdditionalId: Int,
        input: ExtractorInput,
        contentSize: Int,
    ) {
        if (writesRpus && track.dolbyVisionConfigBytes != null &&
            input.writeDolbyVisionRpu(track.codecId, track.output, contentSize)
        ) {
            return
        }
        super.handleBlockAdditionalData(track, blockAdditionalId, input, contentSize)
    }
}

/**
 * Reads [contentSize] bytes of BlockAdditional data as an RPU and writes it to [output]. False,
 * with nothing read, when it can't be one.
 */
internal fun ExtractorInput.writeDolbyVisionRpu(codecId: String?, output: TrackOutput?, contentSize: Int): Boolean {
    if (codecId != CODEC_ID_HEVC || output == null || contentSize !in 1..MAX_RPU_BYTES) return false
    val data = ByteArray(contentSize)
    readFully(data, 0, contentSize)
    val unit = rpuWithStartCode(data)
    output.sampleData(ParsableByteArray(unit), unit.size, DolbyVisionBlockAdditions.SAMPLE_DATA_PART_RPU)
    return true
}

/** [data], an RPU with or without its NAL header, as a NAL unit after a start code. */
internal fun rpuWithStartCode(data: ByteArray): ByteArray {
    val hasHeader = data.size >= 2 && data[0].toInt() == 0x7C && data[1].toInt() == 0x01
    val payload = if (needsEscaping(data)) escaped(data) else data
    return if (hasHeader) START_CODE + payload else START_CODE + RPU_NAL_HEADER + payload
}

/** Whether [data] has bytes that would read as a start code: it was stored without emulation prevention. */
private fun needsEscaping(data: ByteArray): Boolean = (0..data.size - 3).any { i ->
    data[i].toInt() == 0 && data[i + 1].toInt() == 0 && data[i + 2].toInt() in 0..2
}

private fun escaped(data: ByteArray): ByteArray {
    val out = java.io.ByteArrayOutputStream(data.size + 16)
    var zeros = 0
    for (byte in data) {
        val value = byte.toInt()
        if (zeros >= 2 && value in 0..3) {
            out.write(3)
            zeros = 0
        }
        out.write(value)
        zeros = if (value == 0) zeros + 1 else 0
    }
    return out.toByteArray()
}

private const val CODEC_ID_HEVC = "V_MPEGH/ISO/HEVC"

/** Far above any RPU; a whole enhancement layer frame isn't taken for one. */
private const val MAX_RPU_BYTES = 1 shl 20
private val START_CODE = byteArrayOf(0, 0, 0, 1)
private val RPU_NAL_HEADER = byteArrayOf(0x7C, 0x01)
