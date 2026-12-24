// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation.input

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RealWiimoteTest {
    @Test
    fun gyroThatNeverChangesHasNotMoved() {
        val gyro = SteadySensor()
        repeat(200) { gyro.onSample(0f, 0f, 0f) }
        assertFalse(gyro.hasMoved)
        gyro.onSample(0f, 0.01f, 0f)
        gyro.onSample(0f, 0f, 0f)
        assertTrue(gyro.hasMoved)
    }

    @Test
    fun withoutRemoteNothingIsReal() {
        assertFalse(RealWiimote.isReal(isRemoteConnected = false, hasGyroMoved = false, wiimotePlayers = 1))
    }

    @Test
    fun remoteAndPhoneAreToldApart() {
        assertTrue(RealWiimote.isReal(isRemoteConnected = true, hasGyroMoved = false, wiimotePlayers = 2))
        assertFalse(RealWiimote.isReal(isRemoteConnected = true, hasGyroMoved = true, wiimotePlayers = 2))
    }

    @Test
    fun remoteWithMotionPlusAlone() {
        assertTrue(RealWiimote.isReal(isRemoteConnected = true, hasGyroMoved = true, wiimotePlayers = 1))
    }
}
