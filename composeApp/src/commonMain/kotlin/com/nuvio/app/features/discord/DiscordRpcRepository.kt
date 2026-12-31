package com.nuvio.app.features.discord

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.core.sync.AppForegroundMonitor
import com.nuvio.app.core.sync.AppVisibility
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.simkl.generateSimklPkceMaterial
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.discord_rpc_activity_competing
import nuvio.composeapp.generated.resources.discord_rpc_activity_listening
import nuvio.composeapp.generated.resources.discord_rpc_activity_playing
import nuvio.composeapp.generated.resources.discord_rpc_activity_watching
import nuvio.composeapp.generated.resources.discord_rpc_button_imdb
import nuvio.composeapp.generated.resources.discord_rpc_presence_browsing
import nuvio.composeapp.generated.resources.discord_rpc_presence_live
import nuvio.composeapp.generated.resources.discord_rpc_presence_paused
import nuvio.composeapp.generated.resources.discord_rpc_presence_playing
import nuvio.composeapp.generated.resources.discord_rpc_status_dnd
import nuvio.composeapp.generated.resources.discord_rpc_status_idle
import nuvio.composeapp.generated.resources.discord_rpc_status_invisible
import nuvio.composeapp.generated.resources.discord_rpc_status_online
import nuvio.composeapp.generated.resources.discord_rpc_test_subtitle
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import kotlin.math.abs
import kotlin.time.Clock

internal enum class DiscordRpcActivityType(
    val value: Int,
    val labelRes: StringResource,
) {
    Watching(3, Res.string.discord_rpc_activity_watching),
    Playing(0, Res.string.discord_rpc_activity_playing),
    Listening(2, Res.string.discord_rpc_activity_listening),
    Competing(5, Res.string.discord_rpc_activity_competing),
    ;

    companion object {
        fun fromValue(value: Int): DiscordRpcActivityType =
            entries.firstOrNull { it.value == value } ?: Watching
    }
}

internal enum class DiscordRpcStatus(
    val value: String,
    val labelRes: StringResource,
) {
    Online("online", Res.string.discord_rpc_status_online),
    Idle("idle", Res.string.discord_rpc_status_idle),
    DoNotDisturb("dnd", Res.string.discord_rpc_status_dnd),
    Invisible("invisible", Res.string.discord_rpc_status_invisible),
    ;

    companion object {
        fun fromValue(value: String): DiscordRpcStatus =
            entries.firstOrNull { it.value == value } ?: Online
    }
}

@Serializable
internal data class DiscordRpcSettings(
    @SerialName("enabled")
    val enabled: Boolean = false,
    @SerialName("activity_type")
    val activityType: Int = DiscordRpcActivityType.Watching.value,
    @SerialName("status")
    val status: String = DiscordRpcStatus.Online.value,
    @SerialName("show_title_as_name")
    val showTitleAsName: Boolean = false,
    @SerialName("show_poster")
    val showPoster: Boolean = true,
    @SerialName("show_playback_state")
    val showPlaybackState: Boolean = true,
    @SerialName("show_timestamps")
    val showTimestamps: Boolean = true,
    @SerialName("hide_on_pause")
    val hideOnPause: Boolean = false,
    @SerialName("show_imdb_button")
    val showImdbButton: Boolean = true,
    @SerialName("show_browsing")
    val showBrowsing: Boolean = true,
)

@Serializable
internal data class DiscordRpcUser(
    @SerialName("id")
    val id: String,
    @SerialName("username")
    val username: String? = null,
    @SerialName("global_name")
    val globalName: String? = null,
    @SerialName("avatar")
    val avatar: String? = null,
) {
    val displayName: String
        get() = globalName?.takeIf { it.isNotBlank() } ?: username?.takeIf { it.isNotBlank() } ?: id

    val avatarUrl: String?
        get() = avatar?.takeIf { it.isNotBlank() }?.let { hash ->
            val extension = if (hash.startsWith("a_")) "gif" else "png"
            "https://cdn.discordapp.com/avatars/$id/$hash.$extension?size=128"
        }
}

