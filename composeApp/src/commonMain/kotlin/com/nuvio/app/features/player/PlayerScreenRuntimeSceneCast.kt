package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.features.aiometadata.AioIds
import com.nuvio.app.features.xray.SceneCastFinder
import com.nuvio.app.features.xray.SceneCastState
import com.nuvio.app.features.xray.SceneTitle
import com.nuvio.app.features.xray.isSceneCastServerAvailable
import kotlinx.coroutines.delay

/** Lets a pause or a seek settle, so the picture and its position belong together. */
private const val SceneFrameSettleMs = 400L

/**
 * How long a pause lasts before anybody is asked about it. Short pauses cost the server nothing, and
 * the names are still there by the time the pause screen comes up.
 */
private const val SceneAskDelayMs = 3_000L

/** Finds out who is in the scene while the video is paused, for the cards on the pause screen. */
@Composable
internal fun PlayerScreenRuntime.BindSceneCastEffects() {
    val folded = LocalFold.current != null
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

private suspend fun PlayerScreenRuntime.findSceneCast() {
    sceneCast = SceneCastState()
    delay(SceneFrameSettleMs)
    val atMs = playbackSnapshot.positionMs
    val lengthMs = playbackSnapshot.durationMs
    withSceneFrames(
        controller = playerController,
        streamUrl = activePlaybackSourceUrl?.takeIf {
            // The same rule as for the seek preview, which opens the stream a second time too.
            playerSettingsUiState.seekPreviewEnabled && activeTorrentInfoHash == null
        },
        headers = activeSourceHeaders,
    ) { frames ->
        val onScreen = if (isSceneCastServerAvailable) frames.onScreen() else null
        delay(SceneAskDelayMs)
        val finder = sceneCastFinder() ?: return@withSceneFrames
        val paused = onScreen ?: if (isSceneCastServerAvailable) frames.near(atMs) else null
        finder.find(atMs, lengthMs, paused, frames) { sceneCast = it }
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
