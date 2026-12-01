package com.nuvio.app.features.player

/**
 * Repairs subtitle text whose UTF-8 bytes were read as windows-1252 / ISO-8859-1 somewhere
 * upstream and then saved again as UTF-8 ("double-encoded" mojibake), e.g. `â€¦` for `…`,
 * `â€™` for `’` or `Ã©` for `é`. Many subtitle files on the web are stored like this, so
 * decoding them as UTF-8 is not enough: the garbage is part of the text itself.
 *
 * Each run of characters that maps back onto one well-formed UTF-8 sequence is replaced by
 * the character it encodes. Three and four byte sequences (all punctuation such as `…`, `’`,
 * `“`, `–`) are unambiguous and always repaired. Two byte sequences are repaired when they
 * start with `Â`/`Ã` (Latin-1 accents) or sit next to another repaired sequence (whole
 * mis-decoded words such as Cyrillic), so genuine text like German `Spaß“` is left alone.
 */
internal object SubtitleMojibakeRepair {

    internal data class Replacement(val start: Int, val end: Int, val text: String)

    /** Returns [text] with double-encoded UTF-8 sequences repaired, or [text] itself if none. */
    fun repair(text: String): String {
        val replacements = findReplacements(text)
        if (replacements.isEmpty()) return text
        return buildString(text.length) {
            var cursor = 0
            for (replacement in replacements) {
                append(text, cursor, replacement.start)
                append(replacement.text)
                cursor = replacement.end
            }
            append(text, cursor, text.length)
        }
    }

    /** The replacements [repair] applies, in ascending, non-overlapping order. */
    fun findReplacements(text: CharSequence): List<Replacement> {
        if (text.none { it.code >= 0x80 }) return emptyList()

        val candidates = ArrayList<Pair<Replacement, Boolean>>()
        var index = 0
        while (index < text.length) {
            val match = matchSequence(text, index)
            if (match == null) {
                index++
                continue
            }
            candidates += match
            index = match.first.end
        }
        if (candidates.isEmpty()) return emptyList()

        return candidates.filterIndexed { position, (replacement, strong) ->
            strong ||
                candidates.getOrNull(position - 1)?.first?.end == replacement.start ||
                candidates.getOrNull(position + 1)?.first?.start == replacement.end
        }.map { it.first }
    }

    /** Matches one mis-decoded UTF-8 sequence at [start]; the flag is true for an unambiguous one. */
    private fun matchSequence(text: CharSequence, start: Int): Pair<Replacement, Boolean>? {
        val lead = byteOf(text[start]) ?: return null
        val continuationCount = when (lead) {
            in 0xC2..0xDF -> 1
            in 0xE0..0xEF -> 2
            in 0xF0..0xF4 -> 3
            else -> return null
        }
        if (start + continuationCount >= text.length) return null

        var codePoint = when (continuationCount) {
            1 -> lead and 0x1F
            2 -> lead and 0x0F
            else -> lead and 0x07
        }
        for (offset in 1..continuationCount) {
            val byte = byteOf(text[start + offset]) ?: return null
            if (byte !in 0x80..0xBF) return null
            if (offset == 1) {
                // Reject overlong forms, UTF-16 surrogates and code points above U+10FFFF.
                when (lead) {
                    0xE0 -> if (byte < 0xA0) return null
                    0xED -> if (byte > 0x9F) return null
                    0xF0 -> if (byte < 0x90) return null
                    0xF4 -> if (byte > 0x8F) return null
                }
            }
            codePoint = (codePoint shl 6) or (byte and 0x3F)
        }

        val decoded = if (codePoint >= 0x10000) {
            val value = codePoint - 0x10000
            charArrayOf(
                (0xD800 + (value shr 10)).toChar(),
                (0xDC00 + (value and 0x3FF)).toChar(),
            ).concatToString()
        } else {
            codePoint.toChar().toString()
        }
        val strong = continuationCount >= 2 || lead == 0xC2 || lead == 0xC3
        return Replacement(start, start + continuationCount + 1, decoded) to strong
    }

    /** The windows-1252 byte a character came from, with ISO-8859-1 for its undefined slots. */
    private fun byteOf(char: Char): Int? {
        val code = char.code
        if (code in 0x80..0xFF) return code
        return WINDOWS_1252_HIGH[char]
    }

    private val WINDOWS_1252_HIGH: Map<Char, Int> = mapOf(
        '€' to 0x80, '‚' to 0x82, 'ƒ' to 0x83, '„' to 0x84,
        '…' to 0x85, '†' to 0x86, '‡' to 0x87, 'ˆ' to 0x88,
        '‰' to 0x89, 'Š' to 0x8A, '‹' to 0x8B, 'Œ' to 0x8C,
        'Ž' to 0x8E, '‘' to 0x91, '’' to 0x92, '“' to 0x93,
        '”' to 0x94, '•' to 0x95, '–' to 0x96, '—' to 0x97,
        '˜' to 0x98, '™' to 0x99, 'š' to 0x9A, '›' to 0x9B,
        'œ' to 0x9C, 'ž' to 0x9E, 'Ÿ' to 0x9F,
    )
}
