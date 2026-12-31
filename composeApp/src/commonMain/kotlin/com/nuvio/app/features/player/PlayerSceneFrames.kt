package com.nuvio.app.features.player

import androidx.compose.ui.graphics.ImageBitmap
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.player.seekpreview.SeekPreviewFrameSource
import com.nuvio.app.features.player.seekpreview.openSeekPreviewFrameSource
import com.nuvio.app.features.xray.SceneFrame
import com.nuvio.app.features.xray.SceneFrames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.math.abs

internal const val SceneFrameJpegQuality = 80

/** From how close to the pause a picture is the one on screen. */
private const val OnScreenReachMs = 100L

/** This picture as a JPEG file. */
internal expect fun ImageBitmap.toJpeg(quality: Int): ByteArray?

/**
 * Pictures of the video paused at [pausedAtMs]. The paused one is read off the player's own video output, so neither
 * the controls nor the pause screen can be in it. The ones around it come from opening the stream
 * once more, as the seek preview does; [streamUrl] is null when that is not wanted.
 */
internal class PlayerSceneFrames(
    private val controller: PlayerEngineController?,
    private val streamUrl: String?,
    private val headers: Map<String, String>,
    private val pausedAtMs: Long,
) : SceneFrames {
    @Volatile
    private var source: SeekPreviewFrameSource? = null
    private var opened = false

    override suspend fun at(positionMs: Long, widthPx: Int): SceneFrame? {
        val onScreen = if (abs(positionMs - pausedAtMs) <= OnScreenReachMs) onScreen(widthPx) else null
        val frame = onScreen ?: fromStream(positionMs, widthPx)
        val from = if (onScreen != null) "the screen" else "the stream"
        InAppLogger.info(
            LogTag,
            if (frame == null) "no picture of $positionMs ms"
            else "picture of $positionMs ms from $from: ${frame.atMs} ms, ${frame.jpeg.size / 1024} KB",
        )
        return frame
    }

    /** The picture on screen, or null when the player cannot give it. */
    private suspend fun onScreen(widthPx: Int): SceneFrame? = try {
        controller?.captureVideoFrame(widthPx)?.let { SceneFrame(it, pausedAtMs) }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        InAppLogger.warn(LogTag, "frame capture failed: ${InAppLogger.throwableSummary(error)}")
        null
    }

    private suspend fun fromStream(positionMs: Long, widthPx: Int): SceneFrame? = withContext(Dispatchers.IO) {
        try {
            if (!opened) {
                opened = true
                source = streamUrl?.let { openSeekPreviewFrameSource(it, headers) }
            }
            source?.let { opened ->
                opened.frameAt(positionMs, widthPx)?.toJpeg(SceneFrameJpegQuality)
                    ?.let { SceneFrame(it, opened.lastFramePositionMs?.coerceAtLeast(0L) ?: positionMs) }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            InAppLogger.info(LogTag, "no picture from the stream: ${error::class.simpleName}")
            null
        }
    }

    fun cancel() {
        source?.cancel()
    }

    suspend fun close() = withContext(NonCancellable + Dispatchers.IO) {
        runCatching { source?.close() }
        source = null
    }

    private companion object {
        const val LogTag = "Player/SceneCast"
    }
}

/** Runs [block] with the pictures around the pause, and lets go of the second connection after it. */
internal suspend fun withSceneFrames(
    controller: PlayerEngineController?,
    streamUrl: String?,
    headers: Map<String, String>,
    pausedAtMs: Long,
    block: suspend (PlayerSceneFrames) -> Unit,
) {
    val frames = PlayerSceneFrames(controller, streamUrl, headers, pausedAtMs)
    try {
        coroutineScope {
            // Reading a frame blocks: playing on must not wait for it.
            val canceller = launch {
                try {
                    awaitCancellation()
                } finally {
                    frames.cancel()
                }
            }
            block(frames)
            canceller.cancelAndJoin()
        }
    } finally {
        frames.close()
    }
}
