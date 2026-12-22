// SPDX-License-Identifier: MPL-2.0
// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at
// https://mozilla.org/MPL/2.0/.

package info.cemu.cemu.emulation.input

import android.os.Handler
import android.os.Looper
import info.cemu.cemu.nativeinterface.NativeInput

/**
 * CemuDS-gcc: the Wii U Home button, for the in-game menu and the streamed GamePad's menu.
 * Android keeps the console's own Home key, so it is pressed here instead.
 */
object HomeButton {
    private val handler = Handler(Looper.getMainLooper())

    /** The Home button's id for the type of emulated controller [index], or null. */
    private fun homeId(index: Int): Int? = when (NativeInput.getControllerType(index)) {
        NativeInput.EmulatedControllerType.VPAD -> NativeInput.VPADButton.HOME
        NativeInput.EmulatedControllerType.PRO -> NativeInput.ProButton.HOME
        NativeInput.EmulatedControllerType.CLASSIC -> NativeInput.ClassicButton.HOME
        NativeInput.EmulatedControllerType.WIIMOTE -> NativeInput.WiimoteButton.HOME
        else -> null
    }

    fun set(index: Int, isPressed: Boolean) {
        val id = homeId(index) ?: return
        NativeInput.onOverlayButton(index, id, isPressed)
    }

    /** A short press, after [delayMs] (the time for a menu to close). */
    fun press(index: Int, delayMs: Long = 0) {
        handler.postDelayed({
            set(index, true)
            handler.postDelayed({ set(index, false) }, 150)
        }, delayMs)
    }
}
