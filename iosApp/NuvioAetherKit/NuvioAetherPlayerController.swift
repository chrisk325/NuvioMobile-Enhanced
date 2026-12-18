import AVFoundation
import AVKit
import AetherEngine
import Combine
import UIKit

// NuvioAetherKit hosts AetherEngine for the app's internal player. It is a dynamic framework of its own
// (AetherEngine's installation guide, "Holding a second player beside the engine"): MPVKit links a static
// FFmpeg into the executable, and an engine linked there would bind its av* calls to that FFmpeg instead
// of its own AetherLib* frameworks. Here they resolve against AetherEngine's FFmpeg.
//
// The app reaches this file only through NuvioAetherPlayerControlling (Shared/NuvioAetherContract.swift).

// MARK: - Main-thread hop

/// Runs `body` on the main actor, from any thread. Kotlin calls the bridge from the main thread, but a
/// few readers (audio sync) poll from elsewhere.
private func onMain<T>(_ body: @MainActor () -> T) -> T {
    if Thread.isMainThread {
        return MainActor.assumeIsolated { UncheckedResult(value: body()) }.value
    }
    return DispatchQueue.main.sync {
        MainActor.assumeIsolated { UncheckedResult(value: body()) }.value
    }
}

/// Carries a main-actor result (a dictionary, a block) back to the caller's thread.
private struct UncheckedResult<T>: @unchecked Sendable {
    let value: T
}

// MARK: - The one engine

/// AetherEngine is built to live for the whole process ("one engine per app"); every player screen
/// borrows it. The session that loaded last owns it, so an older screen's teardown cannot stop a newer one.
@MainActor
final class AetherEngineHost {
    static let shared = AetherEngineHost()

    private(set) var engine: AetherEngine?
    weak var owner: AetherPlayerSession?
    /// A session kept alive in Picture in Picture after its screen closed.
    var parkedSession: AetherPlayerSession?
    var logHandler: ((String) -> Void)?

    func obtain() throws -> AetherEngine {
        if let engine { return engine }
        EngineLog.handler = { line in
            Task { @MainActor in
                AetherEngineHost.shared.logHandler?(line)
            }
        }
        let engine = try AetherEngine()
        // No AVPlayerViewController: the engine activates the audio session itself right before play().
        engine.nativeAudioSessionActivationEnabled = true
        engine.backgroundPlaybackEnabled = true
        // The app's subtitle offset control reaches 60 s each way, the engine's default reach.
        engine.maximumSubtitleDelaySeconds = 60
        engine.maximumSubtitleAdvanceSeconds = 60
        self.engine = engine
        return engine
    }
}

// MARK: - Objective-C face

@objc(NuvioAetherPlayerController)
final class NuvioAetherPlayerController: NSObject, NuvioAetherPlayerControlling {
    private let session: AetherPlayerSession

    override init() {
        session = onMain { AetherPlayerSession() }
        super.init()
    }

    var playerView: UIView { onMain { session.containerView } }

    var onSubtitleText: ((String) -> Void)? {
        get { onMain { session.onSubtitleText } }
        set { onMain { session.onSubtitleText = newValue } }
    }

    var onLog: ((String) -> Void)? {
        get { onMain { AetherEngineHost.shared.logHandler } }
        set { onMain { AetherEngineHost.shared.logHandler = newValue } }
    }

    var onPictureInPictureChanged: ((Bool) -> Void)? {
        get { onMain { session.onPictureInPictureChanged } }
        set { onMain { session.onPictureInPictureChanged = newValue } }
    }

    var engineVersion: String { AetherEngine.version }

    func load(url: String, options: [String: Any]) { onMain { session.load(url: url, options: options) } }
    func play() { onMain { session.play() } }
    func pause() { onMain { session.pause() } }
    func seek(toSeconds seconds: Double, exact: Bool) { onMain { session.seek(to: seconds, exact: exact) } }
    func seekToLiveEdge() { onMain { session.seekToLiveEdge() } }
    func retry() { onMain { session.retry() } }
    func stop() { onMain { session.stop() } }
    func destroy() { onMain { session.destroy() } }

    var phase: String { onMain { session.phaseName } }
    var isOpening: Bool { onMain { session.isOpening } }
    var isLoading: Bool { onMain { session.isLoading } }
    var isPlaying: Bool { onMain { session.isPlaying } }
    var isEnded: Bool { onMain { session.isEnded } }
    var isLiveSession: Bool { onMain { session.isLiveSession } }
    var positionSeconds: Double { onMain { session.positionSeconds } }
    var durationSeconds: Double { onMain { session.durationSeconds } }
    var bufferedSeconds: Double { onMain { session.bufferedSeconds } }
    var errorMessage: String { onMain { session.errorMessage } }
    var videoWidth: Int { onMain { session.videoSize.width } }
    var videoHeight: Int { onMain { session.videoSize.height } }
    var isHdr: Bool { onMain { session.isHdr } }
    var networkBytesPerSecond: Int64 { onMain { session.networkBytesPerSecond } }

    var rate: Float {
        get { onMain { session.rate } }
        set { onMain { session.rate = newValue } }
    }

    var volume: Float {
        get { onMain { session.volume } }
        set { onMain { session.volume = newValue } }
    }

    var isMuted: Bool {
        get { onMain { session.isMuted } }
        set { onMain { session.isMuted = newValue } }
    }

    func audioTracks() -> [[String: Any]] { onMain { session.audioTrackList() } }
    func subtitleTracks() -> [[String: Any]] { onMain { session.subtitleTrackList() } }
    func selectAudioTrack(id: Int) { onMain { session.selectAudioTrack(id: id) } }
    func selectAudioLanguage(_ languages: [String]) { onMain { session.selectAudioLanguage(languages) } }
    func selectSubtitleTrack(id: Int) { onMain { session.selectSubtitleTrack(id: id) } }

