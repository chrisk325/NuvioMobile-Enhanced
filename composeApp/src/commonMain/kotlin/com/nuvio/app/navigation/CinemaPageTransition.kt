package com.nuvio.app.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.navigation3.ui.NavDisplay

/**
 * Page motion while Cinema Layout is on, in place of [PageSlideTransition]. Pages come forward out
 * of the screen and sink back into it, in keeping with details cards growing out of their posters.
 */
internal object CinemaPageTransition {
    private const val PushMillis = 420
    private const val PushFadeMillis = 240
    private const val PopMillis = 340
    private const val PopFadeMillis = 260
    private const val GestureMillis = 420

    private const val NearScale = 0.93f
    private const val FarScale = 1.04f

    private val easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    // The covered page keeps its opacity: the new one fades in over it, so nothing shows through.
    private fun push(): ContentTransform =
        (fadeIn(tween(PushFadeMillis, easing = easing)) + scaleIn(tween(PushMillis, easing = easing), NearScale)) togetherWith
            scaleOut(tween(PushMillis, easing = easing), FarScale)

    private fun pop(): ContentTransform =
        scaleIn(tween(PopMillis, easing = easing), FarScale) togetherWith
            (fadeOut(tween(PopFadeMillis, easing = easing)) + scaleOut(tween(PopMillis, easing = easing), NearScale))

    // Seeked by the finger, so the curves stay linear.
    private fun predictivePop(): ContentTransform =
        scaleIn(tween(GestureMillis, easing = LinearEasing), FarScale) togetherWith
            (fadeOut(tween(GestureMillis, easing = LinearEasing)) +
                scaleOut(tween(GestureMillis, easing = LinearEasing), 0.88f))

    val metadata: Map<String, Any> =
        NavDisplay.transitionSpec { push() } +
            NavDisplay.popTransitionSpec { pop() } +
            NavDisplay.predictivePopTransitionSpec { _ -> predictivePop() }

    /**
     * For pages that show the app's background image through: with nothing opaque between them, the
     * page below has to dissolve too.
     */
    val seeThroughMetadata: Map<String, Any> =
        NavDisplay.transitionSpec {
            push().let { it.targetContentEnter togetherWith (it.initialContentExit + fadeOut(tween(PushFadeMillis, easing = easing))) }
        } +
            NavDisplay.popTransitionSpec {
                pop().let { (it.targetContentEnter + fadeIn(tween(PopFadeMillis, easing = easing))) togetherWith it.initialContentExit }
            } +
            NavDisplay.predictivePopTransitionSpec { _ ->
                predictivePop().let {
                    (it.targetContentEnter + fadeIn(tween(GestureMillis, easing = LinearEasing))) togetherWith it.initialContentExit
                }
            }

    /**
     * Details cards animate themselves (see CinemaDetailsHost); the page around them only has to
     * stay in place, with the one below it visible, until they are done.
     */
    val detailsMetadata: Map<String, Any> =
        NavDisplay.transitionSpec { hold() } +
            NavDisplay.popTransitionSpec { hold() } +
            NavDisplay.predictivePopTransitionSpec { _ -> hold() }

    private fun AnimatedContentTransitionScope<*>.hold(): ContentTransform =
        EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished
}
