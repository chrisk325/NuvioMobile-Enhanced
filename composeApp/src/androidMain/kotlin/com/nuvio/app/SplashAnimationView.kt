package com.nuvio.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.provider.Settings
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import com.nuvio.app.core.logging.InAppLogger
import kotlinx.coroutines.CompletableDeferred
import kotlin.math.roundToInt

private const val LogTag = "App/SplashAnimation"

/** Size of the system splash icon's canvas, which `ic_splash_logo` fills. */
private const val SplashIconSizeDp = 288f

/**
 * Size of the square video. Its first frame draws the logo as large as `ic_splash_logo` does at
 * [SplashIconSizeDp], so the two line up exactly; it has to change along with either of them.
 */
private const val VideoSizeDp = 209.14f

/** Gives up on a video that never starts or stalls, so it cannot keep the app covered. */
private const val WatchdogMs = 5_000L

private const val FadeOutMs = 250L

/**
 * Plays the animated logo over the app when it opens. The system splash screen can only show an
 * icon, so it shows the video's first frame and this view continues from there.
 *
 * The app is built underneath once the video is over (see [awaitEnd]): composing it earlier would
 * keep the main thread busy and make the animation stutter. The finished logo stays until then.
 */
@SuppressLint("ViewConstructor")
internal class SplashAnimationView private constructor(
    context: Context,
) : FrameLayout(context), TextureView.SurfaceTextureListener {
    private val firstFrame = ImageView(context).apply {
        setImageResource(R.drawable.ic_splash_logo)
    }
    private val video = TextureView(context).apply {
        // See-through until the first frame arrives, so the still image behind it shows.
        isOpaque = false
        surfaceTextureListener = this@SplashAnimationView
    }
    private val end = CompletableDeferred<Unit>()
    private val watchdog = Runnable {
        InAppLogger.warn(LogTag, "video did not finish in time")
        finishPlayback()
    }

    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var prepared = false
    private var started = false
    private var playbackFinished = false
    private var contentReady = false
    private var contentDrawn = false
    private var leaving = false

    init {
        setBackgroundResource(R.color.nuvio_splash_background)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        // Nothing underneath should react to touches while it is covered.
        isClickable = true
        addView(firstFrame)
        addView(video)
    }

    /** Returns once the video is over, or straight away if it cannot play. */
    suspend fun awaitEnd() = end.await()

    /** The app has been built underneath: fade out once it has been drawn and the video is over. */
    fun onContentReady() {
        if (contentReady) return
        contentReady = true
        // The first frame of the app is a slow one. Starting the fade before it would skip the fade.
        postOnAnimation { postOnAnimation { contentDrawn = true; fadeOutIfDone() } }
    }

    fun release() {
        removeCallbacks(watchdog)
        player?.release()
        player = null
        surface?.release()
        surface = null
    }

    private fun prepare() {
        val mediaPlayer = MediaPlayer()
        player = mediaPlayer
        postDelayed(watchdog, WatchdogMs)
        try {
            mediaPlayer.setOnPreparedListener {
                prepared = true
                startIfReady()
            }
            mediaPlayer.setOnCompletionListener { finishPlayback() }
            mediaPlayer.setOnErrorListener { _, what, extra ->
                InAppLogger.warn(LogTag, "video failed: $what/$extra")
                finishPlayback()
                true
            }
            resources.openRawResourceFd(R.raw.splash_animation).use { file ->
                mediaPlayer.setDataSource(file.fileDescriptor, file.startOffset, file.length)
            }
            mediaPlayer.prepareAsync()
        } catch (error: Exception) {
            InAppLogger.warn(LogTag, "video failed: ${error::class.simpleName}: ${error.message}")
            finishPlayback()
        }
    }

    private fun startIfReady() {
        val mediaPlayer = player ?: return
        if (!prepared || started || playbackFinished || surface == null) return
        started = true
        mediaPlayer.start()
    }

    private fun finishPlayback() {
        if (playbackFinished) return
        playbackFinished = true
        removeCallbacks(watchdog)
        end.complete(Unit)
        fadeOutIfDone()
    }

    private fun fadeOutIfDone() {
        if (!playbackFinished || !contentDrawn || leaving) return
        leaving = true
        animate()
            .alpha(0f)
            .setDuration(FadeOutMs)
            .withEndAction {
                release()
                (parent as? ViewGroup)?.removeView(this)
            }
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val mediaPlayer = player ?: return
        val videoSurface = Surface(texture)
        surface = videoSurface
        mediaPlayer.setSurface(videoSurface)
        startIfReady()
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        if (started) firstFrame.visibility = View.INVISIBLE
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        release()
        finishPlayback()
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            MeasureSpec.getSize(heightMeasureSpec),
        )
        measureSquare(firstFrame, SplashIconSizeDp)
        measureSquare(video, VideoSizeDp)
    }

    private fun measureSquare(view: View, sizeDp: Float) {
        val size = MeasureSpec.makeMeasureSpec(
            (sizeDp * resources.displayMetrics.density).roundToInt(),
            MeasureSpec.EXACTLY,
        )
        view.measure(size, size)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val childLeft = (right - left - child.measuredWidth) / 2
            val childTop = (bottom - top - child.measuredHeight) / 2
            child.layout(
                childLeft,
                childTop,
                childLeft + child.measuredWidth,
                childTop + child.measuredHeight,
            )
        }
    }

    companion object {
        /**
         * Covers [activity]'s window with the animation, or returns null when the user has turned
         * animations off, which leaves the still logo of the system splash screen.
         */
        fun show(activity: Activity): SplashAnimationView? {
            val animatorScale = Settings.Global.getFloat(
                activity.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
            if (animatorScale == 0f) return null

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // The video starts on the frame the system splash shows, so swap without its exit
                // animation. The platform API is used directly: the compat one also resets the
                // system bar styling that enableEdgeToEdge has set up.
                activity.splashScreen.setOnExitAnimationListener { it.remove() }
            }
            val view = SplashAnimationView(activity)
            // On the decor view rather than the content view, which setContent replaces.
            (activity.window.decorView as ViewGroup).addView(
                view,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            view.prepare()
            return view
        }
    }
}
