// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation.input

import android.os.SystemClock
import android.view.MotionEvent

/** Calls [onDoubleTap] after two quick taps with two fingers. */
class TwoFingerDoubleTap(private val onDoubleTap: () -> Unit) {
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
                    onDoubleTap()
                } else {
                    lastTwoFingerTapAt = now
                }
            }
        }
    }

    private companion object {
        const val DOUBLE_TAP_MS = 400L
        const val MAX_TAP_MS = 300L
    }
}
