import AVFoundation
import Foundation
import UIKit
import ComposeApp

// The AetherEngine internal player. It implements the same Kotlin bridge as the MPV player, so the
// Compose player screen (controls, gestures, menus, subtitle overlay, Live TV) is identical for both.
// The engine itself lives in NuvioAetherKit.framework, loaded at runtime (see AetherEngineLoader).

// MARK: - Loader

enum AetherEngineLoader {
    private static let frameworkName = "NuvioAetherKit.framework"
    private static var loadAttempted = false
    private static var loadedClass: NSObject.Type?

    /// AetherEngine needs iOS 17.4, and the framework must be in the app.
    static var isAvailable: Bool { controllerClass() != nil }

    static func makeController() -> NuvioAetherPlayerControlling? {
        guard let type = controllerClass() else { return nil }
        return type.init() as? NuvioAetherPlayerControlling
    }

    static func closeParkedPictureInPicture() {
        guard loadAttempted, let type = loadedClass else { return }
        let selector = NSSelectorFromString("closeParkedPictureInPicture")
        if (type as AnyObject).responds(to: selector) {
            _ = (type as AnyObject).perform(selector)
        }
    }

    private static func controllerClass() -> NSObject.Type? {
        if loadAttempted { return loadedClass }
        loadAttempted = true
        guard #available(iOS 17.4, *) else {
            InAppLogBridge.shared.info(tag: "Aether/iOS", message: "AetherEngine needs iOS 17.4; using MPVKit")
            return nil
        }
        guard let url = Bundle.main.privateFrameworksURL?.appendingPathComponent(frameworkName),
              let bundle = Bundle(url: url) else {
            InAppLogBridge.shared.warn(tag: "Aether/iOS", message: "\(frameworkName) is not in the app")
            return nil
        }
        do {
            try bundle.loadAndReturnError()
        } catch {
            InAppLogBridge.shared.error(tag: "Aether/iOS", message: "Loading \(frameworkName) failed: \(error)")
            return nil
        }
        guard let type = NSClassFromString(nuvioAetherPlayerControllerClassName) as? NSObject.Type else {
            InAppLogBridge.shared.error(tag: "Aether/iOS", message: "\(nuvioAetherPlayerControllerClassName) not found")
            return nil
        }
        loadedClass = type
        return type
    }
}

// MARK: - Bridge (Kotlin protocol conformance)

final class AetherPlayerBridgeImpl: NSObject, NuvioPlayerBridge {

    private let controller: NuvioAetherPlayerControlling
    private var playerVC: AetherPlayerViewController?
    private var hostVC: AetherPlayerHostViewController?
    private var keyboardShortcutsEnabled = true
    private var keyboardShortcutHandler: ((String) -> Void)?

    private var isLiveStream = false
    private var clearKeys = ""
    private var softwareDecode = false
    private var nightModeEnabled = false
    private var subtitleTextHandler: SubtitleTextHandler?
    private var stripSdh = false
    private var lastRawSubtitleText = ""

    static func makeIfAvailable() -> AetherPlayerBridgeImpl? {
        guard let controller = AetherEngineLoader.makeController() else { return nil }
        InAppLogBridge.shared.info(tag: "Aether/iOS", message: "AetherEngine \(controller.engineVersion) ready")
        return AetherPlayerBridgeImpl(controller: controller)
    }

    static func closeParkedPictureInPicture() {
        AetherEngineLoader.closeParkedPictureInPicture()
    }

    private init(controller: NuvioAetherPlayerControlling) {
        self.controller = controller
        super.init()
        controller.onSubtitleText = { [weak self] text in self?.deliverSubtitleText(text) }
        controller.onLog = { line in
            InAppLogBridge.shared.debug(tag: "Aether/Engine", message: line)
        }
    }

    func createPlayerViewController() -> UIViewController {
        if let hostVC { return hostVC }
        let host = AetherPlayerHostViewController(player: ensurePlayerViewController())
        hostVC = host
        return host
    }

    private func ensurePlayerViewController() -> AetherPlayerViewController {
        if let playerVC { return playerVC }
        let vc = AetherPlayerViewController(controller: controller)
        vc.setKeyboardShortcutsEnabled(keyboardShortcutsEnabled)
        vc.setKeyboardShortcutHandler(keyboardShortcutHandler)
        playerVC = vc
        return vc
    }

    // MARK: Loading

    func loadFile(url: String) {
        loadFileWithAudio(videoUrl: url, audioUrl: nil, headersJson: nil, subtitlesJson: nil)
    }

    /// mpv's demuxer options do not apply; AetherEngine takes ClearKey keys through setClearKeys.
    func setDemuxerLavfOptions(options: String) {}

    func setLiveStream(enabled: Bool) { isLiveStream = enabled }

    func setClearKeys(keys: String) { clearKeys = keys }

