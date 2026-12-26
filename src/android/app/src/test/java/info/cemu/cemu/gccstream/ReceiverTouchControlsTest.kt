// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import info.cemu.cemu.nativeinterface.NativeSettings.FullscreenScaling
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiverTouchControlsTest {
    @Test
    fun `the black bars of a long phone are not part of the image`() {
        // A 16:9 image, 1600 wide, in the middle of a 2000 x 900 screen.
        fun at(x: Float, y: Float) = ReceiverTouchControls.pointOnImage(x, y, 2000, 900, 1600, 900)
        assertEquals(0f to 0f, at(200f, 0f))
        assertEquals(0.5f to 0.5f, at(1000f, 450f))
        assertEquals(1f to 1f, at(1800f, 900f))
        assertEquals(0f to 0.5f, at(50f, 450f))
    }

    @Test
    fun `stretched or zoomed, the image has no black bars`() {
        fun at(x: Float, y: Float, scaling: Int) =
            ReceiverTouchControls.pointOnImage(x, y, 2000, 900, 1600, 900, scaling)
        assertEquals(0f to 0f, at(0f, 0f, FullscreenScaling.STRETCH))
        assertEquals(1f to 1f, at(2000f, 900f, FullscreenScaling.STRETCH))
        // 2000 x 1125: 112.5 are cut above and below.
        assertEquals(2000f to 1125f, ReceiverTouchControls.sizeOnScreen(2000, 900, 1600, 900, FullscreenScaling.ZOOM))
        assertEquals(0f to 0.1f, at(0f, 0f, FullscreenScaling.ZOOM))
        assertEquals(0.5f to 0.5f, at(1000f, 450f, FullscreenScaling.ZOOM))
    }

    @Test
    fun `the buttons are drawn when there is no controller, unless chosen otherwise`() {
        assertTrue(TouchControlsMode.AUTOMATIC.isShown(hasController = false))
        assertFalse(TouchControlsMode.AUTOMATIC.isShown(hasController = true))
        assertTrue(TouchControlsMode.ALWAYS.isShown(hasController = true))
        assertFalse(TouchControlsMode.NEVER.isShown(hasController = false))
        assertEquals(TouchControlsMode.AUTOMATIC, TouchControlsMode.of(12))
    }

    @Test
    fun `a known code is tried first, then no code, each once`() {
        assertEquals(listOf(null), WifiDirect.codesToTry(null, null))
        assertEquals(listOf(123456, null), WifiDirect.codesToTry(123456, 123456))
        assertEquals(listOf(123456, 654321, null), WifiDirect.codesToTry(123456, 654321))
    }

    @Test
    fun `printers and televisions are not shown as consoles`() {
        assertTrue(WifiDirect.canBeConsole("10-0050F204-5"))
        assertTrue(WifiDirect.canBeConsole(null))
        assertFalse(WifiDirect.canBeConsole("3-0050F204-1"))
        assertFalse(WifiDirect.canBeConsole("7-0050F204-1"))
    }
}
