// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation

import info.cemu.cemu.gccstream.SplitPlayers
import info.cemu.cemu.gccstream.SplitScreen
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
            assertEquals(view, choice.shown(SplitPlayers()))
        }
    }

    @Test
    fun theWholeScreenRemembersThePart() {
        val whole = GameView.Choice().with(StreamView.BOTTOM_RIGHT).with(StreamView.FULL)
        assertEquals(StreamView.FULL, whole.shown(SplitPlayers()))
        assertEquals(StreamView.BOTTOM_RIGHT, GameView.Choice.ofSaved(whole.toSaved()).part)
    }

    @Test
    fun anUnknownChoiceIsTheWholeScreen() {
        assertTrue(GameView.Choice.ofSaved(0).isWhole)
        assertTrue(GameView.Choice.ofSaved(0xFF).isWhole)
    }

    private val automatic = GameView.Choice(isAutomatic = true, isWhole = false)

    private fun streamedTo(vararg players: Int) = SplitPlayers(local = setOf(0), streamed = players.toSet())

    @Test
    fun automaticFollowsTheNumberOfPlayers() {
        assertEquals(automatic, GameView.Choice.ofSaved(automatic.toSaved()))
        assertEquals(StreamView.FULL, automatic.shown(streamedTo()))
        assertEquals(StreamView.TOP, automatic.shown(streamedTo(1)))
        assertEquals(StreamView.LEFT, automatic.copy(isSideBySide = true).shown(streamedTo(1)))
        assertEquals(StreamView.TOP_LEFT, automatic.shown(streamedTo(1, 2)))
        assertEquals(StreamView.TOP_LEFT, automatic.shown(streamedTo(1, 2, 3)))
        assertEquals(StreamView.FULL, automatic.copy(isWhole = true).shown(streamedTo(1, 2, 3)))
    }

    @Test
    fun severalPlayersOnOneConsoleSeeEverything() {
        assertEquals(StreamView.FULL, automatic.shown(SplitPlayers(local = setOf(0, 1), streamed = setOf(2, 3))))
        // Everyone has a device: this console is only watched.
        assertEquals(StreamView.FULL, automatic.shown(SplitPlayers(local = setOf(0), streamed = setOf(0, 1))))
    }

    @Test
    fun theFirstTwoPlayersAreAboveTheOthers() {
        val four = SplitScreen(setOf(0, 1, 2, 3))
        assertEquals(
            listOf(StreamView.TOP_LEFT, StreamView.TOP_RIGHT, StreamView.BOTTOM_LEFT, StreamView.BOTTOM_RIGHT),
            (0..3).map(four::partOf),
        )
        assertEquals(StreamView.FULL, SplitScreen(setOf(0, 1, 2, 3, 4)).partOf(0))
        assertEquals(StreamView.BOTTOM, SplitScreen(setOf(0, 1)).partOf(1))
        assertEquals(StreamView.FULL, SplitScreen(setOf(0, 1)).partOf(3))
    }

    @Test
    fun theConsoleStartsWithTheWholeScreen() {
        val chosen = GameView.Choice().automatic()
        assertEquals(StreamView.FULL, chosen.shown(streamedTo(1, 2, 3)))
        assertTrue(chosen.isAutomatic)
        // The gesture shows its part, until the next launch.
        val part = chosen.copy(isWhole = false)
        assertEquals(StreamView.TOP_LEFT, part.shown(streamedTo(1, 2, 3)))
        assertEquals(chosen, GameView.Choice.ofSaved(part.toSaved()).atLaunch())
        // A part chosen by hand is kept for the gesture.
        val byHand = GameView.Choice().with(StreamView.LEFT)
        val atLaunch = GameView.Choice.ofSaved(byHand.toSaved()).atLaunch()
        assertEquals(StreamView.FULL, atLaunch.shown(SplitPlayers()))
        assertEquals(byHand, atLaunch.copy(isWhole = false))
    }

    @Test
    fun aMissingPlayerLeavesNoHole() {
        val three = SplitScreen(setOf(0, 2, 3))
        assertEquals(StreamView.TOP_LEFT, three.partOf(0))
        assertEquals(StreamView.TOP_RIGHT, three.partOf(2))
        assertEquals(StreamView.BOTTOM_LEFT, three.partOf(3))
        assertEquals(StreamView.BOTTOM, SplitScreen(setOf(0, 3)).partOf(3))
        assertEquals(StreamView.TOP_LEFT, automatic.shown(streamedTo(2, 3)))
    }

    @Test
    fun playersGoThroughTheStream() {
        for (players in listOf(setOf(0), setOf(0, 2, 3), (0..7).toSet())) {
            // Sent as a signed byte.
            assertEquals(players, SplitScreen.playersOf(SplitScreen(players).toMask().toByte().toInt()))
        }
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
