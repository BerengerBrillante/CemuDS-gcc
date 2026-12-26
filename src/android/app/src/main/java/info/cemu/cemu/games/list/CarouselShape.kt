// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.games.list

import kotlin.math.abs
import kotlin.math.sign

/**
 * The carousel: the game in the middle is the biggest, its two neighbours are a bit smaller, the others
 * are small. Sizes and places change little by little while the games move.
 *
 * A distance is a number of games from the middle: 0 there, 1 for the next game, 0.5 halfway.
 */
object CarouselShape {
    /** Sizes at distances 0, 1, 2 and more, for a middle of 1. */
    private val SIZES = floatArrayOf(1f, 0.72f, 0.5f)

    /** Size of the games far from the middle: the list places all the games as if they had it. */
    const val SMALL = 0.5f

    fun size(distance: Float): Float {
        val d = abs(distance)
        val i = d.toInt()
        if (i >= SIZES.lastIndex) return SMALL
        return SIZES[i] + (SIZES[i + 1] - SIZES[i]) * (d - i)
    }

    /**
     * How far to push a game from the place the list gives it, for a middle of 1: what the bigger games
     * need, so that the gaps between the games all stay the same.
     */
    fun push(distance: Float): Float {
        val d = abs(distance)
        val i = d.toInt()
        var place = 0f
        for (k in 0 until minOf(i, SIZES.lastIndex)) place += extra(k)
        if (i < SIZES.lastIndex) place += extra(i) * (d - i)
        return place * sign(distance)
    }

    /** Between the games at [k] and [k] + 1: what two halves take more than two small halves. */
    private fun extra(k: Int) = (SIZES[k] + SIZES[k + 1]) / 2 - SMALL
}