    func loadFileWithAudio(videoUrl: String, audioUrl: String?, headersJson: String?, subtitlesJson: String?) {
        if let audioUrl, !audioUrl.isEmpty {
            InAppLogBridge.shared.warn(
                tag: "Aether/iOS",
                message: "A separate audio stream is not supported by AetherEngine; playing the video stream's own audio"
            )
        }
        var options: [String: Any] = [
            NuvioAetherLoadOption.headers: parseRequestHeaders(headersJson),
            NuvioAetherLoadOption.isLive: isLiveStream,
            NuvioAetherLoadOption.autoplay: true,
            NuvioAetherLoadOption.softwareDecode: softwareDecode,
            NuvioAetherLoadOption.nightMode: nightModeEnabled,
        ]
        let subtitles = parseSubtitles(subtitlesJson)
        if !subtitles.isEmpty { options[NuvioAetherLoadOption.subtitles] = subtitles }
        if !clearKeys.isEmpty { options[NuvioAetherLoadOption.clearKeys] = clearKeys }
        ensurePlayerViewController().load(url: videoUrl, options: options)
    }

    private func parseSubtitles(_ json: String?) -> [[String: Any]] {
        guard let json,
              let data = json.data(using: .utf8),
              let raw = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else {
            return []
        }
        return raw.compactMap { dict in
            guard let url = dict["url"] as? String, !url.isEmpty else { return nil }
            var entry: [String: Any] = ["url": url]
            if let language = dict["lang"] as? String ?? dict["language"] as? String { entry["language"] = language }
            if let name = dict["name"] as? String { entry["name"] = name }
            if let headers = dict["headers"] as? [String: String] { entry["headers"] = headers }
            return entry
        }
    }

