// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

/**
 * Bit rate of the image: the chosen quality is the most it uses. It goes down at once when images
 * wait for the Wi-Fi, and comes back slowly when they no longer do.
 */
class StreamRate(initial: Int, private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private var max = initial
    var current = initial
        private set
    private var lastDropAt = Long.MIN_VALUE / 2
    private var lastChangeAt = Long.MIN_VALUE / 2

    /** The quality chosen on the device. Returns the rate to use now. */
    @Synchronized
    fun setMax(value: Int): Int {
        max = value
        current = value
        lastChangeAt = clock()
        return current
    }

    /** An image went out after waiting [waitedMs]. Returns the new rate, or null if unchanged. */
    @Synchronized
    fun onSent(waitedMs: Long): Int? {
        if (waitedMs > LATE_MS) return onLate()
        val now = clock()
        if (current >= max || now - lastDropAt < CALM_MS || now - lastChangeAt < STEP_MS) return null
        lastChangeAt = now
        current = minOf(max, current + max / 10)
        return current
    }

    /** Images wait or were lost. Returns the new rate, or null if unchanged. */
    @Synchronized
    fun onLate(): Int? {
        val now = clock()
        // The last change needs a moment to show.
        val tooSoon = now - lastDropAt < REACT_MS
        if (tooSoon) return null
        lastDropAt = now
        val lower = maxOf(minOf(MIN, max), current * 7 / 10)
        if (lower == current) return null
        lastChangeAt = now
        current = lower
        return current
    }

    companion object {
        const val MIN = 1_500_000
        const val LATE_MS = 60L
        const val REACT_MS = 500L
        const val CALM_MS = 4_000L
        const val STEP_MS = 1_000L
    }
}
