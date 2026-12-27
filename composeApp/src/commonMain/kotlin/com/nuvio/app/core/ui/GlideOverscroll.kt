package com.nuvio.app.core.ui

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.unit.Velocity

/**
 * The platform's overscroll, looking the same, that lets go of the list once the finger has.
 *
 * A list whose edge is still settling back claims the next touch for itself at once. After a glide
 * into the end of a page, a row on it could then not be swiped until the edge had come to rest (nor
 * the page be scrolled from a row that had reached its end). See also [releaseGlideOnTouch], which
 * does the same for the glide itself.
 */
@Composable
internal fun rememberGlideOverscrollFactory(): OverscrollFactory? {
    val platform = LocalOverscrollFactory.current
    if (!nuvioPlatformUsesGlideFling || platform == null || platform is GlideOverscrollFactory) return platform
    return remember(platform) { GlideOverscrollFactory(platform) }
}

private data class GlideOverscrollFactory(private val platform: OverscrollFactory) : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = GlideOverscrollEffect(platform.createOverscrollEffect())
}

private class GlideOverscrollEffect(private val platform: OverscrollEffect) : OverscrollEffect {
    /** Whether a finger is dragging the list, and so may be holding its edge. */
    private var held = false

    override val isInProgress: Boolean
        get() = held && platform.isInProgress

    override val node: DelegatableNode
        get() = platform.node

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset,
    ): Offset {
        if (source == NestedScrollSource.UserInput) held = true
        return platform.applyToScroll(delta, source, performScroll)
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        held = false
        platform.applyToFling(velocity, performFling)
    }
}
