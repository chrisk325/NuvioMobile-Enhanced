package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.NalUnitUtil
import java.util.Locale

private val DV_CODEC_PREFIX = Regex("^(dvhe|dvh1|dvav|dva1|dav1)\\.")

private const val H265_NAL_UNIT_TYPE_SPS = 33

/**
 * Whether ExoPlayer is playing HDR video: the format reaching the decoder when there is one (it is
 * what is actually playing, and can carry colour info the track formats lack), otherwise the
 * selected video track's format.
 */
internal fun isHdrVideoPlayback(decoderInputFormat: Format?, selectedVideoFormat: Format?): Boolean {
    val format = decoderInputFormat ?: selectedVideoFormat ?: return false
    return HdrFormatCache.isHdr(format)
}

/** The snapshot is rebuilt several times a second; only re-inspect a format when it changes. */
private object HdrFormatCache {
    private var lastFormat: Format? = null
    private var lastResult = false

    @Synchronized
    fun isHdr(format: Format): Boolean {
        if (format !== lastFormat) {
            lastFormat = format
            lastResult = format.isHdrVideoFormat()
        }
        return lastResult
    }
}

/** PQ (HDR10/HDR10+), HLG or Dolby Vision video, whose bright output calls for the HDR subtitle style. */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun Format.isHdrVideoFormat(): Boolean {
    val transfer = colorInfo?.colorTransfer?.takeIf { it != Format.NO_VALUE } ?: hevcSpsColorTransfer()
    if (transfer == C.COLOR_TRANSFER_ST2084 || transfer == C.COLOR_TRANSFER_HLG) return true
    if (sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) return true
    return DV_CODEC_PREFIX.containsMatchIn(codecs?.lowercase(Locale.US).orEmpty())
}

/**
 * Transfer characteristics from the HEVC SPS in the initialization data. Matroska files without a
 * Colour element only carry their HDR signalling there, and Dolby Vision streams played on their
 * HDR10 base layer arrive as plain HEVC, so the container gives no colour info for either.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun Format.hevcSpsColorTransfer(): Int? {
    if (sampleMimeType != MimeTypes.VIDEO_H265) return null
    for (data in initializationData) {
        val prefixFlags = BooleanArray(3)
        var start = NalUnitUtil.findNalUnit(data, 0, data.size, prefixFlags)
        while (start < data.size) {
            val next = NalUnitUtil.findNalUnit(data, start + 3, data.size, prefixFlags)
            if (NalUnitUtil.getH265NalUnitType(data, start) == H265_NAL_UNIT_TYPE_SPS) {
                return runCatching {
                    NalUnitUtil.parseH265SpsNalUnit(data, start + 3, next, null).colorTransfer
                }.getOrNull()?.takeIf { it != Format.NO_VALUE }
            }
            start = next
        }
    }
    return null
}
