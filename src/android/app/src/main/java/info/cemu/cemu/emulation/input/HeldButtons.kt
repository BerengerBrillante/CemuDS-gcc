// SPDX-License-Identifier: MPL-2.0
// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at
// https://mozilla.org/MPL/2.0/.

package info.cemu.cemu.emulation.input

/**
 * CemuDS-gcc: Android resets a controller that has a touchpad (Gaming Control Center's Virtual-Pn)
 * each time a screen's geometry changes, and some OLED consoles move their picture by one pixel every
 * few seconds. Each reset cancels the buttons being held: the game saw them released, with the finger
 * still on them. A cancelled button stays held until it is really released, or until the window or the
 * controller is gone.
 */
class HeldButtons(private val release: (controller: String, keyCode: Int) -> Unit) {
    private val held = mutableSetOf<Pair<String, Int>>()

    /** True when this event must be ignored: the button is still held. */
    fun keeps(controller: String, keyCode: Int, isDown: Boolean, isCanceled: Boolean, hasFocus: Boolean): Boolean {
        if (!isDown && isCanceled && hasFocus) {
            held += controller to keyCode
            return true
        }
        held -= controller to keyCode
        return false
    }

    /** The window lost the focus: the real releases will not come here. */
    fun releaseAll() = releaseIf { true }

    /** Releases the buttons of the controllers that are gone. */
    fun keepOnly(controllers: Collection<String>) = releaseIf { it !in controllers }

    private fun releaseIf(condition: (String) -> Boolean) {
        val gone = held.filter { condition(it.first) }
        held -= gone.toSet()
        gone.forEach { release(it.first, it.second) }
    }
}
