package com.nuvio.app.navigation

import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import com.nuvio.app.isIos

/**
 * [entry] painted once into a layer while a page transition runs, which then only moves and fades
 * that picture. Otherwise the GPU paints both pages anew for every frame: artwork, lists, glass and
 * text. A page that does change meanwhile is painted again where it changed, and at rest there is
 * no layer, so nothing looks different.
 *
 * Android only: Skia on iOS keeps no such layer between frames, so there it would be extra work.
 *
 * @param covered whether another page is on top of this one, which stays in the back stack.
 * @param opensByItself the page grows out of a poster or a button by an animation of its own. All of it changes
 * on each of those frames, so it gets the layer only once it has been on screen.
 * @param enabled read for each frame; false while something else animates this page from within.
 */
internal fun pageLayerEntry(
    key: NavKey,
    entry: NavEntry<NavKey>,
    covered: () -> Boolean,
    opensByItself: Boolean,
    enabled: () -> Boolean,
): NavEntry<NavKey> {
    if (isIos) return entry
    return NavEntry(key = key, contentKey = entry.contentKey, metadata = entry.metadata) {
        PageLayer(covered, opensByItself, enabled) { entry.Content() }
    }
}

@Composable
private fun PageLayer(
    covered: () -> Boolean,
    opensByItself: Boolean,
    enabled: () -> Boolean,
    content: @Composable () -> Unit,
) {
    val transition = LocalNavAnimatedContentScope.current.transition
    var hasOpened by rememberSaveable { mutableStateOf(false) }
    if (!hasOpened && transition.currentState == EnterExitState.Visible) {
        SideEffect { hasOpened = true }
    }
    Box(
        modifier = Modifier.graphicsLayer {
            val moving = transition.isRunning || transition.currentState != transition.targetState
            val still = !opensByItself ||
                covered() ||
                hasOpened && transition.targetState == EnterExitState.Visible
            if (moving && still && enabled()) compositingStrategy = CompositingStrategy.Offscreen
        },
        propagateMinConstraints = true,
    ) {
        content()
    }
}
