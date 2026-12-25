package com.nuvio.app.core.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring as springSpec
import androidx.compose.animation.core.tween

/**
 * The app's motion presets. Every UI animation should use one of these so the whole app moves
 * the same way:
 *
 * - [quick]: small, local feedback. Press states, toggles, icon swaps, chips, small fades,
 *   colour and alpha changes on a single control.
 * - [standard]: the default for anything that enters, leaves or changes. Menus, overlays,
 *   content swaps, expanding rows, list item changes.
 * - [emphasized]: large surfaces and moments that deserve attention. Hero and backdrop changes,
 *   full-panel reveals, sheets, the player chrome.
 * - [spring]: anything the user drives or interrupts (drag release, reorder, press-and-release
 *   scale, page push/pop). Springs keep their velocity when retargeted, so motion never jumps.
 *
 * - [menuOpen]: pop-up menus only (long-press menus, dropdowns). The one preset that visibly bounces:
 *   the panel runs about 5% past its size and settles. See `menuGrowth`.
 *
 * Exits use [exit]: an accelerating curve, by default at [QuickMillis], so things leave decisively
 * instead of lingering.
 *
 * Long, deliberate effects (shimmer loops, marquees, ambient backdrops, cinematic intros) are not
 * presets: they keep their own timing.
 */
object NuvioMotion {
    const val QuickMillis = 150
    const val StandardMillis = 250
    const val EmphasizedMillis = 400

    /** Material standard curve: quick start, gentle settle. */
    val StandardEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Material emphasized-decelerate curve: fast entry, long soft landing for big surfaces. */
    val EmphasizedEasing: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    /** Accelerating curve for exits, so leaving elements get out of the way. */
    val ExitEasing: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f)

    /** Damping for [spring]: settles without visible bounce. */
    const val SpringDamping = Spring.DampingRatioNoBouncy

    /** Stiffness for [spring]: about as fast as [standard], but velocity-aware. */
    const val SpringStiffness = 450f

    /** Small, local feedback: press states, toggles, icon swaps, small fades. */
    fun <T> quick(delayMillis: Int = 0): TweenSpec<T> =
        tween(durationMillis = QuickMillis, delayMillis = delayMillis, easing = StandardEasing)

    /** The default for things entering, leaving or changing. */
    fun <T> standard(delayMillis: Int = 0): TweenSpec<T> =
        tween(durationMillis = StandardMillis, delayMillis = delayMillis, easing = StandardEasing)

    /** Large surfaces and moments that deserve attention. */
    fun <T> emphasized(delayMillis: Int = 0): TweenSpec<T> =
        tween(durationMillis = EmphasizedMillis, delayMillis = delayMillis, easing = EmphasizedEasing)

    /**
     * Exit counterpart of a preset: same duration as [durationMillis] (default [QuickMillis]),
     * accelerating curve.
     */
    fun <T> exit(durationMillis: Int = QuickMillis, delayMillis: Int = 0): TweenSpec<T> =
        tween(durationMillis = durationMillis, delayMillis = delayMillis, easing = ExitEasing)

    /** User-driven or interruptible motion: drags, reorder, press scale, push/pop. */
    fun <T> spring(visibilityThreshold: T? = null): SpringSpec<T> =
        springSpec(
            dampingRatio = SpringDamping,
            stiffness = SpringStiffness,
            visibilityThreshold = visibilityThreshold,
        )

    /** Opening of a pop-up menu: peaks about 5% past its size after 0.3 s, at rest after 0.5 s. */
    fun menuOpen(): SpringSpec<Float> =
        springSpec(dampingRatio = 0.7f, stiffness = 240f, visibilityThreshold = 0.001f)

    /** The spec for list items that are added, removed or moved (`Modifier.animateItem`). */
    fun <T> listPlacement(visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
        springSpec(
            dampingRatio = SpringDamping,
            stiffness = Spring.StiffnessMediumLow,
            visibilityThreshold = visibilityThreshold,
        )
}