    private func parseRequestHeaders(_ headersJson: String?) -> [String: String] {
        guard let headersJson,
              let data = headersJson.data(using: .utf8),
              let raw = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return [:]
        }
        var headers: [String: String] = [:]
        for (key, value) in raw {
            guard let value = value as? String else { continue }
            // Hop-by-hop and range headers belong to the engine's own requests.
            let lower = key.lowercased()
            if lower == "range" || lower == "host" || lower == "content-length" || lower == "connection" { continue }
            headers[key] = value
        }
        return headers
    }

    // MARK: Transport

    func play() { playerVC?.playPlayback() }
    func pause() { playerVC?.pausePlayback() }
    func seekTo(positionMs: Int64) { playerVC?.seekToMs(positionMs) }
    func seekBy(offsetMs: Int64) { playerVC?.seekByMs(offsetMs) }
    func setSystemControlHandler(handler: PlayerSystemControlHandler?) {
        if let handler {
            ensurePlayerViewController().systemControlHandler = handler
        } else {
            playerVC?.systemControlHandler = nil
        }
    }
    func getKeepsPlaybackInBackground() -> Bool { controller.isPictureInPictureActive }
    func retry() { controller.retry() }
    func isPictureInPictureSupported() -> Bool { controller.isPictureInPictureSupported }
    func startPictureInPicture() { controller.startPictureInPicture() }
    func setVideoZoom(scale: Double) { controller.setZoom(scale) }
    func setExperimentalSinglePrimaryPictureInPictureEnabled(enabled: Bool) {}

    func updateNowPlayingMetadata(title: String, subtitle: String?, artworkUrl: String?) {
        ensurePlayerViewController().updateNowPlayingMetadata(title: title, subtitle: subtitle, artworkUrl: artworkUrl)
    }
    func clearNowPlayingInfo() { playerVC?.clearNowPlayingInfo() }

    func setKeyboardShortcutsEnabled(enabled: Bool) {
        keyboardShortcutsEnabled = enabled
        playerVC?.setKeyboardShortcutsEnabled(enabled)
    }
    func setKeyboardShortcutHandler(handler: ((String) -> Void)?) {
        keyboardShortcutHandler = handler
        playerVC?.setKeyboardShortcutHandler(handler)
    }

    // MARK: Picture and sound

    /// AetherEngine presents through VideoToolbox / AVPlayer, which handle HDR, Dolby Vision and tone
    /// mapping to the display natively; mpv's renderer options have no counterpart. Turning the hardware
    /// decoder off moves the next load to the engine's software decoder.
    func configureVideoOutput(
        hardwareDecoder: String,
        targetColorspaceHint: Bool,
        toneMapping: String,
        hdrComputePeak: Bool,
        targetPrimaries: String,
        targetTransfer: String,
        extendedDynamicRange: Bool,
        deband: Bool,
        interpolation: Bool,
        brightness: Int32,
        contrast: Int32,
        saturation: Int32,
        gamma: Int32
    ) {
        softwareDecode = hardwareDecoder.trimmingCharacters(in: .whitespaces).lowercased() == "no"
    }

    /// The engine picks the output itself (AVPlayer, or its own renderer).
    func configureAudioOutput(audioOutput: String) {}

    func isNightModeSupported() -> Bool { true }

    func setNightMode(enabled: Bool, filter: String, label: String) {
        nightModeEnabled = enabled
        controller.setNightMode(enabled)
    }

    func applyAudioLanguagePreferences(languages: [String]) {
        controller.selectAudioLanguage(languages)
    }

    func setPlaybackSpeed(speed: Float) { controller.rate = speed }
    func getVolume() -> Float { controller.isMuted ? 0 : controller.volume }
    func setVolume(volume: Float) { controller.volume = min(max(volume, 0), 1) }
    func setMuted(muted: Bool) { controller.isMuted = muted }
    func setEmbeddedPreviewMode(enabled: Bool) { ensurePlayerViewController().setEmbeddedPreviewMode(enabled) }
    func setResizeMode(mode: Int32) { controller.setResizeMode(Int(mode)) }
    func syncVideoSurfaceLayout(width: Double, height: Double) {
        playerVC?.syncVideoSurfaceLayout(size: CGSize(width: width, height: height))
    }

    // MARK: Audio tracks

    private func audioTracks() -> [[String: Any]] { controller.audioTracks() }

    func getAudioTrackCount() -> Int32 { Int32(audioTracks().count) }
    func getAudioTrackIndex(at: Int32) -> Int32 { at }
    func getAudioTrackId(at: Int32) -> String { track(audioTracks(), at).map { "\(intValue($0["id"]))" } ?? "" }
    func getAudioTrackLabel(at: Int32) -> String {
        track(audioTracks(), at).map { AetherTrackLabels.audioLabel($0, index: Int(at)) } ?? ""
    }
    func getAudioTrackLang(at: Int32) -> String { track(audioTracks(), at).map { stringValue($0["language"]) } ?? "" }
    func isAudioTrackSelected(at: Int32) -> Bool { track(audioTracks(), at).map { boolValue($0["isSelected"]) } ?? false }
    func selectAudioTrack(trackId: Int32) { controller.selectAudioTrack(id: Int(trackId)) }

    // MARK: Subtitle tracks

    private func subtitleTracks() -> [[String: Any]] { controller.subtitleTracks() }

    func getSubtitleTrackCount() -> Int32 { Int32(subtitleTracks().count) }
    func getSubtitleTrackIndex(at: Int32) -> Int32 { at }
    func getSubtitleTrackId(at: Int32) -> String { track(subtitleTracks(), at).map { "\(intValue($0["id"]))" } ?? "" }
    func getSubtitleTrackLabel(at: Int32) -> String {
        track(subtitleTracks(), at).map { AetherTrackLabels.subtitleLabel($0, index: Int(at)) } ?? ""
    }
    func getSubtitleTrackLang(at: Int32) -> String { track(subtitleTracks(), at).map { stringValue($0["language"]) } ?? "" }
    func isSubtitleTrackSelected(at: Int32) -> Bool { track(subtitleTracks(), at).map { boolValue($0["isSelected"]) } ?? false }
    func getSubtitleTrackCodec(at: Int32) -> String { track(subtitleTracks(), at).map { stringValue($0["codec"]) } ?? "" }

    func selectSubtitleTrack(trackId: Int32) { controller.selectSubtitleTrack(id: Int(trackId)) }

    func setSubtitleUrl(url: String) {
        controller.addExternalSubtitle(url: url, name: nil, language: nil, headers: [:], select: true)
    }

    func replaceExternalSubtitle(replacedUrl: String, path: String) {
        controller.replaceExternalSubtitle(replacedUrl: replacedUrl, path: path)
    }

    func clearExternalSubtitle() { controller.removeExternalSubtitles(selectTrackId: -1) }

    func clearExternalSubtitleAndSelect(trackId: Int32) {
        controller.removeExternalSubtitles(selectTrackId: Int(trackId))
    }

    func setSubtitleDelayMs(delayMs: Int32) {
        controller.setSubtitleDelay(seconds: Double(max(-60_000, min(60_000, Int(delayMs)))) / 1000.0)
    }

    func setSubtitleTextHandler(handler: SubtitleTextHandler?) {
        subtitleTextHandler = handler
        handler?.onTextChanged(text: AetherSubtitleText.stripSdhIfNeeded(lastRawSubtitleText, enabled: stripSdh))
    }

    /// Text subtitles are always drawn by the Compose overlay in the user's style, so only the SDH filter
    /// applies here; picture subtitles keep their authored look inside the player view.
    func applySubtitleStyle(
        textColor: String,
        backgroundColor: String,
        outlineColor: String,
        outlineSize: Float,
        bold: Bool,
        fontSize: Float,
        subPos: Int32,
        stripSdh: Bool,
        styledOverlay: Bool,
        outlineBlur: Int32
    ) {
        guard self.stripSdh != stripSdh else { return }
        self.stripSdh = stripSdh
        deliverSubtitleText(lastRawSubtitleText)
    }

    private func deliverSubtitleText(_ text: String) {
        lastRawSubtitleText = text
        subtitleTextHandler?.onTextChanged(text: AetherSubtitleText.stripSdhIfNeeded(text, enabled: stripSdh))
    }

    // MARK: State (polled from Kotlin every 250 ms)

    func getIsLoading() -> Bool {
        playerVC?.refreshPlaybackState()
        return controller.isLoading
    }
    func getIsOpening() -> Bool { controller.isOpening }
    func getIsPlaying() -> Bool { controller.isPlaying }
    func getIsEnded() -> Bool { controller.isEnded }
    func getDurationMs() -> Int64 { Self.milliseconds(controller.durationSeconds) }
    func getPositionMs() -> Int64 { Self.milliseconds(controller.positionSeconds) }
    func networkSpeedBytesPerSecond() -> Int64 { controller.networkBytesPerSecond }
    func getBufferedMs() -> Int64 { Self.milliseconds(controller.bufferedSeconds) }
    func getPlaybackSpeed() -> Float { controller.rate }
    func getVideoWidth() -> Int32 { Int32(clamping: controller.videoWidth) }
    func getVideoHeight() -> Int32 { Int32(clamping: controller.videoHeight) }
    func getErrorMessage() -> String { controller.errorMessage }

    /// The engine offers no picture of its own; the app then reads one from the stream.
    func captureVideoFrame(maxWidth: Int32, handler: VideoFrameHandler) { handler.onFrame(jpeg: nil) }

    func getMediaInfoJson() -> String {
        var info = controller.mediaInfo()
        info.removeValue(forKey: "audioProfile")
        info.removeValue(forKey: "bitDepth")
        guard JSONSerialization.isValidJSONObject(info),
              let data = try? JSONSerialization.data(withJSONObject: info),
              let json = String(data: data, encoding: .utf8) else { return "{}" }
        return json
    }

    /// Answers the mpv property names the shared Kotlin code reads (media info, chapters, HDR).
    func getProperty(name: String) -> String {
        AetherPropertyMap.value(for: name, mediaInfo: { controller.mediaInfo() }, chapters: { controller.chapters() })
    }

    func destroy() {
        playerVC?.systemControlHandler = nil
        playerVC?.destroyPlayer()
        hostVC?.detachPlayer()
        hostVC = nil
        playerVC = nil
        subtitleTextHandler = nil
    }

    // MARK: Helpers

    private static func milliseconds(_ seconds: Double) -> Int64 {
        guard seconds.isFinite, seconds > 0 else { return 0 }
        return Int64((seconds * 1000).rounded())
    }

    private func track(_ tracks: [[String: Any]], _ at: Int32) -> [String: Any]? {
        let index = Int(at)
        return tracks.indices.contains(index) ? tracks[index] : nil
    }
}

