package com.nuvio.app.features.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** What ExoPlayer does with Dolby Vision streams. libmpv isn't affected. */
@Serializable
enum class DolbyVisionMode {
    /** Picks one of the others by the display and the decoders. */
    Auto,
    /** Plays the HEVC base layer, except for Profile 5, which has none that looks right. */
    Hdr10BaseLayer,
    /** Converts Profile 7 to 8.1 with libdovi. */
    ConvertToDv81,
    /** Drops the Dolby Vision data of every stream. */
    StripAll,
    /** Leaves streams as they are. */
    Off,
}

/** Android's Dolby Vision and HDR10+ options, kept on the device since they depend on its display. */
@Serializable
data class DolbyVisionSettings(
    val mode: DolbyVisionMode = DolbyVisionMode.Auto,
    /** libdovi's conversion mode (0 to 4) to use for everything, or null to pick one by profile. */
    val conversionMode: Int? = null,
    val preserveMapping: Boolean = false,
    val convertProfile5: Boolean = false,
    /** Draws Profile 5 as HDR10 on displays without Dolby Vision. */
    val mapProfile5ToHdr10: Boolean = false,
    val stripHdr10Plus: Boolean = false,
) {
    /** The conversion's own options only count in [DolbyVisionMode.ConvertToDv81]. */
    val convertsManually: Boolean get() = mode == DolbyVisionMode.ConvertToDv81

    fun encode(): String = json.encodeToString(this)

    companion object {
        val CONVERSION_MODES = 0..4

        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        /** [mapDv7ToHevc] is the switch these settings replaced, for who never changed them since. */
        fun decode(value: String?, mapDv7ToHevc: Boolean): DolbyVisionSettings {
            val stored = value?.let { runCatching { json.decodeFromString<DolbyVisionSettings>(it) }.getOrNull() }
                ?: DolbyVisionSettings(mode = if (mapDv7ToHevc) DolbyVisionMode.Hdr10BaseLayer else DolbyVisionMode.Auto)
            return stored.copy(conversionMode = stored.conversionMode?.takeIf { it in CONVERSION_MODES })
        }
    }
}

/** What the player last said about mapping a Profile 5 video to HDR10, for Settings to show. */
internal object DolbyVisionP5Status {
    private val lastNoteState = MutableStateFlow<String?>(null)
    val lastNote: StateFlow<String?> = lastNoteState.asStateFlow()

    fun onNote(text: String) {
        lastNoteState.value = text
    }
}
