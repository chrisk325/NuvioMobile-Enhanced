package com.nuvio.app.features.cinema

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Motion of one details card: it grows with its page's scroll position (see [CinemaCard.attach])
 * and, at the top, follows a pull down that lets go of it once pulled far or fast enough.
 */
@Stable
internal class CinemaCardState(
    private val scope: CoroutineScope,
    private val density: Float,
    metrics: CinemaMetrics,
    overscanBottom: Dp,
    /** A page returned to while scrolled starts out full screen. */
    startsFullScreen: Boolean,
    private val onDismiss: () -> Unit,
) : CinemaCard {
    var metrics by mutableStateOf(metrics)
    override var overscanBottom by mutableStateOf(overscanBottom)

    private var list by mutableStateOf<LazyListState?>(null)
    private var shownExpansion by mutableFloatStateOf(if (startsFullScreen) 1f else 0f)

    override var overlayOpen by mutableStateOf(false)
    override var isPageShown by mutableStateOf(false)

    override var isFullScreen by mutableStateOf(startsFullScreen)
        private set

    override val expansion: Float
        get() = shownExpansion

    override val expandDistance: Int
        get() = metrics.expandDistance.roundToInt()

    /** How far the card is pulled down, in pixels. */
    var pull by mutableFloatStateOf(0f)
        private set

    private var pullJob: Job? = null
    private var dismissed = false

    override fun attach(list: LazyListState) {
        this.list = list
    }

    override fun detach(list: LazyListState) {
        if (this.list === list) this.list = null
    }

    /** Where the scroll position wants the card to be; right where it is while there is no page. */
    private fun targetExpansion(): Float {
        val list = list ?: return shownExpansion
        if (list.firstVisibleItemIndex > 0) return 1f
        val offset = list.firstVisibleItemScrollOffset.toFloat()
        if (offset <= 0f || offset >= metrics.expandDistance) return if (offset > 0f) 1f else 0f
        return cinemaExpansion(offset, metrics.expandDistance, list.scrollableDistance(offset))
    }

    /** How far the page can scroll in all, or null while its end isn't in view. */
    private fun LazyListState.scrollableDistance(offset: Float): Float? {
        val info = layoutInfo
        val last = info.visibleItemsInfo.lastOrNull()?.takeIf { it.index == info.totalItemsCount - 1 } ?: return null
        val below = last.offset + last.size + info.afterContentPadding - info.viewportEndOffset
        return offset + below.coerceAtLeast(0)
    }

    /** Keeps the card at its scroll position. Runs only while the two differ. */
    suspend fun follow() {
        while (true) {
            // Asked anew each time: the page may have moved on in the very frame the card arrived.
            snapshotFlow { targetExpansion() != shownExpansion }.first { it }
            var moving = true
            var last = 0L
            // In the frame callback itself, so that each step still shows in its own frame.
            while (moving) withFrameNanos { now ->
                val target = targetExpansion()
                val elapsed = if (last == 0L) 1f / 60f else ((now - last) / 1e9f).coerceIn(0f, 0.05f)
                show(followExpansion(shownExpansion, target, elapsed))
                last = now
                moving = shownExpansion != target
            }
        }
    }

    /** What has to change for a page at rest to be looked at again. */
    private data class Rest(
        val list: LazyListState?,
        val isScrolling: Boolean,
        val canScrollForward: Boolean,
        val isPulled: Boolean,
    )

    /** A scroll that stops halfway goes on to the card or to the full screen, whichever it headed for. */
    suspend fun settle() {
        // Not collectLatest: the scrolling started here would cancel itself.
        snapshotFlow {
            Rest(list, list?.isScrollInProgress == true, list?.canScrollForward == true, pull > 0f)
        }.collect {
            val list = list ?: return@collect
            if (list.isScrollInProgress) return@collect
            // Not every scroll ends in a fling, which normally lets go of a pulled card.
            if (pull > 0f && !dismissed && pullJob?.isActive != true) springBack(velocity = 0f)
            if (list.firstVisibleItemIndex > 0) return@collect
            val offset = list.firstVisibleItemScrollOffset.toFloat()
            val distance = metrics.expandDistance
            if (offset <= 0f || offset >= distance) return@collect
            val opening = offset > distance * (if (list.lastScrolledBackward) 0.85f else 0.15f)
            // A short page is at its end already, which counts as full screen.
            if (opening && !list.canScrollForward) return@collect
            try {
                list.animateScrollBy(
                    // One pixel further, so that rounding can't leave it just short.
                    value = if (opening) distance - offset + 1f else -offset,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 260f),
                )
            } catch (_: CancellationException) {
                // Only a finger that took over, unless the card itself is gone.
                currentCoroutineContext().ensureActive()
            }
        }
    }

    /** Scrolls the page to its top and waits for it to be a card again. */
    suspend fun collapse() {
        val list = list ?: return
        list.scrollToItem(0)
        snapshotFlow { shownExpansion }.first { it <= 0f }
    }

    private fun springBack(velocity: Float) {
        pullJob?.cancel()
        pullJob = scope.launch {
            animate(
                initialValue = pull,
                targetValue = 0f,
                initialVelocity = velocity,
                animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f),
            ) { value, _ -> pull = value.coerceAtLeast(0f) }
        }
    }

    private fun show(value: Float) {
        shownExpansion = value
        val full = value >= 1f
        if (isFullScreen != full) isFullScreen = full
    }

    val pullConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (available.y >= 0f || pull <= 0f || dismissed || overlayOpen) return Offset.Zero
            pullJob?.cancel()
            // A pull is given back before the page scrolls.
            val before = pull
            pull = (pull + available.y * PullFollow).coerceAtLeast(0f)
            return Offset(0f, ((pull - before) / PullFollow))
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (available.y <= 0f || dismissed || overlayOpen || source != NestedScrollSource.UserInput) return Offset.Zero
            // Something else on the page that scrolls, such as text in an overlay.
            if (list?.isScrollInProgress != true) return Offset.Zero
            // Only a card can be pulled; a page still shrinking back to one just arrives.
            if (shownExpansion > 0.05f) return Offset(0f, available.y)
            pullJob?.cancel()
            pull += available.y * PullFollow
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            // A row flung sideways while the card springs back has nothing to do with the pull.
            if (pull <= 0f || dismissed || (available.y == 0f && available.x != 0f)) return Velocity.Zero
            val far = pull > DismissPull * density
            val fast = available.y > DismissVelocity * density && pull > MinDismissPull * density
            if ((far && available.y > -DismissVelocity * density) || fast) {
                dismissed = true
                onDismiss()
            } else {
                springBack(velocity = available.y * PullFollow)
            }
            return Velocity(0f, available.y)
        }
    }

    private companion object {
        /** The card trails the finger a little while pulled. */
        const val PullFollow = 0.72f

        /** In dp, and dp per second. */
        const val DismissPull = 96f
        const val MinDismissPull = 12f
        const val DismissVelocity = 900f
    }
}
