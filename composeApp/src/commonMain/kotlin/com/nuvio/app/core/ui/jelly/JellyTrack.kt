package com.nuvio.app.core.ui.jelly

import kotlin.math.floor

/** Space between the open tab pill and the detached circle. */
internal const val JellyDetachedGap = 8f

private const val JellyTrackInset = 4f

/**
 * Where every tab sits on the bar. Positions are visual (left to right) and may be fractional
 * while the selection travels. All sizes share one unit: dp with [unit] 1, or px with [unit] set
 * to the density.
 *
 * With [detached], the last destination owns a circle at the end of the bar and the others share a
 * pill. [open] folds that pill: 1 holds every tab, 0 is a circle around the tab at [foldedTab] at
 * the start of the bar. A spring may push it slightly past either end. [foldedTab] counts from the
 * start of the bar, whichever way [mirrored] draws it, and may rest between two tabs.
 */
internal class JellyTrack(
    private val width: Float,
    private val height: Float,
    private val count: Int,
    private val detached: Boolean = false,
    private val open: Float = 1f,
    private val mirrored: Boolean = false,
    foldedTab: Float = 0f,
    unit: Float = 1f,
) {
    val inset: Float = JellyTrackInset * unit

    private val progress = open.coerceIn(0f, 1f)
    private val groupCount = if (detached) (count - 1).coerceAtLeast(1) else count.coerceAtLeast(1)
    private val openPillEnd = if (detached) width - height - JellyDetachedGap * unit else width
    private val pillEnd = if (detached) lerp(height, openPillEnd, progress) else width
    private val circleSlot = (height - 2 * inset).coerceAtLeast(0f)

    private val groupSlot = ((openPillEnd - 2 * inset) / groupCount).coerceAtLeast(0f).let { openSlot ->
        if (detached) lerp(circleSlot, openSlot, progress) else openSlot
    }
    private val detachedCenter = width - height / 2

    /** Where the first slot starts. It leaves the bar as the pill folds around a later tab. */
    private val groupStart = if (detached) inset - foldedTab * (1f - progress) * groupSlot else inset

    fun center(position: Float): Float {
        val center = logicalCenter(mirror(position))
        return if (mirrored) width - center else center
    }

    fun slotWidth(position: Float): Float =
        lerp(groupSlot, circleSlot, detachedShare(mirror(position)))

    /**
     * How much of a tab the folding pill still shows. The tabs on either side of the one it folds
     * around slide under its ends, and each is gone by the time an end reaches its middle.
     */
    fun visibility(position: Float): Float {
        if (!detached || groupSlot <= 0f) return 1f
        val logical = mirror(position)
        val center = logicalCenter(minOf(logical, groupCount - 1f))
        val shown = (minOf(center, pillEnd - center) / (groupSlot / 2)).coerceIn(0f, 1f)
        val eased = shown * shown * (3f - 2f * shown)
        return lerp(eased, 1f, detachedShare(logical))
    }

    fun indexAt(x: Float): Int {
        val logicalX = if (mirrored) width - x else x
        val index = if (detached && logicalX > (groupStart + groupCount * groupSlot + detachedCenter - circleSlot / 2) / 2) {
            count - 1
        } else if (groupSlot > 0f) {
            floor((logicalX - groupStart) / groupSlot).toInt().coerceIn(0, groupCount - 1)
        } else {
            0
        }
        return mirror(index.toFloat()).toInt()
    }

    /** Inverse of [center], held inside the track. */
    fun positionAt(x: Float): Float {
        val logicalX = if (mirrored) width - x else x
        val lastOfGroup = logicalCenter(groupCount - 1f)
        val position = when {
            groupSlot <= 0f -> 0f
            detached && logicalX > lastOfGroup && detachedCenter > lastOfGroup ->
                groupCount - 1 + (logicalX - lastOfGroup) / (detachedCenter - lastOfGroup)
            else -> (logicalX - groupStart) / groupSlot - 0.5f
        }
        return mirror(position.coerceIn(0f, (count - 1).coerceAtLeast(0).toFloat()))
    }

    private fun logicalCenter(position: Float): Float {
        val share = detachedShare(position)
        val inGroup = groupStart + (minOf(position, if (detached) groupCount - 1f else position) + 0.5f) * groupSlot
        return lerp(inGroup, detachedCenter, share)
    }

    private fun detachedShare(position: Float): Float =
        if (detached) (position - (groupCount - 1)).coerceIn(0f, 1f) else 0f

    private fun mirror(position: Float): Float = if (mirrored) count - 1 - position else position
}

/**
 * How far the selection is between the pill and the detached circle: 0 on either side, 1 halfway.
 * The glass reaches across by this much, so the selection never travels over bare background.
 */
internal fun jellyDetachedCrossing(position: Float, count: Int, mirrored: Boolean): Float {
    val logical = if (mirrored) count - 1 - position else position
    val share = (logical - (count - 2)).coerceIn(0f, 1f)
    return 4f * share * (1f - share)
}

private fun lerp(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction
