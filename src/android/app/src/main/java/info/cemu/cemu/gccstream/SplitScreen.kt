// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

/**
 * How a split screen game shares the TV between its players: the first two above the third and the
 * fourth; two players have one half each, one above the other or [isSideBySide].
 */
data class SplitScreen(val players: Int, val isSideBySide: Boolean = false) {
    /** The part of this player (0 for the first). The whole image when the game is not split. */
    fun partOf(player: Int): StreamView = when {
        player !in 0 until players -> StreamView.FULL
        players == 2 && isSideBySide -> if (player == 0) StreamView.LEFT else StreamView.RIGHT
        players == 2 -> if (player == 0) StreamView.TOP else StreamView.BOTTOM
        players in 3..4 -> StreamView.quarterOf(player) ?: StreamView.FULL
        else -> StreamView.FULL
    }
}

/** Who plays: on this console ([local]), and on the devices it streams to ([streamed]), from 0. */
data class SplitPlayers(val local: Set<Int> = setOf(0), val streamed: Set<Int> = emptySet()) {
    val count get() = (local + streamed).maxOfOrNull { it + 1 } ?: 1

    /** The only player who looks at this console. Null for several, or none: it shows everything. */
    val own get() = (local - streamed).singleOrNull()
}
