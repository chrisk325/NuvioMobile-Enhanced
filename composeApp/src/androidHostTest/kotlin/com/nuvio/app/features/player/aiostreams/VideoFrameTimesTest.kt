package com.nuvio.app.features.player.aiostreams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VideoFrameTimesTest {
    @Test
    fun afterGivesTheNextFrameReadInPresentationOrder() {
        val times = VideoFrameTimes()
        // Decode order, as B-frames come.
        listOf(0L, 125_000L, 41_708L, 83_416L).forEach(times::add)
        assertEquals(41_708L, times.after(0))
        assertEquals(83_416L, times.after(41_708))
        assertNull(times.after(125_000))
    }

    @Test
    fun trimForgetsFramesBefore() {
        val times = VideoFrameTimes()
        listOf(0L, 41_708L, 83_416L).forEach(times::add)
        times.trim(41_708)
        assertEquals(41_708L, times.after(Long.MIN_VALUE))
    }

    @Test
    fun clearForgetsEverything() {
        val times = VideoFrameTimes()
        times.add(1_000)
        times.clear()
        assertNull(times.after(Long.MIN_VALUE))
    }
}
