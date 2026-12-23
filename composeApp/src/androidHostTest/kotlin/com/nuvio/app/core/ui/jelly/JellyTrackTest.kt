package com.nuvio.app.core.ui.jelly

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JellyTrackTest {
    private fun track(split: Float, mirrored: Boolean = false) =
        JellyTrack(width = 334f, height = 64f, count = 5, detached = true, split = split, mirrored = mirrored)

    @Test
    fun `merged track spaces every tab evenly`() {
        val even = JellyTrack(width = 334f, height = 64f, count = 5)
        for (index in 0..4) {
            assertEquals(even.center(index.toFloat()), track(split = 0f).center(index.toFloat()), 0.001f)
            assertEquals(even.slotWidth(index.toFloat()), track(split = 0f).slotWidth(index.toFloat()), 0.001f)
        }
    }

    @Test
    fun `split track centres the last tab in its circle and widens the others`() {
        val split = track(split = 1f)
        assertEquals(334f - 32f, split.center(4f), 0.001f)
        assertEquals(56f, split.slotWidth(4f), 0.001f)
        // The pill ends a gap before the circle and its last slot ends an inset before that.
        val pillEnd = 334f - 64f - JellyDetachedGap
        assertEquals(pillEnd - split.inset, split.center(3f) + split.slotWidth(3f) / 2, 0.001f)
    }

    @Test
    fun `mirrored track is the same track seen from the other side`() {
        for (split in listOf(0f, 0.4f, 1f)) {
            for (index in 0..4) {
                assertEquals(
                    334f - track(split).center(4f - index),
                    track(split, mirrored = true).center(index.toFloat()),
                    0.001f,
                )
            }
        }
    }

    @Test
    fun `touches resolve to the tab they are over at every stage of the split`() {
        for (mirrored in listOf(false, true)) {
            for (split in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
                val track = track(split, mirrored)
                for (index in 0..4) {
                    val center = track.center(index.toFloat())
                    assertEquals(index, track.indexAt(center), "split=$split mirrored=$mirrored")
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