// MARK: - Values

private func intValue(_ value: Any?) -> Int { (value as? NSNumber)?.intValue ?? (value as? Int) ?? 0 }
private func boolValue(_ value: Any?) -> Bool { (value as? NSNumber)?.boolValue ?? (value as? Bool) ?? false }
private func stringValue(_ value: Any?) -> String { (value as? String) ?? "" }
private func doubleValue(_ value: Any?) -> Double { (value as? NSNumber)?.doubleValue ?? (value as? Double) ?? 0 }

// MARK: - Track labels (same shape as the MPV player's)

enum AetherTrackLabels {
    static func audioLabel(_ track: [String: Any], index: Int) -> String {
        let base = baseName(track, fallback: "Track \(index + 1)")
        let channels = channelLayoutName(intValue(track["channels"]))
        var codec = codecDisplayName(stringValue(track["codec"]))
        if boolValue(track["isAtmos"]) {
            codec = codec == "TrueHD" ? "TrueHD Atmos" : "E-AC-3-JOC"
        } else if boolValue(track["isDTSX"]) {
            codec = "DTS:X"
        }
        var details = [channels, codec].compactMap { $0 }.filter { !base.localizedCaseInsensitiveContains($0) }
        if boolValue(track["isCommentary"]) && !base.localizedCaseInsensitiveContains("comment") {
            details.append("Commentary")
        }
        return details.isEmpty ? base : "\(base) (\(details.joined(separator: ", ")))"
    }

    static func subtitleLabel(_ track: [String: Any], index: Int) -> String {
        var base = baseName(track, fallback: "Subtitle \(index + 1)")
        if boolValue(track["isForced"]) && !base.localizedCaseInsensitiveContains("forced") {
            base += " (Forced)"
        }
        if boolValue(track["isHearingImpaired"]) && !base.localizedCaseInsensitiveContains("sdh") {
            base += " (SDH)"
        }
        return base
    }

