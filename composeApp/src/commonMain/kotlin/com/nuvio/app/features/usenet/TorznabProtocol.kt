package com.nuvio.app.features.usenet

/**
 * What Torznab adds to Newznab: torrents instead of NZBs. Releases are read by
 * [NewznabProtocol.releases]; this reads their links and info hashes. Platform independent.
 */
internal object TorznabProtocol {
    /** Where a release is downloaded from and, when its link says, its info hash and magnet. */
    data class Link(val download: String, val infoHash: String?, val magnet: String?)

    fun isTorrentEnclosure(type: String, url: String): Boolean =
        type.contains("bittorrent", ignoreCase = true) || url.startsWith("magnet:", ignoreCase = true) ||
            (type.isBlank() && url.isNotBlank())

    /**
     * The release's link: its magnet when it has one (it identifies the torrent with no further
     * request), otherwise its .torrent download, made absolute by [resolve]. Null when it has neither.
     */
    fun link(magnetUrl: String?, enclosureUrl: String?, link: String?, resolve: (String) -> String?): Link? {
        val candidates = listOfNotNull(magnetUrl, enclosureUrl, link).map { it.trim() }.filter { it.isNotEmpty() }
        for (candidate in candidates) {
            if (!candidate.startsWith("magnet:", ignoreCase = true)) continue
            val hash = magnetInfoHash(candidate) ?: continue
            return Link(candidate, hash, candidate)
        }
        val download = candidates.firstNotNullOfOrNull { candidate ->
            if (candidate.startsWith("magnet:", ignoreCase = true)) null else resolve(candidate)
        } ?: return null
        return Link(download, null, null)
    }

    /** A Torznab infohash attribute as lowercase hex, or null when it is no valid hash. */
    fun infoHash(value: String?): String? = value?.trim()?.let(::normalizeHash)

    /** The BitTorrent v1 info hash a magnet link names (hex or base32), as lowercase hex. */
    fun magnetInfoHash(magnet: String): String? {
        if (!magnet.startsWith("magnet:", ignoreCase = true)) return null
        return parameters(magnet, "xt").firstNotNullOfOrNull { value ->
            if (!value.startsWith("urn:btih:", ignoreCase = true)) null else normalizeHash(value.substring(9))
        }
    }

    /** The trackers a magnet link lists, in its order. */
    fun magnetTrackers(magnet: String?): List<String> =
        magnet?.let { parameters(it, "tr") }.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    private fun parameters(magnet: String, name: String): List<String> =
        magnet.substringAfter('?', "").split('&').mapNotNull { part ->
            val key = part.substringBefore('=')
            if (!key.equals(name, ignoreCase = true) || '=' !in part) null else percentDecode(part.substringAfter('='))
        }

    private fun percentDecode(value: String): String {
        val bytes = ArrayList<Byte>(value.length)
        var i = 0
        while (i < value.length) {
            val char = value[i]
            when {
                char == '%' && i + 2 <= value.lastIndex -> {
                    val code = value.substring(i + 1, i + 3).toIntOrNull(16)
                    if (code == null) {
                        value[i].toString().encodeToByteArray().forEach(bytes::add)
                        i++
                    } else {
                        bytes.add(code.toByte())
                        i += 3
                    }
                }
                char == '+' -> { bytes.add(' '.code.toByte()); i++ }
                else -> { char.toString().encodeToByteArray().forEach(bytes::add); i++ }
            }
        }
        return bytes.toByteArray().decodeToString()
    }

    /** 40 hex digits or 32 base32 letters, as lowercase hex. */
    private fun normalizeHash(value: String): String? {
        val text = value.trim()
        if (text.length == 40 && text.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return text.lowercase()
        if (text.length == 32) return base32ToHex(text.uppercase())
        return null
    }

    private fun base32ToHex(text: String): String? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val out = StringBuilder(40)
        var buffer = 0L
        var bits = 0
        for (char in text) {
            val index = alphabet.indexOf(char).takeIf { it >= 0 } ?: return null
            buffer = (buffer shl 5) or index.toLong()
            bits += 5
            while (bits >= 4) {
                bits -= 4
                out.append(HEX[((buffer shr bits) and 0xF).toInt()])
            }
        }
        return out.toString().takeIf { it.length == 40 }
    }

