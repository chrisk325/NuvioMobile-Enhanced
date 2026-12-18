import UIKit

// The contract between the app and NuvioAetherKit.framework, which hosts AetherEngine.
//
// This file is compiled into BOTH targets. The framework is not linked by the app: it needs iOS 17.4
// and AetherEngine's FFmpeg must not bind to MPVKit's static FFmpeg in the executable, so the app loads
// it at runtime (see AetherEngineLoader) and reaches it only through this Objective-C protocol. Both
// copies carry the same runtime name, which the Objective-C runtime treats as one protocol.
//
// Only Objective-C types cross it: strings, numbers, arrays and dictionaries, blocks and UIView.
// Every member may be called from any thread; the framework runs the engine on the main thread.

/// The class name the app looks up once the framework is loaded.
let nuvioAetherPlayerControllerClassName = "NuvioAetherPlayerController"

/// Keys of the `options` dictionary passed to `load(url:options:)`.
enum NuvioAetherLoadOption {
    /// `[String: String]` HTTP headers sent with every request for the source and its segments.
    static let headers = "headers"
    /// `Double` seconds to start at.
    static let startSeconds = "startSeconds"
    /// `Bool` live channel (Live TV): live path, DVR timeshift, live recovery.
    static let isLive = "isLive"
    /// `Bool` start playing when the load finishes.
    static let autoplay = "autoplay"
    /// `[[String: Any]]` external subtitles: `url`, `name`, `language`, `headers`.
    static let subtitles = "subtitles"
    /// `[String]` preferred audio languages, first match wins.
    static let preferredAudioLanguages = "preferredAudioLanguages"
    /// `String` ClearKey keys as `kid:key,kid:key` (hex), or a bare 32-digit key.
    static let clearKeys = "clearKeys"
    /// `Bool` decode in software instead of VideoToolbox / AVPlayer.
    static let softwareDecode = "softwareDecode"
    /// `Double` display peak in nits to tone map HDR10 down to, 0 for off.
    static let toneMapPeakNits = "toneMapPeakNits"
    /// `Bool` deinterlace with bwdif's decomb (only woven frames are deinterlaced).
    static let deinterlaceDecomb = "deinterlaceDecomb"
    /// `Bool` upscale low-resolution SDR video to the display.
    static let upscaleLowResolution = "upscaleLowResolution"
    /// `Bool` send multichannel audio as lossless FLAC / PCM instead of E-AC-3.
    static let losslessAudioBridge = "losslessAudioBridge"
    /// `Bool` night mode (dynamic range compression) from the start.
    static let nightMode = "nightMode"
    /// `Double` audio delay in seconds from the start.
    static let audioDelaySeconds = "audioDelaySeconds"
}

/// What the framework's player controller offers the app.
@objc(NuvioAetherPlayerControlling)
protocol NuvioAetherPlayerControlling: NSObjectProtocol {
    /// The video surface, with picture subtitles (PGS, DVB, DVD, teletext pages) drawn into it.
    var playerView: UIView { get }

    /// Text subtitles that are due now, as ASS-tagged events separated by "\n" (empty when none).
    /// Called on the main thread whenever the visible text changes.
    var onSubtitleText: ((String) -> Void)? { get set }

    /// Engine log lines, on the main thread.
    var onLog: ((String) -> Void)? { get set }

    /// Picture in Picture started (true) or stopped (false), on the main thread.
    var onPictureInPictureChanged: ((Bool) -> Void)? { get set }

    /// The engine version, for diagnostics.
    var engineVersion: String { get }

    // MARK: Loading and transport

    func load(url: String, options: [String: Any])
    func play()
    func pause()
    func seek(toSeconds seconds: Double, exact: Bool)
    func seekToLiveEdge()
    func retry()
    func stop()
    func destroy()

    // MARK: State

    /// idle, loading, playing, paused, seeking, rebuffering, stalled, ended, error.
    var phase: String { get }
    var isOpening: Bool { get }
    var isLoading: Bool { get }
    var isPlaying: Bool { get }
    var isEnded: Bool { get }
    var isLiveSession: Bool { get }
    var positionSeconds: Double { get }
    var durationSeconds: Double { get }
    var bufferedSeconds: Double { get }
    var errorMessage: String { get }
    var videoWidth: Int { get }
    var videoHeight: Int { get }
    var isHdr: Bool { get }
    var networkBytesPerSecond: Int64 { get }

    var rate: Float { get set }
    var volume: Float { get set }
    var isMuted: Bool { get set }

    // MARK: Tracks

    /// `id` (Int), `name`, `codec`, `language`, `channels` (Int), `isSelected`, `isDefault`, `isForced`,
    /// `isAtmos`, `isDTSX`, `isCommentary`, `isHearingImpaired`, `isExternal`, `url` (external only).
    func audioTracks() -> [[String: Any]]
    func subtitleTracks() -> [[String: Any]]
    func selectAudioTrack(id: Int)
    func selectAudioLanguage(_ languages: [String])
    /// A negative id turns subtitles off.
    func selectSubtitleTrack(id: Int)
    /// Adds an external subtitle file (URL or local path), selecting it when `select` is set. Before the
    /// source has opened it is queued and added once it has.
    func addExternalSubtitle(url: String, name: String?, language: String?, headers: [String: String], select: Bool)
    /// Shows the local file at `path` in place of the external track loaded from `replacedUrl`, under that
    /// track's name and language, and drops the replaced track and earlier copies next to `path` whose
    /// file name starts with `autosync_`.
    func replaceExternalSubtitle(replacedUrl: String, path: String)
    /// Removes every external subtitle track; `selectTrackId` then picks an embedded track (negative: off).
    func removeExternalSubtitles(selectTrackId: Int)
    /// Positive values show subtitles later.
    func setSubtitleDelay(seconds: Double)
    func setAudioDelay(seconds: Double)

    // MARK: Picture and sound

    /// 0 fit, 1 stretch, 2 zoom to fill.
    func setResizeMode(_ mode: Int)
    func setZoom(_ scale: Double)
    func setNightMode(_ enabled: Bool)

    // MARK: Picture in Picture

    var isPictureInPictureSupported: Bool { get }
    var isPictureInPictureActive: Bool { get }
    func startPictureInPicture()
    func stopPictureInPicture()

    // MARK: Info

    /// Keys match the MPV bridge's media info JSON (`engine`, `videoCodec`, `hdrFormat`, ...).
    func mediaInfo() -> [String: Any]
    /// `title` (String) and `start` (Double seconds).
    func chapters() -> [[String: Any]]
}