    private static func baseName(_ track: [String: Any], fallback: String) -> String {
        let name = stringValue(track["name"]).trimmingCharacters(in: .whitespacesAndNewlines)
        if !name.isEmpty { return name }
        let language = stringValue(track["language"]).trimmingCharacters(in: .whitespacesAndNewlines)
        if !language.isEmpty, language.lowercased() != "und" {
            return Locale.current.localizedString(forLanguageCode: language) ?? language
        }
        return fallback
    }

    private static func channelLayoutName(_ count: Int) -> String? {
        switch count {
        case 1: return "Mono"
        case 2: return "Stereo"
        case 3: return "2.1"
        case 6: return "5.1"
        case 7: return "6.1"
        case 8: return "7.1"
        case let count where count > 0: return "\(count)ch"
        default: return nil
        }
    }

    static func codecDisplayName(_ value: String) -> String? {
        let codec = value.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !codec.isEmpty else { return nil }
        if codec.contains("eac3") { return "E-AC-3" }
        if codec.contains("truehd") { return "TrueHD" }
        if codec.contains("ac3") { return "AC-3" }
        if codec.contains("dts") || codec == "dca" { return "DTS" }
        if codec.contains("aac") { return "AAC" }
        if codec.contains("mp3") { return "MP3" }
        if codec.contains("mp2") { return "MP2" }
        if codec.contains("opus") { return "Opus" }
        if codec.contains("vorbis") { return "Vorbis" }
        if codec.contains("flac") { return "FLAC" }
        if codec.contains("alac") { return "ALAC" }
        if codec.contains("pcm") { return "PCM" }
        if codec.contains("amr") { return "AMR" }
        return value.uppercased()
    }
}

// MARK: - mpv property names

enum AetherPropertyMap {
    static func value(
        for name: String,
        mediaInfo: () -> [String: Any],
        chapters: () -> [[String: Any]]
    ) -> String {
        if name.hasPrefix("chapter-list/") {
            let list = chapters()
            let parts = name.split(separator: "/")
            if parts.count == 2, parts[1] == "count" { return "\(list.count)" }
            guard parts.count == 3, let index = Int(parts[1]), list.indices.contains(index) else { return "" }
            switch parts[2] {
            case "time": return String(doubleValue(list[index]["start"]))
            case "title": return stringValue(list[index]["title"])
            default: return ""
            }
        }
        let info = mediaInfo()
        switch name {
        case "current-tracks/video/codec": return stringValue(info["videoCodec"])
        case "current-tracks/audio/codec": return stringValue(info["audioCodec"])
        case "current-tracks/audio/codec-profile": return stringValue(info["audioProfile"])
        case "current-tracks/video/dolby-vision-profile": return stringValue(info["dvProfile"])
        case "video-params/w": return positive(info["videoWidth"])
        case "video-params/h": return positive(info["videoHeight"])
        case "container-fps": return doubleValue(info["fps"]) > 0 ? String(doubleValue(info["fps"])) : ""
        case "video-bitrate":
            let kbps = intValue(info["videoBitrateKbps"])
            return kbps > 0 ? "\(kbps * 1000)" : ""
        case "audio-params/channel-count": return stringValue(info["audioChannels"])
        case "audio-params/samplerate": return stringValue(info["audioSampleRate"])
        case "video-params/gamma":
            switch stringValue(info["hdrFormat"]) {
            case "hdr", "dolby_vision": return "pq"
            case "hlg": return "hlg"
            default: return stringValue(info["gamma"]).isEmpty ? "" : "bt.1886"
            }
        case "video-params/pixelformat", "video-out-params/pixelformat":
            let format = stringValue(info["pixelFormat"])
            if !format.isEmpty { return format }
            let depth = intValue(info["bitDepth"])
            return depth > 8 ? "p\(depth)" : ""
        case "video-params/primaries": return stringValue(info["primaries"])
        case "filename": return stringValue(info["filename"])
        default: return ""
        }
    }

    private static func positive(_ value: Any?) -> String {
        let number = intValue(value)
        return number > 0 ? "\(number)" : ""
    }
}

// MARK: - SDH filter

enum AetherSubtitleText {
    private static let bracketed = try! NSRegularExpression(pattern: "\\[[^\\]]*\\]|\\([^)]*\\)|♪[^♪]*♪")
    private static let speaker = try! NSRegularExpression(pattern: "^(?:\\{[^}]*\\})*\\s*-?\\s*[A-Z][A-Z0-9 .'-]{1,30}:\\s*")

