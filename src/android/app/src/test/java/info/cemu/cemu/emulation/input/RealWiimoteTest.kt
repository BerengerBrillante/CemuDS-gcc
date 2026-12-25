// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    private fun isReal(connected: Boolean, gyro: Boolean, players: Int, tilted: Boolean = false) =
        RealWiimote.isReal(connected, gyro, players, tilted)

    @Test
    fun nothingIsSureBeforeAnyMove() {
        assertNull(isReal(connected = false, gyro = false, players = 1))
        assertEquals(false, isReal(connected = false, gyro = true, players = 1))
    }

    @Test
    fun remoteHiddenFromAndroidIsKnownByItsTilt() {
        assertEquals(true, isReal(connected = false, gyro = false, players = 1, tilted = true))
    }

    @Test
    fun remoteAndPhoneAreToldApart() {
        assertEquals(true, isReal(connected = true, gyro = false, players = 2))
        assertEquals(false, isReal(connected = true, gyro = true, players = 2))
    }

    @Test
    fun remoteWithMotionPlusAlone() {
        assertEquals(true, isReal(connected = true, gyro = true, players = 1))
    }

    @Test
    fun tiltIsSeenOnlyWithoutGyro() {
        val remote = TiltWithoutGyro()
        repeat(50) { remote.onAccel(it * 0.15f, 9.8f - it * 0.05f, 0f) }
        assertTrue(remote.isSeen)

        val phone = TiltWithoutGyro()
        repeat(300) {
            phone.onGyro(it * 0.01f, 0f, 0f)
            phone.onAccel(it * 0.03f, 9.8f, 0f)
        }
        assertFalse(phone.isSeen)

        val padOnTheTable = TiltWithoutGyro()
        repeat(300) { padOnTheTable.onAccel(0.1f * (it % 2), 9.8f, 0f) }
        assertFalse(padOnTheTable.isSeen)
    }

    @Test
    fun turningGyroTakesTheTiltBack() {
        val tilt = TiltWithoutGyro()
        tilt.onGyro(0f, 0f, 0f)
        tilt.onAccel(0f, 9.8f, 0f)
        tilt.onAccel(6f, 7f, 0f)
        assertTrue(tilt.isSeen)
        tilt.onGyro(0f, 0f, 0f)
        assertTrue(tilt.isSeen)
        tilt.onGyro(0.5f, 0f, 0f)
        assertFalse(tilt.isSeen)
    }
}
