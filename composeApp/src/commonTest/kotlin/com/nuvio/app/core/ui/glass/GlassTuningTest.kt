package com.nuvio.app.core.ui.glass

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class GlassTuningTest {

    private val look = GlassLook(
        shape = RoundedCornerShape(20.dp),
        blurRadius = 16.dp,
        colors = GlassColors.Vibrant,
        tint = Color.Black.copy(alpha = 0.6f),
        bendDepth = 24.dp,
        bend = 56.dp,
        light = 1f,
        shadow = 1f,
    )

    @Test
    fun withoutAnythingSetAllGlassIsAsItWasDesigned() {
        assertSame(look, look.tuned(GlassTuning.Default))
    }

    @Test
    fun everySettingReachesTheGlass() {
        val tuned = look.tuned(
            GlassTuning(blur = 0.5f, bend = 2f, edge = 0.5f, rainbow = 1f, colour = 2f, tint = 2f, light = 0.5f, shadow = 0f),
        )
        assertEquals(8.dp, tuned.blurRadius)
        assertEquals(3f, tuned.colors.saturation, 0.001f)
        assertEquals(112.dp, tuned.bend)
        assertEquals(12.dp, tuned.bendDepth)
        assertTrue(tuned.rainbow > 0f)
        assertEquals(1f, tuned.tint.alpha, 0.01f)
        assertEquals(0.5f, tuned.light, 0.001f)
        assertEquals(0f, tuned.shadow)
    }

    @Test
    fun whatIsSetComesBackAndNonsenseDoesNot() {
        val set = GlassTuning(quality = GlassQuality.FINE, blur = 1.4f, rainbow = 0.3f, shadow = 0f)
        assertEquals(set, decodeGlassTuning(encodeGlassTuning(set)))
        assertEquals(GlassTuning.Default, decodeGlassTuning(null))
        assertEquals(GlassTuning.Default, decodeGlassTuning("{not json"))
        assertEquals(GlassTuning(blur = 2f), decodeGlassTuning("""{"blur":9.0,"quality":"GONE","unheard":1}"""))
        assertEquals(
            GlassTuning(bend = 0f, rainbow = 1f),
            GlassTuning(blur = Float.NaN, bend = -3f, rainbow = 9f, tint = Float.POSITIVE_INFINITY).sanitized(),
        )
    }

    @Test
    fun aWiderBlurIsMadeFromFewerPixels() {
        var before = 0
        for (sigma in 0..60) {
            val shrink = glassShrink(sigma.toFloat(), GlassQuality.BALANCED)
            assertTrue(shrink in maxOf(1, before)..6)
            // Never so few that the blur could be told from a finer one.
            if (shrink > 1) assertTrue(sigma / shrink.toFloat() >= 2.3f)
            before = shrink
        }
        assertEquals(1, glassShrink(0f, GlassQuality.BALANCED))
        assertTrue(glassShrink(28f, GlassQuality.FINE) < glassShrink(28f, GlassQuality.BALANCED))
    }
}
