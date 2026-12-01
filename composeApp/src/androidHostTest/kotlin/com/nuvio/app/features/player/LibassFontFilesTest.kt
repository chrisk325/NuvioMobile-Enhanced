package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibassFontFilesTest {
    @Test
    fun fontTypesMuxersUseAreFonts() {
        listOf(
            "font/ttf",
            "font/otf",
            "font/collection",
            "font/sfnt",
            "application/x-truetype-font",
            "application/vnd.ms-opentype",
            "application/x-font-ttf",
            "application/x-font-otf",
            "application/x-font-opentype",
            "application/font-sfnt",
            "APPLICATION/X-TRUETYPE-FONT",
        ).forEach { assertTrue(LibassFontFiles.isFont("Font.bin", it), it) }
    }

    @Test
    fun genericTypeIsAFontByItsExtension() {
        assertTrue(LibassFontFiles.isFont("Gandhi Sans.TTC", "application/octet-stream"))
        assertTrue(LibassFontFiles.isFont("a.otf", null))
        assertFalse(LibassFontFiles.isFont("cover.jpg", "image/jpeg"))
        assertFalse(LibassFontFiles.isFont(null, "application/octet-stream"))
        assertFalse(LibassFontFiles.isFont("noextension", null))
    }
}
