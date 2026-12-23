package com.nuvio.app.core.ui.jelly

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JellyTrackTest {
    private fun track(open: Float, mirrored: Boolean = false, foldedTab: Float = 0f) = JellyTrack(
        width = 334f,
        height = 64f,
        count = 5,
        detached = true,
        open = open,
        mirrored = mirrored,
        foldedTab = foldedTab,
    )

    @Test
    fun `open track shares the pill between the tabs and centres the last one in its circle`() {
        val track = track(open = 1f)
        assertEquals(334f - 32f, track.center(4f), 0.001f)
        assertEquals(56f, track.slotWidth(4f), 0.001f)
        // The pill ends a gap before the circle and its last slot ends an inset before that.
        val pillEnd = 334f - 64f - JellyDetachedGap
        assertEquals(pillEnd - track.inset, track.center(3f) + track.slotWidth(3f) / 2, 0.001f)
        for (index in 0..4) assertEquals(1f, track.visibility(index.toFloat()), 0.001f)
    }

    @Test
    fun `folded track keeps only the first tab and the detached one, in circles at either end`() {
        val track = track(open = 0f)
        assertEquals(32f, track.center(0f), 0.001f)
        assertEquals(56f, track.slotWidth(0f), 0.001f)
        assertEquals(334f - 32f, track.center(4f), 0.001f)
        assertEquals(listOf(1f, 0f, 0f, 0f, 1f), (0..4).map { track.visibility(it.toFloat()) })
    }

    @Test
    fun `folding closes over the tabs one after the other`() {
        val previous = FloatArray(5) { 1f }
        for (step in 100 downTo 0) {
            val track = track(open = step / 100f)
            val visibility = (0..4).map { track.visibility(it.toFloat()) }
            assertEquals(1f, visibility[0], 0.001f, "first tab at $step")
            assertEquals(1f, visibility[4], 0.001f, "detached tab at $step")
            for (index in 1..3) {
                assertTrue(visibility[index] <= previous[index] + 0.001f, "tab $index came back at $step")
                assertTrue(visibility[index] <= visibility[index - 1] + 0.001f, "tab $index outlived its neighbour at $step")
                previous[index] = visibility[index]
            }
        }
    }

    @Test
    fun `pill folds around whichever tab is current`() {
        for (tab in 0..3) {
            val folded = track(open = 0f, foldedTab = tab.toFloat())
            assertEquals(32f, folded.center(tab.toFloat()), 0.001f)
            assertEquals(334f - 32f, folded.center(4f), 0.001f)
            for (index in 0..4) {
                val expected = if (index == tab || index == 4) 1f else 0f
                assertEquals(expected, folded.visibility(index.toFloat()), 0.001f, "tab $index around $tab")
            }
            for (step in 0..100) {
                val track = track(open = step / 100f, foldedTab = tab.toFloat())
                assertEquals(1f, track.visibility(tab.toFloat()), 0.001f, "tab $tab at $step")
            }
            val open = track(open = 1f, foldedTab = tab.toFloat())
            for (index in 0..4) {
                assertEquals(track(open = 1f).center(index.toFloat()), open.center(index.toFloat()), 0.001f)
            }
        }
    }

    @Test
    fun `mirrored track is the same track seen from the other side`() {
        for (open in listOf(0f, 0.4f, 1f)) {
            for (index in 0..4) {
                val position = index.toFloat()
                assertEquals(334f - track(open).center(4f - index), track(open, mirrored = true).center(position), 0.001f)
                assertEquals(track(open).visibility(4f - index), track(open, mirrored = true).visibility(position), 0.001f)
                assertEquals(
                    334f - track(open, foldedTab = 2f).center(4f - index),
                    track(open, mirrored = true, foldedTab = 2f).center(position),
                    0.001f,
                )
            }
        }
    }

    @Test
    fun `touches resolve to the tab they are over while the pill opens`() {
        for (mirrored in listOf(false, true)) {
            for (open in listOf(0.25f, 0.5f, 0.75f, 1f)) {
                val track = track(open, mirrored)
                for (index in 0..4) {
                    val center = track.center(index.toFloat())
                    assertEquals(index, track.indexAt(center), "open=$open mirrored=$mirrored")
                    assertEquals(index.toFloat(), track.positionAt(center), 0.001f)
                }
            }
        }
    }

    @Test
    fun `selection leaves and returns through its closed pill`() {
        val motion = JellyMotion(0, 4)
        motion.resize(320f, 64f, 4)
        motion.select(-1)
        repeat(240) { motion.advance(1.0 / 60) }
        assertEquals(false, motion.selectionVisible)
        assertEquals(0f, motion.frame.pillScaleX, 0.001f)

        // Reappears on the new tab instead of travelling there from the old one.
        motion.select(3)
        motion.advance(1.0 / 60)
        assertEquals(3f, motion.frame.position, 0.001f)
        repeat(240) { motion.advance(1.0 / 60) }
        assertTrue(motion.selectionVisible)
        assertEquals(1f, motion.frame.pillScaleX, 0.001f)
    }

    @Test
    fun `crossing only counts between the pill and the circle`() {
        assertEquals(0f, jellyDetachedCrossing(position = 2.5f, count = 5, mirrored = false))
        assertEquals(1f, jellyDetachedCrossing(position = 3.5f, count = 5, mirrored = false))
        assertEquals(0f, jellyDetachedCrossing(position = 4f, count = 5, mirrored = false))
        assertEquals(1f, jellyDetachedCrossing(position = 0.5f, count = 5, mirrored = true))
    }
}