internal data class DiscordRpcUiState(
    val isSupported: Boolean = false,
    val isLoggedIn: Boolean = false,
    val isLoggingIn: Boolean = false,
    val user: DiscordRpcUser? = null,
    val settings: DiscordRpcSettings = DiscordRpcSettings(),
    val connectionState: DiscordGatewayState = DiscordGatewayState.Idle,
    val tokenExpired: Boolean = false,
    val isPresenceActive: Boolean = false,
    val lastError: String? = null,
    val isTestActive: Boolean = false,
)

internal data class DiscordPlaybackInfo(
    val title: String,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isLive: Boolean = false,
    val imdbId: String? = null,
    val isTest: Boolean = false,
    val isBrowsing: Boolean = false,
) {
    val isPaused: Boolean
        get() = !isPlaying && !isLoading && !isBrowsing
}

internal object DiscordRpcRepository {
    private const val TAG = "DiscordRPC"
    private const val UPDATE_DEBOUNCE_MS = 1_000L
    private const val SEEK_TOLERANCE_MS = 3_000L
    private const val DURATION_BUCKET_MS = 5_000L
    private const val FAILURE_COOLDOWN_MS = 60_000L
    private const val MAX_FAILURE_COOLDOWN_MS = 15L * 60_000L
    private const val BACKGROUND_GRACE_MS = 3_000L
    private const val TEST_PRESENCE_DURATION_MS = 60_000L

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val httpClient: HttpClient by lazy { createApiHttpClient() }
    private val auth: DiscordAuth by lazy { DiscordAuth(httpClient) }
    private val refreshMutex = Mutex()
    private val loadLock = SynchronizedObject()

    private val browsing = DiscordPlaybackInfo(title = DiscordRpcConfig.APP_NAME, isBrowsing = true)

    private val _uiState = MutableStateFlow(DiscordRpcUiState())
    val uiState: StateFlow<DiscordRpcUiState> = _uiState.asStateFlow()

    private var hasLoaded = false
    private var credentials: DiscordCredentials? = null
    private var isObserving = false
    private var isAppVisible = false
    private var retryJob: Job? = null
    private var pendingLogin: DiscordPendingLogin? = null
    private var failureCount = 0

    /** Set when Discord rejected the access token, until a session with a new one is ready. */
    private var isTokenRejected = false
    private var playback: DiscordPlaybackInfo? = null
    private var rpc: DiscordRpc? = null
    private var rpcStateJob: Job? = null
    private var rpcErrorJob: Job? = null
    private var testJob: Job? = null
    private var updateJob: Job? = null
    private var lastSignature: Any? = null
    private var lastStartEpochMs: Long? = null
    private var lastHiddenReason: String? = null
    private var retryAfterEpochMs = 0L

    fun ensureLoaded() = synchronized(loadLock) {
        if (!hasLoaded) {
            load()
            hasLoaded = true
        }
    }

    private fun load() {
        val settings = DiscordRpcStorage.loadSettingsPayload()
            ?.let { payload -> runCatching { json.decodeFromString<DiscordRpcSettings>(payload) }.getOrNull() }
            ?: DiscordRpcSettings()
        val user = DiscordRpcStorage.loadUserPayload()
            ?.let { payload -> runCatching { json.decodeFromString<DiscordRpcUser>(payload) }.getOrNull() }
        credentials = DiscordRpcStorage.loadCredentialsPayload()
            ?.let { payload -> runCatching { json.decodeFromString<DiscordCredentials>(payload) }.getOrNull() }
        val removedLegacyLogin = runCatching { DiscordRpcStorage.removeLegacyToken() }.getOrDefault(false)
        if (removedLegacyLogin) DiscordRpcPlatform.clearLegacyLoginSession()
        val isLoggedIn = credentials != null
        _uiState.value = DiscordRpcUiState(
            isSupported = DiscordRpcPlatform.isSupported,
            isLoggedIn = isLoggedIn,
            user = user.takeIf { isLoggedIn },
            settings = settings,
            // Accounts from before the OAuth login have to log in again.
            tokenExpired = !isLoggedIn && user != null,
        )
    }