    func addExternalSubtitle(url: String, name: String?, language: String?, headers: [String: String], select: Bool) {
        onMain { session.addExternalSubtitle(url: url, name: name, language: language, headers: headers, select: select) }
    }

    func replaceExternalSubtitle(replacedUrl: String, path: String) {
        onMain { session.replaceExternalSubtitle(replacedUrl: replacedUrl, path: path) }
    }

    func removeExternalSubtitles(selectTrackId: Int) {
        onMain { session.removeExternalSubtitles(selectTrackId: selectTrackId) }
    }
    func setSubtitleDelay(seconds: Double) { onMain { session.setSubtitleDelay(seconds) } }
    func setAudioDelay(seconds: Double) { onMain { session.setAudioDelay(seconds) } }

    func setResizeMode(_ mode: Int) { onMain { session.setResizeMode(mode) } }
    func setZoom(_ scale: Double) { onMain { session.setZoom(scale) } }
    func setNightMode(_ enabled: Bool) { onMain { session.setNightMode(enabled) } }

    var isPictureInPictureSupported: Bool { onMain { session.isPictureInPictureSupported } }
    var isPictureInPictureActive: Bool { onMain { session.isPictureInPictureActive } }
    func startPictureInPicture() { onMain { session.startPictureInPicture() } }
    func stopPictureInPicture() { onMain { session.stopPictureInPicture() } }

    func mediaInfo() -> [String: Any] { onMain { session.mediaInfo() } }
    func chapters() -> [[String: Any]] { onMain { session.chapterList() } }

    /// Ends a session left playing in Picture in Picture after its screen closed.
    @objc static func closeParkedPictureInPicture() {
        onMain { AetherEngineHost.shared.parkedSession?.endParkedSession() }
    }
}

// MARK: - Session

private struct PendingExternalSubtitle {
    let url: String
    let name: String?
    let language: String?
    let headers: [String: String]
    let select: Bool
}

/// One player screen's use of the shared engine.
@MainActor
final class AetherPlayerSession: NSObject, AVPictureInPictureControllerDelegate {
    let containerView = AetherContainerView()
    var onSubtitleText: ((String) -> Void)?
    var onPictureInPictureChanged: ((Bool) -> Void)?

    private var engine: AetherEngine?
    private var cancellables: Set<AnyCancellable> = []
    private var loadTask: Task<Void, Never>?
    private var lastURL: URL?
    private var lastOptions: [String: Any] = [:]
    private var loadedOptions = LoadOptions()
    private var hasLoadedOnce = false
    private var loadFailure: String?
    private var wantsPlay = true
    private var destroyed = false
    private var parked = false

    private var subtitleDelay: Double = 0
    private var lastSubtitleText = ""
    private var lastImageCueIDs: [Int] = []
    private var externalSubtitleURLs: [Int: String] = [:]
    private var pendingExternalSubtitles: [PendingExternalSubtitle] = []
    private var nightMode = false

    private var desiredRate: Float = 1
    private var desiredVolume: Float = 1
    private var muted = false

    private var liveResetAttempts = 0
    private var liveResetTask: Task<Void, Never>?
    private var lastLiveResetAt: TimeInterval = 0
    private static let liveResetLimit = 4

    private var pictureInPictureController: AVPictureInPictureController?
    private var pictureInPictureLayer: AnyObject?
    private(set) var isPictureInPictureActive = false

    override init() {
        super.init()
        containerView.onLayout = { [weak self] in self?.layoutImageSubtitles() }
    }

    // MARK: Ownership

    private func claimEngine() throws -> AetherEngine {
        let host = AetherEngineHost.shared
        let engine = try host.obtain()
        if let parked = host.parkedSession, parked !== self {
            parked.endParkedSession()
        }
        if let previous = host.owner, previous !== self {
            previous.releaseEngine(stopping: false)
        }
        host.owner = self
        if self.engine == nil {
            self.engine = engine
            engine.bind(view: containerView.playerView)
            subscribe(to: engine)
        }
        return engine
    }

    private var ownsEngine: Bool { AetherEngineHost.shared.owner === self && engine != nil }

    /// Lets go of the engine; `stopping` ends the playback too (only the owner may).
    fileprivate func releaseEngine(stopping: Bool) {
        guard let engine else { return }
        cancellables.removeAll()
        loadTask?.cancel()
        loadTask = nil
        liveResetTask?.cancel()
        liveResetTask = nil
        tearDownPictureInPicture()
        if AetherEngineHost.shared.owner === self {
            if stopping { engine.stop() }
            AetherEngineHost.shared.owner = nil
        }
        engine.unbind(view: containerView.playerView)
        self.engine = nil
        clearSubtitles()
    }

    // MARK: Observation

