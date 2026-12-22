// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

/**
 * What the device has to send to the console: touches, buttons, sticks, motion. On a slow Wi-Fi
 * only the newest stick position, finger position and motion wait: sending every old one in turn
 * made the controls later and later. Presses and releases are never dropped nor reordered.
 */
class ControlQueue(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private class Entry(val type: Int, var payload: ByteArray, val replaceable: Boolean) {
        var gyro: FloatArray? = null
        var samples = 1
    }

    private val entries = ArrayDeque<Entry>()
    private val lock = Object()
    private var closed = false
    private var lastTakenAt = Long.MIN_VALUE / 2

    /** Always sent, in order. */
    fun add(type: Int, payload: ByteArray) = push(Entry(type, payload, false))

    /** [sameAs]: true when the waiting payload of this type may be forgotten for the new one. */
    fun addLatest(type: Int, payload: ByteArray, sameAs: (ByteArray) -> Boolean = { true }) {
        synchronized(lock) {
            val waiting = entries.lastOrNull { it.type == type }
            if (waiting != null && sameAs(waiting.payload)) {
                waiting.payload = payload
                return
            }
            push(Entry(type, payload, true))
        }
    }

    /**
     * Motion: [gyro] is averaged over the samples that wait, as the console counts one turn over
     * the whole time since the last one; [build] makes the message from it.
     */
    fun addMotion(type: Int, gyro: FloatArray, build: (FloatArray) -> ByteArray) {
        synchronized(lock) {
            val waiting = entries.lastOrNull { it.type == type }
            val sum = waiting?.gyro
            if (waiting != null && sum != null) {
                for (i in sum.indices) sum[i] += gyro[i]
                waiting.samples++
                waiting.payload = build(FloatArray(sum.size) { sum[it] / waiting.samples })
                return
            }
            push(Entry(type, build(gyro), true).also { it.gyro = gyro.copyOf() })
        }
    }

    private fun push(entry: Entry) {
        synchronized(lock) {
            if (closed) return
            entries.addLast(entry)
            lock.notifyAll()
        }
    }

    /**
     * Waits for something to send and takes all of it; null once closed. Sticks and motion alone
     * go at most every [MIN_GAP_MS]: many tiny packets cost the Wi-Fi more than their size.
     */
    fun take(): List<Pair<Int, ByteArray>>? {
        synchronized(lock) {
            while (true) {
                if (closed) return null
                if (entries.isEmpty()) {
                    lock.wait()
                    continue
                }
                val left = MIN_GAP_MS - (clock() - lastTakenAt)
                if (left > 0 && entries.all { it.replaceable }) {
                    lock.wait(left)
                    continue
                }
                lastTakenAt = clock()
                return entries.map { it.type to it.payload }.also { entries.clear() }
            }
        }
    }

    fun close() {
        synchronized(lock) {
            closed = true
            entries.clear()
            lock.notifyAll()
        }
    }

    companion object {
        const val MIN_GAP_MS = 8L
    }
}