    /** Shows the browsing presence while the app is open and nothing is playing. */
    fun startObserving() {
        if (isObserving) return
        isObserving = true
        PlayerSettingsRepository.ensureLoaded()
        scope.launch {
            ensureLoaded()
            launch {
                // The platforms only let the main thread watch the app's lifecycle.
                AppForegroundMonitor.events().flowOn(Dispatchers.Main).collectLatest { visibility ->
                    // Opening the notification shade or switching apps briefly shouldn't drop the session.
                    if (visibility == AppVisibility.Background) delay(BACKGROUND_GRACE_MS)
                    isAppVisible = visibility == AppVisibility.Foreground
                    scheduleUpdate(force = false)
                }
            }
            launch {
                PlayerSettingsRepository.uiState
                    .map { it.privateViewingEnabled }
                    .distinctUntilChanged()
                    .collect { scheduleUpdate(force = false) }
            }
        }
    }

    /** Starts a login and returns the Discord page where the user approves it. */
    fun beginLogin(): String {
        ensureLoaded()
        val material = generateSimklPkceMaterial()
        val pending = DiscordPendingLogin(
            verifier = material.verifier,
            state = material.state,
            startedAtEpochMs = nowEpochMs(),
        )
        // Also kept in memory, so that the login only depends on the storage if the app is closed meanwhile.
        pendingLogin = pending
        runCatching { DiscordRpcStorage.savePendingLoginPayload(json.encodeToString(pending)) }
            .onFailure { InAppLogger.error(TAG, "Unable to save the pending login: ${it::class.simpleName}") }
        _uiState.update { it.copy(tokenExpired = false, lastError = null) }
        return buildDiscordAuthorizeUrl(material)
    }

    /** True when [url] was the login callback, whether or not the login succeeds. */
    fun handleAuthCallback(url: String): Boolean {
        val callback = parseDiscordAuthCallback(url) ?: return false
        ensureLoaded()
        val pending = pendingLogin ?: DiscordRpcStorage.loadPendingLoginPayload()
            ?.let { payload -> runCatching { json.decodeFromString<DiscordPendingLogin>(payload) }.getOrNull() }
        // Android can deliver the same link again, and any app can open it: only the login we started counts.
        if (pending == null || callback.state != pending.state) {
            InAppLogger.warn(TAG, "Ignoring a login callback that doesn't match a started login")
            return true
        }
        InAppLogger.info(TAG, "Login callback received")
        pendingLogin = null
        runCatching { DiscordRpcStorage.savePendingLoginPayload(null) }
        when {
            callback is DiscordAuthCallback.Error && callback.isDenied -> InAppLogger.info(TAG, "Login was cancelled")
            callback is DiscordAuthCallback.Error -> onLoginFailed("Discord login failed (${callback.error})")
            pending.isExpired(nowEpochMs()) -> onLoginFailed("The Discord login took too long")
            callback is DiscordAuthCallback.Code -> completeLogin(callback.code, pending.verifier)
        }
        return true
    }

    private fun completeLogin(code: String, verifier: String) {
        _uiState.update { it.copy(isLoggingIn = true, tokenExpired = false) }
        scope.launch {
            val newCredentials = try {
                auth.exchangeCode(code, verifier)
            } catch (error: DiscordAuthException) {
                onLoginFailed(error.message.orEmpty())
                return@launch
            }
            val user = fetchUser(newCredentials.authorization)
            stopRpc()
            saveCredentials(newCredentials)
            isTokenRejected = false
            resetFailures()
            val enabledSettings = _uiState.value.settings.copy(enabled = true)
            DiscordRpcStorage.saveSettingsPayload(json.encodeToString(enabledSettings))
            DiscordRpcStorage.saveUserPayload(user?.let { json.encodeToString(it) })
            InAppLogger.info(TAG, "Logged in")
            _uiState.update {
                it.copy(
                    isLoggedIn = true,
                    isLoggingIn = false,
                    user = user,
                    tokenExpired = false,
                    lastError = null,
                    settings = enabledSettings,
                )
            }
            scheduleUpdate(force = true)
        }
    }

