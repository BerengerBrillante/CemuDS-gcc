// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamViewTest {
    private fun Region.ratio() = width / height

    @Test
    fun nothingIsStretchedAndNothingGoesOut() {
        for (view in StreamView.entries) for (zoom in listOf(true, false)) {
            val from = view.source(zoom)
            val to = view.target(zoom)
            assertEquals("$view $zoom", from.ratio(), to.ratio(), 0.0001f)
            for (r in listOf(from, to)) {
                assertTrue(r.left >= 0 && r.top >= 0 && r.right <= 1 && r.bottom <= 1)
            }
            // Never a piece of another player's part.
            assertTrue(from.left >= view.part.left && from.right <= view.part.right)
            assertTrue(from.top >= view.part.top && from.bottom <= view.part.bottom)
        }
    }

    @Test
    fun zoomFillsTheScreenAndTheOtherShowsTheWholeHalf() {
        assertEquals(Region(0.25f, 0f, 0.75f, 0.5f), StreamView.TOP.source(true))
        assertEquals(StreamView.FULL.part, StreamView.TOP.target(true))
        assertEquals(StreamView.TOP.part, StreamView.TOP.source(false))
        assertEquals(Region(0f, 0.25f, 1f, 0.75f), StreamView.TOP.target(false))
        assertEquals(Region(0.25f, 0f, 0.75f, 1f), StreamView.RIGHT.target(false))
    }

    @Test
    fun quartersAskForTwiceTheHeight() {
        assertEquals(480, StreamView.FULL.inputHeight(480, true))
        assertEquals(960, StreamView.TOP_LEFT.inputHeight(480, false))
        assertEquals(480, StreamView.TOP.inputHeight(480, false))
        assertEquals(960, StreamView.LEFT.inputHeight(480, true))
        assertEquals(1696 to 960, StreamView.inputSize(960))
        assertEquals(2560 to 1440, StreamView.inputSize(2160))
    }

    @Test
    fun onlyFourPlayersHaveAQuarter() {
        val quarters = (0..7).map { StreamView.quarterOf(it) }
        assertEquals(4, quarters.take(4).toSet().size)
        assertTrue(quarters.take(4).all { it != null && it != StreamView.FULL && !it.isHalf })
        assertTrue(quarters.drop(4).all { it == null })
    }

    @Test
    fun commandsComeBackTheSame() {
        for (view in StreamView.entries) for (zoom in listOf(true, false)) {
            assertEquals(view to zoom, StreamView.ofCommand(view.toCommand(zoom)))
        }
        assertEquals(StreamView.FULL to false, StreamView.ofCommand(99))
    }
}
