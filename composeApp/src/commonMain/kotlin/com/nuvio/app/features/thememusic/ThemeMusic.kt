package com.nuvio.app.features.thememusic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.player.MiniPlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val LOOKUP_TIMEOUT_MS = 8_000L
private const val VOLUME = 0.5f
private const val FADE_IN_MS = 1_500L
private const val FADE_OUT_MS = 400L
private const val FADE_STEP_MS = 40L

/** Plays one audio clip. Used from the main thread only. */
internal interface ThemeMusicPlayer {
    fun setVolume(volume: Float)
    fun play()
    fun pause()
    fun release()
}

/**
 * Creates a silent, paused player that loops [url]. [onPlayedThrough] is called each time the clip
 * reaches its end and starts over, [onFailed] when it cannot be played.
 */
@Composable
internal expect fun rememberThemeMusicPlayer(
    url: String,
    onPlayedThrough: () -> Unit,
    onFailed: () -> Unit,
): ThemeMusicPlayer

/** The theme of one visit to a details page. It loops until [stop], and never plays again after it. */
@Stable
internal class ThemeMusicState(finished: MutableState<Boolean>) {
    var finished by finished
        private set
    var url by mutableStateOf<String?>(null)
        internal set
    private var playedThrough by mutableStateOf(false)

    fun onPlayedThrough() {
        playedThrough = true
    }

    fun stop() {
        finished = true
        url = null
    }

    /** Suspends until the theme has played through once, was stopped, or was never going to play. */
    suspend fun awaitPlayedThrough() {
        snapshotFlow { finished || playedThrough }.first { it }
    }
}

/**
 * Looks up and quietly loops the theme of [meta] once [ready], pausing while another screen covers
 * the page. A video still playing in the mini player keeps the sound to itself.
 */
@Composable
internal fun rememberThemeMusic(meta: MetaDetails, enabled: Boolean, ready: Boolean): ThemeMusicState {
    // Saved, so coming back to the page does not restart a theme that was stopped.
    val finished = rememberSaveable(meta.type, meta.id) { mutableStateOf(false) }
    val state = remember(finished) { ThemeMusicState(finished) }
    val videoPlaying = MiniPlayerController.isActive
    LaunchedEffect(state, enabled, ready, videoPlaying) {
        if (!enabled || videoPlaying) {
            state.stop()
        } else if (ready && !state.finished && state.url == null) {
            state.url = withTimeoutOrNull(LOOKUP_TIMEOUT_MS) { ThemeMusicRepository.find(meta) }
            if (state.url == null) state.stop()
        }
    }

    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val visible = LocalScreenActive.current && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    state.url?.let { url ->
        ThemeMusicPlayback(
            url = url,
            playing = visible,
            onPlayedThrough = state::onPlayedThrough,
            onFailed = state::stop,
        )
    }
    return state
}

@Composable
private fun ThemeMusicPlayback(
    url: String,
    playing: Boolean,
    onPlayedThrough: () -> Unit,
    onFailed: () -> Unit,
) {
    val player = rememberThemeMusicPlayer(url, onPlayedThrough, onFailed)
    val fader = remember(player) { ThemeMusicFader(player) }
    LaunchedEffect(fader, playing) { fader.setPlaying(playing) }
    DisposableEffect(fader) {
        onDispose { fader.release() }
    }
}

private class ThemeMusicFader(private val player: ThemeMusicPlayer) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var fade: Job? = null
    private var volume = 0f

    fun setPlaying(playing: Boolean) {
        fade?.cancel()
        fade = scope.launch {
            if (playing) {
                player.play()
                fadeTo(VOLUME, FADE_IN_MS)
            } else {
                fadeTo(0f, FADE_OUT_MS)
                player.pause()
            }
        }
    }

    /** Fades out before letting go, so leaving the page does not cut the music dead. */
    fun release() {
        fade?.cancel()
        scope.launch {
            fadeTo(0f, FADE_OUT_MS)
            player.release()
            scope.cancel()
        }
    }

    private suspend fun fadeTo(target: Float, durationMs: Long) {
        val start = volume
        if (start == target) return
        val steps = (durationMs / FADE_STEP_MS).toInt()
        for (step in 1..steps) {
            delay(FADE_STEP_MS)
            volume = start + (target - start) * step / steps
            player.setVolume(volume)
        }
    }
}
