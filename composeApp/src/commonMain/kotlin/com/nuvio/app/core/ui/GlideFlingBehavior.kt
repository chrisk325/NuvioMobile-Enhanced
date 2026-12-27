package com.nuvio.app.core.ui

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sign

/**
 * Whether this platform should use [rememberGlideFlingBehavior] instead of the platform default.
 * Android's default fling uses a spline curve that stops fairly abruptly; iOS already ships an
 * exponential, UIScrollView-style decay, so it keeps its native behaviour.
 */
internal expect val nuvioPlatformUsesGlideFling: Boolean

/** Multiplier applied to the release velocity of a fast flick, so that it carries further. */
private const val GlideVelocityBoost = 1.35f

/**
 * The release speeds, in dp per second, between which the boost fades in. A slow release goes on at
 * exactly the finger's speed: there, a boost shows as a jolt the moment the finger lifts.
 */
private const val GlideBoostFromSpeed = 100f
private const val GlideBoostFullSpeed = 1200f

/** How quickly the glide of a vertical page slows down, in 1/s. Lower values glide longer. */
private const val GlideDecayRatePerSecond = 2.2f

/**
 * The same for horizontal title rows. Rows are only a few screens wide, so they brake harder than
 * pages; otherwise a normal flick runs straight into the end of the row.
 */
private const val RowGlideDecayRatePerSecond = 3.6f

/**
 * The speed, in dp per second, the glide decays towards below zero (see [GlideCurve]). Higher values
 * shorten the slow end of the glide, where the list moves by less than a pixel a frame.
 */
private const val GlideBrakeSpeed = 70f

/**
 * How far into the glide its first frame is. The finger's last movement was drawn the frame before,
 * so starting from zero would hold the list still for a frame just as it is let go. One frame at
 * 120 Hz: never too far, whatever the refresh rate.
 */
private const val GlideFirstFrameNanos = 8_333_333L

private const val NanosPerSecond = 1_000_000_000f

/**
 * Fling with an exponential glide for vertical page lists: the list goes on at the speed it was let
 * go at, and eases out to a complete stop.
 *
 * Give the list [releaseGlideOnTouch] with the same behaviour too. Falls back to
 * [ScrollableDefaults.flingBehavior] on platforms where [nuvioPlatformUsesGlideFling] is false.
 */
@Composable
fun rememberGlideFlingBehavior(): FlingBehavior =
    rememberGlideFlingBehavior(GlideDecayRatePerSecond)

/**
 * The same glide as [rememberGlideFlingBehavior], tuned with a stronger slow-down for
 * horizontal title rows.
 */
@Composable
fun rememberRowGlideFlingBehavior(): FlingBehavior =
    rememberGlideFlingBehavior(RowGlideDecayRatePerSecond)

@Composable
private fun rememberGlideFlingBehavior(decayRatePerSecond: Float): FlingBehavior {
    if (!nuvioPlatformUsesGlideFling) return ScrollableDefaults.flingBehavior()
    val density = LocalDensity.current.density
    return remember(density, decayRatePerSecond) { GlideFlingBehavior(density, decayRatePerSecond) }
}

/**
 * Ends the glide of the list this is on as soon as a finger lands on it, and leaves it open which
 * way that finger goes.
 *
 * Without it a list that still glides claims the touch for itself at once, so a row inside it can't
 * be swiped (nor a page be scrolled by a row that still glides) until the glide has run out. The
 * touch that ends a glide does not click, as usual.
 *
 * Belongs after any modifier that changes the list's size. Does nothing for another [flingBehavior]
 * than the glide, or while [enabled] is false.
 */
internal fun Modifier.releaseGlideOnTouch(
    flingBehavior: FlingBehavior,
    enabled: () -> Boolean = AlwaysEnabled,
): Modifier =
    if (flingBehavior is GlideFlingBehavior) {
        this then ReleaseGlideElement(flingBehavior, enabled)
    } else {
        this
    }

private val AlwaysEnabled: () -> Boolean = { true }

private data class ReleaseGlideElement(
    private val glide: GlideFlingBehavior,
    private val enabled: () -> Boolean,
) : ModifierNodeElement<ReleaseGlideNode>() {
    override fun create() = ReleaseGlideNode(glide, enabled)

    override fun update(node: ReleaseGlideNode) {
        node.glide = glide
        node.enabled = enabled
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "releaseGlideOnTouch"
    }
}

private class ReleaseGlideNode(
    var glide: GlideFlingBehavior,
    var enabled: () -> Boolean,
) : Modifier.Node(), PointerInputModifierNode {
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        // The first pass reaches this before the list, which looks right then at whether it scrolls.
        if (pass != PointerEventPass.Initial) return
        val changes = pointerEvent.changes
        if (changes.isEmpty() || !changes.all { it.changedToDownIgnoreConsumed() }) return
        // Consumed, it no longer clicks; lists still wait to see which way it goes.
        if (enabled() && glide.release()) changes.forEach { it.consume() }
    }

    override fun onCancelPointerInput() = Unit
}

