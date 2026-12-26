// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.input

import info.cemu.cemu.common.input.GccVirtualPads.Pad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StandInTest {
    private val console = Pad(58, "Odin Controller", isBuiltIn = true)
    private val xbox = Pad(70, "Xbox Wireless Controller", isBuiltIn = false)
    private val virtual = Pad(54, "Virtual-P1 Motion Sensors", isBuiltIn = false)
    private val virtualMapping = listOf(listOf("Virtual-P1: A"), listOf("Virtual-P2: A"))

    @Test
    fun `the console plays when Gaming Control Center is stopped`() =
        assertEquals(58, GccVirtualPads.standIn(listOf(console), virtualMapping))

    @Test
    fun `Virtual-P1 keeps its place when it is there`() =
        assertNull(GccVirtualPads.standIn(listOf(console, virtual), virtualMapping))

    @Test
    fun `a mapping made for the console's controller is left alone`() {
        assertNull(GccVirtualPads.standIn(listOf(console), listOf(listOf("Odin Controller: A"))))
        assertNull(GccVirtualPads.standIn(listOf(console), virtualMapping + listOf(listOf("Odin Controller: B"))))
    }

    @Test
    fun `an external controller never takes the place`() {
        assertNull(GccVirtualPads.standIn(listOf(xbox), virtualMapping))
        assertEquals(58, GccVirtualPads.standIn(listOf(xbox, console), virtualMapping))
    }

    @Test
    fun `nothing without a mapping for Virtual-P1`() =
        assertNull(GccVirtualPads.standIn(listOf(console), listOf(emptyList(), listOf("Virtual-P2: A"))))
}
