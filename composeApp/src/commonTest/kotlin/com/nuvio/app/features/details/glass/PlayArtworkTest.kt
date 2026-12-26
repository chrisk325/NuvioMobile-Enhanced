package com.nuvio.app.features.details.glass

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlayArtworkTest {
    private val width = 480
    private val height = 270
    private val spec = PlayArtSpec(
        width = 364,
        height = 74,
        pillWidth = 170,
        pillHeight = 54,
        toggleSize = 46,
        scale = 2f,
        rtl = false,
    )

    private fun grey(value: Int) = (255 shl 24) or (value shl 16) or (value shl 8) or value

    /** Plain artwork with a skin-coloured patch around [x], [y]. */
    private fun faceAt(x: Int, y: Int) = IntArray(width * height) { index ->
        val inFace = (index % width) in x - 30..x + 30 && (index / width) in y - 36..y + 36
        if (inFace) (255 shl 24) or (200 shl 16) or (150 shl 8) or 125 else grey(60)
    }

    @Test
    fun thePillAndTheToggleLieAtTheirEnds() {
        assertEquals(10, spec.pillLeft)
        assertEquals(364 - 14 - 46, spec.toggleLeft)
        assertEquals(180, spec.clearFrom)
        assertEquals(304, spec.clearTo)
        val rtl = spec.copy(rtl = true)
        assertEquals(364 - 10 - 170, rtl.pillLeft)
        assertEquals(14, rtl.toggleLeft)
        assertEquals(354, spec.copy(toggleSize = null).clearTo)
    }

    @Test
    fun theFaceIsShownBetweenThePillAndTheToggle() {
        for (rtl in listOf(false, true)) {
            val mirrored = spec.copy(rtl = rtl)
            for ((x, y) in listOf(290 to 110, 270 to 90, 240 to 150)) {
                // The same place, as seen from the panel's start.
                val place = artworkPlace(faceAt(if (rtl) width - x else x, y), width, height, mirrored)
                val seenX = ((if (rtl) width - x else x) * place.scale - place.left)
                    .let { if (rtl) spec.width - it else it }
                assertTrue(seenX in 180f..304f, "face at $x, $y is seen at $seenX, rtl $rtl")
            }
        }
    }

    @Test
    fun thePanelIsAlwaysFilled() {
        for ((w, h) in listOf(960 to 540, 640 to 960, 960 to 150, 60 to 60)) {
            for (pillWidth in listOf(140, 240)) {
                val sized = spec.copy(pillWidth = pillWidth)
                val place = artworkPlace(IntArray(w * h) { grey(it % 256) }, w, h, sized)
                assertTrue(place.left >= 0f && place.left + sized.width <= w * place.scale + 0.01f)
                assertTrue(place.top >= 0f && place.top + sized.height <= h * place.scale + 0.01f)
            }
        }
    }

    @Test
    fun theArtworkIsOpaque() {
        val art = faceAt(290, 110)
        val panel = panelPixels(art, width, height, artworkPlace(art, width, height, spec), spec)
        assertEquals(spec.pixelWidth * spec.pixelHeight, panel.size)
        assertTrue(panel.all { it ushr 24 == 255 })
    }

    @Test
    fun theGlassIsDarkEnoughForWhiteTextEvenBesideDarkArtwork() {
        // Black on one side and white on the other, which is where the average says the least.
        val art = IntArray(width * height) { if (it % width < width / 2) grey(0) else grey(255) }
        softenForGlass(art, width, height, scale = 1f)
        val lens = StillLens("", width, height, width / 2 - 85, 100, 170, 54, 27, 18)
        val glass = lensPixels(art, width, height, lens)
        assertTrue(glass.all { it ushr 24 == 255 && ((it ushr 8) and 255) <= 128 })
    }
}
