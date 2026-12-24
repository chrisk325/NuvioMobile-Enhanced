package com.nuvio.app.features.thememusic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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

/** A full theme can run for minutes, too long to keep a trailer waiting. */
private const val MAX_TRAILER_WAIT_MS = 30_000L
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
    var theme by mutableStateOf<ThemeMusic?>(null)
        internal set

    /** Sources whose theme could not be played on this visit. */
    var failed by mutableStateOf(emptySet<ThemeMusicSource>())
        private set
    private var playedThrough by mutableStateOf(false)

    /** The theme reached its end, or played long enough that a waiting trailer may take over. */
    fun onPlayedThrough() {
        playedThrough = true
    }

    /** Gives up on [theme], so the next source gets its turn. */
    fun onFailed(theme: ThemeMusic) {
        if (this.theme != theme) return
        failed = failed + theme.source
        this.theme = null
    }

    fun stop() {
        finished = true
        theme = null
    }

    /** Suspends until the theme has had its turn (see [onPlayedThrough]), was stopped, or was never going to play. */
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
    LaunchedEffect(state, enabled, ready, videoPlaying, state.failed) {
        if (!enabled || videoPlaying) {
            state.stop()
        } else if (ready && !state.finished && state.theme == null) {
            state.theme = ThemeMusicRepository.find(meta, state.failed)
            if (state.theme == null) state.stop()
        }
    }

    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val visible = LocalScreenActive.current && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    state.theme?.let { theme ->
        key(theme) {
            ThemeMusicPlayback(
                url = theme.url,
                playing = visible,
                onPlayedThrough = state::onPlayedThrough,
                onFailed = { state.onFailed(theme) },
            )
            LaunchedEffect(visible) {
                if (visible) {
                    delay(MAX_TRAILER_WAIT_MS)
                    state.onPlayedThrough()
                }
            }
        }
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
