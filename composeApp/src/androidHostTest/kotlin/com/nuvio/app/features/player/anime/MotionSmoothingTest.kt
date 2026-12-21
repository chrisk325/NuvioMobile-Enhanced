package com.nuvio.app.features.player.anime

import com.nuvio.app.features.player.AnimeEnhancementStatus
import com.nuvio.app.features.player.withMotionSmoothing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MotionSmoothingTest {
    private fun framesOver(sourceIntervalUs: Long, frames: Int, targetFps: Int = 60): List<Long> {
        val output = mutableListOf<Long>()
        var previous = 0L
        for (index in 1..frames) {
            val current = index * sourceIntervalUs
            output += MotionSmoothingEffect.outputTimestamps(previous, current, targetFps)
            previous = current
        }
        return output
    }

    @Test
    fun turns24FpsIntoA60FpsGrid() {
        val output = framesOver(sourceIntervalUs = 41_667L, frames = 24)
        assertEquals(60, output.size)
        assertEquals(output.sorted().distinct(), output)
        val gaps = output.zipWithNext { a, b -> b - a }
        assertTrue(gaps.all { it in 16_666L..16_667L }, "uneven gaps: $gaps")
    }

    @Test
    fun turns30FpsInto60Fps() {
        val output = framesOver(sourceIntervalUs = 33_334L, frames = 30)
        assertEquals(60, output.size)
        assertEquals(output.sorted().distinct(), output)
    }

    @Test
    fun capsAtTheDisplayRateWhenItIsLower() {
        val output = framesOver(sourceIntervalUs = 41_667L, frames = 24, targetFps = 50)
        assertEquals(50, output.size)
    }

    @Test
    fun leavesFastSourcesAlone() {
        assertTrue(MotionSmoothingEffect.outputTimestamps(0L, 16_683L, 60).isEmpty())
        assertTrue(MotionSmoothingEffect.outputTimestamps(0L, 17_000L, 60).isEmpty())
    }

    @Test
    fun skipsStallsSeeksAndBackwardsTime() {
        assertTrue(MotionSmoothingEffect.outputTimestamps(0L, 250_000L, 60).isEmpty())
        assertTrue(MotionSmoothingEffect.outputTimestamps(50_000L, 10_000L, 60).isEmpty())
        assertTrue(MotionSmoothingEffect.outputTimestamps(10_000L, 10_000L, 60).isEmpty())
    }

    @Test
    fun neverExceedsTheOutputCapacity() {
        val output = MotionSmoothingEffect.outputTimestamps(0L, MotionSmoothingEffect.MAX_INTERPOLATED_INTERVAL_US, 60)
        assertTrue(output.size <= MotionSmoothingEffect.MAX_FRAMES_PER_INTERVAL)
    }

    @Test
    fun trackerKeepsTheLatestProgramsWord() {
        val updates = mutableListOf<Int>()
        val tracker = MotionSmoothingTracker { updates += it }
        val oldProgram = Any()
        val newProgram = Any()
        tracker.publish(oldProgram, 60)
        tracker.publish(newProgram, 60)
        tracker.clear(oldProgram)
        assertEquals(listOf(60), updates)
        tracker.clear(newProgram)
        assertEquals(listOf(60, 0), updates)
    }

    @Test
    fun statusAddsMotionSmoothing() {
        val sharpen = AnimeEnhancementStatus(true, false, 1920, 1080, 1920, 1080)
        assertEquals(60, sharpen.withMotionSmoothing(60, 1920, 1080)?.motionSmoothingFps)
        assertEquals(
            AnimeEnhancementStatus(false, false, 1280, 720, 1280, 720, motionSmoothingFps = 60),
            null.withMotionSmoothing(60, 1280, 720),
        )
        assertEquals(sharpen, sharpen.withMotionSmoothing(0, 1920, 1080))
        assertNull(null.withMotionSmoothing(0, 1920, 1080))
    }
}