    /**
     * The info hash of a .torrent file: the SHA-1 of its bencoded info dictionary, exactly as stored.
     * Null when [torrent] is no valid torrent file.
     */
    fun torrentInfoHash(torrent: ByteArray): String? = try {
        val reader = Bencode(torrent)
        if (reader.peek() != 'd'.code) null else {
            var range: IntRange? = null
            reader.pos++
            while (reader.peek() != 'e'.code) {
                val key = reader.string()
                val start = reader.pos
                reader.skip()
                if (key.contentEquals(INFO_KEY)) range = start until reader.pos
            }
            range?.let { info -> sha1(torrent.copyOfRange(info.first, info.last + 1)).toHexString() }
        }
    } catch (_: Exception) {
        null
    }

    private val INFO_KEY = "info".encodeToByteArray()
    private const val HEX = "0123456789abcdef"

    private fun ByteArray.toHexString(): String = buildString(size * 2) {
        for (byte in this@toHexString) {
            val value = byte.toInt() and 0xFF
            append(HEX[value shr 4])
            append(HEX[value and 0xF])
        }
    }

    /** Just enough of bencode to find the info dictionary's bytes; nesting is bounded. */
    private class Bencode(val data: ByteArray) {
        var pos = 0
        fun peek(): Int = if (pos < data.size) data[pos].toInt() and 0xFF else error("Truncated torrent")

        fun string(): ByteArray {
            var length = 0L
            while (peek() != ':'.code) {
                val digit = peek() - '0'.code
                require(digit in 0..9) { "Invalid torrent" }
                length = length * 10 + digit
                require(length <= data.size) { "Invalid torrent" }
                pos++
            }
            pos++
            val end = pos + length.toInt()
            require(end <= data.size) { "Truncated torrent" }
            return data.copyOfRange(pos, end).also { pos = end }
        }

        fun skip(depth: Int = 0) {
            require(depth < 64) { "Torrent nested too deeply" }
            when (peek()) {
                'i'.code -> { while (peek() != 'e'.code) pos++; pos++ }
                'l'.code -> { pos++; while (peek() != 'e'.code) skip(depth + 1); pos++ }
                'd'.code -> { pos++; while (peek() != 'e'.code) { string(); skip(depth + 1) }; pos++ }
                else -> string()
            }
        }
    }

    /** SHA-1 (FIPS 180-4), used only for BitTorrent info hashes. */
    internal fun sha1(message: ByteArray): ByteArray {
        var h0 = 0x67452301
        var h1 = 0xEFCDAB89.toInt()
        var h2 = 0x98BADCFE.toInt()
        var h3 = 0x10325476
        var h4 = 0xC3D2E1F0.toInt()
        val bitLength = message.size.toLong() * 8
        val padded = ByteArray(((message.size + 8) / 64 + 1) * 64)
        message.copyInto(padded)
        padded[message.size] = 0x80.toByte()
        for (i in 0 until 8) padded[padded.size - 1 - i] = (bitLength ushr (8 * i)).toByte()
        val w = IntArray(80)
        for (chunk in padded.indices step 64) {
            for (i in 0 until 16) {
                val j = chunk + i * 4
                w[i] = ((padded[j].toInt() and 0xFF) shl 24) or ((padded[j + 1].toInt() and 0xFF) shl 16) or
                    ((padded[j + 2].toInt() and 0xFF) shl 8) or (padded[j + 3].toInt() and 0xFF)
            }
            for (i in 16 until 80) w[i] = (w[i - 3] xor w[i - 8] xor w[i - 14] xor w[i - 16]).rotateLeft(1)
            var a = h0; var b = h1; var c = h2; var d = h3; var e = h4
            for (i in 0 until 80) {
                val (f, k) = when (i) {
                    in 0..19 -> ((b and c) or (b.inv() and d)) to 0x5A827999
                    in 20..39 -> (b xor c xor d) to 0x6ED9EBA1
                    in 40..59 -> ((b and c) or (b and d) or (c and d)) to 0x8F1BBCDC.toInt()
                    else -> (b xor c xor d) to 0xCA62C1D6.toInt()
                }
                val temp = a.rotateLeft(5) + f + e + k + w[i]
                e = d; d = c; c = b.rotateLeft(30); b = a; a = temp
            }
            h0 += a; h1 += b; h2 += c; h3 += d; h4 += e
        }
        return ByteArray(20).also { out ->
            listOf(h0, h1, h2, h3, h4).forEachIndexed { index, h ->
                for (i in 0 until 4) out[index * 4 + i] = (h ushr (24 - 8 * i)).toByte()
            }
        }
    }
}
