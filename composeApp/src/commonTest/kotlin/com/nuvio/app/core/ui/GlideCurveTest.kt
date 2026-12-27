package com.nuvio.app.core.ui

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GlideCurveTest {
    private fun curve(velocity: Float) = GlideCurve(velocity, ratePerSecond = 2.3f, brakeSpeed = 120f)

    @Test
    fun `a glide starts at the release speed and ends at a standstill`() {
        val curve = curve(3000f)
        assertEquals(0f, curve.distanceAt(0f), 0.01f)
        assertEquals(3000f, curve.velocityAt(0f), 0.01f)
        assertEquals(0f, curve.velocityAt(curve.durationSeconds), 0.05f)
    }

    @Test
    fun `a glide only ever slows down and never turns back`() {
        val curve = curve(3000f)
        val steps = (0..200).map { curve.durationSeconds * it / 200f }
        steps.zipWithNext { a, b ->
            assertTrue(curve.velocityAt(b) <= curve.velocityAt(a))
            assertTrue(curve.distanceAt(b) >= curve.distanceAt(a) - 0.01f)
        }
    }

    @Test
    fun `a glide backwards mirrors one forwards`() {
        val forwards = curve(1500f)
        val backwards = curve(-1500f)
        assertEquals(forwards.durationSeconds, backwards.durationSeconds)
        assertEquals(forwards.distanceAt(0.3f), -backwards.distanceAt(0.3f))
        assertEquals(forwards.velocityAt(0.3f), -backwards.velocityAt(0.3f))
    }

    @Test
    fun `only fast flicks are sped up`() {
        assertEquals(1f, glideBoost(100f))
        assertTrue(abs(glideBoost(5000f) - 1.35f) < 0.001f)
        assertTrue(glideBoost(650f) in 1.1f..1.25f)
    }
}
