// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

/**
 * Size of the streamed image, chosen on the device. The real GamePad is 854 x 480: 848 x 480 (a
 * multiple of 16, which every encoder takes) costs the console the least.
 */
enum class StreamResolution(val width: Int, val height: Int, private val percent: Int) {
    P480(848, 480, 100),
    P720(1280, 720, 150),
    P1080(1920, 1080, 240);

    /** A bigger image needs more data for the same quality, though less than its size says. */
    fun bitRate(bitRateAt480: Int): Int = (bitRateAt480.toLong() * percent / 100).toInt()

    companion object {
        /** The size of this height, or the usual one: an unknown number changes nothing much. */
        fun ofHeight(height: Int): StreamResolution = entries.firstOrNull { it.height == height } ?: P480
    }
}