    private func subscribe(to engine: AetherEngine) {
        cancellables.removeAll()

        // Cues: the list around the playhead, and the playhead itself (about 10 Hz).
        engine.$subtitleCues
            .receive(on: DispatchQueue.main)
            .sink { [weak self] _ in MainActor.assumeIsolated { self?.refreshSubtitles() } }
            .store(in: &cancellables)
        engine.clock.$sourceTime
            .receive(on: DispatchQueue.main)
            .sink { [weak self] _ in MainActor.assumeIsolated { self?.refreshSubtitles() } }
            .store(in: &cancellables)

        // Picture in Picture follows the route: the player layer natively, the engine's source in software.
        engine.$videoRoute
            .receive(on: DispatchQueue.main)
            .sink { [weak self] _ in MainActor.assumeIsolated { self?.rebuildPictureInPicture() } }
            .store(in: &cancellables)
        engine.$currentAVPlayer
            .receive(on: DispatchQueue.main)
            .sink { [weak self] _ in MainActor.assumeIsolated { self?.rebuildPictureInPicture() } }
            .store(in: &cancellables)
        engine.$softwarePiPSource
            .receive(on: DispatchQueue.main)
            .sink { [weak self] _ in MainActor.assumeIsolated { self?.rebuildPictureInPicture() } }
            .store(in: &cancellables)
        engine.$softwareDisplaySize
            .receive(on: DispatchQueue.main)
            .sink { [weak self] _ in MainActor.assumeIsolated { self?.layoutImageSubtitles() } }
            .store(in: &cancellables)

        // Live TV: a channel the engine cannot revive itself asks for a retune.
        engine.liveSourceReset
            .receive(on: DispatchQueue.main)
            .sink { [weak self] in MainActor.assumeIsolated { self?.handleLiveSourceReset() } }
            .store(in: &cancellables)
        engine.liveSourceReplayExhausted
            .receive(on: DispatchQueue.main)
            .sink { [weak self] in MainActor.assumeIsolated { self?.handleLiveSourceReset() } }
            .store(in: &cancellables)
    }

    // MARK: Loading

    func load(url urlString: String, options: [String: Any]) {
        guard !destroyed else { return }
        guard let url = URL(string: urlString) ?? URL(string: urlString.addingPercentEncoding(withAllowedCharacters: .urlFragmentAllowed) ?? "") else {
            loadFailure = "Invalid URL"
            return
        }
        lastURL = url
        lastOptions = options
        liveResetAttempts = 0
        wantsPlay = (options[NuvioAetherLoadOption.autoplay] as? Bool) ?? wantsPlay
        startLoad(url: url, options: options, startSeconds: options[NuvioAetherLoadOption.startSeconds] as? Double)
    }

    private func startLoad(url: URL, options: [String: Any], startSeconds: Double?) {
        let engine: AetherEngine
        do {
            engine = try claimEngine()
        } catch {
            loadFailure = "AetherEngine could not start: \(error.localizedDescription)"
            return
        }
        loadFailure = nil
        hasLoadedOnce = false
        clearSubtitles()
        externalSubtitleURLs.removeAll()
        let loadOptions = makeLoadOptions(options)
        loadedOptions = loadOptions
        engine.volume = muted ? 0 : desiredVolume

        loadTask?.cancel()
        loadTask = Task { @MainActor [weak self] in
            do {
                _ = try await engine.load(
                    url: url,
                    startPosition: (startSeconds ?? 0) > 0 ? startSeconds : nil,
                    options: loadOptions
                )
                guard let self, !Task.isCancelled, self.ownsEngine else { return }
                self.hasLoadedOnce = true
                self.indexExternalSubtitles()
                let pending = self.pendingExternalSubtitles
                self.pendingExternalSubtitles.removeAll()
                pending.forEach { self.apply($0, on: engine) }
                if self.desiredRate != 1 { engine.setRate(self.desiredRate) }
                if self.wantsPlay { engine.play() } else { engine.pause() }
            } catch is CancellationError {
                // A newer load replaced this one.
            } catch {
                guard let self, self.ownsEngine else { return }
                self.loadFailure = error.localizedDescription
            }
        }
    }

    private func makeLoadOptions(_ options: [String: Any]) -> LoadOptions {
        var load = LoadOptions()
        load.autoplay = (options[NuvioAetherLoadOption.autoplay] as? Bool) ?? true
        load.httpHeaders = options[NuvioAetherLoadOption.headers] as? [String: String] ?? [:]

        let isLive = (options[NuvioAetherLoadOption.isLive] as? Bool) ?? false
        if isLive {
            load.isLive = true
            // Pause and rewind Live TV for up to 30 minutes.
            load.dvrWindowSeconds = 1800
            // Live channels are where a provider's connection limit bites: one connection, no side requests.
            load.maxConcurrentSourceRequests = 1
        }

        if let languages = options[NuvioAetherLoadOption.preferredAudioLanguages] as? [String], !languages.isEmpty {
            load.preferredAudioLanguages = languages
        }

        if let subtitles = options[NuvioAetherLoadOption.subtitles] as? [[String: Any]] {
            load.externalSubtitles = subtitles.compactMap { entry in
                guard let raw = entry["url"] as? String, let url = URL(string: raw) else { return nil }
                let name = (entry["name"] as? String).flatMap { $0.isEmpty ? nil : $0 }
                let language = (entry["language"] as? String).flatMap { $0.isEmpty ? nil : $0 }
                let headers = entry["headers"] as? [String: String]
                return ExternalSubtitleTrack(url: url, name: name, language: language,
                                             httpHeaders: headers?.isEmpty == false ? headers : nil)
            }
        }

        if let keys = options[NuvioAetherLoadOption.clearKeys] as? String {
            load.decryption = Self.clearKeyDecryption(keys)
        }

        if (options[NuvioAetherLoadOption.softwareDecode] as? Bool) == true {
            load.preferredDecodePath = .software
        }
        if let peak = options[NuvioAetherLoadOption.toneMapPeakNits] as? Double, peak > 0 {
            load.videoProcessing = VideoProcessingOptions(targetPeakNits: peak)
        }
        load.deinterlaceDecomb = (options[NuvioAetherLoadOption.deinterlaceDecomb] as? Bool) ?? false
        load.upscalesLowResolutionVideo = (options[NuvioAetherLoadOption.upscaleLowResolution] as? Bool) ?? false
        if (options[NuvioAetherLoadOption.losslessAudioBridge] as? Bool) == true {
            load.audioBridgeMode = .lossless
        }
        if let delay = options[NuvioAetherLoadOption.audioDelaySeconds] as? Double, delay.isFinite {
            load.audioDelaySeconds = delay
        }
        nightMode = (options[NuvioAetherLoadOption.nightMode] as? Bool) ?? nightMode
        if nightMode {
            var shaping = AudioShaping()
            shaping.compressor = .night
            load.audioShaping = shaping
        }
        return load
    }

