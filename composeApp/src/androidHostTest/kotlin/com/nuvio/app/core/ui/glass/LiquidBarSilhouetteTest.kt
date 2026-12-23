package com.nuvio.app.core.ui.glass

import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiquidBarSilhouetteTest {
    private fun silhouette(open: Float, bridge: Float = 0f) = liquidBarSilhouette(
        width = 334f,
        height = 64f,
        cornerRadius = 32f,
        open = open,
        bridge = bridge,
        unit = 1f,
        mirrored = false,
    )

    @Test
    fun `folds from a pill into a circle and never touches the other one`() {
        assertEquals(334f - 64f - 8f, silhouette(open = 1f).bodyEnd, 0.001f)
        assertEquals(64f, silhouette(open = 0f).bodyEnd, 0.001f)
        // The spring may overshoot past closed; the pill never gets narrower than a circle.
        assertEquals(64f, silhouette(open = -0.02f).bodyEnd, 0.001f)
        for (step in 0..100) {
            val shape = silhouette(open = step / 100f)
            assertFalse(shape.whole)
            assertFalse(shape.joined)
        }
    }

    @Test
    fun `neck thickens steadily while the selection pulls the drops together`() {
        var previous = 0f
        for (step in 0..1000) {
            val shape = silhouette(open = 1f, bridge = step / 1000f)
            if (!shape.joined) {
                assertEquals(0f, previous, "neck broke at $step")
                continue
            }
            assertTrue(shape.neckHalf >= previous - 0.001f, "neck shrank at $step")
            assertTrue(shape.neckHalf - previous < 4f, "neck jumped at $step")
            previous = shape.neckHalf
        }
        assertTrue(previous > 0f)
    }

    @Test
    fun `neck curve meets the rounded ends without a corner`() {
        for (step in 0..100) {
            val shape = silhouette(open = 1f, bridge = step / 100f)
            if (!shape.joined) continue
            // Tangent circles: the distance between their centres is the sum of their radii.
            val offset = shape.neckHalf + shape.neckFillet
            val distance = sqrt(shape.neckReach * shape.neckReach + offset * offset)
            assertEquals(shape.cornerRadius + shape.neckFillet, distance, 0.05f)
        }
    }
}
