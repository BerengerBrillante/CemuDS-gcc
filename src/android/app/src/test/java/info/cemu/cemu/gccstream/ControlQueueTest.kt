// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ControlQueueTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun ControlQueue.texts() = take()!!.map { (t, p) -> "$t:" + p.joinToString(",") }

    @Test
    fun onlyTheNewestPositionWaits() {
        val q = ControlQueue()
        for (i in 0..50) q.addLatest(1, bytes(0, i))
        assertEquals(listOf("1:0,50"), q.texts())
    }

    @Test
    fun pressesAndReleasesAllGoInOrder() {
        val q = ControlQueue()
        val move = { p: ByteArray -> p[0].toInt() == 1 }
        q.add(6, bytes(0, 5))
        q.addLatest(6, bytes(1, 6), move)
        q.addLatest(6, bytes(1, 7), move)
        q.add(6, bytes(2, 7))
        q.add(6, bytes(0, 9))
        q.addLatest(6, bytes(1, 10), move)
        assertEquals(listOf("6:0,5", "6:1,7", "6:2,7", "6:0,9", "6:1,10"), q.texts())
    }

    @Test
    fun waitingMotionIsAveraged() {
        val q = ControlQueue()
        var last = FloatArray(0)
        for (v in listOf(1f, 2f, 6f)) q.addMotion(11, floatArrayOf(v, 0f, -v)) { last = it; bytes(0) }
        assertEquals(1, q.take()!!.size)
        assertArrayEquals(floatArrayOf(3f, 0f, -3f), last, 0.001f)
    }

    @Test
    fun aPressDoesNotWaitBehindTheSticks() {
        var now = 0L
        val q = ControlQueue { now }
        q.addLatest(10, bytes(1))
        q.take()
        q.addLatest(10, bytes(2))
        q.add(6, bytes(0))
        // The clock stands still: with the sticks alone this would wait.
        assertEquals(2, q.take()!!.size)
    }

    @Test
    fun closingEndsTheWait() {
        val q = ControlQueue()
        Thread { Thread.sleep(50); q.close() }.start()
        assertNull(q.take())
    }
}