private class GlideFlingBehavior(
    private val density: Float,
    private val ratePerSecond: Float,
) : FlingBehavior {
    private var endGlide: (() -> Unit)? = null

    /**
     * Ends the running glide where it is; false if there is none. By the time this returns the list
     * no longer counts as scrolling, which cancelling its scroll would only achieve a moment later.
     */
    fun release(): Boolean {
        val end = endGlide ?: return false
        end()
        return true
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (abs(initialVelocity) <= 1f) return 0f
        val scrollScope = this
        val curve = GlideCurve(
            initialVelocity = initialVelocity * glideBoost(abs(initialVelocity) / density),
            ratePerSecond = ratePerSecond,
            brakeSpeed = GlideBrakeSpeed * density,
        )
        val context = currentCoroutineContext()
        val velocityLeft = try {
            suspendCancellableCoroutine<Float> { continuation ->
                // The frames run beside the fling, so that release() can end the fling between two.
                val frames = CoroutineScope(context).launch(start = CoroutineStart.UNDISPATCHED) {
                    val result = runCatching { scrollScope.glide(curve) }
                    if (continuation.isActive) continuation.resumeWith(result)
                }
                endGlide = {
                    frames.cancel()
                    if (continuation.isActive) {
                        val dispatcher = context[ContinuationInterceptor] as? CoroutineDispatcher
                        if (dispatcher != null) {
                            with(continuation) { dispatcher.resumeUndispatched(0f) }
                        } else {
                            continuation.resume(0f)
                        }
                    }
                }
            }
        } finally {
            endGlide = null
        }
        // What is left goes into the overscroll, which should not see more than the finger gave.
        return velocityLeft.coerceIn(-abs(initialVelocity), abs(initialVelocity))
    }

    /**
     * Scrolls along [curve] and returns the velocity left when the list hit its start or end. Zero
     * after a glide that ran out: Android takes any rest for a hit and stretches the list mid-page,
     * and a list that is stretched claims every touch for itself.
     */
    private suspend fun ScrollScope.glide(curve: GlideCurve): Float {
        var startNanos = 0L
        var started = false
        var seconds = 0f
        var travelled = 0f
        while (seconds < curve.durationSeconds) {
            val hitEdge = withFrameNanos { now ->
                if (!started) {
                    started = true
                    startNanos = now - GlideFirstFrameNanos
                }
                seconds = ((now - startNanos) / NanosPerSecond).coerceAtMost(curve.durationSeconds)
                val distance = curve.distanceAt(seconds)
                val delta = distance - travelled
                travelled = distance
                abs(delta - scrollBy(delta)) > 0.5f
            }
            if (hitEdge) return curve.velocityAt(seconds)
        }
        return 0f
    }
}

/** What a release at [speedDp] per second is sped up by: nothing when slow, the full boost when fast. */
internal fun glideBoost(speedDp: Float): Float {
    val fraction = ((speedDp - GlideBoostFromSpeed) / (GlideBoostFullSpeed - GlideBoostFromSpeed)).coerceIn(0f, 1f)
    return 1f + (GlideVelocityBoost - 1f) * fraction * fraction * (3f - 2f * fraction)
}

/**
 * A glide whose speed decays exponentially towards a little below zero, and that ends where it gets
 * to zero: v(t) = (v0 + b) * e^(-k t) - b. Decaying towards zero itself it would never arrive, and
 * have to be cut off while still moving.
 *
 * Evaluated from the elapsed time (not integrated per frame), so a dropped frame never changes where
 * the glide ends up.
 */
internal class GlideCurve(
    initialVelocity: Float,
    private val ratePerSecond: Float,
    private val brakeSpeed: Float,
) {
    private val direction = sign(initialVelocity)
    private val speed = abs(initialVelocity)

    val durationSeconds: Float = ln(1f + speed / brakeSpeed) / ratePerSecond

    fun distanceAt(seconds: Float): Float {
        val t = seconds.coerceIn(0f, durationSeconds)
        return direction * ((speed + brakeSpeed) / ratePerSecond * (1f - exp(-ratePerSecond * t)) - brakeSpeed * t)
    }

    fun velocityAt(seconds: Float): Float {
        val t = seconds.coerceIn(0f, durationSeconds)
        return direction * ((speed + brakeSpeed) * exp(-ratePerSecond * t) - brakeSpeed).coerceAtLeast(0f)
    }
}

internal object UnscaledMotionDurationScale : MotionDurationScale {
    override val scaleFactor: Float = 1f
}
