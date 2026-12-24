// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.input

import info.cemu.cemu.nativeinterface.NativeInput.EmulatedControllerType.DISABLED
import info.cemu.cemu.nativeinterface.NativeInput.EmulatedControllerType.PRO
import info.cemu.cemu.nativeinterface.NativeInput.EmulatedControllerType.VPAD
import info.cemu.cemu.nativeinterface.NativeInput.EmulatedControllerType.WIIMOTE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MotionPlayerTest {
    @Test
    fun `the player who holds the console gets its motion, never another one`() {
        assertEquals(0, GccVirtualPads.motionPlayer(listOf(WIIMOTE, VPAD, PRO), 0))
        assertEquals(0, GccVirtualPads.motionPlayer(listOf(PRO, VPAD, PRO), 0))
        assertEquals(2, GccVirtualPads.motionPlayer(listOf(VPAD, VPAD, WIIMOTE), 2))
    }

    @Test
    fun `nobody uses the console's buttons`() {
        assertEquals(0, GccVirtualPads.motionPlayer(listOf(WIIMOTE, VPAD), null))
        assertEquals(1, GccVirtualPads.motionPlayer(listOf(PRO, VPAD), null))
        assertEquals(1, GccVirtualPads.motionPlayer(listOf(DISABLED, PRO), null))
        assertNull(GccVirtualPads.motionPlayer(listOf(DISABLED, DISABLED), null))
    }
}
