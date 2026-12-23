package com.nuvio.app.features.cinema

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp

/** The card a details page is shown in while Cinema Layout is on. */
@Stable
internal interface CinemaCard {
    /**
     * 0 while the page floats as a card, 1 once it fills the screen. Changes every frame of the
     * motion, so read it only while drawing or laying out, never in composition.
     */
    val expansion: Float

    /** True once the page fills the screen. Changes only at the end of the motion; safe in composition. */
    val isFullScreen: Boolean

    /**
     * The page is laid out this much taller than the screen, so that the scaled down card still
     * reaches the bottom edge. Anything placed at the page's bottom has to stay clear of it.
     */
    val overscanBottom: Dp

    /**
     * Set by the page once it is there in full and opaque, reset when it goes. Until then it draws
     * nothing where it has nothing to show yet: the card's stand-in is right below it.
     */
    var isPageShown: Boolean

    /** Set while something covers the page and wants all touches, e.g. an action menu. */
    var overlayOpen: Boolean

    /**
     * Ties the card to the page's scroll position: at the top the page is a card, and scrolling
     * down grows it to the full screen, whatever scrolls it (a drag, a fling, a jump to an episode
     * or a restored position). [attach] while the page is shown, [detach] when it goes.
     */
    fun attach(list: LazyListState)

    fun detach(list: LazyListState)
}

/** Null when the page is a plain screen (Cinema Layout off). */
internal val LocalCinemaCard = staticCompositionLocalOf<CinemaCard?> { null }
