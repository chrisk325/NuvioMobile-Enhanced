package com.nuvio.app.core.ui.jelly

import kotlin.math.floor

/** Space between the tab pill and the detached circle once they have fully separated. */
internal const val JellyDetachedGap = 8f

private const val JellyTrackInset = 4f

/**
 * Where every tab sits on the bar. Positions are visual (left to right) and may be fractional
 * while the selection travels. All sizes share one unit: dp with [unit] 1, or px with [unit] set
 * to the density.
 *
 * With [detached], the last destination owns a circle of its own. [split] moves it between the
 * two layouts: 0 is one pill with equal slots, 1 is the pill and the circle side by side. A
 * spring may push it slightly past either end.
 */
internal class JellyTrack(
    private val width: Float,
    private val height: Float,
    private val count: Int,
    private val detached: Boolean = false,
    private val split: Float = 0f,
    private val mirrored: Boolean = false,
    unit: Float = 1f,
) {
    val inset: Float = JellyTrackInset * unit

    private val gap = JellyDetachedGap * unit
    private val progress = split.coerceIn(0f, 1f)
    private val evenSlot = ((width - 2 * inset) / count.coerceAtLeast(1)).coerceAtLeast(0f)
    private val groupCount = if (detached) (count - 1).coerceAtLeast(1) else count.coerceAtLeast(1)

    private val groupSlot = if (detached) {
        val end = lerp(width - inset - evenSlot, width - height - gap - inset, progress)
        ((end - inset) / groupCount).coerceAtLeast(0f)
    } else {
        evenSlot
    }
    private val detachedSlot = lerp(evenSlot, height - 2 * inset, progress)
    private val detachedCenter = lerp(width - inset - evenSlot / 2, width - height / 2, progress)

    fun center(position: Float): Float {
        val center = logicalCenter(mirror(position))
        return if (mirrored) width - center else center
    }

    fun slotWidth(position: Float): Float =
        lerp(groupSlot, detachedSlot, detachedShare(mirror(position)))

    fun indexAt(x: Float): Int {
        val logicalX = if (mirrored) width - x else x
        val index = if (detached && logicalX > (inset + groupCount * groupSlot + detachedCenter - detachedSlot / 2) / 2) {
            count - 1
        } else if (groupSlot > 0f) {
            floor((logicalX - inset) / groupSlot).toInt().coerceIn(0, groupCount - 1)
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
            else -> (logicalX - inset) / groupSlot - 0.5f
        }
        return mirror(position.coerceIn(0f, (count - 1).coerceAtLeast(0).toFloat()))
    }

    private fun logicalCenter(position: Float): Float {
        val share = detachedShare(position)
        val inGroup = inset + (minOf(position, if (detached) groupCount - 1f else position) + 0.5f) * groupSlot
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
