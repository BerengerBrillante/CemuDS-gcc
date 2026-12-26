// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.input

import info.cemu.cemu.common.input.PlayerProfiles.Mapped
import info.cemu.cemu.common.input.PlayerProfiles.Side
import info.cemu.cemu.common.input.PlayerProfiles.Step
import info.cemu.cemu.common.input.PlayerProfiles.step
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerProfilesTest {
    private fun withPad(side: Side?, mapped: Mapped) = step(side, true, false, mapped, false)
    private fun withoutGcc(side: Side?, mapped: Mapped, hasOwn: Boolean = false) = step(side, false, true, mapped, hasOwn)

    @Test
    fun `the user's own setup gives way to Gaming Control Center and comes back`() {
        assertEquals(Step.TO_GCC, withPad(Side.OWN, Mapped.CONSOLE))
        assertEquals(Step.TO_GCC, withPad(Side.OWN, Mapped.OTHER))
        assertEquals(Step.TO_OWN, withoutGcc(Side.GCC, Mapped.VIRTUAL_PAD, hasOwn = true))
    }

    @Test
    fun `what the user chooses while Gaming Control Center runs stays`() {
        Mapped.entries.forEach { assertEquals(Step.NONE, withPad(Side.GCC, it)) }
        assertEquals(Step.TO_OWN, withoutGcc(Side.GCC, Mapped.OTHER, hasOwn = true))
    }

    @Test
    fun `without a setup of their own the player keeps the pad's`() =
        assertEquals(Step.NONE, withoutGcc(Side.GCC, Mapped.VIRTUAL_PAD))

    @Test
    fun `a setup made while Gaming Control Center is stopped is the user's own`() {
        assertEquals(Step.MARK_OWN, withoutGcc(Side.GCC, Mapped.CONSOLE))
        assertEquals(Step.MARK_OWN, withoutGcc(null, Mapped.OTHER))
        assertEquals(Step.NONE, withoutGcc(Side.OWN, Mapped.CONSOLE, hasOwn = true))
    }

    @Test
    fun `one pad that leaves changes nothing while Gaming Control Center runs`() =
        Mapped.entries.forEach { assertEquals(Step.NONE, step(Side.GCC, false, false, it, true)) }

    @Test
    fun `after the update a choice made before is only replaced when it can't work`() {
        assertEquals(Step.TO_GCC, withPad(null, Mapped.CONSOLE))
        assertEquals(Step.MARK_GCC, withPad(null, Mapped.OTHER))
        assertEquals(Step.MARK_GCC, withPad(null, Mapped.VIRTUAL_PAD))
        assertEquals(Step.MARK_GCC, withPad(Side.OWN, Mapped.NOTHING))
    }
}
