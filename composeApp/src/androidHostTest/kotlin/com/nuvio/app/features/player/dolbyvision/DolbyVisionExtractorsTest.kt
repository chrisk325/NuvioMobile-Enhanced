package com.nuvio.app.features.player.dolbyvision

import android.app.Application
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.DolbyVisionBlockAdditions
import androidx.media3.extractor.mkv.rpuWithStartCode
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs without the native library, so samples go through unchanged unless they are AV1. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DolbyVisionExtractorsTest {
    private class Recorder : TrackOutput {
        val bytes = ByteArrayOutputStream()
        val sizes = mutableListOf<Int>()
        val flags = mutableListOf<Int>()
        var format: Format? = null

        override fun format(format: Format) {
            this.format = format
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int =
            error("not used")

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            val chunk = ByteArray(length)
            data.readBytes(chunk, 0, length)
            bytes.write(chunk, 0, length)
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            sizes += size
            this.flags += flags
        }
    }

    private class FakeExtractor : Extractor, DolbyVisionBlockAdditions {
        override var writesRpus = false
        lateinit var output: ExtractorOutput
        override fun init(output: ExtractorOutput) {
            this.output = output
        }
        override fun sniff(input: ExtractorInput): Boolean = true
        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = Extractor.RESULT_END_OF_INPUT
        override fun seek(position: Long, timeUs: Long) = Unit
        override fun release() = Unit
    }

    private class Output(private val track: TrackOutput) : ExtractorOutput {
        override fun track(id: Int, type: Int): TrackOutput = track
        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) = Unit
    }

    private fun dolbyVision(codecs: String, transfer: Int? = null) = Format.Builder()
        .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
        .setCodecs(codecs)
        .setColorInfo(transfer?.let { ColorInfo.Builder().setColorTransfer(it).build() })
        .build()

    @Test
    fun conversionRelabelsProfile7() {
        val track = DolbyVisionTrack.of(dolbyVision("dvhe.07.06"), DolbyVisionPlan(convert = true), matroska = true)
        assertEquals("dvhe.08.06", track.format?.codecs)
        assertEquals(MimeTypes.VIDEO_DOLBY_VISION, track.format?.sampleMimeType)
        assertEquals(1, track.conversionMode)
        val profile8 = dolbyVision("dvhe.08.06")
        val untouched = DolbyVisionTrack.of(profile8, DolbyVisionPlan(convert = true), matroska = true)
        assertSame(profile8, untouched.format)
        assertFalse(untouched.rewrites)
    }

    @Test
    fun baseLayerKeepsProfile5UnlessEverythingIsStripped() {
        val plan = DolbyVisionPlan(baseLayer = true)
        val profile8 = DolbyVisionTrack.of(dolbyVision("dvh1.08.06"), plan, matroska = false)
        assertEquals(MimeTypes.VIDEO_H265, profile8.format?.sampleMimeType)
        assertTrue(profile8.stripRpu)
        val profile5 = dolbyVision("dvhe.05.06")
        assertSame(profile5, DolbyVisionTrack.of(profile5, plan, matroska = false).format)
        val all = DolbyVisionTrack.of(profile5, plan.copy(baseLayerForProfile5 = true), matroska = false)
        assertEquals(MimeTypes.VIDEO_H265, all.format?.sampleMimeType)
    }

    @Test
    fun staleHeaderInAnSdrMatroskaFileIsIgnored() {
        val format = dolbyVision("dvhe.08.06", C.COLOR_TRANSFER_SDR)
        val track = DolbyVisionTrack.of(format, DolbyVisionPlan(), matroska = true)
        assertEquals(MimeTypes.VIDEO_H265, track.format?.sampleMimeType)
        assertNull(track.conversionMode)
        assertSame(format, DolbyVisionTrack.of(format, DolbyVisionPlan(), matroska = false).format)
    }

    @Test
    fun samplesKeepTheirBytesAndTheNextOnesStart() {
        val recorder = Recorder()
        val inner = FakeExtractor()
        DolbyVisionExtractor(inner, DolbyVisionPlan(convert = true), matroska = false).init(Output(recorder))
        val track = inner.output.track(0, C.TRACK_TYPE_VIDEO)
        track.format(dolbyVision("dvhe.07.06"))
        track.sampleData(ParsableByteArray(byteArrayOf(1, 2, 3, 4, 5)), 5)
        track.sampleMetadata(0L, 0, 3, 2, null)
        track.sampleData(ParsableByteArray(byteArrayOf(6)), 1)
        track.sampleMetadata(1L, 0, 3, 0, null)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), recorder.bytes.toByteArray())
        assertEquals(listOf(3, 3), recorder.sizes)
    }

    @Test
    fun blockRpuJoinsItsSample() {
        val recorder = Recorder()
        val inner = FakeExtractor()
        DolbyVisionBlockRpuExtractor(inner, withProfile7 = true).init(Output(recorder))
        assertTrue(inner.writesRpus)
        val track = inner.output.track(0, C.TRACK_TYPE_VIDEO)
        track.format(dolbyVision("dvhe.07.06"))
        track.sampleData(ParsableByteArray(byteArrayOf(0, 0, 0, 2)), 4, TrackOutput.SAMPLE_DATA_PART_SUPPLEMENTAL)
        track.sampleData(ParsableByteArray(byteArrayOf(1, 2)), 2, TrackOutput.SAMPLE_DATA_PART_MAIN)
        track.sampleData(ParsableByteArray(byteArrayOf(8, 9, 10)), 3, DolbyVisionBlockAdditions.SAMPLE_DATA_PART_RPU)
        track.sampleMetadata(0L, C.BUFFER_FLAG_KEY_FRAME or C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA, 6, 0, null)
        assertArrayEquals(byteArrayOf(1, 2, 8, 9, 10), recorder.bytes.toByteArray())
        assertEquals(listOf(5), recorder.sizes)
        assertEquals(listOf(C.BUFFER_FLAG_KEY_FRAME), recorder.flags)
    }

    @Test
    fun rpuGetsItsHeaderAndEmulationPrevention() {
        assertArrayEquals(byteArrayOf(0, 0, 0, 1, 0x7C, 1, 0x19, 8), rpuWithStartCode(byteArrayOf(0x19, 8)))
        assertArrayEquals(byteArrayOf(0, 0, 0, 1, 0x7C, 1, 0x19), rpuWithStartCode(byteArrayOf(0x7C, 1, 0x19)))
        assertArrayEquals(
            byteArrayOf(0, 0, 0, 1, 0x7C, 1, 0x19, 0, 0, 3, 1, 5),
            rpuWithStartCode(byteArrayOf(0x19, 0, 0, 1, 5)),
        )
    }

    @Test
    fun staticHdr10MetadataIsFound() {
        val sei = byteArrayOf(0, 0, 0, 1, 0x4E, 1, 137.toByte(), 24, 0)
        assertTrue(HevcHdr10Sei.isIn(sei, sei.size))
        val other = byteArrayOf(0, 0, 0, 1, 0x4E, 1, 4, 24, 0)
        assertFalse(HevcHdr10Sei.isIn(other, other.size))
    }
}
