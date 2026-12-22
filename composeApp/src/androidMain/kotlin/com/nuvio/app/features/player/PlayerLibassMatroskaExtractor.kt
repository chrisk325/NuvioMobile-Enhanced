package com.nuvio.app.features.player

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.mkv.DolbyVisionBlockAdditions
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mkv.writeDolbyVisionRpu
import androidx.media3.extractor.text.SubtitleParser
import com.nuvio.tv.libass.media.AssHandler
import com.nuvio.tv.libass.media.extractor.AssMatroskaExtractor
import java.lang.reflect.Field

/**
 * nuvio-libass's ASS-aware Matroska extractor, with the fonts a file attaches found wherever they
 * are:
 *  - any attachment that is a font by its type or its file's extension (muxers also store fonts
 *    as `application/octet-stream`), not only the types nuvio-libass lists;
 *  - Attachments after the Clusters, which the extractor only reaches once playback gets there,
 *    are read on a connection of their own through [fontSession], as soon as the first Cluster
 *    shows where they are;
 *  - fonts that still arrive after the first Cluster make libass pick its fonts again.
 */
@OptIn(UnstableApi::class)
internal class NuvioAssMatroskaExtractor(
    subtitleParserFactory: SubtitleParser.Factory,
    private val assHandler: AssHandler,
    /** The stream, for reading attachments the extractor doesn't reach in order; null when unknown. */
    private val uri: Uri? = null,
    private val fontSession: LibassFontSession? = null,
) : AssMatroskaExtractor(subtitleParserFactory, assHandler), DolbyVisionBlockAdditions {

    override var writesRpus = false

    private var attachmentName: String? = null
    private var attachmentMime: String? = null
    private var fontBytes = 0L
    private var fontCount = 0
    private var skippedFonts = 0

    /** Where the SeekHead says the Attachments element is, or -1. */
    private var attachmentsPosition = -1L

    /** Where the first Cluster's content starts, once reached, or -1. */
    private var firstClusterPosition = -1L

    /** The attachments after the Clusters are the font session's to read, so reading them here would add them twice. */
    private var attachmentsFetched = false

    /** Fonts went to libass after the first Cluster, so libass has to pick its fonts again. */
    private var lateFontsAdded = false

    /** The file has an ASS track; its fonts are wanted. */
    private var hasAssTrack = false

    override fun startMasterElement(id: Int, contentPosition: Long, contentSize: Long) {
        when (id) {
            ID_ATTACHED_FILE -> {
                attachmentName = null
                attachmentMime = null
            }
            ID_CLUSTER -> if (firstClusterPosition < 0) {
                firstClusterPosition = contentPosition
                maybeFetchAttachments()
            }
        }
        super.startMasterElement(id, contentPosition, contentSize)
    }

    override fun endMasterElement(id: Int) {
        when (id) {
            ID_SEEK -> seekEntry()
            ID_TRACK_ENTRY -> if (!hasAssTrack) {
                val codec = runCatching { getCurrentTrack(id).codecId }.getOrNull()
                if (codec == CODEC_ASS || codec == CODEC_SSA) {
                    hasAssTrack = true
                    Log.i(TAG, "ASS/SSA track found; libass renders it (fonts wanted: $hasAssTrack)")
                }
            }
            ID_ATTACHMENTS -> {
                Log.i(TAG, "attachments read: $fontCount fonts ($fontBytes bytes) to libass, $skippedFonts skipped")
                if (lateFontsAdded) {
                    lateFontsAdded = false
                    LibassFontReload.reload(assHandler)
                }
            }
        }
        super.endMasterElement(id)
    }

    override fun stringElement(id: Int, value: String) {
        when (id) {
            ID_FILE_NAME -> attachmentName = value
            ID_FILE_MIME_TYPE -> attachmentMime = value
        }
        super.stringElement(id, value)
    }

    override fun binaryElement(id: Int, contentSize: Int, input: ExtractorInput) {
        if (id != ID_FILE_DATA) {
            super.binaryElement(id, contentSize, input)
            return
        }
        val name = attachmentName
        val mime = attachmentMime
        val known = !attachmentsFetched && LibassFontFiles.isFont(name, mime)
        val fits = contentSize in 1..MAX_FONT_BYTES && fontBytes + contentSize <= MAX_TOTAL_FONT_BYTES
        // A font stored under a generic type and a name with no font extension is told by its bytes.
        val maybe = !attachmentsFetched && !known && fits && LibassFontFiles.mayBeFont(name, mime) &&
            peekLooksLikeFont(input, contentSize)
        if ((known || maybe) && fits) {
            val data = ByteArray(contentSize)
            input.readFully(data, 0, contentSize)
            fontBytes += contentSize
            fontCount++
            assHandler.addFont(name ?: "attachment", data)
            Log.i(TAG, "embedded font added to libass: $name [$mime] ($contentSize bytes)")
            if (firstClusterPosition >= 0) lateFontsAdded = true
        } else {
            if (known) {
                skippedFonts++
                Log.w(TAG, "font $name skipped: $contentSize bytes (fonts so far: $fontBytes bytes)")
            } else if (!attachmentsFetched) {
                Log.d(TAG, "attachment $name [$mime] is not a font")
            }
            input.skipFully(contentSize)
        }
    }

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

    /** Whether the attachment at the read position starts as a font file; reads nothing. */
    private fun peekLooksLikeFont(input: ExtractorInput, contentSize: Int): Boolean {
        val head = ByteArray(minOf(contentSize, FONT_SNIFF_BYTES))
        return try {
            input.peekFully(head, 0, head.size)
            LibassFontFiles.looksLikeFont(head)
        } finally {
            input.resetPeekPosition()
        }
    }

    /** Media3 has just read a SeekHead entry: the absolute position of a level 1 element. */
    private fun seekEntry() {
        val fields = seekFields ?: return
        val id = runCatching { fields.first.getInt(this) }.getOrNull() ?: return
        if (id != ID_ATTACHMENTS) return
        val position = runCatching { fields.second.getLong(this) }.getOrNull() ?: return
        if (position < 0) return
        attachmentsPosition = position
        // A SeekHead read after the first Cluster, as one at the end of the file is.
        if (firstClusterPosition >= 0) maybeFetchAttachments()
    }

    /**
     * Attachments after the first Cluster are only reached once playback gets there, so libass
     * would draw the whole file in fallback fonts: they're read on a connection of their own.
     */
    private fun maybeFetchAttachments() {
        if (attachmentsFetched || attachmentsPosition < 0 || firstClusterPosition < 0) return
        if (attachmentsPosition < firstClusterPosition || !hasAssTrack) return
        val session = fontSession ?: return
        val streamUri = uri
        if (streamUri == null) {
            // The extractor was created without the stream's URI, so the font session has nothing
            // to connect to: the file's embedded fonts never reach libass and it draws everything
            // in the fontconfig fallback (Roboto/sans-serif) even though the styles are applied.
            Log.w(
                TAG,
                "font attachments sit after the first cluster and no stream URI is known; " +
                    "embedded fonts are not loaded and libass falls back to system fonts",
            )
            attachmentsFetched = true
            return
        }
        attachmentsFetched = true
        session.fetch(streamUri, attachmentsPosition)
    }

    private companion object {
        const val TAG = "NuvioAssMatroska"

        const val ID_SEEK = 0x4DBB
        const val ID_TRACK_ENTRY = 0xAE
        const val ID_CLUSTER = 0x1F43B675
        const val ID_ATTACHMENTS = 0x1941A469
        const val ID_ATTACHED_FILE = 0x61A7
        const val ID_FILE_NAME = 0x466E
        const val ID_FILE_MIME_TYPE = 0x4660
        const val ID_FILE_DATA = 0x465C

        const val CODEC_ASS = "S_TEXT/ASS"
        const val CODEC_SSA = "S_TEXT/SSA"

        /**
         * Limits for fonts read in order. nuvio-libass's own (16 MB a font, 32 MB in all) dropped
         * every font past the first 32 MB of a typeset release, which drew those lines unstyled.
         */
        const val MAX_FONT_BYTES = LibassFontFiles.MAX_FONT_BYTES
        const val MAX_TOTAL_FONT_BYTES = LibassFontFiles.MAX_TOTAL_FONT_BYTES

        /** Enough of an attachment to tell a font by its signature. */
        const val FONT_SNIFF_BYTES = 16

        /** Media3 keeps the SeekHead entry it reads to itself; null if it has changed. */
        val seekFields: Pair<Field, Field>? by lazy {
            runCatching {
                val extractor = MatroskaExtractor::class.java
                extractor.getDeclaredField("seekEntryId").apply { isAccessible = true } to
                    extractor.getDeclaredField("seekEntryPosition").apply { isAccessible = true }
            }.onFailure { Log.w(TAG, "Media3's MatroskaExtractor has changed", it) }.getOrNull()
        }
    }
}