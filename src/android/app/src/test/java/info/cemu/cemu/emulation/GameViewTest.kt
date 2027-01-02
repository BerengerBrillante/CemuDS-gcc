// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation

import info.cemu.cemu.gccstream.StreamView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GameViewTest {
    @Test
    fun choicesAreKept() {
        for (view in StreamView.entries) for (zoom in listOf(true, false)) {
            val choice = GameView.Choice(zoom = zoom).with(view)
            assertEquals(choice, GameView.Choice.ofSaved(choice.toSaved()))
            assertEquals(view, choice.shown)
        }
    }

    @Test
    fun theWholeScreenRemembersThePart() {
        val whole = GameView.Choice().with(StreamView.BOTTOM_RIGHT).with(StreamView.FULL)
        assertEquals(StreamView.FULL, whole.shown)
        assertEquals(StreamView.BOTTOM_RIGHT, GameView.Choice.ofSaved(whole.toSaved()).part)
    }

    @Test
    fun anUnknownChoiceIsTheWholeScreen() {
        assertTrue(GameView.Choice.ofSaved(0).isWhole)
        assertTrue(GameView.Choice.ofSaved(0xFF).isWhole)
    }

    @Test
    fun partsForTheEngine() {
        // Left, top, right, bottom in quarters of the image, from the lowest bits.
        assertEquals(0, StreamView.FULL.toTvPart(zoom = true, onPad = true))
        assertEquals(0x2200, StreamView.TOP_LEFT.toTvPart(zoom = true, onPad = false))
        assertEquals(0x4422, StreamView.BOTTOM_RIGHT.toTvPart(zoom = false, onPad = false))
        assertEquals(0x2301, StreamView.TOP.toTvPart(zoom = true, onPad = false))
        assertEquals(0x12400, StreamView.TOP.toTvPart(zoom = false, onPad = false))
        assertEquals(0x22200, StreamView.TOP_LEFT.toTvPart(zoom = true, onPad = true))
    }
}
