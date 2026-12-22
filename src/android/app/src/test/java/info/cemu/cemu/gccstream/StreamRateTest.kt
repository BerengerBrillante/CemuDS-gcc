// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamRateTest {
    private var now = 0L
    private val rate = StreamRate(8_000_000) { now }

    @Test
    fun goesDownWhenLateButNotTwiceAtOnce() {
        assertEquals(5_600_000, rate.onSent(200))
        assertNull(rate.onSent(200))
        now += 600
        assertEquals(3_920_000, rate.onLate())
    }

    @Test
    fun neverBelowTheMinimumNorAboveTheQuality() {
        repeat(30) { now += 600; rate.onLate() }
        assertEquals(StreamRate.MIN, rate.current)
        repeat(100) { now += 1_000; rate.onSent(5) }
        assertEquals(8_000_000, rate.current)
    }

    @Test
    fun comesBackOnlyAfterACalmMoment() {
        rate.onLate()
        now += 2_000
        assertNull(rate.onSent(5))
        now += 3_000
        assertTrue(rate.onSent(5)!! > 5_600_000)
    }
}
