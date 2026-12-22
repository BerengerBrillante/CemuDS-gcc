// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamResolutionTest {
    @Test
    fun heightsAreFoundAndOthersFallBack() {
        StreamResolution.entries.forEach { assertEquals(it, StreamResolution.ofHeight(it.height)) }
        listOf(0, -1, 721, Int.MAX_VALUE).forEach {
            assertEquals(StreamResolution.P480, StreamResolution.ofHeight(it))
        }
    }

    @Test
    fun biggerImagesGetMoreDataWithinTheLimit() {
        listOf(4_000_000, 8_000_000, 15_000_000).forEach { rate ->
            val rates = StreamResolution.entries.map { it.bitRate(rate) }
            assertEquals(rate, rates.first())
            assertEquals(rates.sorted(), rates)
            assertTrue(rates.last() <= GamePadStreamSettings.MAX_BIT_RATE)
        }
    }
}
