package com.nuvio.app.features.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.xray.SceneButton
import com.nuvio.app.features.xray.SceneCastState
import com.nuvio.app.features.xray.ScenePerson

internal val CinematicPlayButtonSize = 76.dp
internal val CinematicSkipButtonSize = 56.dp

/** Between the cards and the controls around them. */
internal val CinematicSceneCastGap = 12.dp

/** The play button sits this far above the middle of the screen. */
private val PlayButtonRise = 12.dp

/** Who is in the paused scene, as the player found out for the pause screen too. */
internal class CinematicSceneCastContent(
    val state: SceneCastState,
    val selection: SceneCastSelection,
    val onButton: (SceneButton) -> Unit,
    val onPick: (ScenePerson, MetaPerson) -> Unit,
)

/** Null where the controls show no cards: other layouts, live TV, or with the setting off. */
internal val LocalCinematicSceneCast = compositionLocalOf<CinematicSceneCastContent?> { null }

/** Where the cards go among the controls, and how much of them fits there. */
internal data class CinematicSceneCastPlace(
    /** At the end side, level with the play button; else over it, under the top bar. */
    val beside: Boolean,
    val width: Dp,
    /** The width of an opened card of the [compact] ones, over the button to skip forward. */
    val openWidth: Dp,
    /** The row of cards alone, any of which opens in its place. */
    val compact: Boolean,
    val scale: Float,
)

/** Null when the controls leave no room at all. */
internal fun cinematicSceneCastPlace(
    screenWidth: Dp,
    screenHeight: Dp,
    margin: Dp,
    topBarHeight: Dp,
    /** From the bottom of the screen to just over the round buttons. */
    bottomLift: Dp,
    /** What the button to skip forward takes up beside the play button, with the gap between them. */
    skipReach: Dp,
): CinematicSceneCastPlace? {
    val beside = screenWidth > screenHeight
    val top = topBarHeight + CinematicSceneCastGap
    val besidePlay = screenWidth / 2 - CinematicPlayButtonSize / 2 - CinematicSceneCastGap - margin
    val width = if (beside) besidePlay - skipReach else (screenWidth - margin * 2).coerceAtMost(460.dp)
    val height = if (beside) {
        screenHeight - top - bottomLift
    } else {
        screenHeight / 2 - PlayButtonRise - CinematicPlayButtonSize / 2 - CinematicSceneCastGap - top
    }
    if (width < 120.dp || height < 110.dp) return null
    // As large as on the pause screen, where everything fits.
    val fullScale = (minOf(screenWidth, screenHeight) / 360.dp).coerceIn(1f, 1.4f)
    if (width >= 300.dp && height >= 330.dp * fullScale) {
        return CinematicSceneCastPlace(beside, width.coerceAtMost(460.dp), width.coerceAtMost(460.dp), compact = false, fullScale)
    }
    return CinematicSceneCastPlace(
        beside = beside,
        width = width,
        openWidth = if (beside) pauseSceneCastWidth(screenWidth).coerceAtMost(besidePlay).coerceAtLeast(width) else width,
        compact = true,
        scale = (height / 160.dp).coerceIn(0.85f, 1.15f),
    )
}

/** A camera beside the picture is level with the cards, other than with the controls. */
@Composable
internal fun cinematicSceneCastCutoutPadding(): Dp {
    val cutout = WindowInsets.displayCutout.asPaddingValues().calculateRightPadding(LayoutDirection.Ltr)
    return if (cutout > 0.dp) cutout + 8.dp else 0.dp
}

/** The pause screen's cards among the controls, there as soon as the video is paused. */
@Composable
internal fun CinematicSceneCast(
    content: CinematicSceneCastContent,
    visible: Boolean,
    place: CinematicSceneCastPlace,
    onInteraction: () -> Unit,
    modifier: Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(300)),
        exit = fadeOut(tween(200)),
        modifier = modifier,
    ) {
        SceneCastCards(
            state = content.state,
            selection = content.selection,
            scale = place.scale,
            roomy = !place.compact,
            showKnownFor = !place.compact,
            compact = place.compact,
            onButton = content.onButton,
            onPick = content.onPick,
            onInteraction = onInteraction,
            modifier = Modifier.width(if (content.selection.cardOpen) place.openWidth else place.width),
        )
    }
}
