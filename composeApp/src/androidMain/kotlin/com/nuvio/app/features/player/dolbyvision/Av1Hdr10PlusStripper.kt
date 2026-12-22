package com.nuvio.app.features.player.dolbyvision

import java.io.ByteArrayOutputStream

/** Removes HDR10+ metadata, which AV1 carries as ITU-T T.35 metadata OBUs. */
internal object Av1Hdr10PlusStripper {
    private const val OBU_METADATA = 5
    private const val METADATA_TYPE_ITUT_T35 = 4

    /** Country 0xB5, provider 0x003C, provider-oriented code 0x0001. */
    private val HDR10_PLUS_T35 = intArrayOf(0xB5, 0x00, 0x3C, 0x00, 0x01)

    /**
     * Writes the first [length] bytes of [data], an AV1 temporal unit, to [out] without its HDR10+
     * OBUs. Returns the bytes written, or -1 when there are none or the data is malformed; then
     * [out] is left untouched.
     */
    fun stripHdr10PlusObus(data: ByteArray, length: Int, out: ByteArrayOutputStream): Int {
        // Start and end of each OBU to leave out.
        val dropped = ArrayList<Int>(2)
        var position = 0
        while (position < length) {
            val start = position
            val header = data[position++].toInt()
            if (header and 0x80 != 0) return -1
            if (header and 0x04 != 0 && ++position > length) return -1
            var size = length - position
            if (header and 0x02 != 0) {
                size = 0
                var shift = 0
                while (true) {
                    if (position >= length || shift > 28) return -1
                    val byte = data[position++].toInt()
                    size = size or ((byte and 0x7F) shl shift)
                    if (byte and 0x80 == 0) break
                    shift += 7
                }
            }
            if (size < 0 || size > length - position) return -1
            if ((header shr 3) and 0x0F == OBU_METADATA && isHdr10Plus(data, position, size)) {
                dropped += start
                dropped += position + size
            }
            position += size
        }
        if (dropped.isEmpty()) return -1
        var kept = 0
        var written = 0
        for (i in dropped.indices step 2) {
            out.write(data, kept, dropped[i] - kept)
            written += dropped[i] - kept
            kept = dropped[i + 1]
        }
        out.write(data, kept, length - kept)
        return written + length - kept
    }

    private fun isHdr10Plus(data: ByteArray, offset: Int, size: Int): Boolean =
        size > HDR10_PLUS_T35.size &&
            data[offset].toInt() == METADATA_TYPE_ITUT_T35 &&
            HDR10_PLUS_T35.indices.all { data[offset + 1 + it].toInt() and 0xFF == HDR10_PLUS_T35[it] }
}
