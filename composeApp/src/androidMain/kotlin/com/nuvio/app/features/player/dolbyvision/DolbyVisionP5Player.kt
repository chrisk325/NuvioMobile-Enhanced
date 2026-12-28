package com.nuvio.app.features.player.dolbyvision

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.SurfaceView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.ui.PlayerView
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.player.DolbyVisionP5Status
import com.nuvio.app.features.player.DolbyVisionSettings
import com.nuvio.app.features.player.dolbyvision.DolbyVisionP5Session.BlockedReason
import com.nuvio.app.features.player.dolbyvision.DolbyVisionP5Session.Status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

/** What stays true for one stream while its player is rebuilt. */
internal class DolbyVisionP5Stream {
    /** The mapping broke this stream: play it without. */
    var failed = false
    var noteShown = false
}

/**
 * Maps one player's Profile 5 stream to HDR10: once [session] finds Profile 5, the decoder's
 * frames go through a [DolbyVisionP5SurfaceRenderer] into the player's SurfaceView, with no
 * restart. A few seconds in it says how that went, or right away why it isn't possible.
 *
 * Used on the main thread. [release] it before its player.
 */
@OptIn(UnstableApi::class)
internal class DolbyVisionP5Player(
    private val context: Context,
    private val scope: CoroutineScope,
    private val session: DolbyVisionP5Session,
    private val stream: DolbyVisionP5Stream,
    private val player: ExoPlayer,
    private val playerView: () -> PlayerView?,
    /** Who else needs the frame times: a player takes only one listener. */
    private val otherFrameListener: VideoFrameMetadataListener,
    /** Called before the renderer takes the decoder's output; false when the player gets rebuilt instead. */
    private val beforeAttach: () -> Boolean,
    private val onAttached: () -> Unit,
    /** The mapping must go: rebuild the player. */
    private val onGiveUp: (reason: String) -> Unit,
) {
    private var renderer: DolbyVisionP5SurfaceRenderer? = null
    private var frameListener: VideoFrameMetadataListener? = null
    private var attachRetries = 0
    private var statusJob: Job? = null
    private var watchdog: Job? = null
    private var released = false

    init {
        // Profile 5 can show up only once samples are read, after the tracks were reported.
        session.onDetected = { scope.launch(Dispatchers.Main) { onProfile5() } }
    }

    /** This stream is Profile 5 and plays through the renderer, or is about to. */
    val isMapping: Boolean get() = session.active && session.detected && !released

    private fun onProfile5() {
        if (released) return
        val reason = session.blockedReason
        if (reason != null) {
            showNoteOnce { blockedNote(reason) }
            return
        }
        attach()
        if (statusJob == null && !stream.noteShown) {
            statusJob = scope.launch(Dispatchers.Main) {
                delay(STATUS_DELAY_MS)
                if (released) return@launch
                val status = session.status()
                InAppLogger.info(TAG, "status=$status ${session.describeForLog()}")
                showNoteOnce { statusNote(status) }
            }
        }
    }

    private fun attach() {
        if (released || renderer != null) return
        val view = playerView()
        val surfaceView = view?.videoSurfaceView as? SurfaceView
        if (view == null || view.player !== player || surfaceView == null) {
            // Profile 5 can be found while the player's view is still being attached.
            if (attachRetries++ < ATTACH_RETRIES) {
                scope.launch(Dispatchers.Main) {
                    delay(ATTACH_RETRY_MS)
                    attach()
                }
            } else {
                InAppLogger.warn(TAG, "no SurfaceView to draw into; not mapping")
            }
            return
        }
        if (!beforeAttach()) return
        val renderer = DolbyVisionP5SurfaceRenderer(session)
        if (!renderer.start()) {
            renderer.release()
            rendererFailed = true
            giveUp("the renderer couldn't start")
            return
        }
        this.renderer = renderer
        // The renderer needs the decoder's frames, which a tunneled decoder never hands out.
        (player.trackSelector as? DefaultTrackSelector)?.let { selector ->
            if (selector.parameters.tunnelingEnabled) {
                selector.setParameters(selector.buildUponParameters().setTunnelingEnabled(false))
            }
        }
        val listener = VideoFrameMetadataListener { presentationTimeUs, releaseTimeNs, format, mediaFormat ->
            renderer.frameMetadataListener.onVideoFrameAboutToBeRendered(presentationTimeUs, releaseTimeNs, format, mediaFormat)
            otherFrameListener.onVideoFrameAboutToBeRendered(presentationTimeUs, releaseTimeNs, format, mediaFormat)
        }
        frameListener = listener
        player.setVideoFrameMetadataListener(listener)
        // Takes the SurfaceView from the decoder (blocking until done), so the renderer can draw into it.
        player.setVideoSurface(renderer.inputSurface)
        renderer.followOutput(surfaceView.holder)
        InAppLogger.info(TAG, "renderer attached")
        onAttached()
        watchStart()
    }

    /**
     * With data buffered but no frame drawn after a while, this device can't hand 10-bit video to
     * the GPU: plays the stream again without the mapping instead of leaving the player stuck.
     */
    private fun watchStart() {
        watchdog = scope.launch(Dispatchers.Main) {
            var waitedMs = 0L
            while (waitedMs < WATCH_LIMIT_MS) {
                delay(1_000L)
                if (released || session.framesDrawnCount() > 0L) return@launch
                // Paused before its first frame, or behind another app with no surface: not a stall.
                if (!player.playWhenReady || playerView()?.isShown != true) continue
                waitedMs += 1_000L
                if (waitedMs < START_TIMEOUT_MS) continue
                val dataReady = player.playbackState == Player.STATE_READY ||
                    player.totalBufferedDuration >= STALL_BUFFERED_MS
                if (!dataReady) continue
                stalledAfterFrames = session.framesReleasedCount()
                stalled = true
                giveUp("no frame after ${waitedMs}ms: ${session.describeForLog()}")
                return@launch
            }
        }
    }

    /** Whether [error] can be the mapping's doing. If so the player gets rebuilt without it. */
    fun handleError(error: PlaybackException): Boolean {
        val mappingRelated = error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
            error.errorCode in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED
        if (!mappingRelated || !isMapping || stream.failed) return false
        stream.failed = true
        giveUp("playback error ${error.errorCodeName}")
        return true
    }

    private fun giveUp(reason: String) {
        InAppLogger.warn(TAG, "turning the mapping off: $reason")
        // The rebuilt player says why.
        stream.noteShown = false
        onGiveUp(reason)
    }

    fun release() {
        if (released) return
        released = true
        statusJob?.cancel()
        watchdog?.cancel()
        frameListener?.let(player::clearVideoFrameMetadataListener)
        frameListener = null
        renderer?.let {
            // The decoder must be off the renderer's surface before it goes.
            player.clearVideoSurface(it.inputSurface)
            it.release()
        }
        renderer = null
        InAppLogger.debug(TAG, "released ${session.describeForLog()}")
        session.release()
    }

    private fun showNoteOnce(note: suspend () -> String) {
        if (stream.noteShown) return
        stream.noteShown = true
        scope.launch(Dispatchers.Main) {
            val text = note()
            InAppLogger.info(TAG, text)
            DolbyVisionP5Status.onNote(text)
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }

    private suspend fun blockedNote(reason: BlockedReason): String = when (reason) {
        BlockedReason.NO_LIBRARY -> getString(Res.string.player_dv5_hdr_note_off_library)
        BlockedReason.DISPLAY_DOLBY_VISION -> getString(Res.string.player_dv5_hdr_note_off_display_dv)
        BlockedReason.DISPLAY_NOT_HDR10 -> getString(Res.string.player_dv5_hdr_note_off_display_sdr)
        BlockedReason.GPU -> getString(Res.string.player_dv5_hdr_note_off_gpu)
        BlockedReason.GPU_NO_YUV_TARGET -> getString(Res.string.player_dv5_hdr_note_off_gpu_yuv)
        BlockedReason.GPU_NO_HDR_OUTPUT -> getString(Res.string.player_dv5_hdr_note_off_gpu_hdr_output)
        BlockedReason.DV81_CONVERSION -> getString(Res.string.player_dv5_hdr_note_off_dv81)
        BlockedReason.VIDEO_EFFECTS -> getString(Res.string.player_dv5_hdr_note_off_effects)
        BlockedReason.PLAYBACK_ERROR -> getString(Res.string.player_dv5_hdr_note_off_error)
        BlockedReason.RENDERER -> getString(Res.string.player_dv5_hdr_note_off_renderer)
        BlockedReason.EFFECT_STALLED -> getString(Res.string.player_dv5_hdr_note_off_stalled, stalledAfterFrames.toInt())
    }

    private suspend fun statusNote(status: Status): String = when (status) {
        Status.NoFrames -> getString(Res.string.player_dv5_hdr_note_no_frames)
        Status.OutputNotHdr10 -> getString(Res.string.player_dv5_hdr_note_not_hdr)
        is Status.NoRpu -> getString(Res.string.player_dv5_hdr_note_no_rpu, status.samples.toInt())
        is Status.OtherProfile -> getString(Res.string.player_dv5_hdr_note_other_profile, status.profile)
        Status.RpuUnreadable -> getString(Res.string.player_dv5_hdr_note_rpu_unreadable)
        Status.NoLut -> getString(Res.string.player_dv5_hdr_note_no_lut)
        Status.NotMapped -> getString(Res.string.player_dv5_hdr_note_not_mapped)
        is Status.Mapping -> getString(Res.string.player_dv5_hdr_note_on, status.tables)
    }

    companion object {
        private const val TAG = "DolbyVisionP5"

        /** The player's view can come a little after Profile 5 is found: wait for it this long. */
        private const val ATTACH_RETRIES = 25
        private const val ATTACH_RETRY_MS = 200L

        /** A mapped player with this much buffered and still no frame drawn has stalled. */
        private const val START_TIMEOUT_MS = 12_000L
        private const val STALL_BUFFERED_MS = 4_000L

        /** Past this, a player still without a frame is left to the player's own error handling. */
        private const val WATCH_LIMIT_MS = 60_000L

        /** How long a mapped stream plays before the player says how the mapping is going. */
        private const val STATUS_DELAY_MS = 6_000L

        // What the device turned out not to manage; every stream would fail the same way, so the
        // mapping stays off until the app restarts.
        private var stalled = false
        private var stalledAfterFrames = 0L
        private var rendererFailed = false

        /**
         * The session for a player about to be built, or null when the mapping isn't wanted. On a
         * device that can't map, the session only detects Profile 5, to say why.
         */
        fun createSession(
            context: Context,
            settings: DolbyVisionSettings,
            plan: DolbyVisionPlan,
            stream: DolbyVisionP5Stream,
            videoEffects: Boolean,
        ): DolbyVisionP5Session? {
            if (!settings.mapProfile5ToHdr10) return null
            val blocked = blockedReason(context, plan, stream, videoEffects)
            InAppLogger.info(TAG, "session active=${blocked == null} blocked=$blocked")
            return DolbyVisionP5Session(active = blocked == null, blockedReason = blocked)
        }

        private fun blockedReason(
            context: Context,
            plan: DolbyVisionPlan,
            stream: DolbyVisionP5Stream,
            videoEffects: Boolean,
        ): BlockedReason? {
            if (stalled) return BlockedReason.EFFECT_STALLED
            if (rendererFailed) return BlockedReason.RENDERER
            if (stream.failed) return BlockedReason.PLAYBACK_ERROR
            if (plan.converts(profile = 5)) return BlockedReason.DV81_CONVERSION
            if (!DolbyVisionP5Native.isSupported) return BlockedReason.NO_LIBRARY
            val hdrTypes = displayHdrTypes(context)
            if (Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in hdrTypes) return BlockedReason.DISPLAY_DOLBY_VISION
            if (Display.HdrCapabilities.HDR_TYPE_HDR10 !in hdrTypes &&
                Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS !in hdrTypes
            ) {
                return BlockedReason.DISPLAY_NOT_HDR10
            }
            return rendererMissing ?: BlockedReason.VIDEO_EFFECTS.takeIf { videoEffects }
        }

        /** What the GPU and Android lack for [DolbyVisionP5SurfaceRenderer], or null. */
        private val rendererMissing: BlockedReason? by lazy {
            runCatching {
                when {
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.P -> BlockedReason.GPU_NO_HDR_OUTPUT
                    !GlUtil.isYuvTargetExtensionSupported() -> BlockedReason.GPU_NO_YUV_TARGET
                    else -> null
                }
            }.getOrElse {
                InAppLogger.warn(TAG, "GL capability check failed: ${it.message}")
                BlockedReason.GPU
            }
        }

        /** The display's HDR types, from both the old and (Android 14+) the per-mode API. */
        private fun displayHdrTypes(context: Context): Set<Int> = runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return@runCatching emptySet<Int>()
            val display = (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                ?.getDisplay(Display.DEFAULT_DISPLAY)
                ?: return@runCatching emptySet<Int>()
            buildSet<Int> {
                @Suppress("DEPRECATION")
                display.hdrCapabilities?.supportedHdrTypes?.forEach { add(it) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    display.mode.supportedHdrTypes.forEach { add(it) }
                }
            }
        }.getOrDefault(emptySet())
    }
}
