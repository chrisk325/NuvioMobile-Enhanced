package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerAudioDownmixTest {
    private val half = 0.70710678f

    @Test
    fun stereoFromFivePointOneKeepsDialogueAndDropsLfe() {
        val m = downmixMatrix(6, 2)!!
        // L R C LFE LS RS
        assertEquals(listOf(1f, 0f, half, 0f, half, 0f), m[0].toList())
        assertEquals(listOf(0f, 1f, half, 0f, 0f, half), m[1].toList())
    }

    @Test
    fun fivePointOneFromSevenPointOneSharesTheSurrounds() {
        val m = downmixMatrix(8, 6)!!
        assertEquals(1f, m[2][2])
        assertEquals(1f, m[3][3])
        assertEquals(listOf(0f, 0f, 0f, 0f, half, 0f, half, 0f), m[4].toList())
        assertEquals(listOf(0f, 0f, 0f, 0f, 0f, half, 0f, half), m[5].toList())
    }

    @Test
    fun unknownLayoutsAndTargetsAreNotMixed() {
        assertNull(downmixMatrix(9, 2))
        assertNull(downmixMatrix(8, 4))
    }
}
