// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.input

import android.view.KeyEvent

/**
 * L1 and R1 in the menus, for the screen that asks for them. Taken before the focus: they answer
 * even when nothing is selected, after a touch for instance.
 */
object ShoulderButtons {
    /** -1 for L1, 1 for R1. */
    var onStep: ((Int) -> Unit)? = null

    /** Held down: one step out of this many repeats (Android sends about 20 a second). */
    private const val REPEATS = 4

    fun onKey(keyCode: Int, action: Int, repeatCount: Int): Boolean {
        val listener = onStep ?: return false
        val step = when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_L1 -> -1
            KeyEvent.KEYCODE_BUTTON_R1 -> 1
            else -> return false
        }
        if (action == KeyEvent.ACTION_DOWN && repeatCount % REPEATS == 0) listener(step)
        return true
    }
}
