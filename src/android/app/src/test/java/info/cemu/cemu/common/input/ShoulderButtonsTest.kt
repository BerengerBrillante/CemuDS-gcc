// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.input

import android.view.KeyEvent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShoulderButtonsTest {
    private val steps = mutableListOf<Int>()

    @After
    fun tearDown() {
        ShoulderButtons.onStep = null
    }

    @Test
    fun `one step for each press, and slower ones while held`() {
        ShoulderButtons.onStep = { steps += it }
        assertTrue(ShoulderButtons.onKey(KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.ACTION_DOWN, 0))
        assertTrue(ShoulderButtons.onKey(KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.ACTION_UP, 0))
        for (i in 0..8) ShoulderButtons.onKey(KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.ACTION_DOWN, i)
        assertEquals(listOf(-1, 1, 1, 1), steps)
    }

    @Test
    fun `everything else goes on its way`() {
        assertFalse(ShoulderButtons.onKey(KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.ACTION_DOWN, 0))
        ShoulderButtons.onStep = { steps += it }
        assertFalse(ShoulderButtons.onKey(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.ACTION_DOWN, 0))
        assertTrue(steps.isEmpty())
    }
}
