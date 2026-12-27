package com.nuvio.app.features.cinema

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import com.nuvio.app.core.ui.PosterLiftSource
import kotlin.math.abs

/**
 * The posters currently composed, by [PosterLiftSource.posterKey], so that a closing details card
 * can find the one to shrink into. Main thread only. Holding a source here costs a map entry; its
 * place on screen is only worked out when a card asks for it.
 */
internal object PosterLiftRegistry {
    private val sources = HashMap<String, MutableList<PosterLiftSource>>()

    /**
     * True while a hero is on its way to or from a details card. It covers what floats over it in
     * the page, which can come back in once the hero has landed instead of popping up.
     */
    var isHeroInFlight by mutableStateOf(false)

    fun add(source: PosterLiftSource) {
        val key = source.posterKey ?: return
        sources.getOrPut(key) { ArrayList(1) }.add(source)
    }

    fun remove(source: PosterLiftSource) {
        val key = source.posterKey ?: return
        val list = sources[key] ?: return
        list.remove(source)
        if (list.isEmpty()) sources.remove(key)
    }

    /**
     * The drawn poster of [posterKey] that shows best inside [viewport] (root coordinates), of
     * which at least [minVisible] must be in it. The same title can be listed in several rows; the
     * poster nearest to [near] wins, in the same row if there is one. Posters on the page of
     * [closing] are left out: that page is the one that shrinks into the poster.
     */
    fun find(
        posterKey: String,
        viewport: Rect,
        near: Rect,
        closing: CinemaCard?,
        minVisible: Float = MinVisibleFraction,
    ): PosterLiftSource? =
        sources[posterKey]
            ?.asSequence()
            ?.filter { it.canLift && (closing == null || it.owner !== closing) }
            ?.mapNotNull { source -> source.liveBounds?.let { source to it } }
            ?.filter { (_, bounds) -> bounds.visibleFraction(viewport) >= minVisible }
            ?.minByOrNull { (_, bounds) ->
                abs(bounds.center.y - near.center.y) * RowPreference + abs(bounds.center.x - near.center.x)
            }
            ?.first

    private fun Rect.visibleFraction(viewport: Rect): Float {
        if (width <= 0f || height <= 0f || !overlaps(viewport)) return 0f
        val visible = intersect(viewport)
        return (visible.width * visible.height) / (width * height)
    }

    /** Less than this and shrinking into the poster would look like shrinking into the edge. */
    private const val MinVisibleFraction = 0.35f

    /** The row below is always further away than the far end of the same row. */
    private const val RowPreference = 100f
}
