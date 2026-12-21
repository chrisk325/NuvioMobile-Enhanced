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

    @Test
    fun genericAttachmentsMayBeFontsButPicturesAndTextAreNot() {
        assertTrue(LibassFontFiles.mayBeFont("FOT-RodinPro-DB", "application/octet-stream"))
        assertTrue(LibassFontFiles.mayBeFont("font", null))
        assertTrue(LibassFontFiles.mayBeFont("x", "application/x-unknown"))
        assertFalse(LibassFontFiles.mayBeFont("cover", "image/jpeg"))
        assertFalse(LibassFontFiles.mayBeFont("notes", "text/plain"))
        assertFalse(LibassFontFiles.mayBeFont("cover.png", "application/octet-stream"))
    }

    @Test
    fun fontsAreToldByTheirSignature() {
        fun bytes(vararg values: Int) = ByteArray(16) { values.getOrElse(it) { 0 }.toByte() }
        assertTrue(LibassFontFiles.looksLikeFont(bytes(0x00, 0x01, 0x00, 0x00)))
        assertTrue(LibassFontFiles.looksLikeFont("OTTO".toByteArray() + ByteArray(12)))
        assertTrue(LibassFontFiles.looksLikeFont("ttcf".toByteArray() + ByteArray(12)))
        assertTrue(LibassFontFiles.looksLikeFont("wOF2".toByteArray() + ByteArray(12)))
        assertTrue(LibassFontFiles.looksLikeFont(bytes(0x80, 0x01, 0x10, 0x20)))
        assertTrue(LibassFontFiles.looksLikeFont("%!PS-AdobeFont-1.0".toByteArray()))
        assertFalse(LibassFontFiles.looksLikeFont(bytes(0xFF, 0xD8, 0xFF, 0xE0))) // JPEG
        assertFalse(LibassFontFiles.looksLikeFont(bytes(0x89, 0x50, 0x4E, 0x47))) // PNG
        assertFalse(LibassFontFiles.looksLikeFont(ByteArray(2)))
    }

    @Test
    fun limitsHoldTypesetReleasesFonts() {
        // nuvio-libass stopped at 16 MB a font and 32 MB in all, which left the later fonts out.
        assertTrue(LibassFontFiles.MAX_FONT_BYTES >= 32 shl 20)
        assertTrue(LibassFontFiles.MAX_TOTAL_FONT_BYTES >= 128L shl 20)
    }
}
