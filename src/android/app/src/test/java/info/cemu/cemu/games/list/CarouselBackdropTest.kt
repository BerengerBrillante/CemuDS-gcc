// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.games.list

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarouselBackdropTest {
    @Test
    fun `one colour stays the same`() {
        val colour = 0xFF3A7FC4.toInt()
        assertTrue(blur(IntArray(48 * 40) { colour }, 48, 40, 3).all { it == colour })
    }

    @Test
    fun `a hard edge becomes a slope`() {
        val out = blur(IntArray(48 * 40) { if (it % 48 < 24) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }, 48, 40, 3)
        val line = (0 until 48).map { out[20 * 48 + it] and 0xFF }
        assertEquals(line.sorted(), line)
        assertEquals(0, line.first())
        assertEquals(255, line.last())
        assertTrue(line.zipWithNext().all { (a, b) -> b - a < 50 })
    }
}