    private fun onLoginFailed(message: String) {
        InAppLogger.warn(TAG, message)
        _uiState.update {
            it.copy(isLoggingIn = false, tokenExpired = !it.isLoggedIn, lastError = message)
        }
    }

    private fun saveCredentials(value: DiscordCredentials) {
        credentials = value
        runCatching { DiscordRpcStorage.saveCredentialsPayload(json.encodeToString(value)) }
            .onFailure { InAppLogger.error(TAG, "Unable to save Discord credentials: ${it::class.simpleName}") }
    }

    /** Credentials that Discord should accept, refreshed if needed. Null if the presence can't be shown now. */
    private suspend fun usableCredentials(): DiscordCredentials? = refreshMutex.withLock {
        val current = credentials ?: return@withLock null
        if (!current.needsRefresh(nowEpochMs())) return@withLock current
        try {
            // Discord replaces the refresh token, so the response must be stored even if this update is cancelled.
            withContext(NonCancellable) {
                val refreshed = auth.refresh(current)
                if (credentials === current) saveCredentials(refreshed)
            }
            credentials
        } catch (error: DiscordAuthException) {
            if (credentials !== current) return@withLock null
            InAppLogger.warn(TAG, "Unable to refresh the login: ${error.message}")
            _uiState.update { it.copy(lastError = error.message) }
            if (error.isGrantInvalid) signOut(expired = true) else onConnectionFailed(error.retryAfterMs)
            null
        }
    }

    fun logout() {
        ensureLoaded()
        scope.launch {
            signOut(expired = false)
        }
    }

    fun setEnabled(enabled: Boolean) = updateSettings { it.copy(enabled = enabled) }

    fun setActivityType(type: DiscordRpcActivityType) = updateSettings { it.copy(activityType = type.value) }

    fun setStatus(status: DiscordRpcStatus) = updateSettings { it.copy(status = status.value) }

    fun setShowTitleAsName(enabled: Boolean) = updateSettings { it.copy(showTitleAsName = enabled) }

    fun setShowPoster(enabled: Boolean) = updateSettings { it.copy(showPoster = enabled) }

    fun setShowPlaybackState(enabled: Boolean) = updateSettings { it.copy(showPlaybackState = enabled) }

    fun setShowTimestamps(enabled: Boolean) = updateSettings { it.copy(showTimestamps = enabled) }

    fun setHideOnPause(enabled: Boolean) = updateSettings { it.copy(hideOnPause = enabled) }

    fun setShowImdbButton(enabled: Boolean) = updateSettings { it.copy(showImdbButton = enabled) }

    fun setShowBrowsing(enabled: Boolean) = updateSettings { it.copy(showBrowsing = enabled) }

    fun updatePlayback(info: DiscordPlaybackInfo) {
        ensureLoaded()
        scope.launch {
            if (testJob != null) {
                testJob?.cancel()
                testJob = null
                _uiState.update { it.copy(isTestActive = false) }
            }
            playback = info
            scheduleUpdate(force = false)
        }
    }

    fun clearPlayback() {
        scope.launch {
            InAppLogger.debug(TAG, "Playback cleared")
            playback = null
            scheduleUpdate(force = false)
        }
    }

