package com.nuvio.app.features.details.glass

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlayArtworkTest {
    private val width = 320
    private val height = 180
    private val spec = PlayArtSpec(labelStart = 132, height = 74, lensSize = 54, scale = 2f, rtl = false)

    private fun grey(value: Int) = (255 shl 24) or (value shl 16) or (value shl 8) or value

    /** Plain artwork with a skin-coloured patch around [x], [y]. */
    private fun faceAt(x: Int, y: Int) = IntArray(width * height) { index ->
        val inFace = (index % width) in x - 20..x + 20 && (index / width) in y - 24..y + 24
        if (inFace) (255 shl 24) or (200 shl 16) or (150 shl 8) or 125 else grey(60)
    }

    @Test
    fun theFaceIsShownBetweenTheLensAndTheText() {
        for (rtl in listOf(false, true)) {
            val mirrored = spec.copy(rtl = rtl)
            for ((x, y) in listOf(160 to 70, 190 to 60, 150 to 110)) {
                val place = artworkPlace(faceAt(x, y), width, height, mirrored)
                val seenX = (x * place.scale - place.left).let { if (rtl) spec.width - it else it }
                assertTrue(seenX in 74f..126f, "face at $x, $y is seen at $seenX, rtl $rtl")
            }
        }
    }

    @Test
    fun theStripIsAlwaysFilled() {
        for ((w, h) in listOf(640 to 360, 427 to 640, 640 to 100, 60 to 60)) {
            for (labelStart in listOf(78, 104, 140)) {
                val sized = spec.copy(labelStart = labelStart)
                val place = artworkPlace(IntArray(w * h) { grey(it % 256) }, w, h, sized)
                assertTrue(place.left >= 0f && place.left + sized.width <= w * place.scale + 0.01f)
                assertTrue(place.top >= 0f && place.top + sized.height <= h * place.scale + 0.01f)
            }
        }
    }

    @Test
    fun theStripFadesTowardsTheText() {
        val art = faceAt(160, 70)
        for (rtl in listOf(false, true)) {
            val mirrored = spec.copy(rtl = rtl)
            val strip = stripPixels(art, width, height, artworkPlace(art, width, height, mirrored), mirrored)
            assertEquals(mirrored.pixelWidth * mirrored.pixelHeight, strip.size)
            val alphas = strip.take(mirrored.pixelWidth).map { it ushr 24 }.let { if (rtl) it.reversed() else it }
            assertEquals(255, alphas.first())
            assertEquals(0, alphas.last())
            assertTrue(alphas.zipWithNext().all { (here, next) -> next <= here })
        }
    }

    @Test
    fun theLensIsDarkEnoughForAWhiteMark() {
        for (value in listOf(0, 128, 255)) {
            val art = IntArray(width * height) { grey(value) }
            val lens = playLensPixels(art, width, height, artworkPlace(art, width, height, spec), spec)
            assertEquals(spec.lensPixels * spec.lensPixels, lens.size)
            assertTrue(lens.all { it ushr 24 == 255 && ((it ushr 8) and 255) <= 105 }, "over $value")
        }
    }
}