    /// `kid:key,kid:key` (hex) or a bare 32-digit key.
    private static func clearKeyDecryption(_ raw: String) -> ClearKeyDecryption? {
        let entries = raw.split(whereSeparator: { $0 == "," || $0 == ";" || $0 == " " })
        var byKeyID: [Data: Data] = [:]
        var defaultKey: Data?
        for entry in entries {
            let parts = entry.split(separator: ":", maxSplits: 1).map(String.init)
            if parts.count == 2, let kid = hexData(parts[0]), let key = hexData(parts[1]) {
                byKeyID[kid] = key
            } else if parts.count == 1, let key = hexData(parts[0]) {
                defaultKey = key
            }
        }
        // A single key also decrypts streams that do not name their key ID.
        if defaultKey == nil, byKeyID.count == 1 { defaultKey = byKeyID.values.first }
        return ClearKeyDecryption(defaultKey: defaultKey, keysByKeyID: byKeyID)
    }

    private static func hexData(_ value: String) -> Data? {
        let hex = value.replacingOccurrences(of: "-", with: "").trimmingCharacters(in: .whitespaces)
        guard hex.count == 32 else { return nil }
        var data = Data(capacity: 16)
        var index = hex.startIndex
        while index < hex.endIndex {
            let next = hex.index(index, offsetBy: 2)
            guard let byte = UInt8(hex[index..<next], radix: 16) else { return nil }
            data.append(byte)
            index = next
        }
        return data
    }

    func retry() {
        guard let url = lastURL else { return }
        let resume = hasLoadedOnce && !(engine?.isLive ?? false) ? positionSeconds : nil
        liveResetAttempts = 0
        startLoad(url: url, options: lastOptions, startSeconds: resume ?? (lastOptions[NuvioAetherLoadOption.startSeconds] as? Double))
    }

