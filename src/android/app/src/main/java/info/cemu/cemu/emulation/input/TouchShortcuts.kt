// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation.input

import android.view.MotionEvent
import info.cemu.cemu.emulation.GameView
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * CemuDS-gcc: a double tap with two fingers anywhere on the game switches between the TV and
 * the GamePad screens ("show screen"), on top of the button the player chose for it. With three
 * fingers, it switches between the whole TV and the part of it chosen for this game.
 */
object TouchShortcuts {
    private val _showScreen = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val showScreen: SharedFlow<Unit> = _showScreen.asSharedFlow()

    private val twoFingers = MultiFingerDoubleTap(2) { _showScreen.tryEmit(Unit) }
    private val threeFingers = MultiFingerDoubleTap(3) { GameView.toggle() }

    fun onTouchEvent(event: MotionEvent) {
        twoFingers.onTouchEvent(event)
        threeFingers.onTouchEvent(event)
    }
}
