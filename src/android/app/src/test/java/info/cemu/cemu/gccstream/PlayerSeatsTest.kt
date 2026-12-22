// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSeatsTest {
    private fun seat(wanted: Int, device: String, holders: Map<Int, String>) =
        PlayerSeats.seatFor(wanted, device, holders, 8)

    @Test
    fun aFreePlayerIsGivenAsAsked() {
        assertEquals(0, seat(0, "a", emptyMap()))
        assertEquals(3, seat(3, "b", mapOf(0 to "a")))
    }

    @Test
    fun aDeviceThatComesBackTakesItsPlaceAgain() =
        assertEquals(1, seat(1, "b", mapOf(0 to "a", 1 to "b")))

    @Test
    fun twoDevicesThatWantTheSamePlayerBothStay() {
        val holders = HashMap<Int, String>()
        for (device in listOf("a", "b", "c", "d")) holders[seat(0, device, holders)!!] = device
        assertEquals(mapOf(0 to "a", 1 to "b", 2 to "c", 3 to "d"), holders)
        // The hole left by one is filled first.
        holders.remove(1)
        assertEquals(1, seat(0, "e", holders))
    }

    @Test
    fun everyPlayerHasTheirOwnController() {
        for (gamePad in 0..1) {
            val controllers = (0 until 8).map { PlayerSeats.controllerFor(it, gamePad) }
            assertEquals(gamePad, controllers[0])
            assertEquals((0 until 8).toList(), controllers.sorted())
        }
    }

    @Test
    fun nobodyIsThrownOutWhenEverythingIsTaken() =
        assertEquals(null, seat(0, "z", (0 until 8).associateWith { "device $it" }))
}