    /// Drops sound descriptions ([door slams], (laughs), ♪ lyrics ♪) and speaker labels (JOHN:) from
    /// ASS-tagged events, keeping the tags and dropping events left empty.
    static func stripSdhIfNeeded(_ text: String, enabled: Bool) -> String {
        guard enabled, !text.isEmpty else { return text }
        return text.split(separator: "\n", omittingEmptySubsequences: true).compactMap { event -> String? in
            let lines = String(event).components(separatedBy: "\\N").compactMap { line -> String? in
                var value = line
                value = replace(bracketed, in: value)
                value = replace(speaker, in: value, keepingLeadingTags: true)
                let visible = value.replacingOccurrences(of: "\\{[^}]*\\}", with: "", options: .regularExpression)
                    .trimmingCharacters(in: .whitespaces)
                return visible.isEmpty || visible == "-" ? nil : value.trimmingCharacters(in: .whitespaces)
            }
            guard !lines.isEmpty else { return nil }
            let joined = lines.joined(separator: "\\N")
            // Keep the event's alignment tag when its first line was dropped.
            if let tag = event.range(of: "^\\{\\\\an[1-9]\\}", options: .regularExpression),
               !joined.hasPrefix(String(event[tag])) {
                return String(event[tag]) + joined
            }
            return joined
        }.joined(separator: "\n")
    }

    private static func replace(_ regex: NSRegularExpression, in value: String, keepingLeadingTags: Bool = false) -> String {
        let range = NSRange(value.startIndex..., in: value)
        if keepingLeadingTags {
            guard let match = regex.firstMatch(in: value, range: range),
                  let swiftRange = Range(match.range, in: value) else { return value }
            let matched = String(value[swiftRange])
            let tags = matched.components(separatedBy: "}").dropLast().map { $0 + "}" }.joined()
            return value.replacingCharacters(in: swiftRange, with: tags)
        }
        return regex.stringByReplacingMatches(in: value, range: range, withTemplate: "")
    }
}

// MARK: - View controller

final class AetherPlayerViewController: UIViewController, PlayerNowPlayingOwner {

    private let controller: NuvioAetherPlayerControlling
    var systemControlHandler: PlayerSystemControlHandler?

    private lazy var nowPlayingController = PlayerNowPlayingController(owner: self)
    private let audioSessionController = PlayerAudioSessionController()
    private var cachedNowPlaying: (title: String, subtitle: String?, artworkUrl: String?)?
    private var isEmbeddedPreviewMode = false
    private var keyboardShortcutsEnabled = true
    private var keyboardShortcutHandler: ((String) -> Void)?
    private var externallyManagedSize: CGSize?
    private var stateTimer: Timer?
    private var destroyed = false

