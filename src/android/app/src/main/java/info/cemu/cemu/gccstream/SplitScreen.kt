// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

/**
 * How a split screen game shares the TV between its [players] (0 for the first): the first two above
 * the third and the fourth; two players have one half each, one above the other or [isSideBySide].
 */
data class SplitScreen(val players: Set<Int>, val isSideBySide: Boolean = false) {
    /**
     * The part of this player. The games give the places in order, without a hole: with players 1, 3
     * and 4, player 3 has the second one. The whole image when the game is not split.
     */
    fun partOf(player: Int): StreamView {
        if (player !in players) return StreamView.FULL
        val place = players.count { it < player }
        return when (players.size) {
            2 -> when {
                isSideBySide -> if (place == 0) StreamView.LEFT else StreamView.RIGHT
                else -> if (place == 0) StreamView.TOP else StreamView.BOTTOM
            }
            3, 4 -> StreamView.quarterOf(place) ?: StreamView.FULL
            else -> StreamView.FULL
        }
    }

    /** For T_SPLIT: one bit per player. */
    fun toMask() = players.fold(0) { mask, player -> mask or (1 shl player) }

    companion object {
        fun playersOf(mask: Int) = (0 until 8).filterTo(HashSet()) { mask and (1 shl it) != 0 }
    }
}

/** Who plays: on this console ([local]), and on the devices it streams to ([streamed]), from 0. */
data class SplitPlayers(val local: Set<Int> = setOf(0), val streamed: Set<Int> = emptySet()) {
    val all get() = local + streamed

    /** The only player who looks at this console. Null for several, or none: it shows everything. */
    val own get() = (local - streamed).singleOrNull()
}