    private func handleLiveSourceReset() {
        guard ownsEngine, let engine, let url = lastURL else { return }
        let now = ProcessInfo.processInfo.systemUptime
        if now - lastLiveResetAt > 120 { liveResetAttempts = 0 }
        lastLiveResetAt = now
        guard liveResetAttempts < Self.liveResetLimit else {
            loadFailure = "The channel stopped and could not be reconnected."
            return
        }
        liveResetAttempts += 1
        let attempt = liveResetAttempts
        liveResetTask?.cancel()
        liveResetTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(attempt) * 1_500_000_000)
            guard let self, !Task.isCancelled, self.ownsEngine else { return }
            // Renew in place and keep the DVR window; otherwise retune the same URL.
            if !engine.retryLiveSourceRecovery() {
                self.startLoad(url: url, options: self.lastOptions, startSeconds: nil)
            }
        }
    }

    // MARK: Transport

    func play() {
        wantsPlay = true
        guard ownsEngine, let engine else { return }
        if case .ended = engine.state, let url = lastURL {
            startLoad(url: url, options: lastOptions, startSeconds: nil)
            return
        }
        engine.play()
    }

    func pause() {
        wantsPlay = false
        guard ownsEngine, let engine else { return }
        engine.pause()
    }

    func seek(to seconds: Double, exact: Bool) {
        guard ownsEngine, let engine else { return }
        let target = max(0, seconds)
        Task { @MainActor in await engine.seek(to: target, exact: exact) }
    }

    func seekToLiveEdge() {
        guard ownsEngine, let engine else { return }
        Task { @MainActor in await engine.seekToLiveEdge() }
    }

    func stop() {
        guard ownsEngine, let engine else { return }
        loadTask?.cancel()
        engine.stop()
    }

    func destroy() {
        guard !destroyed else { return }
        if isPictureInPictureActive, ownsEngine {
            // Keep playing in the Picture in Picture window; it ends the session when it closes.
            parked = true
            AetherEngineHost.shared.parkedSession = self
            onSubtitleText = nil
            return
        }
        destroyed = true
        releaseEngine(stopping: true)
        onSubtitleText = nil
        onPictureInPictureChanged = nil
    }

    fileprivate func endParkedSession() {
        if AetherEngineHost.shared.parkedSession === self {
            AetherEngineHost.shared.parkedSession = nil
        }
        guard parked else { return }
        parked = false
        pictureInPictureController?.stopPictureInPicture()
        destroyed = true
        releaseEngine(stopping: true)
        onPictureInPictureChanged = nil
    }

    // MARK: State

    var phaseName: String {
        guard let engine, ownsEngine else { return loadFailure == nil ? "idle" : "error" }
        if loadFailure != nil { return "error" }
        switch engine.playbackPhase {
        case .idle: return "idle"
        case .loading: return "loading"
        case .playing: return "playing"
        case .paused: return "paused"
        case .seeking: return "seeking"
        case .rebuffering: return "rebuffering"
        case .stalled: return "stalled"
        case .ended: return "ended"
        case .error: return "error"
        }
    }

    var isOpening: Bool {
        guard ownsEngine, let engine, loadFailure == nil else { return lastURL != nil && loadFailure == nil }
        return !engine.hasFirstFrameReadyForDisplay && !engine.isSessionReady
    }

    var isLoading: Bool {
        guard ownsEngine, let engine, loadFailure == nil else { return lastURL != nil && loadFailure == nil }
        switch engine.playbackPhase {
        case .loading, .seeking, .rebuffering, .stalled: return true
        case .playing, .paused: return !engine.hasFirstFrameReadyForDisplay && engine.audioDelivery != .noAudioInSource && !(engine.videoRoute == .audio)
        default: return false
        }
    }

    var isPlaying: Bool {
        guard ownsEngine, let engine else { return false }
        if case .playing = engine.state { return true }
        return false
    }

    var isEnded: Bool {
        guard ownsEngine, let engine else { return false }
        if case .ended = engine.state { return true }
        return false
    }

    var isLiveSession: Bool { ownsEngine && (engine?.isLive ?? false) }

    var positionSeconds: Double {
        guard ownsEngine, let engine else { return 0 }
        let value = engine.clock.currentTime
        return value.isFinite ? max(0, value) : 0
    }

    var durationSeconds: Double {
        guard ownsEngine, let engine else { return 0 }
        if engine.isLive {
            // A live channel has no length; with DVR the seekable window ends at the live edge.
            return engine.clock.seekableLiveRange?.upperBound ?? 0
        }
        let value = engine.duration
        return value.isFinite ? max(0, value) : 0
    }

    var bufferedSeconds: Double {
        guard ownsEngine, let engine else { return 0 }
        let value = engine.clock.bufferedPosition
        return value.isFinite ? max(0, value) : 0
    }

    var errorMessage: String {
        if let loadFailure { return loadFailure }
        guard ownsEngine, let engine else { return "" }
        if case .error(let message) = engine.state { return message }
        return ""
    }

    var videoSize: (width: Int, height: Int) {
        guard ownsEngine, let engine else { return (0, 0) }
        if let size = engine.softwareDisplaySize, size.width > 0, size.height > 0 {
            return (Int(size.width), Int(size.height))
        }
        if let item = engine.currentAVPlayerItem {
            let size = item.presentationSize
            if size.width > 0, size.height > 0 { return (Int(size.width), Int(size.height)) }
        }
        return (Int(engine.sourceVideoWidth), Int(engine.sourceVideoHeight))
    }

    var isHdr: Bool {
        guard ownsEngine, let engine else { return false }
        return engine.videoFormat != .sdr || engine.sourceVideoFormat != .sdr
    }

    var networkBytesPerSecond: Int64 {
        guard ownsEngine, let mbps = engine?.liveTelemetry?.networkThroughputMbps, mbps.isFinite, mbps >= 0 else {
            return -1
        }
        return Int64(mbps * 1_000_000 / 8)
    }

    var rate: Float {
        get { desiredRate }
        set {
            let clamped = max(0.25, min(newValue, 4))
            desiredRate = clamped
            guard ownsEngine, let engine else { return }
            engine.setRate(min(clamped, engine.maxSupportedRate))
        }
    }

    var volume: Float {
        get { desiredVolume }
        set {
            desiredVolume = max(0, min(newValue, 1))
            if ownsEngine, let engine, !muted { engine.volume = desiredVolume }
        }
    }

    var isMuted: Bool {
        get { muted }
        set {
            muted = newValue
            if ownsEngine, let engine { engine.volume = newValue ? 0 : desiredVolume }
        }
    }

    // MARK: Tracks

    func audioTrackList() -> [[String: Any]] {
        guard ownsEngine, let engine else { return [] }
        let selected = engine.activeAudioTrackIndex
        return engine.audioTracks.map { track in
            var entry = Self.describe(track)
            entry["isSelected"] = track.id == selected
            return entry
        }
    }

    func subtitleTrackList() -> [[String: Any]] {
        guard ownsEngine, let engine else { return [] }
        let selected = engine.isSubtitleActive ? engine.activeSubtitleTrackIndex : nil
        return engine.subtitleTracks.map { track in
            var entry = Self.describe(track)
            entry["isSelected"] = track.id == selected
            if let url = externalSubtitleURLs[track.id] { entry["url"] = url }
            return entry
        }
    }

    private static func describe(_ track: TrackInfo) -> [String: Any] {
        [
            "id": track.id,
            "name": track.name,
            "codec": track.codec,
            "language": track.language ?? "",
            "channels": track.channels,
            "isDefault": track.isDefault,
            "isForced": track.isForced,
            "isAtmos": track.isAtmos,
            "isDTSX": track.isDTSX,
            "isCommentary": track.isCommentary,
            "isHearingImpaired": track.isHearingImpaired,
            "isExternal": track.isExternal,
        ]
    }

    func selectAudioTrack(id: Int) {
        guard ownsEngine, let engine, engine.activeAudioTrackIndex != id else { return }
        engine.selectAudioTrack(index: id)
    }

    func selectAudioLanguage(_ languages: [String]) {
        guard ownsEngine, let engine, !languages.isEmpty else { return }
        let wanted = languages.map { $0.lowercased() }
        for language in wanted {
            if let track = engine.audioTracks.first(where: { Self.languageMatches($0.language, language) }) {
                if engine.activeAudioTrackIndex != track.id { engine.selectAudioTrack(index: track.id) }
                return
            }
        }
    }

    private static func languageMatches(_ trackLanguage: String?, _ wanted: String) -> Bool {
        guard let trackLanguage = trackLanguage?.lowercased(), !trackLanguage.isEmpty else { return false }
        if trackLanguage == wanted { return true }
        let a = Locale(identifier: trackLanguage).language.languageCode?.identifier
        let b = Locale(identifier: wanted).language.languageCode?.identifier
        return a != nil && a == b
    }

    func selectSubtitleTrack(id: Int) {
        guard ownsEngine, let engine else { return }
        if id < 0 {
            engine.clearSubtitle()
        } else {
            engine.selectSubtitleTrack(index: id)
        }
        refreshSubtitles()
    }

    func addExternalSubtitle(url urlString: String, name: String?, language: String?, headers: [String: String], select: Bool) {
        let pending = PendingExternalSubtitle(url: urlString, name: name, language: language, headers: headers, select: select)
        guard hasLoadedOnce, ownsEngine, let engine else {
            pendingExternalSubtitles.removeAll { $0.url == urlString }
            pendingExternalSubtitles.append(pending)
            return
        }
        apply(pending, on: engine)
    }

    private func apply(_ subtitle: PendingExternalSubtitle, on engine: AetherEngine) {
        if let existing = externalSubtitleURLs.first(where: { $0.value == subtitle.url })?.key {
            if subtitle.select { selectSubtitleTrack(id: existing) }
            return
        }
        let url: URL = subtitle.url.hasPrefix("/")
            ? URL(fileURLWithPath: subtitle.url)
            : (URL(string: subtitle.url) ?? URL(fileURLWithPath: subtitle.url))
        let track = engine.addExternalSubtitleTrack(ExternalSubtitleTrack(
            url: url,
            name: subtitle.name?.isEmpty == false ? subtitle.name : nil,
            language: subtitle.language?.isEmpty == false ? subtitle.language : nil,
            httpHeaders: subtitle.headers.isEmpty ? nil : subtitle.headers
        ))
        externalSubtitleURLs[track.id] = subtitle.url
        if subtitle.select { selectSubtitleTrack(id: track.id) }
    }

    func replaceExternalSubtitle(replacedUrl: String, path: String) {
        guard hasLoadedOnce, ownsEngine, let engine else {
            pendingExternalSubtitles.removeAll { $0.url == replacedUrl }
            addExternalSubtitle(url: path, name: nil, language: nil, headers: [:], select: true)
            return
        }
        let replacedID = externalSubtitleURLs.first(where: { $0.value == replacedUrl })?.key
        let replacedTrack = engine.subtitleTracks.first(where: { $0.id == replacedID })
        let name = replacedTrack?.name.isEmpty == false
            ? replacedTrack?.name
            : (replacedUrl as NSString).lastPathComponent
        apply(PendingExternalSubtitle(url: path, name: name, language: replacedTrack?.language,
                                      headers: [:], select: true), on: engine)
        let earlierCopyPrefix = (path as NSString).deletingLastPathComponent + "/autosync_"
        let stale = externalSubtitleURLs.filter { _, url in
            url != path && (url == replacedUrl || url.hasPrefix(earlierCopyPrefix))
        }
        for id in stale.keys {
            externalSubtitleURLs[id] = nil
            engine.removeExternalSubtitleTrack(id: id)
        }
        refreshSubtitles()
    }

    func removeExternalSubtitles(selectTrackId: Int) {
        pendingExternalSubtitles.removeAll()
        guard ownsEngine, let engine else { return }
        for id in externalSubtitleURLs.keys {
            engine.removeExternalSubtitleTrack(id: id)
        }
        externalSubtitleURLs.removeAll()
        selectSubtitleTrack(id: selectTrackId)
    }

    /// Maps the subtitles declared at load to their track ids, so the app can tell them apart by URL.
    private func indexExternalSubtitles() {
        guard let engine else { return }
        let declared = loadedOptions.externalSubtitles
        let external = engine.subtitleTracks.filter(\.isExternal)
        for (track, source) in zip(external, declared) where externalSubtitleURLs[track.id] == nil {
            externalSubtitleURLs[track.id] = source.url.absoluteString
        }
    }

    func setSubtitleDelay(_ seconds: Double) {
        subtitleDelay = seconds.isFinite ? seconds : 0
        engine?.setSoftwareSubtitleDelay(subtitleDelay)
        refreshSubtitles()
    }

    func setAudioDelay(_ seconds: Double) {
        guard ownsEngine, let engine, seconds.isFinite else { return }
        engine.setAudioDelay(seconds)
    }

    // MARK: Picture and sound

    func setResizeMode(_ mode: Int) {
        let gravity: AVLayerVideoGravity
        switch mode {
        case 1: gravity = .resize
        case 2: gravity = .resizeAspectFill
        default: gravity = .resizeAspect
        }
        containerView.videoGravity = gravity
        engine?.videoGravity = gravity
        layoutImageSubtitles()
    }

    func setZoom(_ scale: Double) {
        containerView.zoom = CGFloat(min(max(scale, 0.25), 4.0))
    }

    func setNightMode(_ enabled: Bool) {
        guard nightMode != enabled else { return }
        nightMode = enabled
        guard ownsEngine, let engine else { return }
        var shaping = engine.audioShaping
        shaping.compressor = enabled ? .night : nil
        engine.setAudioShaping(shaping)
    }

    // MARK: Subtitles

    private func clearSubtitles() {
        lastImageCueIDs = []
        containerView.setImageCues([], videoRect: .zero)
        if !lastSubtitleText.isEmpty {
            lastSubtitleText = ""
            onSubtitleText?("")
        }
    }

    private func activeCues() -> [SubtitleCue] {
        guard ownsEngine, let engine else { return [] }
        let time = engine.clock.sourceTime - subtitleDelay
        return engine.subtitleCues.filter { $0.startTime <= time && time < $0.endTime }
    }

    private func refreshSubtitles() {
        let cues = activeCues()
        var events: [String] = []
        var images: [SubtitleImage] = []
        var imageIDs: [Int] = []
        for cue in cues {
            switch cue.body {
            case .text(let text):
                let event = Self.assEvent(text: Self.escape(text), placement: cue.placement)
                if !event.isEmpty { events.append(event) }
            case .richText(let runs):
                let event = Self.assEvent(text: Self.assRuns(runs), placement: cue.placement)
                if !event.isEmpty { events.append(event) }
            case .image(let image):
                images.append(image)
                imageIDs.append(cue.id)
            }
        }
        let text = events.joined(separator: "\n")
        if text != lastSubtitleText {
            lastSubtitleText = text
            onSubtitleText?(text)
        }
        if imageIDs != lastImageCueIDs {
            lastImageCueIDs = imageIDs
            containerView.setImageCues(images, videoRect: currentVideoRect())
        }
    }

    private func layoutImageSubtitles() {
        guard !lastImageCueIDs.isEmpty else { return }
        let cues = activeCues().compactMap { cue -> SubtitleImage? in
            if case .image(let image) = cue.body { return image }
            return nil
        }
        containerView.setImageCues(cues, videoRect: currentVideoRect())
    }

    /// Where the picture sits in the content view, for picture subtitles.
    private func currentVideoRect() -> CGRect {
        let bounds = containerView.contentView.bounds
        guard bounds.width > 0, bounds.height > 0 else { return .zero }
        if let layer = engine?.nativePlayerLayer, layer.videoRect.width > 0, layer.videoRect.height > 0 {
            return containerView.contentView.layer.convert(layer.videoRect, from: layer)
        }
        let size = videoSize
        guard size.width > 0, size.height > 0 else { return bounds }
        let picture = CGSize(width: size.width, height: size.height)
        switch containerView.videoGravity {
        case .resize:
            return bounds
        case .resizeAspectFill:
            let scale = max(bounds.width / picture.width, bounds.height / picture.height)
            let fitted = CGSize(width: picture.width * scale, height: picture.height * scale)
            return CGRect(x: bounds.midX - fitted.width / 2, y: bounds.midY - fitted.height / 2,
                          width: fitted.width, height: fitted.height)
        default:
            return AVMakeRect(aspectRatio: picture, insideRect: bounds)
        }
    }

    private static func escape(_ text: String) -> String {
        text.replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\n", with: "\\N")
    }

    private static func assEvent(text: String, placement: SubtitleTextPlacement?) -> String {
        guard !text.replacingOccurrences(of: "\\N", with: "").trimmingCharacters(in: .whitespaces).isEmpty else {
            return ""
        }
        if let alignment = placement?.alignment, (1...9).contains(alignment), alignment != 2 {
            return "{\\an\(alignment)}" + text
        }
        return text
    }

    /// Styled runs as ASS override tags, which the app's subtitle overlay reads (bold, italic, underline, colour).
    private static func assRuns(_ runs: [SubtitleTextRun]) -> String {
        var out = ""
        for run in runs where !run.text.isEmpty {
            var tags = "\\r"
            if run.isBold { tags += "\\b1" }
            if run.isItalic { tags += "\\i1" }
            if run.isUnderlined { tags += "\\u1" }
            if let color = run.color, !(color.r == 255 && color.g == 255 && color.b == 255) {
                tags += String(format: "\\c&H%02X%02X%02X&", UInt32(color.b), UInt32(color.g), UInt32(color.r))
            }
            out += "{" + tags + "}" + escape(run.text)
        }
        return out
    }

    // MARK: Picture in Picture

    var isPictureInPictureSupported: Bool {
        AVPictureInPictureController.isPictureInPictureSupported() && pictureInPictureController != nil
    }

    func startPictureInPicture() {
        rebuildPictureInPicture()
        guard let controller = pictureInPictureController, controller.isPictureInPicturePossible else { return }
        controller.startPictureInPicture()
    }

    func stopPictureInPicture() {
        pictureInPictureController?.stopPictureInPicture()
    }

    private func rebuildPictureInPicture() {
        guard ownsEngine, let engine, AVPictureInPictureController.isPictureInPictureSupported() else {
            if !isPictureInPictureActive { tearDownPictureInPicture() }
            return
        }
        if let layer = engine.nativePlayerLayer {
            guard pictureInPictureLayer !== layer else { return }
            if isPictureInPictureActive { return }
            tearDownPictureInPicture()
            let controller = AVPictureInPictureController(playerLayer: layer)
            install(controller, layer: layer)
        } else if let source = engine.softwarePiPSource {
            guard pictureInPictureLayer !== source.layer else { return }
            tearDownPictureInPicture()
            if let controller = source.makePictureInPictureController() {
                install(controller, layer: source.layer)
            }
        } else if !isPictureInPictureActive {
            tearDownPictureInPicture()
        }
    }

    private func install(_ controller: AVPictureInPictureController?, layer: AnyObject) {
        guard let controller else { return }
        controller.delegate = self
        controller.canStartPictureInPictureAutomaticallyFromInline = true
        pictureInPictureController = controller
        pictureInPictureLayer = layer
    }

    private func tearDownPictureInPicture() {
        pictureInPictureController?.delegate = nil
        pictureInPictureController = nil
        pictureInPictureLayer = nil
        if isPictureInPictureActive {
            isPictureInPictureActive = false
            engine?.pictureInPictureActive = false
            onPictureInPictureChanged?(false)
        }
    }

    nonisolated func pictureInPictureControllerWillStartPictureInPicture(_ controller: AVPictureInPictureController) {
        MainActor.assumeIsolated {
            isPictureInPictureActive = true
            engine?.pictureInPictureActive = true
            onPictureInPictureChanged?(true)
        }
    }

    nonisolated func pictureInPictureControllerDidStopPictureInPicture(_ controller: AVPictureInPictureController) {
        MainActor.assumeIsolated { pictureInPictureEnded() }
    }

    nonisolated func pictureInPictureController(
        _ controller: AVPictureInPictureController,
        failedToStartPictureInPictureWithError error: Error
    ) {
        MainActor.assumeIsolated { pictureInPictureEnded() }
    }

    nonisolated func pictureInPictureController(
        _ controller: AVPictureInPictureController,
        restoreUserInterfaceForPictureInPictureStopWithCompletionHandler completionHandler: @escaping (Bool) -> Void
    ) {
        completionHandler(true)
    }

    private func pictureInPictureEnded() {
        isPictureInPictureActive = false
        engine?.pictureInPictureActive = false
        onPictureInPictureChanged?(false)
        if parked { endParkedSession() }
    }

    // MARK: Info

    func mediaInfo() -> [String: Any] {
        guard ownsEngine, let engine else { return ["engine": "AetherEngine"] }
        let audio = engine.audioTracks.first(where: { $0.id == engine.activeAudioTrackIndex })
        let stream = engine.sourceVideoStreamFormat
        let hdrFormat: String
        switch engine.sourceVideoFormat {
        case .dolbyVision: hdrFormat = "dolby_vision"
        case .hdr10, .hdr10Plus: hdrFormat = "hdr"
        case .hlg: hdrFormat = "hlg"
        case .sdr: hdrFormat = "sdr"
        }
        let gamma: String
        switch engine.sourceVideoFormat {
        case .hlg: gamma = "hlg"
        case .sdr: gamma = stream?.transfer ?? "bt.1886"
        default: gamma = "pq"
        }
        let size = videoSize
        let fps = engine.sourceVideoFrameRate ?? 0
        let audioCodec = audio?.codec ?? ""
        let audioProfile = audio?.isAtmos == true ? "Dolby Atmos" : (audio?.isDTSX == true ? "DTS:X" : "")
        let route: String
        switch engine.videoRoute {
        case .remoteBypass: route = "AVPlayer (direct)"
        case .loopback: route = "AVPlayer"
        case .software: route = "software"
        case .audio: route = "audio only"
        default: route = ""
        }
        return [
            "engine": "AetherEngine \(AetherEngine.version)",
            "filename": lastURL?.lastPathComponent ?? "",
            "videoCodec": engine.sourceVideoCodecName ?? "",
            "videoDecoder": engine.activeVideoDecoder ?? "",
            "dvProfile": engine.sourceDVProfile.map { "\($0)" } ?? "",
            "codecProfile": stream?.profile ?? "",
            "hdrFormat": hdrFormat,
            "gamma": gamma,
            "primaries": stream?.colorPrimaries ?? "",
            "colorLevels": stream?.range ?? "",
            "pixelFormat": stream?.pixelFormat ?? "",
            "videoWidth": size.width,
            "videoHeight": size.height,
            "fps": fps.isFinite ? fps : 0.0,
            "hwdecCurrent": route,
            "audioCodec": audioCodec,
            "audioProfile": audioProfile,
            "audioDecoder": engine.activeAudioDecoder ?? "",
            "audioChannels": (audio?.channels ?? 0) > 0 ? "\(audio!.channels)" : "",
            "audioSampleRate": (audio?.sampleRate ?? 0) > 0 ? "\(audio!.sampleRate)" : "",
            "audioLang": audio?.language ?? "",
            "videoBitrateKbps": engine.sourceVideoBitrate > 0 ? Int(engine.sourceVideoBitrate / 1000) : 0,
            "audioBitrateKbps": (audio?.bitrate ?? 0) > 0 ? Int(audio!.bitrate / 1000) : 0,
            "bitDepth": stream?.bitDepth ?? 0,
        ]
    }

    func chapterList() -> [[String: Any]] {
        guard ownsEngine, let engine else { return [] }
        let chapters = engine.mediaChapters.isEmpty ? engine.discChapters : engine.mediaChapters
        return chapters.map { ["title": $0.name, "start": $0.startSeconds] }
    }
}

