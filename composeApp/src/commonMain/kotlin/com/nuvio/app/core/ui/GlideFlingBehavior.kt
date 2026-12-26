package com.nuvio.app.core.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.FloatDecayAnimationSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.generateDecayAnimationSpec
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * Whether this platform should use [rememberGlideFlingBehavior] instead of the platform default.
 * Android's default fling uses a spline curve that stops fairly abruptly; iOS already ships an
 * exponential, UIScrollView-style decay, so it keeps its native behaviour.
 */
internal expect val nuvioPlatformUsesGlideFling: Boolean

/** Multiplier applied to the release velocity so a flick carries further. */
private const val GlideVelocityBoost = 1.35f

/**
 * Exponential decay rate in 1/s for vertical page lists: velocity follows v(t) = v0 * e^(-rate * t).
 * Lower values glide longer. ~2.0 matches UIScrollView's "normal" deceleration.
 */
private const val GlideDecayRatePerSecond = 2.5f

/**
 * Decay rate for horizontal title rows. Rows are only a few screens wide, so they brake
 * harder than page lists; otherwise a normal flick runs straight into the end of the row.
 * Distance is boost * v / rate, so 4.0 travels ~40% as far as the page glide's 2.5 at
 * the same flick speed, and settles in roughly half the time.
 */
private const val RowGlideDecayRatePerSecond = 4.0f

/**
 * The glide ends once it slows below this speed (per second). Below it the list moves by about a
 * pixel a frame or less, which shows as a creep rather than as motion.
 */
private val GlideStopVelocity = 24.dp

/**
 * Fling with an iOS-style exponential glide for vertical page lists: a velocity boost on
 * release, then an ease-out where speed decays exponentially, so the list coasts and
 * settles gently instead of braking hard.
 *
 * Falls back to [ScrollableDefaults.flingBehavior] on platforms where
 * [nuvioPlatformUsesGlideFling] is false.
 */
@Composable
fun rememberGlideFlingBehavior(): FlingBehavior =
    rememberGlideFlingBehavior(GlideVelocityBoost, GlideDecayRatePerSecond)

/**
 * The same glide as [rememberGlideFlingBehavior], tuned with a stronger slow-down for
 * horizontal title rows.
 */
@Composable
fun rememberRowGlideFlingBehavior(): FlingBehavior =
    rememberGlideFlingBehavior(GlideVelocityBoost, RowGlideDecayRatePerSecond)

@Composable
private fun rememberGlideFlingBehavior(velocityBoost: Float, decayRatePerSecond: Float): FlingBehavior {
    if (!nuvioPlatformUsesGlideFling) return ScrollableDefaults.flingBehavior()
    val density = LocalDensity.current
    return remember(density, velocityBoost, decayRatePerSecond) {
        val stopVelocityPx = with(density) { GlideStopVelocity.toPx() }
        GlideFlingBehavior(
            decay = ExponentialGlideDecaySpec(
                ratePerSecond = decayRatePerSecond,
                absVelocityThreshold = stopVelocityPx,
            ).generateDecayAnimationSpec(),
            velocityBoost = velocityBoost,
        )
    }
}

private class GlideFlingBehavior(
    private val decay: DecayAnimationSpec<Float>,
    private val velocityBoost: Float,
) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (abs(initialVelocity) <= 1f) return initialVelocity
        // Like the default fling, ignore the system animator duration scale.
        return withContext(UnscaledMotionDurationScale) {
            var velocityLeft = initialVelocity * velocityBoost
            var lastValue = 0f
            AnimationState(initialValue = 0f, initialVelocity = velocityLeft).animateDecay(decay) {
                val delta = value - lastValue
                val consumed = scrollBy(delta)
                lastValue = value
                velocityLeft = velocity
                // Hit the start/end of the list: stop and hand the rest to overscroll.
                if (abs(delta - consumed) > 0.5f) cancelAnimation()
            }
            velocityLeft
        }
    }
}

internal object UnscaledMotionDurationScale : MotionDurationScale {
    override val scaleFactor: Float = 1f
}

/**
 * Closed-form exponential decay, evaluated from elapsed time (not integrated per frame),
 * so a dropped frame never changes where the glide ends up:
 *   x(t) = x0 + v0 / k * (1 - e^(-k t)),  v(t) = v0 * e^(-k t)
 */
private class ExponentialGlideDecaySpec(
    private val ratePerSecond: Float,
    override val absVelocityThreshold: Float,
) : FloatDecayAnimationSpec {

    override fun getValueFromNanos(playTimeNanos: Long, initialValue: Float, initialVelocity: Float): Float {
        val t = playTimeNanos / NanosPerSecond
        return initialValue + initialVelocity / ratePerSecond * (1f - exp(-ratePerSecond * t))
    }

    override fun getVelocityFromNanos(playTimeNanos: Long, initialValue: Float, initialVelocity: Float): Float {
        val t = playTimeNanos / NanosPerSecond
        return initialVelocity * exp(-ratePerSecond * t)
    }

    override fun getDurationNanos(initialValue: Float, initialVelocity: Float): Long {
        val speed = abs(initialVelocity)
        if (speed <= absVelocityThreshold) return 0L
        val seconds = ln(speed / absVelocityThreshold) / ratePerSecond
        return (seconds * NanosPerSecond).toLong()
    }

    override fun getTargetValue(initialValue: Float, initialVelocity: Float): Float =
        initialValue + initialVelocity / ratePerSecond

    private companion object {
        const val NanosPerSecond = 1_000_000_000f
    }
}
