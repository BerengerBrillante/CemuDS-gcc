// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamColorsTest {
    @Test
    fun nothingChosenChangesNothing() {
        assertArrayEquals(floatArrayOf(1f, 1f, 1f), StreamColors().gains(), 0f)
    }

    @Test
    fun choicesReachTheConsole() {
        for (colors in listOf(StreamColors(), StreamColors(150, -50, 50), StreamColors(50, 50, -50), StreamColors(115, -5, 10))) {
            assertEquals(colors, StreamColors.ofCommand(colors.toCommand()))
        }
    }

    @Test
    fun wrongValuesStayInTheLimits() {
        assertEquals(StreamColors(50, -50, -50), StreamColors.ofCommand(0))
        assertEquals(StreamColors(150, 50, 50), StreamColors.ofCommand(-1))
    }

    @Test
    fun pinkerMeansLessGreenAndColderLessRed() {
        val (r, g, b) = StreamColors(tint = 20).gains()
        assertTrue(g < r && r == b && r == 1f)
        val cold = StreamColors(warmth = -20).gains()
        assertTrue(cold[0] < cold[1] && cold[1] < cold[2] && cold[2] == 1f)
    }
}
