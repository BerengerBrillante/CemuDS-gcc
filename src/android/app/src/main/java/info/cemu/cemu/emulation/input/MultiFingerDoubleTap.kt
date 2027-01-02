// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation.input

import android.os.SystemClock
import android.view.MotionEvent

/** Calls [onDoubleTap] after two quick taps with exactly this number of [fingers] (2 or more). */
class MultiFingerDoubleTap(private val fingers: Int, private val onDoubleTap: () -> Unit) {
    private var allDownAt = 0L
    private var lastTapAt = 0L
    private var tooMany = false

    fun onTouchEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> tooMany = false
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount == fingers) allDownAt = SystemClock.uptimeMillis()
                else if (event.pointerCount > fingers) tooMany = true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount != fingers || tooMany) return
                val now = SystemClock.uptimeMillis()
                if (now - allDownAt > MAX_TAP_MS) return
                if (now - lastTapAt <= DOUBLE_TAP_MS) {
                    lastTapAt = 0L
                    onDoubleTap()
                } else {
                    lastTapAt = now
                }
            }
        }
    }

    private companion object {
        const val DOUBLE_TAP_MS = 400L
        const val MAX_TAP_MS = 300L
    }
}
