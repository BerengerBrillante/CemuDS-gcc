// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

/** Which player a device that joins becomes. */
object PlayerSeats {
    /**
     * [wanted] if it is free, or held by the same device (it lost its Wi-Fi for a moment and comes
     * back). Held by another device: the first free player. Two devices that both want the same
     * one would otherwise throw each other out for ever. Null: every player is taken.
     */
    fun <Device> seatFor(wanted: Int, device: Device, holders: Map<Int, Device>, seats: Int): Int? {
        val holder = holders[wanted]
        if (holder == null || holder == device) return wanted
        return (0 until seats).firstOrNull { it !in holders }
    }

    /**
     * The emulated controller this player drives: the Wii U GamePad ([gamePad]) for the first one,
     * their own for the others. They take the first one's when theirs is the GamePad.
     */
    fun controllerFor(player: Int, gamePad: Int): Int = when (player) {
        0 -> gamePad
        gamePad -> 0
        else -> player
    }
}
