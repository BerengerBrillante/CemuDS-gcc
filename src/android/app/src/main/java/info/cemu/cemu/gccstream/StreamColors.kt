// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

/**
 * Colours of the image one device receives, to make up for its own screen. [saturation] is in
 * percent. [warmth] goes from blue to orange, [tint] from green to pink: 0 changes nothing.
 */
data class StreamColors(val saturation: Int = 100, val warmth: Int = 0, val tint: Int = 0) {
    /**
     * What red, green and blue are multiplied by. The strongest stays at 1: a white part must not
     * lose its details.
     */
    fun gains(): FloatArray {
        val gains = floatArrayOf(1 + STEP * warmth, 1 - STEP * tint, 1 - STEP * warmth)
        val strongest = gains.max()
        return FloatArray(3) { gains[it] / strongest }
    }

    fun toCommand(): Int = saturation or ((warmth + BALANCE) shl 8) or ((tint + BALANCE) shl 16)

    companion object {
        private const val STEP = 0.003f
        private const val BALANCE = 50
        val SATURATIONS = 50..150
        val BALANCES = -BALANCE..BALANCE

        fun ofCommand(value: Int) = StreamColors(
            (value and 0xFF).coerceIn(SATURATIONS),
            ((value shr 8 and 0xFF) - BALANCE).coerceIn(BALANCES),
            ((value shr 16 and 0xFF) - BALANCE).coerceIn(BALANCES),
        )
    }
}
