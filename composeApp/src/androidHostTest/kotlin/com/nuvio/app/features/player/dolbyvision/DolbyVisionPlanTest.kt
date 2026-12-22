package com.nuvio.app.features.player.dolbyvision

import com.nuvio.app.features.player.DolbyVisionMode
import com.nuvio.app.features.player.DolbyVisionSettings
import com.nuvio.app.features.player.dolbyvision.DolbyVisionBaseLayerPolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyVisionPlanTest {
    private fun plan(
        settings: DolbyVisionSettings,
        auto: Decision? = null,
        canConvert: Boolean = true,
        fallback: DolbyVisionFallback = DolbyVisionFallback.None,
    ) = DolbyVisionPlan.create(settings, auto, { canConvert }, fallback)

    private val manual = DolbyVisionSettings(mode = DolbyVisionMode.ConvertToDv81)

    @Test
    fun autoFollowsTheDevice() {
        val auto = DolbyVisionSettings()
        assertEquals(DolbyVisionPlan(), plan(auto, Decision.NATIVE_DV7))
        assertTrue(plan(auto, Decision.STRIP_TO_HDR10).baseLayer)
        val converting = plan(auto, Decision.CONVERT_TO_DV81)
        assertTrue(converting.convert && converting.findHiddenDecoders)
        assertEquals(1, converting.conversionMode(7))
        assertFalse(converting.converts(5))
        assertTrue(plan(auto, Decision.CONVERT_TO_DV81, canConvert = false).baseLayer)
    }

    @Test
    fun manualConversionBacksOffInSteps() {
        val first = plan(manual)
        assertEquals(2, first.conversionMode(7))
        assertTrue(first.canRetryWithMode1)
        val second = plan(manual, fallback = DolbyVisionFallback.Mode1)
        assertEquals(1, second.conversionMode(7))
        assertFalse(second.canRetryWithMode1)
        val third = plan(manual, fallback = DolbyVisionFallback.BaseLayer)
        assertTrue(third.baseLayer)
        assertFalse(third.convert)
    }

    @Test
    fun conversionOptionsOnlyCountWhenConvertingManually() {
        val options = manual.copy(convertProfile5 = true, preserveMapping = true)
        assertTrue(plan(options).converts(5))
        assertEquals(3, plan(options).conversionMode(5))
        assertEquals(5, plan(options).conversionMode(7))
        assertFalse(plan(options.copy(mode = DolbyVisionMode.Auto), Decision.CONVERT_TO_DV81).converts(5))
        val forced = plan(options.copy(conversionMode = 0))
        assertEquals(0, forced.conversionMode(7))
        assertFalse(forced.canRetryWithMode1)
    }

    @Test
    fun onlyStrippingEverythingTouchesProfile5() {
        assertFalse(plan(DolbyVisionSettings(mode = DolbyVisionMode.Hdr10BaseLayer)).baseLayerForProfile5)
        assertTrue(plan(DolbyVisionSettings(mode = DolbyVisionMode.StripAll)).baseLayerForProfile5)
        assertNull(plan(DolbyVisionSettings(mode = DolbyVisionMode.Off)).forcedMode)
    }

    @Test
    fun settingsReadBackAndTakeOverTheOldSwitch() {
        val settings = manual.copy(conversionMode = 4, stripHdr10Plus = true)
        assertEquals(settings, DolbyVisionSettings.decode(settings.encode(), mapDv7ToHevc = true))
        assertEquals(DolbyVisionMode.Hdr10BaseLayer, DolbyVisionSettings.decode(null, mapDv7ToHevc = true).mode)
        assertEquals(DolbyVisionMode.Auto, DolbyVisionSettings.decode("broken", mapDv7ToHevc = false).mode)
        assertNull(DolbyVisionSettings.decode("""{"conversionMode":9}""", mapDv7ToHevc = false).conversionMode)
    }
}