    fun sendTestPresence() {
        ensureLoaded()
        scope.launch {
            if (credentials == null) return@launch
            val currentPlayback = playback
            if (currentPlayback != null && !currentPlayback.isTest) {
                scheduleUpdate(force = true)
                return@launch
            }
            testJob?.cancel()
            playback = DiscordPlaybackInfo(
                title = DiscordRpcConfig.APP_NAME,
                subtitle = getString(Res.string.discord_rpc_test_subtitle),
                isPlaying = true,
                isTest = true,
            )
            resetFailures()
            _uiState.update { it.copy(isTestActive = true, lastError = null) }
            scheduleUpdate(force = true)
            testJob = scope.launch {
                delay(TEST_PRESENCE_DURATION_MS)
                if (playback?.isTest == true) {
                    playback = null
                    scheduleUpdate(force = false)
                }
                testJob = null
                _uiState.update { it.copy(isTestActive = false) }
            }
        }
    }

    private fun updateSettings(transform: (DiscordRpcSettings) -> DiscordRpcSettings) {
        ensureLoaded()
        val current = _uiState.value.settings
        val updated = transform(current)
        if (updated == current) return
        _uiState.update { it.copy(settings = updated) }
        DiscordRpcStorage.saveSettingsPayload(json.encodeToString(updated))
        scope.launch {
            scheduleUpdate(force = true)
        }
    }

    private fun scheduleUpdate(force: Boolean) {
        val state = _uiState.value
        val settings = state.settings
        val info = currentInfo(settings)
        val isLoggedIn = credentials != null
        val privateViewing = PlayerSettingsRepository.uiState.value.privateViewingEnabled
        val isTest = info?.isTest == true
        val shouldShow = info != null &&
            isLoggedIn &&
            state.isSupported &&
            (settings.enabled || isTest) &&
            (!privateViewing || isTest) &&
            info.title.isNotBlank() &&
            !(settings.hideOnPause && info.isPaused)
        if (info == null || !shouldShow) {
            val reason = when {
                info == null -> "no playback"
                !isLoggedIn -> "not logged in"
                !state.isSupported -> "unsupported platform"
                !(settings.enabled || isTest) -> "disabled in settings"
                privateViewing && !isTest -> "private viewing enabled"
                info.title.isBlank() -> "blank title"
                else -> "hidden on pause"
            }
            if (reason != lastHiddenReason) {
                lastHiddenReason = reason
                InAppLogger.debug(TAG, "Presence not shown: $reason")
            }
            if (rpc != null || updateJob != null) stopRpc()
            return
        }
        lastHiddenReason = null
        if (!force && rpc == null && nowEpochMs() < retryAfterEpochMs) return

        val startEpochMs = if (info.isPlaying) nowEpochMs() - info.positionMs.coerceAtLeast(0L) else null
        val signature = info.copy(
            positionMs = 0L,
            durationMs = info.durationMs / DURATION_BUCKET_MS,
        ) to settings
        val sameStart = when {
            startEpochMs == null && lastStartEpochMs == null -> true
            startEpochMs != null && lastStartEpochMs != null -> abs(startEpochMs - lastStartEpochMs!!) < SEEK_TOLERANCE_MS
            else -> false
        }
        if (!force && signature == lastSignature && sameStart) return

        lastSignature = signature
        lastStartEpochMs = startEpochMs
        updateJob?.cancel()
        updateJob = scope.launch {
            delay(UPDATE_DEBOUNCE_MS)
            applyPresence()
        }
    }

    private fun currentInfo(settings: DiscordRpcSettings): DiscordPlaybackInfo? =
        playback ?: browsing.takeIf { isAppVisible && settings.showBrowsing }

