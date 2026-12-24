package androidx.media3.extractor.mkv

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.ParserException
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.ExtractorInput
import java.io.ByteArrayOutputStream
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** A MatroskaExtractor that inflates zlib-compressed tracks itself; inflating them twice would fail. */
internal interface InflatesZlibBlocks

/**
 * Inflates the blocks of zlib-compressed tracks before [delegate], a MatroskaExtractor, sees them.
 *
 * mkvmerge compresses text subtitles with zlib by default, and Media3 (1.8.0) only knows header
 * stripping. It fails on a track that declares zlib (`ContentCompAlgo` 0). Zlib is also Matroska's
 * default, so a muxer may leave that element out: Media3 then takes the track as uncompressed, the
 * video plays and the track is listed, but its ASS lines reach libass still compressed and nothing
 * is ever drawn.
 */
@UnstableApi
internal class ZlibBlockInflater(private val delegate: EbmlProcessor) : EbmlProcessor by delegate {
    private val zlibTracks = HashSet<Long>()
    private var entryNumber = -1L
    private var entryZlib = false

    /** The algorithm the current ContentCompression names, or null when it hasn't named one. */
    private var algorithm: Long? = null
    private var hasSettings = false

    /** A read error can stop [delegate] part way through a block, which it's then handed again. */
    private var inDelegateBlock = false
    private val header = ByteArray(8)

    /** The extractor seeks: a block it was part way through isn't resumed. */
    fun reset() {
        inDelegateBlock = false
    }

    override fun startMasterElement(id: Int, contentPosition: Long, contentSize: Long) {
        when (id) {
            ID_TRACK_ENTRY -> {
                entryNumber = -1
                entryZlib = false
            }
            ID_CONTENT_COMPRESSION -> {
                algorithm = null
                hasSettings = false
            }
        }
        delegate.startMasterElement(id, contentPosition, contentSize)
    }

    override fun endMasterElement(id: Int) {
        when (id) {
            // With no algorithm named it's zlib, unless there are settings, which zlib doesn't
            // have: those are stripped header bytes, as Media3 takes them.
            ID_CONTENT_COMPRESSION -> if (algorithm == ZLIB || (algorithm == null && !hasSettings)) entryZlib = true
            ID_TRACK_ENTRY -> if (entryZlib && entryNumber >= 0) {
                Log.i(TAG, "track $entryNumber is zlib-compressed; inflating its blocks")
                zlibTracks += entryNumber
            }
        }
        delegate.endMasterElement(id)
    }

    override fun integerElement(id: Int, value: Long) {
        when (id) {
            ID_TRACK_NUMBER -> entryNumber = value
            ID_CONTENT_COMPRESSION_ALGORITHM -> {
                algorithm = value
                // Media3 would end playback on it.
                if (value == ZLIB) return
            }
        }
        delegate.integerElement(id, value)
    }

    override fun binaryElement(id: Int, contentSize: Int, input: ExtractorInput) {
        if (id == ID_CONTENT_COMPRESSION_SETTINGS) {
            hasSettings = true
            if (algorithm == ZLIB) return input.skipFully(contentSize)
        }
        if (id != ID_BLOCK && id != ID_SIMPLE_BLOCK) return delegate.binaryElement(id, contentSize, input)
        if (!inDelegateBlock && zlibTracks.isNotEmpty() && isZlibBlock(input, contentSize)) {
            // Peeked whole, so after a read error the block is read again from its start.
            val block = ByteArray(contentSize)
            try {
                input.peekFully(block, 0, contentSize)
            } finally {
                input.resetPeekPosition()
            }
            input.skipFully(contentSize)
            // A block that doesn't inflate is damaged; only its line or frame is lost.
            val inflated = inflated(block) ?: return
            delegate.binaryElement(
                id,
                inflated.size,
                DefaultExtractorInput(BytesReader(inflated), 0, inflated.size.toLong()),
            )
            return
        }
        inDelegateBlock = true
        delegate.binaryElement(id, contentSize, input)
        inDelegateBlock = false
    }

    private fun isZlibBlock(input: ExtractorInput, contentSize: Int): Boolean {
        if (contentSize < 1) return false
        try {
            input.peekFully(header, 0, 1)
            val length = VarintReader.parseUnsignedVarintLength(header[0].toInt() and 0xFF)
            if (length == C.LENGTH_UNSET || length > contentSize) return false
            input.peekFully(header, 1, length - 1)
            return VarintReader.assembleVarint(header, length, true) in zlibTracks
        } finally {
            input.resetPeekPosition()
        }
    }

    /** The block with its frame inflated: track number, timecode and flags as they are, then the frame. */
    private fun inflated(block: ByteArray): ByteArray? {
        val headerSize = VarintReader.parseUnsignedVarintLength(block[0].toInt() and 0xFF) + 3
        if (block.size < headerSize) return null
        if (block[headerSize - 1].toInt() and LACING_MASK != 0) {
            throw ParserException.createForMalformedContainer("Laced zlib-compressed blocks not supported", null)
        }
        val inflater = Inflater()
        try {
            inflater.setInput(block, headerSize, block.size - headerSize)
            val out = ByteArrayOutputStream(block.size * 4)
            out.write(block, 0, headerSize)
            val chunk = ByteArray(8192)
            while (!inflater.finished()) {
                val count = inflater.inflate(chunk)
                if (count == 0 && !inflater.finished()) {
                    Log.w(TAG, "skipping a truncated zlib block")
                    return null
                }
                if (out.size() + count > MAX_BLOCK_BYTES) {
                    Log.w(TAG, "skipping a zlib block that inflates past $MAX_BLOCK_BYTES bytes")
                    return null
                }
                out.write(chunk, 0, count)
            }
            return out.toByteArray()
        } catch (e: DataFormatException) {
            Log.w(TAG, "skipping a damaged zlib block", e)
            return null
        } finally {
            inflater.end()
        }
    }

    private class BytesReader(private val data: ByteArray) : DataReader {
        private var position = 0

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (position == data.size) return C.RESULT_END_OF_INPUT
            val count = minOf(length, data.size - position)
            System.arraycopy(data, position, buffer, offset, count)
            position += count
            return count
        }
    }

    private companion object {
        const val TAG = "ZlibBlockInflater"

        const val ID_TRACK_ENTRY = 0xAE
        const val ID_TRACK_NUMBER = 0xD7
        const val ID_CONTENT_COMPRESSION = 0x5034
        const val ID_CONTENT_COMPRESSION_ALGORITHM = 0x4254
        const val ID_CONTENT_COMPRESSION_SETTINGS = 0x4255
        const val ID_BLOCK = 0xA1
        const val ID_SIMPLE_BLOCK = 0xA3

        const val ZLIB = 0L
        const val LACING_MASK = 0x06
        const val MAX_BLOCK_BYTES = 64 shl 20
    }
}
