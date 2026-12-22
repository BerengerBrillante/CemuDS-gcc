// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

/**
 * Limits the guesses of the pairing code. An attempt is counted before it is checked, so that many
 * connections at the same time do not get more guesses than one after the other. A total for all
 * the addresses too: changing address does not give new guesses.
 */
class PairingLimiter(
    private val perAddress: Int = 5,
    private val total: Int = 20,
    private val windowMs: Long = 60_000L,
    private val now: () -> Long,
) {
    private class Attempt(val address: Any, val time: Long)

    private val attempts = ArrayDeque<Attempt>()

    private fun forgetOld() {
        val limit = now() - windowMs
        while (attempts.isNotEmpty() && attempts.first().time < limit) attempts.removeFirst()
    }

    @Synchronized
    fun isBlocked(address: Any): Boolean {
        forgetOld()
        return attempts.size >= total || attempts.count { it.address == address } >= perAddress
    }

    /** Counts one attempt; false when there are none left. */
    @Synchronized
    fun take(address: Any): Boolean {
        if (isBlocked(address)) return false
        attempts.addLast(Attempt(address, now()))
        return true
    }

    /** The right code: this address starts again from zero. */
    @Synchronized
    fun succeeded(address: Any) {
        attempts.removeAll { it.address == address }
    }
}
