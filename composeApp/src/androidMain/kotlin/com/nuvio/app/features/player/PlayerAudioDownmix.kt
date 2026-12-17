package com.nuvio.app.features.player

/**
 * What each channel of Android's PCM layouts is, by channel count, in the order ExoPlayer's
 * decoders hand them over. 7.1 carries its side and back pairs as two pairs of surrounds.
 */
private enum class ChannelRole { L, R, C, LFE, LS, RS, BC, TFL, TFR, TBL, TBR }

private val channelRoles: Map<Int, List<ChannelRole>> = mapOf(
    3 to listOf(ChannelRole.L, ChannelRole.R, ChannelRole.C),
    4 to listOf(ChannelRole.L, ChannelRole.R, ChannelRole.LS, ChannelRole.RS),
    5 to listOf(ChannelRole.L, ChannelRole.R, ChannelRole.C, ChannelRole.LS, ChannelRole.RS),
    6 to listOf(ChannelRole.L, ChannelRole.R, ChannelRole.C, ChannelRole.LFE, ChannelRole.LS, ChannelRole.RS),
    7 to listOf(ChannelRole.L, ChannelRole.R, ChannelRole.C, ChannelRole.LFE, ChannelRole.LS, ChannelRole.RS, ChannelRole.BC),
    8 to listOf(ChannelRole.L, ChannelRole.R, ChannelRole.C, ChannelRole.LFE, ChannelRole.LS, ChannelRole.RS, ChannelRole.LS, ChannelRole.RS),
    10 to listOf(ChannelRole.L, ChannelRole.R, ChannelRole.C, ChannelRole.LFE, ChannelRole.LS, ChannelRole.RS, ChannelRole.TFL, ChannelRole.TFR, ChannelRole.TBL, ChannelRole.TBR),
    12 to listOf(ChannelRole.L, ChannelRole.R, ChannelRole.C, ChannelRole.LFE, ChannelRole.LS, ChannelRole.RS, ChannelRole.LS, ChannelRole.RS, ChannelRole.TFL, ChannelRole.TFR, ChannelRole.TBL, ChannelRole.TBR),
)

private const val HALF_POWER = 0.70710678f

/**
 * The matrix mixing [channels] down to [outputs] (2 for stereo, 6 for 5.1): row `o` holds each
 * input channel's share of output `o`. The centre, where surround sound puts dialogue, goes into
 * both sides of stereo at equal power; the LFE is left out of stereo. Null for a layout it doesn't
 * know or a target other than stereo and 5.1.
 */
internal fun downmixMatrix(channels: Int, outputs: Int): Array<FloatArray>? {
    if (outputs != 2 && outputs != 6) return null
    val roles = channelRoles[channels] ?: return null
    val five = outputs == 6
    val matrix = Array(outputs) { FloatArray(channels) }
    // One pair of surrounds goes straight into 5.1's; two (7.1's sides and backs) share it.
    val surround = if (five && roles.count { it == ChannelRole.LS } == 1) 1f else HALF_POWER
    val left = if (five) 4 else 0
    val right = if (five) 5 else 1
    val rear = if (five) HALF_POWER else 0.5f
    roles.forEachIndexed { c, role ->
        when (role) {
            ChannelRole.L -> matrix[0][c] = 1f
            ChannelRole.R -> matrix[1][c] = 1f
            ChannelRole.C -> if (five) {
                matrix[2][c] = 1f
            } else {
                matrix[0][c] = HALF_POWER
                matrix[1][c] = HALF_POWER
            }
            ChannelRole.LFE -> if (five) matrix[3][c] = 1f
            ChannelRole.LS -> matrix[left][c] = surround
            ChannelRole.RS -> matrix[right][c] = surround
            ChannelRole.BC -> {
                matrix[left][c] = rear
                matrix[right][c] = rear
            }
            ChannelRole.TFL -> matrix[0][c] = HALF_POWER
            ChannelRole.TFR -> matrix[1][c] = HALF_POWER
            ChannelRole.TBL -> matrix[left][c] = rear
            ChannelRole.TBR -> matrix[right][c] = rear
        }
    }
    return matrix
}
