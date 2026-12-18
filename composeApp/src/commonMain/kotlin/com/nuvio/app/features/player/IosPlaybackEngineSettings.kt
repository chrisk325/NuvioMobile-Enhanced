package com.nuvio.app.features.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The internal player the iOS app plays with. Both run under the same Compose player UI, for
 * normal playback and for Live TV. Android does not use this setting.
 */
enum class IosPlaybackEngine(
    val label: String,
) {
    /** libmpv through MPVKit (the default). */
    Mpv("MPVKit"),

    /** AetherEngine: FFmpeg demux, VideoToolbox / AVPlayer output, native HDR, Dolby Vision and Atmos. */
    Aether("AetherEngine"),
}

/** Where the iOS engine choice is kept. iOS installs one at startup; elsewhere there is none. */
interface IosPlaybackEngineStore {
    fun load(): String?
    fun save(value: String)

    /** Whether AetherEngine can run on this device (it needs iOS 17.4). */
    fun isAetherAvailable(): Boolean
}

data class IosPlaybackEngineUiState(
    val engine: IosPlaybackEngine = IosPlaybackEngine.Mpv,
    val aetherAvailable: Boolean = false,
    val supported: Boolean = false,
)

/**
 * Settings for the iOS internal player engine. Kept apart from [PlayerSettingsRepository] so it
 * needs no storage on platforms that never offer the choice.
 */
object IosPlaybackEngineSettings {
    private var store: IosPlaybackEngineStore? = null
    private val _uiState = MutableStateFlow(IosPlaybackEngineUiState())
    val uiState: StateFlow<IosPlaybackEngineUiState> = _uiState.asStateFlow()

    fun installStore(store: IosPlaybackEngineStore) {
        this.store = store
        refresh()
    }

    /** Re-reads the stored choice, for example after the active profile changed. */
    fun refresh() {
        val current = store ?: run {
            _uiState.value = IosPlaybackEngineUiState()
            return
        }
        val stored = current.load()
            ?.let { value -> IosPlaybackEngine.entries.firstOrNull { it.name == value } }
            ?: IosPlaybackEngine.Mpv
        _uiState.value = IosPlaybackEngineUiState(
            engine = stored,
            aetherAvailable = current.isAetherAvailable(),
            supported = true,
        )
    }

    /** The engine the next player should use; falls back to MPV where AetherEngine cannot run. */
    fun effectiveEngine(): IosPlaybackEngine {
        refresh()
        val state = _uiState.value
        return if (state.engine == IosPlaybackEngine.Aether && state.aetherAvailable) {
            IosPlaybackEngine.Aether
        } else {
            IosPlaybackEngine.Mpv
        }
    }

    fun setEngine(engine: IosPlaybackEngine) {
        val current = store ?: return
        current.save(engine.name)
        refresh()
    }
}
