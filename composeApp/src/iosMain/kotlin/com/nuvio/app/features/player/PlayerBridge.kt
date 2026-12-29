package com.nuvio.app.features.player

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSData
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIViewController

/**
 * Bridge interface for the internal iOS players (MPVKit and AetherEngine).
 * Swift side implements this and registers a factory at app startup.
 */
interface NuvioPlayerBridge {
    fun createPlayerViewController(): UIViewController
    fun loadFile(url: String)
    fun setDemuxerLavfOptions(options: String)
    /** The next load is a live channel (Live TV). MPV ignores it; AetherEngine enables its live path and DVR. */
    fun setLiveStream(enabled: Boolean)
    /** Raw ClearKey keys (`kid:key` pairs or a bare key, hex) for the next load, or empty. MPV ignores it. */
    fun setClearKeys(keys: String)
    fun loadFileWithAudio(
        videoUrl: String,
        audioUrl: String?,
        headersJson: String?,
        subtitlesJson: String? = null
    )
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun seekBy(offsetMs: Long)
    fun setSystemControlHandler(handler: PlayerSystemControlHandler?)
    fun getKeepsPlaybackInBackground(): Boolean
    fun retry()
    fun isPictureInPictureSupported(): Boolean
    fun startPictureInPicture()
    fun setVideoZoom(scale: Double)
    fun setExperimentalSinglePrimaryPictureInPictureEnabled(enabled: Boolean)
    fun updateNowPlayingMetadata(
        title: String,
        subtitle: String?,
        artworkUrl: String?,
    )
    fun clearNowPlayingInfo()
    fun configureVideoOutput(
        hardwareDecoder: String,
        targetColorspaceHint: Boolean,
        toneMapping: String,
        hdrComputePeak: Boolean,
        targetPrimaries: String,
        targetTransfer: String,
        extendedDynamicRange: Boolean,
        deband: Boolean,
        interpolation: Boolean,
        brightness: Int,
        contrast: Int,
        saturation: Int,
        gamma: Int,
    )
    fun configureAudioOutput(audioOutput: String)
    fun setNightMode(enabled: Boolean, filter: String, label: String)
    fun isNightModeSupported(): Boolean
    fun setPlaybackSpeed(speed: Float)
    fun getVolume(): Float
    fun setVolume(volume: Float)
    fun setMuted(muted: Boolean)
    fun setEmbeddedPreviewMode(enabled: Boolean)
    fun setResizeMode(mode: Int) // 0=Fit, 1=Fill, 2=Zoom
    fun syncVideoSurfaceLayout(width: Double, height: Double)
    fun getAudioTrackCount(): Int
    fun getAudioTrackIndex(at: Int): Int
    fun getAudioTrackId(at: Int): String
    fun getAudioTrackLabel(at: Int): String
    fun getAudioTrackLang(at: Int): String
    fun isAudioTrackSelected(at: Int): Boolean
    fun getSubtitleTrackCount(): Int
    fun getSubtitleTrackIndex(at: Int): Int
    fun getSubtitleTrackId(at: Int): String
    fun getSubtitleTrackLabel(at: Int): String
    fun getSubtitleTrackLang(at: Int): String
    fun isSubtitleTrackSelected(at: Int): Boolean
    fun getSubtitleTrackCodec(at: Int): String
    fun selectAudioTrack(trackId: Int)
    fun applyAudioLanguagePreferences(languages: List<String>)
    fun selectSubtitleTrack(trackId: Int)
    fun setSubtitleUrl(url: String)
    /**
     * Loads the local subtitle file at [path] in place of the external track loaded from
     * [replacedUrl], keeping that track's title and language. Earlier AutoSync copies are dropped.
     */
    fun replaceExternalSubtitle(replacedUrl: String, path: String)
    fun clearExternalSubtitle()
    fun clearExternalSubtitleAndSelect(trackId: Int)
    fun setSubtitleDelayMs(delayMs: Int)
    fun setSubtitleTextHandler(handler: SubtitleTextHandler?)
    fun applySubtitleStyle(
        textColor: String,
        backgroundColor: String,
        outlineColor: String,
        outlineSize: Float,
        bold: Boolean,
        fontSize: Float,
        subPos: Int,
        stripSdh: Boolean,
        styledOverlay: Boolean,
        outlineBlur: Int,
    )
    fun getIsLoading(): Boolean
    /** mpv has not loaded the current file yet. */
    fun getIsOpening(): Boolean
    fun getIsPlaying(): Boolean
    fun getIsEnded(): Boolean
    fun getDurationMs(): Long
    fun getPositionMs(): Long
    fun networkSpeedBytesPerSecond(): Long
    fun getBufferedMs(): Long
    fun getPlaybackSpeed(): Float
    fun getVideoWidth(): Int
    fun getVideoHeight(): Int
    fun getErrorMessage(): String
    fun getMediaInfoJson(): String
    /**
     * Answers with the picture the video shows right now as a JPEG at most [maxWidth] wide, without
     * subtitles or anything drawn over it, or null when the engine cannot read it.
     */
    fun captureVideoFrame(maxWidth: Int, handler: VideoFrameHandler)
    fun setKeyboardShortcutsEnabled(enabled: Boolean)
    fun setKeyboardShortcutHandler(handler: ((String) -> Unit)?)
    fun getProperty(name: String): String
    fun destroy()
}

fun interface VideoFrameHandler {
    fun onFrame(jpeg: NSData?)
}

fun interface SubtitleTextHandler {
    fun onTextChanged(text: String)
}

/**
 * Registry for the player bridge factory.
 * Swift calls [registerFactory] during app startup before Compose is initialized.
 */
object NuvioPlayerBridgeFactory {
    private var factoryRef: NuvioPlayerBridgeCreator? = null

    fun registerFactory(creator: NuvioPlayerBridgeCreator) {
        this.factoryRef = creator
        IosPlaybackEngineSettings.installStore(IosPlaybackEngineUserDefaultsStore(creator))
    }

    /** The bridge for the engine chosen in settings; MPV when AetherEngine cannot be created. */
    fun create(): NuvioPlayerBridge? = create(IosPlaybackEngineSettings.effectiveEngine())

    fun create(engine: IosPlaybackEngine): NuvioPlayerBridge? {
        val creator = factoryRef ?: return null
        if (engine == IosPlaybackEngine.Aether) {
            creator.createAetherBridge()?.let { return it }
        }
        return creator.createBridge()
    }

    val isRegistered: Boolean get() = factoryRef != null

    fun closeParkedPictureInPicture() {
        factoryRef?.closeParkedPictureInPicture()
    }
}

/**
 * Interface for creating bridge instances.
 * Swift implements this to provide the factory.
 */
interface NuvioPlayerBridgeCreator {
    fun createBridge(): NuvioPlayerBridge

    /** An AetherEngine bridge, or null where the engine cannot load (before iOS 17.4). */
    fun createAetherBridge(): NuvioPlayerBridge?

    fun isAetherEngineAvailable(): Boolean

    fun closeParkedPictureInPicture()
}

private class IosPlaybackEngineUserDefaultsStore(
    private val creator: NuvioPlayerBridgeCreator,
) : IosPlaybackEngineStore {
    override fun load(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(KEY))

    override fun save(value: String) {
        NSUserDefaults.standardUserDefaults.setObject(value, forKey = ProfileScopedKey.of(KEY))
    }

    override fun isAetherAvailable(): Boolean = creator.isAetherEngineAvailable()

    private companion object {
        const val KEY = "ios_playback_engine"
    }
}
