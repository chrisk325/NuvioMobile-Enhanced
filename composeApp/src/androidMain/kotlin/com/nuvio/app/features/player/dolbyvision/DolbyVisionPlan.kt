package com.nuvio.app.features.player.dolbyvision

import android.content.Context
import com.nuvio.app.features.player.DolbyVisionMode
import com.nuvio.app.features.player.DolbyVisionSettings

/** How far a stream had to back off from the chosen handling, after it failed to play that way. */
internal enum class DolbyVisionFallback {
    None,

    /** Convert with libdovi's mode 1 instead of 2. */
    Mode1,

    /** Play the HEVC base layer without its Dolby Vision data. */
    BaseLayer,
}

/** What happens to Dolby Vision and HDR10+ data in one player, from the settings, the display and the decoders. */
internal data class DolbyVisionPlan(
    /** Convert Profile 7 (and Profile 5, with [convertProfile5]) to Profile 8.1. */
    val convert: Boolean = false,
    val convertProfile5: Boolean = false,
    /** libdovi's mode for every stream, or null to pick one by profile. */
    val forcedMode: Int? = null,
    val preserveMapping: Boolean = false,
    /** Profile 7 converts with mode 2, and with mode 1 where that fails; otherwise with mode 1 alone. */
    val preferMode2: Boolean = false,
    /** Play Dolby Vision streams that have an HDR10, HLG or SDR base layer as plain HEVC. */
    val baseLayer: Boolean = false,
    /** Also drop the Dolby Vision data of Profile 5, which has no such base layer. */
    val baseLayerForProfile5: Boolean = false,
    val stripHdr10Plus: Boolean = false,
    /** Look for Dolby Vision decoders that don't list Profile 8. */
    val findHiddenDecoders: Boolean = false,
) {
    val rewritesSamples: Boolean get() = convert || baseLayer || stripHdr10Plus

    /** Mode 1 is still to be tried when this plan's converted stream doesn't play. */
    val canRetryWithMode1: Boolean get() = convert && preferMode2

    fun converts(profile: Int?): Boolean = convert && (profile == 7 || (profile == 5 && convertProfile5))

    /** The bridge's mode for [profile]: libdovi's own, or 5 to keep the mapping. */
    fun conversionMode(profile: Int?): Int = when {
        forcedMode != null -> forcedMode
        profile == 5 -> 3
        preserveMapping -> 5
        preferMode2 -> 2
        else -> 1
    }

    companion object {
        fun create(
            context: Context,
            settings: DolbyVisionSettings,
            liveStream: Boolean,
            fallback: DolbyVisionFallback,
        ): DolbyVisionPlan {
            if (liveStream) return DolbyVisionPlan()
            val decision = if (settings.mode == DolbyVisionMode.Auto) {
                DolbyVisionBaseLayerPolicy.resolve(context, bridgeReady = DoviBridge.canConvert).decision
            } else {
                null
            }
            return create(settings, decision, canConvert = { DoviBridge.canConvert }, fallback)
        }

        /** [autoDecision] is what the device suits best, for [DolbyVisionMode.Auto]. */
        fun create(
            settings: DolbyVisionSettings,
            autoDecision: DolbyVisionBaseLayerPolicy.Decision?,
            canConvert: () -> Boolean,
            fallback: DolbyVisionFallback,
        ): DolbyVisionPlan {
            val mode = if (settings.mode != DolbyVisionMode.Auto) {
                settings.mode
            } else {
                when (autoDecision) {
                    DolbyVisionBaseLayerPolicy.Decision.NATIVE_DV7 -> DolbyVisionMode.Off
                    DolbyVisionBaseLayerPolicy.Decision.CONVERT_TO_DV81 -> DolbyVisionMode.ConvertToDv81
                    else -> DolbyVisionMode.Hdr10BaseLayer
                }
            }
            val base = DolbyVisionPlan(stripHdr10Plus = settings.stripHdr10Plus)
            return when {
                mode == DolbyVisionMode.StripAll -> base.copy(baseLayer = true, baseLayerForProfile5 = true)
                fallback == DolbyVisionFallback.BaseLayer || mode == DolbyVisionMode.Hdr10BaseLayer ->
                    base.copy(baseLayer = true)
                mode == DolbyVisionMode.Off -> base
                // The library is missing: a picture without Dolby Vision beats none.
                !canConvert() -> if (settings.mode == DolbyVisionMode.Auto) base.copy(baseLayer = true) else base
                settings.mode == DolbyVisionMode.Auto -> base.copy(convert = true, findHiddenDecoders = true)
                else -> {
                    val mode1 = fallback == DolbyVisionFallback.Mode1
                    val forced = settings.conversionMode
                    base.copy(
                        convert = true,
                        convertProfile5 = settings.convertProfile5,
                        forcedMode = forced ?: if (mode1) 1 else null,
                        preserveMapping = settings.preserveMapping,
                        preferMode2 = forced == null && !mode1,
                    )
                }
            }
        }
    }
}
