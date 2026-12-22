// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingLimiterTest {
    private var time = 0L
    private val limiter = PairingLimiter(perAddress = 5, total = 20, windowMs = 60_000, now = { time })

    @Test
    fun fiveGuessesThenBlockedForAMinute() {
        repeat(5) { assertTrue(limiter.take("a")) }
        assertFalse(limiter.take("a"))
        assertTrue(limiter.take("b"))
        time = 60_001
        assertTrue(limiter.take("a"))
    }

    @Test
    fun changingAddressDoesNotGiveMoreGuesses() {
        assertEquals(20, (1..1000).count { limiter.take("address $it") })
    }

    @Test
    fun theRightCodeStartsAgainFromZero() {
        repeat(4) { limiter.take("a") }
        limiter.succeeded("a")
        repeat(5) { assertTrue(limiter.take("a")) }
    }

    @Test
    fun attemptsAtTheSameTimeAreAllCounted() {
        val accepted = java.util.concurrent.atomic.AtomicInteger()
        (1..50).map { Thread { if (limiter.take("a")) accepted.incrementAndGet() }.apply { start() } }.forEach { it.join() }
        assertEquals(5, accepted.get())
    }
}
