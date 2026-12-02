package com.nuvio.app.features.player

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SubtitleHdrStyleTest {
    private val style = SubtitleStyleState(
        textColor = Color.White,
        backgroundColor = Color(0x80646464),
        outlineColor = Color.White,
        hdrStyleEnabled = true,
        hdrTextColor = Color(0xFFFFFF00),
        hdrBrightness = 100,
    )

    private fun assertColor(expected: Color, actual: Color) {
        val close = abs(expected.red - actual.red) < 0.005f &&
            abs(expected.green - actual.green) < 0.005f &&
            abs(expected.blue - actual.blue) < 0.005f &&
            abs(expected.alpha - actual.alpha) < 0.005f
        assertTrue(close, "expected $expected but was $actual")
    }

    @Test
    fun sdrVideoKeepsTheBaseStyle() {
        assertSame(style, style.forVideo(isHdrVideo = false))
    }

    @Test
    fun hdrVideoKeepsTheBaseStyleWhenTheOverrideIsDisabled() {
        val disabled = style.copy(hdrStyleEnabled = false)
        assertSame(disabled, disabled.forVideo(isHdrVideo = true))
    }

    @Test
    fun fullHdrBrightnessSwapsInTheHdrTextColorUndimmed() {
        val effective = style.forVideo(isHdrVideo = true)
        assertColor(Color(0xFFFFFF00), effective.textColor)
        assertColor(style.backgroundColor, effective.backgroundColor)
        assertColor(style.outlineColor, effective.outlineColor)
        assertEquals(1f, effective.fileColorBrightness)
    }

    @Test
    fun zeroHdrBrightnessDimsEveryColorTo30PercentAndKeepsAlpha() {
        val effective = style.copy(hdrBrightness = 0).forVideo(isHdrVideo = true)
        assertColor(Color(red = 0.3f, green = 0.3f, blue = 0f, alpha = 1f), effective.textColor)
        assertColor(Color(red = 0.3f * 100 / 255, green = 0.3f * 100 / 255, blue = 0.3f * 100 / 255, alpha = 0x80 / 255f), effective.backgroundColor)
        assertColor(Color(red = 0.3f, green = 0.3f, blue = 0.3f, alpha = 1f), effective.outlineColor)
        assertEquals(0.3f, effective.fileColorBrightness, 0.0001f)
    }

    @Test
    fun defaultHdrBrightnessDimsTo58Percent() {
        val effective = style.copy(hdrBrightness = SUBTITLE_HDR_BRIGHTNESS_DEFAULT).forVideo(isHdrVideo = true)
        assertColor(Color(red = 0.58f, green = 0.58f, blue = 0f, alpha = 1f), effective.textColor)
    }

    @Test
    fun fileColorsAreDimmedByTheHdrBrightness() {
        assertColor(Color(red = 0.3f, green = 0.3f, blue = 0f, alpha = 0.5f), subtitleFileColor(Color.Yellow, 0.3f, 0.5f))
    }

    @Test
    fun editableStyleShowsTheUndimmedHdrTextColorOnlyOnHdrVideo() {
        assertEquals(Color(0xFFFFFF00), style.copy(hdrBrightness = 0).editableForVideo(isHdrVideo = true).textColor)
        assertEquals(style.textColor, style.editableForVideo(isHdrVideo = false).textColor)
    }

    @Test
    fun inPlayerTextColorEditsGoToTheHdrColorOnHdrVideo() {
        val edited = style.editableForVideo(isHdrVideo = true).copy(textColor = Color.Red, bold = true)
        val stored = style.withEditsForVideo(edited, isHdrVideo = true)
        assertEquals(Color.Red, stored.hdrTextColor)
        assertEquals(style.textColor, stored.textColor)
        assertTrue(stored.bold)

        val sdrEdit = style.withEditsForVideo(style.copy(textColor = Color.Red), isHdrVideo = false)
        assertEquals(Color.Red, sdrEdit.textColor)
        assertEquals(style.hdrTextColor, sdrEdit.hdrTextColor)
    }

    @Test
    fun resetKeepsTheHdrSwitchesAndResetsOnlyTheEditedTextColor() {
        val custom = style.copy(textColor = Color.Red, hdrBrightness = 70, hdrDimPlayerControls = true, bold = true)

        val sdrReset = custom.resetAppearance()
        assertEquals(SubtitleStyleState.DEFAULT.textColor, sdrReset.textColor)
        assertEquals(custom.hdrTextColor, sdrReset.hdrTextColor)
        assertEquals(70, sdrReset.hdrBrightness)
        assertTrue(sdrReset.hdrStyleEnabled && sdrReset.hdrDimPlayerControls)
        assertFalse(sdrReset.bold)

        val hdrReset = custom.resetAppearance(resetHdrText = true)
        assertEquals(Color.Red, hdrReset.textColor)
        assertEquals(SubtitleStyleState.DEFAULT.hdrTextColor, hdrReset.hdrTextColor)
        assertEquals(SUBTITLE_HDR_BRIGHTNESS_DEFAULT, hdrReset.hdrBrightness)
        assertTrue(hdrReset.hdrStyleEnabled && hdrReset.hdrDimPlayerControls)
    }

    @Test
    fun playerControlsStayAtFullBrightnessUnlessEveryConditionHolds() {
        val dimming = style.copy(hdrDimPlayerControls = true, hdrBrightness = 0)
        assertEquals(1f, style.copy(hdrBrightness = 0).playerControlsBrightness(isHdrVideo = true))
        assertEquals(1f, dimming.playerControlsBrightness(isHdrVideo = false))
        assertEquals(1f, dimming.copy(hdrStyleEnabled = false).playerControlsBrightness(isHdrVideo = true))
    }

    @Test
    fun playerControlsShareTheHdrBrightnessMapping() {
        val dimming = style.copy(hdrDimPlayerControls = true)
        assertEquals(0.3f, dimming.copy(hdrBrightness = 0).playerControlsBrightness(isHdrVideo = true), 0.0001f)
        assertEquals(0.58f, dimming.copy(hdrBrightness = 40).playerControlsBrightness(isHdrVideo = true), 0.0001f)
        assertEquals(1f, dimming.copy(hdrBrightness = 100).playerControlsBrightness(isHdrVideo = true), 0.0001f)
    }

    @Test
    fun hdrSettingsRoundTripThroughTheDeviceRecord() {
        val saved = style.copy(hdrBrightness = 65, hdrDimPlayerControls = true)
        val decoded = assertNotNull(decodeSubtitleDevicePreferences(encodeSubtitleDevicePreferences(saved)))
        assertTrue(decoded.hdrStyleEnabled)
        assertEquals(Color(0xFFFFFF00), decoded.hdrTextColor)
        assertEquals(65, decoded.hdrBrightness)
        assertTrue(decoded.hdrDimPlayerControls)
    }

    @Test
    fun recordsWithoutHdrSettingsDecodeToTheDefaults() {
        val decoded = assertNotNull(decodeSubtitleDevicePreferences("""{"version":1}"""))
        assertFalse(decoded.hdrStyleEnabled)
        assertEquals(Color.White, decoded.hdrTextColor)
        assertEquals(SUBTITLE_HDR_BRIGHTNESS_DEFAULT, decoded.hdrBrightness)
        assertFalse(decoded.hdrDimPlayerControls)
    }

    @Test
    fun mpvGammaSelectsHdr() {
        assertTrue(mpvVideoIsHdr("pq"))
        assertTrue(mpvVideoIsHdr(" HLG "))
        assertFalse(mpvVideoIsHdr("bt.1886"))
        assertFalse(mpvVideoIsHdr(""))
        assertFalse(mpvVideoIsHdr(null))
    }
}
