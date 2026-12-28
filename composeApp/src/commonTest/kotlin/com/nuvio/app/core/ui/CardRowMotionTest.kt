package com.nuvio.app.core.ui

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CardRowMotionTest {
    private fun CardRowSprings.run(speed: Float, frames: Int, framesPerSecond: Int) {
        repeat(frames) { advance(speedDpPerSecond = speed, seconds = 1f / framesPerSecond) }
    }

    private fun shown(start: Float) =
        cardShownFraction(start = start, width = 300f, rowWidth = 1000f, startPadding = 50f, fadeWidth = 400f)

    @Test
    fun `an unknown or missing style is the default one`() {
        assertEquals(CardScrollStyle.Default, CardScrollStyle.fromKey(null))
        assertEquals(CardScrollStyle.Default, CardScrollStyle.fromKey("nonsense"))
        CardScrollStyle.entries.forEach { assertEquals(it, CardScrollStyle.fromKey(it.key)) }
    }

    @Test
    fun `cards come to rest after the row has stopped`() {
        val springs = CardRowSprings()
        springs.run(speed = 2000f, frames = 60, framesPerSecond = 60)
        assertTrue(springs.trail > 0.9f && springs.lean > 0.9f)
        assertTrue(!springs.isAtRest)
        springs.run(speed = 0f, frames = 120, framesPerSecond = 60)
        assertTrue(springs.isAtRest)
    }

    @Test
    fun `cards move alike at 60 and 120 Hz`() {
        val slow = CardRowSprings().apply { run(speed = 1500f, frames = 6, framesPerSecond = 60) }
        val fast = CardRowSprings().apply { run(speed = 1500f, frames = 12, framesPerSecond = 120) }
        assertEquals(slow.trail, fast.trail, 0.01f)
        assertEquals(slow.lean, fast.lean, 0.01f)
    }

    @Test
    fun `a card in full view is untouched and one that has left is gone`() {
        assertEquals(1f, shown(start = 50f))
        assertEquals(1f, shown(start = 700f))
        assertEquals(0f, shown(start = -300f))
        assertEquals(0f, shown(start = 1000f))
        assertTrue(shown(start = -100f) in 0.01f..0.99f)
        assertTrue(shown(start = 900f) in 0.01f..0.99f)
    }

    @Test
    fun `gaps open ahead of the finger more than they close behind it`() {
        assertEquals(0f, cardTrailShift(trail = 0f, distance = 500f, unit = 400f))
        assertEquals(0f, cardTrailShift(trail = 1f, distance = 0f, unit = 400f), 0.001f)
        val ahead = cardTrailShift(trail = 1f, distance = 800f, unit = 400f)
        val behind = cardTrailShift(trail = 1f, distance = -800f, unit = 400f)
        assertTrue(ahead > behind && behind > 0f)
        // The same the other way round when the row is swiped back.
        assertEquals(-ahead, cardTrailShift(trail = -1f, distance = -800f, unit = 400f), 0.001f)
    }

    @Test
    fun `the lean is looked up as it was a moment ago`() {
        val history = LeanHistory()
        assertEquals(0f, history.valueAgo(0.05f))
        repeat(10) { history.add(value = (it + 1) / 10f, secondsLater = 0.01f) }
        assertEquals(1f, history.valueAgo(0f), 0.001f)
        assertEquals(0.75f, history.valueAgo(0.025f), 0.001f)
        assertTrue(abs(history.valueAgo(1f)) < 0.001f)
        history.clear()
        assertEquals(0f, history.valueAgo(0f))
    }
}
