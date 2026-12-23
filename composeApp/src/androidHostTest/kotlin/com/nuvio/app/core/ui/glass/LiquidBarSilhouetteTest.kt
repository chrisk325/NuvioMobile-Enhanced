package com.nuvio.app.core.ui.glass

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiquidBarSilhouetteTest {
    private fun silhouette(split: Float, bridge: Float = 0f) = liquidBarSilhouette(
        width = 334f,
        height = 64f,
        cornerRadius = 32f,
        split = split,
        bridge = bridge,
        unit = 1f,
        mirrored = false,
    )

    @Test
    fun `ends as one pill and as two separate drops`() {
        assertTrue(silhouette(split = 0f).whole)

        val apart = silhouette(split = 1f)
        assertFalse(apart.whole)
        assertFalse(apart.joined)
        assertEquals(334f - 64f - 8f, apart.bodyEnd, 0.001f)
    }

    @Test
    fun `neck thins steadily until it pinches off`() {
        var previous = 32f
        var pinched = false
        for (step in 0..1000) {
            val shape = silhouette(split = step / 1000f)
            if (shape.whole) {
                assertEquals(32f, previous, "one pill again after separating at $step")
                continue
            }
            if (!shape.joined) {
                pinched = true
                continue
            }
            assertFalse(pinched, "neck came back at $step")
            assertTrue(shape.neckHalf <= previous + 0.001f, "neck grew at $step")
            assertTrue(previous - shape.neckHalf < 4f, "neck jumped at $step")
            previous = shape.neckHalf
        }
        assertTrue(pinched)
    }

    @Test
    fun `neck curve meets the rounded ends without a corner`() {
        for (step in 0..100) {
            val shape = silhouette(split = step / 100f)
            if (!shape.joined) continue
            // Tangent circles: the distance between their centres is the sum of their radii.
            val offset = shape.neckHalf + shape.neckFillet
            val distance = kotlin.math.sqrt(shape.neckReach * shape.neckReach + offset * offset)
            assertTrue(abs(distance - (shape.cornerRadius + shape.neckFillet)) < 0.05f * (1f + shape.neckFillet / 100f))
        }
    }

    @Test
    fun `selection crossing pulls separated drops back together`() {
        assertTrue(silhouette(split = 1f, bridge = 1f).joined)
        assertFalse(silhouette(split = 1f, bridge = 0f).joined)
    }
}