    private suspend fun applyPresence() {
        val authorization = (if (rpc?.isRpcRunning() == true) credentials else usableCredentials())
            ?.authorization
            ?: return
        val settings = _uiState.value.settings
        val info = currentInfo(settings) ?: return

        val client = rpc?.takeIf { it.authorization == authorization } ?: run {
            rpc?.closeRPC()
            rpcStateJob?.cancel()
            rpcErrorJob?.cancel()
            DiscordRpc(authorization).also { created ->
                rpc = created
                rpcStateJob = scope.launch {
                    created.state.collect { state -> onGatewayStateChanged(created, state) }
                }
                rpcErrorJob = scope.launch {
                    created.lastError.collect { error ->
                        if (rpc === created && error != null) {
                            _uiState.update { it.copy(lastError = error) }
                        }
                    }
                }
            }
        }

        try {
            client.updateRPC(
                commonRpc = buildCommonRpc(info, settings),
                status = settings.status,
            )
            _uiState.update { it.copy(isPresenceActive = true) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val message = error.message ?: error::class.simpleName.orEmpty()
            InAppLogger.error(TAG, "Unable to update presence: $message")
            _uiState.update { it.copy(lastError = message) }
        }
    }

    private suspend fun onGatewayStateChanged(client: DiscordRpc, state: DiscordGatewayState) {
        if (rpc !== client) return
        _uiState.update {
            it.copy(
                connectionState = state,
                lastError = if (state == DiscordGatewayState.Ready) null else it.lastError,
            )
        }
        when (state) {
            DiscordGatewayState.AuthenticationFailed -> {
                if (isTokenRejected) {
                    InAppLogger.warn(TAG, "Discord rejected a new token, the user has to log in again")
                    signOut(expired = true)
                } else {
                    InAppLogger.info(TAG, "Discord rejected the token, refreshing it")
                    isTokenRejected = true
                    stopRpc()
                    credentials = credentials?.copy(expiresAtEpochMs = 0L)
                    scheduleUpdate(force = true)
                }
            }
            DiscordGatewayState.Failed -> {
                onConnectionFailed()
            }
            DiscordGatewayState.Ready -> {
                isTokenRejected = false
                resetFailures()
                saveGatewayUser(client)
            }
            else -> Unit
        }
    }

    private fun saveGatewayUser(client: DiscordRpc) {
        val ready = client.user.value ?: return
        val user = DiscordRpcUser(
            id = ready.id ?: return,
            username = ready.username,
            globalName = ready.globalName,
            avatar = ready.avatar,
        )
        if (user == _uiState.value.user) return
        DiscordRpcStorage.saveUserPayload(json.encodeToString(user))
        _uiState.update { it.copy(user = user) }
    }

    /** Tries again later by itself, because nothing else updates the presence while the user is browsing. */
    private fun onConnectionFailed(minimumDelayMs: Long = 0L) {
        val cooldownMs = (FAILURE_COOLDOWN_MS shl failureCount.coerceAtMost(4))
            .coerceAtMost(MAX_FAILURE_COOLDOWN_MS)
            .coerceAtLeast(minimumDelayMs)
        failureCount += 1
        retryAfterEpochMs = nowEpochMs() + cooldownMs
        stopRpc()
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(cooldownMs)
            retryAfterEpochMs = 0L
            scheduleUpdate(force = false)
        }
    }

    private fun resetFailures() {
        retryJob?.cancel()
        retryJob = null
        retryAfterEpochMs = 0L
        failureCount = 0
    }

