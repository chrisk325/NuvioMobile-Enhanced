package androidx.media3.extractor.mkv

import android.app.Application
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.SubtitleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.DeflaterOutputStream

/** A Matroska file whose ASS track is zlib-compressed, as mkvmerge writes them, through Media3's extractor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ZlibBlockInflaterTest {
    private val line = "0,0,Default,,0,0,0,,Easy as Pirozhki!!"

    /** ContentCompression with no children: zlib, Matroska's default. */
    private val impliedZlib = element(0x5034)
    private val explicitZlib = element(0x5034, element(0x4254, byteArrayOf(0)))

    @Test
    fun `stock Media3 hands on compressed lines when the algorithm is left out`() {
        val samples = extract(MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED, RAW), file(impliedZlib, zlib(line)))
        assertFalse(samples.single().contains(line))
    }

    @Test
    fun `stock Media3 fails when the algorithm is zlib`() {
        assertThrows(ParserException::class.java) {
            extract(MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED, RAW), file(explicitZlib, zlib(line)))
        }
    }

    @Test
    fun `lines are inflated when the algorithm is left out`() {
        assertLine(extract(patched(), file(impliedZlib, zlib(line))))
    }

    @Test
    fun `lines are inflated when the algorithm is zlib`() {
        assertLine(extract(patched(), file(explicitZlib, zlib(line))))
    }

    @Test
    fun `an uncompressed track is left as it is`() {
        assertLine(extract(patched(), file(null, line.toByteArray())))
    }

    @Test
    fun `a damaged line is skipped and the next one is read`() {
        assertLine(extract(patched(), file(impliedZlib, byteArrayOf(1, 2, 3, 4), zlib(line))))
    }

    @Test
    fun `a read error anywhere in the file is resumed`() {
        for (compression in listOf(null, impliedZlib)) {
            val data = file(compression, if (compression == null) line.toByteArray() else zlib(line))
            for (failAt in 1 until data.size) assertLine(extract(patched(), data, failAt))
        }
    }

    private fun assertLine(samples: List<String>) {
        assertEquals(listOf("Dialogue: 0:00:00:00,0:00:02:00,$line"), samples)
    }

    private fun patched() = MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED, RAW).also {
        assertTrue(MatroskaResync.install(it))
    }

    /** Returns the samples the extractor outputs; reading fails once at [failAt], and carries on from there. */
    private fun extract(extractor: Extractor, data: ByteArray, failAt: Int = -1): List<String> {
        val output = RecordingOutput()
        extractor.init(output)
        val reader = Reader(data, failAt)
        var input = DefaultExtractorInput(reader, 0, data.size.toLong())
        val positionHolder = PositionHolder()
        while (true) {
            val result = try {
                extractor.read(input, positionHolder)
            } catch (e: ParserException) {
                throw e
            } catch (_: IOException) {
                // As ProgressiveMediaPeriod does: a new connection from where the extractor got to.
                reader.position = input.position.toInt()
                input = DefaultExtractorInput(reader, input.position, data.size.toLong())
                continue
            }
            if (result == Extractor.RESULT_END_OF_INPUT) return output.samples
            check(result == Extractor.RESULT_CONTINUE) { "unexpected result $result" }
        }
    }

    /** One ASS track, and a BlockGroup of two seconds for each of [frames]. */
    private fun file(compression: ByteArray?, vararg frames: ByteArray): ByteArray {
        val encodings = compression?.let { arrayOf(element(0x6D80, element(0x6240, it))) }.orEmpty()
        val track = element(
            0xAE,
            element(0xD7, byteArrayOf(3)),
            element(0x83, byteArrayOf(0x11)),
            element(0x86, "S_TEXT/ASS".toByteArray()),
            element(0x63A2, "[Script Info]".toByteArray()),
            *encodings,
        )
        val groups = frames.map { frame ->
            element(
                0xA0,
                element(0xA1, byteArrayOf(0x83.toByte(), 0, 0, 0) + frame),
                element(0x9B, byteArrayOf(0x07, 0xD0.toByte())),
            )
        }
        return element(0x1A45DFA3, element(0x4282, "matroska".toByteArray())) + element(
            0x18538067,
            element(0x1549A966, element(0x2AD7B1, byteArrayOf(0x0F, 0x42, 0x40))),
            element(0x1654AE6B, track),
            element(0x1F43B675, element(0xE7, byteArrayOf(0)), *groups.toTypedArray()),
        )
    }

    /** An element with a two-byte size. */
    private fun element(id: Int, vararg children: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (shift in 24 downTo 0 step 8) if (id ushr shift != 0) out.write(id ushr shift)
        val size = children.sumOf { it.size }
        check(size < 0x3FFF)
        out.write(0x40 or (size shr 8))
        out.write(size)
        children.forEach(out::write)
        return out.toByteArray()
    }

    private fun zlib(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        DeflaterOutputStream(out).use { it.write(text.toByteArray()) }
        return out.toByteArray()
    }

    private class Reader(private val data: ByteArray, private var failAt: Int) : DataReader {
        var position = 0

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position == failAt) {
                failAt = -1
                throw IOException("connection lost")
            }
            if (position >= data.size) return C.RESULT_END_OF_INPUT
            val end = if (failAt > position) failAt else data.size
            val count = minOf(length, end - position)
            System.arraycopy(data, position, buffer, offset, count)
            position += count
            return count
        }
    }

    private class RecordingOutput : ExtractorOutput {
        val samples = mutableListOf<String>()

        override fun track(id: Int, type: Int): TrackOutput = object : TrackOutput {
            private val pending = ByteArrayOutputStream()

            override fun format(format: Format) = Unit

            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
                val scratch = ByteArray(length)
                return input.read(scratch, 0, length).also { if (it > 0) pending.write(scratch, 0, it) }
            }

            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
                val scratch = ByteArray(length)
                data.readBytes(scratch, 0, length)
                pending.write(scratch)
            }

            override fun sampleMetadata(
                timeUs: Long,
                flags: Int,
                size: Int,
                offset: Int,
                cryptoData: TrackOutput.CryptoData?,
            ) {
                samples += pending.toString("UTF-8")
                pending.reset()
            }
        }

        override fun endTracks() = Unit

        override fun seekMap(seekMap: SeekMap) = Unit
    }

    private companion object {
        const val RAW = MatroskaExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA
    }
}
