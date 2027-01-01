package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.Dp
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** What the Play button of a page is found by once the page is shown again. See [PosterLiftSource.posterKey]. */
internal const val PlayButtonKey = "play-button"

/** What was pressed to play something, for the streams page to grow out of. */
internal class PlayAnchor(
    val source: PosterLiftSource,
    val bounds: Rect,
    /** Null for a button, whose ends are round. */
    val cornerRadius: Dp?,
)

/** Hand-off between what is pressed and the navigation that follows, if that leads to the streams. */
internal object PlayAnchorHolder {
    private val Lifetime = 2.seconds
    private var pending: PlayAnchor? = null
    private var since: TimeMark? = null

    fun offer(source: PosterLiftSource, cornerRadius: Dp?) {
        pending = source.bounds?.let { PlayAnchor(source, it, cornerRadius) }
        since = TimeSource.Monotonic.markNow()
    }

    fun take(): PlayAnchor? {
        val offered = pending?.takeIf { since?.elapsedNow()?.let { age -> age < Lifetime } == true }
        pending = null
        since = null
        return offered
    }
}

/** The source of a Play button, which records it with [heldCard]. */
@Composable
internal fun rememberPlayButtonSource(): PosterLiftSource {
    val graphicsContext = LocalGraphicsContext.current
    return remember(graphicsContext) { PosterLiftSource(graphicsContext, posterKey = PlayButtonKey) }
}
