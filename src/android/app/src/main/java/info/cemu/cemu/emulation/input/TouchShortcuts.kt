// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation.input

import android.os.SystemClock
import android.view.MotionEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * CemuDS-gcc: a double tap with two fingers anywhere on the game switches between the TV and
 * the GamePad screens ("show screen"), on top of the button the player chose for it.
 */
object TouchShortcuts {
    private const val DOUBLE_TAP_MS = 400L
    private const val MAX_TAP_MS = 300L

    private val _showScreen = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val showScreen: SharedFlow<Unit> = _showScreen.asSharedFlow()

    private var twoFingersDownAt = 0L
    private var lastTwoFingerTapAt = 0L
    private var moreThanTwo = false

    fun onTouchEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> moreThanTwo = false
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount == 2) twoFingersDownAt = SystemClock.uptimeMillis()
                else moreThanTwo = true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount != 2 || moreThanTwo) return
                val now = SystemClock.uptimeMillis()
                if (now - twoFingersDownAt > MAX_TAP_MS) return
                if (now - lastTwoFingerTapAt <= DOUBLE_TAP_MS) {
                    lastTwoFingerTapAt = 0L
                    _showScreen.tryEmit(Unit)
                } else {
                    lastTwoFingerTapAt = now
                }
            }
        }
    }
}
