package com.nuvio.app.features.player.dolbyvision

import android.util.Log

/** The native Dolby Vision bridge (androidApp/src/main/cpp/dovi), which carries libdovi. */
internal object DoviBridge {
    private const val TAG = "DoviBridge"
    private const val LIB_NAME = "dovi_bridge"

    /** The native library is loaded. It can strip metadata even where it has no libdovi. */
    val isAvailable: Boolean by lazy {
        try {
            System.loadLibrary(LIB_NAME)
            Log.i(TAG, "Loaded $LIB_NAME ${nativeGetBridgeVersion()}")
            true
        } catch (error: Throwable) {
            Log.w(TAG, "Couldn't load $LIB_NAME: ${error.message}")
            false
        }
    }

    /** RPUs can be converted: the library is loaded and linked against libdovi. */
    val canConvert: Boolean by lazy {
        isAvailable && runCatching { nativeIsConversionPathReady() }.getOrDefault(false)
    }

    /** A rewritten sample and how its RPUs fared. Kept by each track, so tracks can't mix them up. */
    class RewrittenSample {
        var data = ByteArray(0)
            internal set
        var rpus = 0
            internal set
        var convertedRpus = 0
            internal set
    }

    /**
     * Rewrites one HEVC sample with Annex-B start codes, which is how Media3's extractors write
     * every container: converts its Dolby Vision RPUs with libdovi's [conversionMode] and drops
     * the enhancement layer ([conversionMode] null: leaves them), or drops both ([stripRpu]), and
     * drops HDR10+ SEI messages ([stripHdr10Plus]).
     *
     * Returns the size of the sample in [out], or 0 when nothing changed.
     */
    fun processVideoSample(
        sample: ByteArray,
        length: Int,
        out: RewrittenSample,
        conversionMode: Int?,
        profile: Int?,
        stripRpu: Boolean,
        stripHdr10Plus: Boolean,
    ): Int {
        out.rpus = 0
        out.convertedRpus = 0
        if (!isAvailable || length <= 0) return 0
        // A converted sample can come out a little larger than the original.
        if (out.data.size < length) out.data = ByteArray(length + length / 4 + 4096)
        repeat(2) {
            val packed = runCatching {
                nativeProcessVideoSample(
                    sample = sample,
                    sampleLen = length,
                    nalFormat = NAL_FORMAT_ANNEX_B,
                    nalLengthFieldLength = 4,
                    outBuffer = out.data,
                    convertDovi = conversionMode != null,
                    doviMode = conversionMode ?: 0,
                    doviProfile = profile ?: -1,
                    stripDoviRpu = stripRpu,
                    stripHdr10Plus = stripHdr10Plus,
                )
            }.onFailure { Log.w(TAG, "Processing a sample failed: ${it.message}") }.getOrDefault(0L)
            val written = packed.toInt()
            if (written >= 0) {
                out.rpus = ((packed ushr 32) and 0xFFFFL).toInt()
                out.convertedRpus = ((packed ushr 48) and 0xFFFFL).toInt()
                return written
            }
            // It didn't fit: the negated result is the size it needs.
            out.data = ByteArray(maxOf(-written, out.data.size * 2))
        }
        return 0
    }

    private const val NAL_FORMAT_ANNEX_B = 0

    @JvmStatic
    private external fun nativeGetBridgeVersion(): String

    @JvmStatic
    private external fun nativeIsConversionPathReady(): Boolean

    @JvmStatic
    private external fun nativeProcessVideoSample(
        sample: ByteArray,
        sampleLen: Int,
        nalFormat: Int,
        nalLengthFieldLength: Int,
        outBuffer: ByteArray,
        convertDovi: Boolean,
        doviMode: Int,
        doviProfile: Int,
        stripDoviRpu: Boolean,
        stripHdr10Plus: Boolean,
    ): Long
}