    init(controller: NuvioAetherPlayerControlling) {
        self.controller = controller
        super.init(nibName: nil, bundle: nil)
        controller.onPictureInPictureChanged = { [weak self] active in
            self?.pictureInPictureChanged(active)
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    // MARK: System UI (same as the MPV player)

    override var canBecomeFirstResponder: Bool { !isEmbeddedPreviewMode }
    override var prefersHomeIndicatorAutoHidden: Bool { !isEmbeddedPreviewMode }
    override var preferredScreenEdgesDeferringSystemGestures: UIRectEdge {
        isEmbeddedPreviewMode ? [] : [.bottom, .left, .right]
    }
    override var prefersStatusBarHidden: Bool { !isEmbeddedPreviewMode }
    override var preferredStatusBarUpdateAnimation: UIStatusBarAnimation { .fade }

    // MARK: Lifecycle

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        view.layer.masksToBounds = true
        let surface = controller.playerView
        surface.frame = view.bounds
        surface.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(surface)
        if !isEmbeddedPreviewMode {
            audioSessionController.activate()
        }
        refreshImmersiveSystemUI()
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        refreshImmersiveSystemUI()
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        controller.playerView.frame = view.bounds
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        if !isEmbeddedPreviewMode {
            publishImmersiveSystemUIVisibility(isVisible: true)
            refreshImmersiveSystemUI()
            becomeFirstResponder()
            UIApplication.shared.beginReceivingRemoteControlEvents()
            publishCachedNowPlaying()
        }
        startStateTimer()
    }

    override func viewWillDisappear(_ animated: Bool) {
        if !isEmbeddedPreviewMode {
            publishImmersiveSystemUIVisibility(isVisible: false)
        }
        super.viewWillDisappear(animated)
    }

    override func didMove(toParent parent: UIViewController?) {
        super.didMove(toParent: parent)
        if parent == nil { publishImmersiveSystemUIVisibility(isVisible: false) }
    }

    func hostDidLeaveParent() {
        publishImmersiveSystemUIVisibility(isVisible: false)
    }

    func syncVideoSurfaceLayout(size: CGSize) {
        guard size.width > 1, size.height > 1 else { return }
        externallyManagedSize = size
        let apply = { [weak self] in
            guard let self, self.isViewLoaded else { return }
            if self.view.bounds.size != size {
                self.view.bounds = CGRect(origin: .zero, size: size)
            }
            self.controller.playerView.frame = self.view.bounds
        }
        if Thread.isMainThread { apply() } else { DispatchQueue.main.async(execute: apply) }
    }

    func setEmbeddedPreviewMode(_ enabled: Bool) {
        guard isEmbeddedPreviewMode != enabled else { return }
        isEmbeddedPreviewMode = enabled
        if isViewLoaded {
            setNeedsStatusBarAppearanceUpdate()
            setNeedsUpdateOfHomeIndicatorAutoHidden()
            setNeedsUpdateOfScreenEdgesDeferringSystemGestures()
        }
    }

    // MARK: Loading and transport

    func load(url: String, options: [String: Any]) {
        if !isEmbeddedPreviewMode { audioSessionController.activate() }
        InAppLogBridge.shared.info(
            tag: "Aether/iOS",
            message: "load live=\((options[NuvioAetherLoadOption.isLive] as? Bool) ?? false) " +
                "subtitles=\((options[NuvioAetherLoadOption.subtitles] as? [Any])?.count ?? 0)"
        )
        controller.load(url: url, options: options)
        startStateTimer()
    }

    var isPlayerPlaying: Bool { controller.isPlaying }

    func requestSystemPlaying(_ playing: Bool) {
        if systemControlHandler?.handleSetPlaying(playing: playing) == true { return }
        if playing { playPlayback() } else { pausePlayback() }
    }

    func requestSystemSeekTo(_ positionMs: Int64) {
        if systemControlHandler?.handleSeekTo(positionMs: positionMs) == true { return }
        seekToMs(positionMs)
    }

    func requestSystemSeekBy(_ offsetMs: Int64, exact: Bool) {
        if systemControlHandler?.handleSeekBy(offsetMs: offsetMs) == true { return }
        seekByMs(offsetMs, exact: exact)
    }

    func playPlayback() {
        if !isEmbeddedPreviewMode {
            audioSessionController.activate()
            publishCachedNowPlaying()
        }
        controller.play()
        syncNowPlaying(isPlaying: true, force: true)
    }

    func pausePlayback() {
        controller.pause()
        syncNowPlaying(isPlaying: false, force: true)
    }

    func seekToMs(_ ms: Int64) {
        controller.seek(toSeconds: Double(max(0, ms)) / 1000.0, exact: true)
    }

    func seekByMs(_ ms: Int64, exact: Bool = false) {
        let target = max(0, controller.positionSeconds + Double(ms) / 1000.0)
        controller.seek(toSeconds: target, exact: exact)
    }

    /// Called from the Kotlin poll; keeps Now Playing in step.
    func refreshPlaybackState() {
        syncNowPlaying(isPlaying: controller.isPlaying, force: false)
    }

    private func startStateTimer() {
        guard stateTimer == nil, !destroyed else { return }
        let timer = Timer(timeInterval: 1.0, repeats: true) { [weak self] _ in
            guard let self else { return }
            self.syncNowPlaying(isPlaying: self.controller.isPlaying, force: false)
        }
        RunLoop.main.add(timer, forMode: .common)
        stateTimer = timer
    }

    func destroyPlayer() {
        guard !destroyed else { return }
        destroyed = true
        stateTimer?.invalidate()
        stateTimer = nil
        let keepsPictureInPicture = controller.isPictureInPictureActive
        controller.onPictureInPictureChanged = nil
        controller.onSubtitleText = nil
        controller.destroy()
        if !keepsPictureInPicture {
            nowPlayingController.clear()
            nowPlayingController.invalidate()
            if !isEmbeddedPreviewMode { audioSessionController.deactivate() }
        }
        publishImmersiveSystemUIVisibility(isVisible: false)
    }

    // MARK: Now Playing

    func updateNowPlayingMetadata(title: String, subtitle: String?, artworkUrl: String?) {
        cachedNowPlaying = (title, subtitle, artworkUrl)
        guard !isEmbeddedPreviewMode else { return }
        nowPlayingController.updateMetadata(title: title, subtitle: subtitle, artworkUrl: artworkUrl)
        syncNowPlaying(isPlaying: controller.isPlaying, force: true)
    }

    func clearNowPlayingInfo() {
        cachedNowPlaying = nil
        nowPlayingController.clear()
    }

    private func publishCachedNowPlaying() {
        guard !isEmbeddedPreviewMode, let cached = cachedNowPlaying else { return }
        nowPlayingController.updateMetadata(title: cached.title, subtitle: cached.subtitle, artworkUrl: cached.artworkUrl)
    }

    private func syncNowPlaying(isPlaying: Bool, force: Bool) {
        guard !isEmbeddedPreviewMode, !destroyed, cachedNowPlaying != nil else { return }
        nowPlayingController.syncPlayback(
            positionMs: Int64((controller.positionSeconds * 1000).rounded()),
            durationMs: Int64((controller.durationSeconds * 1000).rounded()),
            isPlaying: isPlaying,
            playbackSpeed: controller.rate,
            force: force
        )
    }

    // MARK: Picture in Picture

    private func pictureInPictureChanged(_ active: Bool) {
        SystemUI.shared.setPictureInPicturePlaceholder(self, visible: active)
    }

    // MARK: Immersive system UI

    private func refreshImmersiveSystemUI() {
        guard !isEmbeddedPreviewMode else { return }
        setNeedsUpdateOfHomeIndicatorAutoHidden()
        setNeedsUpdateOfScreenEdgesDeferringSystemGestures()
        setNeedsStatusBarAppearanceUpdate()
        var currentParent = parent
        while let controller = currentParent {
            controller.setNeedsUpdateOfHomeIndicatorAutoHidden()
            controller.setNeedsUpdateOfScreenEdgesDeferringSystemGestures()
            controller.setNeedsStatusBarAppearanceUpdate()
            if let rootController = controller as? RootComposeViewController {
                rootController.refreshImmersiveSystemUI()
            }
            currentParent = controller.parent
        }
    }

    private func publishImmersiveSystemUIVisibility(isVisible: Bool) {
        guard !isEmbeddedPreviewMode else { return }
        if isVisible {
            SystemUI.shared.playerDidBecomeVisible(self)
        } else {
            SystemUI.shared.playerDidBecomeHidden(self)
        }
        NotificationCenter.default.post(
            name: nuvioPlayerImmersiveSystemUIVisibilityDidChange,
            object: self,
            userInfo: [nuvioPlayerImmersiveSystemUIVisibleKey: isVisible]
        )
    }

    // MARK: Hardware keyboard shortcuts (reported to Kotlin, like the MPV player)

    private enum KeyboardShortcut: String {
        case togglePlayback = "toggle_playback"
        case seekBackward = "seek_backward"
        case seekForward = "seek_forward"
        case volumeUp = "volume_up"
        case volumeDown = "volume_down"
        case exit

        init?(key: UIKey) {
            switch key.charactersIgnoringModifiers {
            case UIKeyCommand.inputEscape: self = .exit
            case UIKeyCommand.inputLeftArrow: self = .seekBackward
            case UIKeyCommand.inputRightArrow: self = .seekForward
            case UIKeyCommand.inputUpArrow: self = .volumeUp
            case UIKeyCommand.inputDownArrow: self = .volumeDown
            case " ": self = .togglePlayback
            default: return nil
            }
        }
    }

    func setKeyboardShortcutsEnabled(_ enabled: Bool) { keyboardShortcutsEnabled = enabled }
    func setKeyboardShortcutHandler(_ handler: ((String) -> Void)?) { keyboardShortcutHandler = handler }

    override func pressesBegan(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        guard keyboardShortcutsEnabled, let handler = keyboardShortcutHandler else {
            super.pressesBegan(presses, with: event)
            return
        }
        var unhandled: Set<UIPress> = []
        for press in presses {
            guard let key = press.key, let shortcut = KeyboardShortcut(key: key) else {
                unhandled.insert(press)
                continue
            }
            handler(shortcut.rawValue)
        }
        if !unhandled.isEmpty {
            super.pressesBegan(unhandled, with: event)
        }
    }
}

// MARK: - Host (what Compose holds)

final class AetherPlayerHostViewController: UIViewController {
    private var player: AetherPlayerViewController?

    init(player: AetherPlayerViewController) {
        self.player = player
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        guard let player else { return }
        addChild(player)
        player.view.autoresizingMask = []
        player.view.frame = view.bounds
        view.addSubview(player.view)
        player.didMove(toParent: self)
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        guard let playerView = player?.viewIfLoaded, playerView.superview === view else { return }
        if playerView.frame != view.bounds {
            playerView.frame = view.bounds
        }
    }

    func detachPlayer() {
        guard let player else { return }
        player.willMove(toParent: nil)
        player.view.removeFromSuperview()
        player.removeFromParent()
        self.player = nil
        setNeedsStatusBarAppearanceUpdate()
        setNeedsUpdateOfHomeIndicatorAutoHidden()
        setNeedsUpdateOfScreenEdgesDeferringSystemGestures()
    }

    override func didMove(toParent parent: UIViewController?) {
        super.didMove(toParent: parent)
        if parent == nil { player?.hostDidLeaveParent() }
    }

    override var childForStatusBarHidden: UIViewController? { player }
    override var childForStatusBarStyle: UIViewController? { player }
    override var childForHomeIndicatorAutoHidden: UIViewController? { player }
    override var childForScreenEdgesDeferringSystemGestures: UIViewController? { player }
}
