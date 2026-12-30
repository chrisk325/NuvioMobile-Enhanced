package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.features.aiometadata.AioIds
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.xray.SceneButton
import com.nuvio.app.features.xray.SceneCastFinder
import com.nuvio.app.features.xray.SceneCastState
import com.nuvio.app.features.xray.ScenePerson
import com.nuvio.app.features.xray.SceneTitle
import com.nuvio.app.features.xray.isSceneCastServerAvailable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart

/** Lets a pause or a seek settle, so the picture and its position belong together. */
private const val SceneFrameSettleMs = 400L

/** How long a video plays before the server is told, so that opening the wrong one asks nothing. */
private const val ScenePrepareDelayMs = 2_000L

/**
 * Finds out who is in the scene while the video is paused, for the cards over the Cinematic controls and
 * on the pause screen. Both show the same [PlayerScreenRuntime.sceneCast]: it is looked up once.
 */
@Composable
internal fun PlayerScreenRuntime.BindSceneCastEffects() {
    val folded = LocalFold.current != null
    val playing by remember(this) {
        derivedStateOf {
            val snapshot = playbackSnapshot
            val settings = playerSettingsUiState
            settings.pauseOverlayEnabled && settings.pauseSceneCastEnabled && !isLiveTvPlayback &&
                snapshot.isPlaying && snapshot.durationMs > 0L
        }
    }
    LaunchedEffect(playing, parentMetaId, activeSeasonNumber, activeEpisodeNumber) {
        if (playing) prepareSceneCast()
    }
    // The position in whole seconds, or null while there is no scene to look at: a seek during the
    // pause is a new scene, the engine's ticks are not.
    val pausedAtSecond by remember(this, folded) {
        derivedStateOf {
            val snapshot = playbackSnapshot
            val settings = playerSettingsUiState
            val paused = settings.pauseOverlayEnabled && settings.pauseSceneCastEnabled &&
                !folded && !isLiveTvPlayback && !isMiniPresentation &&
                !snapshot.isPlaying && !snapshot.isLoading && !snapshot.isEnded && snapshot.durationMs > 0L &&
                errorMessage == null && !isScrubbingTimeline && !isTouchingTimeline
            if (paused) snapshot.positionMs / 1000L else null
        }
    }
    LaunchedEffect(pausedAtSecond, activeSourceUrl, parentMetaId, activeSeasonNumber, activeEpisodeNumber) {
        if (pausedAtSecond != null) findSceneCast()
    }
}

/** Somebody was picked for a face; the server is told when that is nobody it had thought of. */
internal fun PlayerScreenRuntime.pickSceneCast(card: ScenePerson, person: MetaPerson) {
    sceneCastFinder?.second?.pick(card, person)?.let { sceneCastPresses.tryEmit(it) }
}

/** Lets the server get ready for what is playing, once for each film or episode. */
private suspend fun PlayerScreenRuntime.prepareSceneCast() {
    if (!isSceneCastServerAvailable) return
    val playing = Triple(parentMetaId, activeSeasonNumber, activeEpisodeNumber)
    if (sceneCastPreparedFor == playing) return
    delay(ScenePrepareDelayMs)
    sceneCastFinder()?.prepare(playbackSnapshot.durationMs)
    sceneCastPreparedFor = playing
}

private suspend fun PlayerScreenRuntime.findSceneCast() {
    val finder = sceneCastFinder()
    val title = sceneCastFinder?.first?.takeIf { finder != null }
    // Paused where it was before: the names are still there.
    val known = sceneCastFoundFor?.takeIf { (knownTitle, knownMs) ->
        knownTitle == title && knownMs / 1000L == playbackSnapshot.positionMs / 1000L
    }
    if (known == null) {
        sceneCastFoundFor = null
        sceneCast = SceneCastState()
        sceneCastSelection.reset()
    }
    if (finder == null || title == null) return
    delay(SceneFrameSettleMs)
    val atMs = known?.second ?: playbackSnapshot.positionMs
    val lengthMs = playbackSnapshot.durationMs
    // Asked once for the scene, and again whenever a button on one of its cards is pressed.
    val presses: Flow<SceneButton?> = sceneCastPresses
    presses.onStart { if (known == null) emit(null) }.collectLatest { pressed ->
        withSceneFrames(
            controller = playerController,
            streamUrl = activePlaybackSourceUrl?.takeIf {
                // The same rule as for the seek preview, which opens the stream a second time too.
                playerSettingsUiState.seekPreviewEnabled && activeTorrentInfoHash == null
            },
            headers = activeSourceHeaders,
            pausedAtMs = atMs,
        ) { frames ->
            finder.find(atMs, lengthMs, frames, pressed) { sceneCast = it }
        }
        sceneCastFoundFor = title to atMs
    }
}

/** The finder of what is playing, the same one for every pause. Null for what is neither film nor show. */
private fun PlayerScreenRuntime.sceneCastFinder(): SceneCastFinder? {
    val isMovie = parentMetaType.equals("movie", ignoreCase = true)
    if (parentMetaId.isBlank() || !isMovie && (activeSeasonNumber == null || activeEpisodeNumber == null)) return null
    val meta = (metaUiState.meta ?: playerMeta)?.takeIf { it.id == parentMetaId }
    val title = SceneTitle(
        isMovie = isMovie,
        id = parentMetaId,
        known = AioIds(
            imdbId = listOf(meta?.imdbId, activeVideoId)
                .firstNotNullOfOrNull { id -> id?.substringBefore(':')?.takeIf { it.startsWith("tt") } },
            tvdbId = meta?.tvdbId?.toIntOrNull(),
        ),
        season = activeSeasonNumber.takeUnless { isMovie },
        episode = activeEpisodeNumber.takeUnless { isMovie },
        cast = meta?.cast.orEmpty(),
    )
    sceneCastFinder?.let { (known, finder) -> if (known == title) return finder }
    return SceneCastFinder(title).also { sceneCastFinder = title to it }
}
