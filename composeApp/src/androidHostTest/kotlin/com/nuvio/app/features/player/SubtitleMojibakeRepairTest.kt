package com.nuvio.app.features.player

import com.nuvio.app.features.autosync.SubtitleCharsetDetector
import kotlin.test.Test
import kotlin.test.assertEquals

class SubtitleMojibakeRepairTest {

    /**
     * Produces the mojibake a UTF-8 → windows-1252 → UTF-8 round trip leaves behind; bytes
     * windows-1252 leaves undefined (0x81, 0x8D, 0x8F, 0x90, 0x9D) pass through as C1 controls.
     */
    private fun mojibake(text: String): String =
        text.toByteArray(Charsets.UTF_8).joinToString("") { byte ->
            val decoded = String(byteArrayOf(byte), charset("windows-1252"))
            if (decoded == "�") (byte.toInt() and 0xFF).toChar().toString() else decoded
        }

    @Test
    fun repairsEllipsisAtEndOfLine() {
        assertEquals(
            "Slapping a \"poor you\" sticker on someone…",
            SubtitleMojibakeRepair.repair("Slapping a \"poor you\" sticker on someoneâ€¦"),
        )
    }

    @Test
    fun repairsCommonPunctuationAndAccents() {
        val original = "It’s “café” — naïve… Ñandú ¿qué?"
        assertEquals(original, SubtitleMojibakeRepair.repair(mojibake(original)))
    }

    @Test
    fun repairsLatin1DecodedText() {
        val original = "He said… “hi”"
        val latin1 = String(original.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)
        assertEquals(original, SubtitleMojibakeRepair.repair(latin1))
    }

    @Test
    fun repairsCyrillicWords() {
        val original = "Привет, мир"
        assertEquals(original, SubtitleMojibakeRepair.repair(mojibake(original)))
    }

    @Test
    fun leavesGenuineTextAlone() {
        listOf(
            "„Das macht Spaß“, sagte er.",
            "Ça va? Très bien… «Ölçü»",
            "SÃO PAULO",
            "Ñ… ¿Qué?",
            "Plain ASCII line",
        ).forEach { text -> assertEquals(text, SubtitleMojibakeRepair.repair(text)) }
    }

    @Test
    fun charsetDetectorRepairsDoubleEncodedUtf8File() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\n${mojibake("Wait… what’s that?")}\n"
        assertEquals(
            "1\n00:00:01,000 --> 00:00:02,000\nWait… what’s that?\n",
            SubtitleCharsetDetector.decode(srt.toByteArray(Charsets.UTF_8)),
        )
    }
}
