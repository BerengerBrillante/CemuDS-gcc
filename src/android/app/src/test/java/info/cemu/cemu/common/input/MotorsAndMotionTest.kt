// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotorsAndMotionTest {
    @Test
    fun `the console is used for what the controller lacks`() {
        assertFalse(MotorsAndMotion.isConsoleAutomatic(isControllerOn = true, hasMotion = true, hasRumble = true))
        assertTrue(MotorsAndMotion.isConsoleAutomatic(isControllerOn = true, hasMotion = false, hasRumble = true))
        assertTrue(MotorsAndMotion.isConsoleAutomatic(isControllerOn = true, hasMotion = true, hasRumble = false))
        assertTrue(MotorsAndMotion.isConsoleAutomatic(isControllerOn = false, hasMotion = true, hasRumble = true))
    }

    @Test
    fun `a switch put back is automatic again`() {
        assertEquals(true, MotorsAndMotion.choiceToKeep(isOn = true, automatic = false))
        assertEquals(false, MotorsAndMotion.choiceToKeep(isOn = false, automatic = true))
        assertNull(MotorsAndMotion.choiceToKeep(isOn = true, automatic = true))
        assertNull(MotorsAndMotion.choiceToKeep(isOn = false, automatic = false))
    }
}