// MARK: - View

/// The surface the app embeds: the engine's video view and the picture subtitles above it, inside a
/// content view that carries the zoom.
final class AetherContainerView: UIView {
    let contentView = UIView()
    let playerView = AetherPlayerView()
    private let imageSubtitleView = UIView()
    private var imageViews: [UIImageView] = []
    var onLayout: (@MainActor () -> Void)?

    var videoGravity: AVLayerVideoGravity = .resizeAspect

    var zoom: CGFloat = 1 {
        didSet {
            guard zoom != oldValue else { return }
            contentView.transform = CGAffineTransform(scaleX: zoom, y: zoom)
        }
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .black
        clipsToBounds = true
        contentView.backgroundColor = .black
        imageSubtitleView.isUserInteractionEnabled = false
        imageSubtitleView.backgroundColor = .clear
        addSubview(contentView)
        contentView.addSubview(playerView)
        contentView.addSubview(imageSubtitleView)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        // bounds + center, not frame: the content view may carry a zoom transform.
        contentView.bounds = CGRect(origin: .zero, size: bounds.size)
        contentView.center = CGPoint(x: bounds.midX, y: bounds.midY)
        playerView.frame = contentView.bounds
        imageSubtitleView.frame = contentView.bounds
        onLayout?()
    }

    /// Places picture subtitles: each canvas is mapped width-aligned and centred onto the picture.
    func setImageCues(_ images: [SubtitleImage], videoRect: CGRect) {
        while imageViews.count < images.count {
            let view = UIImageView()
            view.contentMode = .scaleToFill
            view.layer.magnificationFilter = .linear
            imageSubtitleView.addSubview(view)
            imageViews.append(view)
        }
        for (index, view) in imageViews.enumerated() {
            guard index < images.count, videoRect.width > 0, videoRect.height > 0 else {
                view.isHidden = true
                view.image = nil
                continue
            }
            let image = images[index]
            let canvas = image.canvasSize.width > 0 && image.canvasSize.height > 0 ? image.canvasSize : videoRect.size
            let scale = videoRect.width / canvas.width
            let canvasRect = CGRect(
                x: videoRect.minX,
                y: videoRect.midY - canvas.height * scale / 2,
                width: videoRect.width,
                height: canvas.height * scale
            )
            view.image = UIImage(cgImage: image.cgImage)
            view.frame = CGRect(
                x: canvasRect.minX + image.position.minX * canvasRect.width,
                y: canvasRect.minY + image.position.minY * canvasRect.height,
                width: image.position.width * canvasRect.width,
                height: image.position.height * canvasRect.height
            )
            view.isHidden = false
        }
    }
}
