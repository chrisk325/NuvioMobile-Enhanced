package com.nuvio.app.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.navigation3.ui.NavDisplay

/**
 * Play and Resume: the page they were pressed on goes out of focus into its own blurred artwork,
 * which is the background of the streams, and comes back into focus on the way back.
 *
 * The page underneath stays whole and still, and the streams page is only its artwork until the
 * blend is over (see StreamsScreen), so nothing is built or laid out while it runs.
 */
internal object StreamBlendTransition {
    private const val InMillis = 300
    private const val OutMillis = 280
    private const val DelayMillis = 30
    private const val GestureMillis = 420

    private val pushEnter = fadeIn(tween(InMillis, DelayMillis))
    private val popExit = fadeOut(tween(OutMillis, DelayMillis))

    // Seeked by the finger, so the curve stays linear.
    private val gestureExit = fadeOut(tween(GestureMillis, easing = LinearEasing))

    // Only within this scope can a page be kept as it is until the other one is in.
    private fun AnimatedContentTransitionScope<*>.push(): ContentTransform =
        pushEnter togetherWith ExitTransition.KeepUntilTransitionsFinished

    private fun pop(): ContentTransform = EnterTransition.None togetherWith popExit

    private fun predictivePop(): ContentTransform = EnterTransition.None togetherWith gestureExit

    val metadata: Map<String, Any> =
        NavDisplay.transitionSpec { push() } +
            NavDisplay.popTransitionSpec { pop() } +
            NavDisplay.predictivePopTransitionSpec { _ -> predictivePop() }
}
