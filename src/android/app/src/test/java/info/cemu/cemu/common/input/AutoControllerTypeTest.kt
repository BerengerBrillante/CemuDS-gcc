// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.input

import info.cemu.cemu.nativeinterface.NativeInput.EmulatedControllerType
import info.cemu.cemu.nativeinterface.NativeInput.WiimoteHold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoControllerTypeTest {
    @Test
    fun playerOneAlwaysHasTheGamePad() {
        assertEquals(EmulatedControllerType.VPAD, AutoControllerType.typeFor(0, isRealRemote = false))
        assertEquals(EmulatedControllerType.VPAD, AutoControllerType.typeFor(0, isRealRemote = true))
    }

    @Test
    fun theOthersFollowTheirController() {
        assertEquals(EmulatedControllerType.PRO, AutoControllerType.typeFor(1, isRealRemote = false))
        assertEquals(EmulatedControllerType.WIIMOTE, AutoControllerType.typeFor(2, isRealRemote = true))
    }

    @Test
    fun onlyAMovingControllerWithoutGyroIsARemote() {
        assertEquals(false, AutoControllerType.isRealRemote(false, hasGyroMoved = true, hasAccelMoved = true, hasTiltedWithoutGyro = false))
        assertEquals(false, AutoControllerType.isRealRemote(true, hasGyroMoved = true, hasAccelMoved = true, hasTiltedWithoutGyro = false))
        assertEquals(true, AutoControllerType.isRealRemote(true, hasGyroMoved = false, hasAccelMoved = true, hasTiltedWithoutGyro = false))
        // hidden from Android by Gaming Control Center
        assertEquals(true, AutoControllerType.isRealRemote(false, hasGyroMoved = false, hasAccelMoved = true, hasTiltedWithoutGyro = true))
        assertNull(AutoControllerType.isRealRemote(false, hasGyroMoved = false, hasAccelMoved = true, hasTiltedWithoutGyro = false))
        assertNull(AutoControllerType.isRealRemote(true, hasGyroMoved = false, hasAccelMoved = false, hasTiltedWithoutGyro = false))
    }

    @Test
    fun theNunchukChoosesTheHold() {
        assertEquals(WiimoteHold.SIDEWAYS, AutoControllerType.holdFor(remotes = 1, nunchuks = 0))
        assertEquals(WiimoteHold.WITH_NUNCHUK, AutoControllerType.holdFor(remotes = 1, nunchuks = 1))
        assertNull(AutoControllerType.holdFor(remotes = 2, nunchuks = 1))
    }

    @Test
    fun theLastPlayerWithoutAControllerGivesUpTheirPlace() {
        val vpad = info.cemu.cemu.nativeinterface.NativeInput.EmulatedControllerType.VPAD
        val pro = info.cemu.cemu.nativeinterface.NativeInput.EmulatedControllerType.PRO
        val types = listOf(vpad) + List(7) { pro }
        assertEquals(7, AutoControllerType.placeToFree(0, types) { false })
        assertEquals(5, AutoControllerType.placeToFree(0, types) { it >= 6 })
        assertEquals(null, AutoControllerType.placeToFree(0, types) { true })
        assertEquals(6, AutoControllerType.placeToFree(7, types) { false })
    }
}