    private suspend fun buildCommonRpc(
        info: DiscordPlaybackInfo,
        settings: DiscordRpcSettings,
    ): CommonDiscordRpc {
        val appName = DiscordRpcConfig.APP_NAME
        if (info.isBrowsing) {
            return CommonDiscordRpc(
                name = appName,
                type = settings.activityType,
                details = getString(Res.string.discord_rpc_presence_browsing, appName),
                largeText = appName,
            )
        }
        val title = info.title.trim()
        val subtitle = info.subtitle?.trim()?.takeIf { it.isNotEmpty() }
        val now = nowEpochMs()

        val time = if (settings.showTimestamps && info.isPlaying) {
            val start = now - info.positionMs.coerceAtLeast(0L)
            val end = if (!info.isLive && info.durationMs > 0L) start + info.durationMs else null
            DiscordRpcTimestamps(start = start, end = end)
        } else {
            null
        }

        val playbackLabel = when {
            info.isLive -> getString(Res.string.discord_rpc_presence_live)
            info.isPaused -> getString(Res.string.discord_rpc_presence_paused)
            else -> getString(Res.string.discord_rpc_presence_playing)
        }

        val largeImage = info.artworkUrl
            ?.takeIf { settings.showPoster && it.isNotBlank() }
            ?.let { DiscordRpcImage.ExternalImage(it) }
        val smallImage = if (settings.showPlaybackState) {
            DiscordRpcImage.AppAsset(
                if (info.isPaused) DiscordRpcConfig.PAUSE_ASSET else DiscordRpcConfig.PLAY_ASSET,
            )
        } else {
            null
        }

        val buttons = if (settings.showImdbButton && !info.imdbId.isNullOrBlank()) {
            listOf(
                DiscordRpcButton(
                    label = getString(Res.string.discord_rpc_button_imdb),
                    url = "https://www.imdb.com/title/${info.imdbId}/",
                ),
            )
        } else {
            emptyList()
        }

        val pausedState = playbackLabel.takeIf { info.isPaused && !settings.showPlaybackState }

        return if (settings.showTitleAsName) {
            CommonDiscordRpc(
                name = title,
                type = settings.activityType,
                details = subtitle,
                state = pausedState,
                largeImage = largeImage,
                smallImage = smallImage,
                largeText = appName,
                smallText = playbackLabel.takeIf { smallImage != null },
                time = time,
                buttons = buttons,
            )
        } else {
            CommonDiscordRpc(
                name = appName,
                type = settings.activityType,
                details = title,
                state = subtitle ?: pausedState,
                largeImage = largeImage,
                smallImage = smallImage,
                largeText = title,
                smallText = playbackLabel.takeIf { smallImage != null },
                time = time,
                buttons = buttons,
            )
        }
    }

    private suspend fun fetchUser(authorization: String): DiscordRpcUser? =
        try {
            val response = httpClient.get("${DiscordRpcConfig.DISCORD_API_URL}/users/@me") {
                header(HttpHeaders.Authorization, authorization)
                header(HttpHeaders.UserAgent, DiscordRpcConfig.userAgent)
            }
            if (response.status.value !in 200..299) {
                InAppLogger.warn(TAG, "User lookup failed with ${response.status.value}")
                null
            } else {
                json.decodeFromString<DiscordRpcUser>(response.bodyAsText())
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            InAppLogger.error(TAG, "User lookup failed: ${error.message.orEmpty()}")
            null
        }

    private fun signOut(expired: Boolean) {
        testJob?.cancel()
        testJob = null
        playback = playback?.takeIf { !it.isTest }
        stopRpc()
        resetFailures()
        isTokenRejected = false
        credentials = null
        pendingLogin = null
        runCatching { DiscordRpcStorage.saveCredentialsPayload(null) }
        runCatching { DiscordRpcStorage.savePendingLoginPayload(null) }
        DiscordRpcStorage.saveUserPayload(null)
        DiscordExternalAssets.clear()
        _uiState.update {
            it.copy(
                isLoggedIn = false,
                isLoggingIn = false,
                user = null,
                tokenExpired = expired,
                lastError = it.lastError.takeIf { expired },
                connectionState = DiscordGatewayState.Idle,
                isPresenceActive = false,
                isTestActive = false,
            )
        }
    }

    private fun stopRpc() {
        updateJob?.cancel()
        updateJob = null
        rpcStateJob?.cancel()
        rpcStateJob = null
        rpcErrorJob?.cancel()
        rpcErrorJob = null
        rpc?.closeRPC()
        rpc = null
        lastSignature = null
        lastStartEpochMs = null
        _uiState.update {
            it.copy(
                connectionState = DiscordGatewayState.Idle,
                isPresenceActive = false,
            )
        }
    }

    private fun nowEpochMs(): Long = Clock.System.now().toEpochMilliseconds()
}
