// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation.input

import android.view.MotionEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * CemuDS-gcc: a double tap with two fingers anywhere on the game switches between the TV and
 * the GamePad screens ("show screen"), on top of the button the player chose for it.
 */
object TouchShortcuts {
    private val _showScreen = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val showScreen: SharedFlow<Unit> = _showScreen.asSharedFlow()

    private val doubleTap = TwoFingerDoubleTap { _showScreen.tryEmit(Unit) }

    fun onTouchEvent(event: MotionEvent) = doubleTap.onTouchEvent(event)
}
