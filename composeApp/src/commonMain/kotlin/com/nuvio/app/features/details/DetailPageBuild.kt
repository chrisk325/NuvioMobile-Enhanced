package com.nuvio.app.features.details

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Transition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioMotion
import kotlinx.coroutines.flow.first

/** Every section may be there. */
private const val AllSections = Int.MAX_VALUE

/** More than a page shows below its hero, on the tallest screen. */
private const val SectionsInView = 6

/** Taller than any screen, so that nothing after a section that is still to come is made either. */
private val HeldSectionHeight = 2000.dp

/**
 * How much of a details page is there. The hero comes first, with the sections that say what the title is. The
 * others are heavy, and made all at once they would hold up the motion that brings the page in: they wait for
 * its end, and then each gets a frame of its own.
 */
@Stable
internal class DetailPageBuild(complete: Boolean, sectionsAhead: Int) {
    private var built by mutableIntStateOf(if (complete) AllSections else sectionsAhead)

    val isComplete: Boolean get() = built == AllSections

    fun has(section: Int): Boolean = section < built

    suspend fun buildRest() {
        repeat(SectionsInView) {
            if (isComplete) return
            withFrameNanos { }
            built++
        }
        withFrameNanos { }
        built = AllSections
    }
}

/**
 * @param ready whether the page itself is shown, rather than what stands in for it while it loads.
 * @param sectionsAhead how many of the first sections come with the hero.
 * @param scope of the page transition; null if nothing has to be waited for.
 */
@Composable
internal fun rememberDetailPageBuild(
    type: String,
    id: String,
    ready: Boolean,
    sectionsAhead: Int,
    scope: AnimatedVisibilityScope?,
): DetailPageBuild {
    // Saved, as a page returned to has to be there in full for its scroll position.
    var wasComplete by rememberSaveable(type, id) { mutableStateOf(false) }
    val build = remember(type, id) { DetailPageBuild(complete = wasComplete, sectionsAhead = sectionsAhead) }
    val transition = scope?.transition
    LaunchedEffect(build, ready, transition) {
        if (!ready || build.isComplete) return@LaunchedEffect
        snapshotFlow { transition.hasArrived() }.first { it }
        build.buildRest()
        wasComplete = true
    }
    return build
}

/**
 * Whether details that arrived while the page was still coming in are held back until it is there, with what
 * stood in for them still shown. True at most once for a page: nothing that is shown goes away again.
 *
 * @param ready whether the details are there.
 * @param scope of the page transition; null if nothing has to be waited for.
 */
@Composable
internal fun rememberDetailsHeldBack(
    type: String,
    id: String,
    ready: Boolean,
    scope: AnimatedVisibilityScope?,
): Boolean {
    val transition = scope?.transition
    val arrived by remember(transition) { derivedStateOf { transition.hasArrived() } }
    // Details known from the start are part of what comes in.
    val released = remember(type, id) { booleanArrayOf(ready) }
    if (released[0] || !ready) return false
    if (!arrived) return true
    released[0] = true
    return false
}

private fun Transition<EnterExitState>?.hasArrived(): Boolean =
    this == null ||
        !isRunning && currentState == EnterExitState.Visible && targetState == EnterExitState.Visible

/** A section of the page, once it is its turn. One that comes after the page fades in. */
@Composable
internal fun DetailPageSection(build: DetailPageBuild, section: Int, content: @Composable () -> Unit) {
    val isBuilt by remember(build, section) { derivedStateOf { build.has(section) } }
    val comesLater = remember(build, section) { !isBuilt }
    when {
        !isBuilt -> Spacer(modifier = Modifier.height(HeldSectionHeight))
        !comesLater -> content()
        else -> {
            val opacity = remember { Animatable(0f) }
            LaunchedEffect(opacity) { opacity.animateTo(1f, NuvioMotion.quick()) }
            Box(modifier = Modifier.graphicsLayer { alpha = opacity.value }) { content() }
        }
    }
}
