// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Diagnosis for the stream: when the main thread stays blocked more than 2 s, its stack goes to
 * the log (tag GamePadWatchdog), so a freeze can be explained from `adb logcat`.
 */
object MainThreadWatchdog {
    private const val TAG = "GamePadWatchdog"
    @Volatile private var lastBeat = SystemClock.uptimeMillis()
    @Volatile private var started = false

    fun start() {
        if (started) return
        started = true
        val main = Handler(Looper.getMainLooper())
        fun beat() {
            lastBeat = SystemClock.uptimeMillis()
            main.postDelayed({ beat() }, 500)
        }
        main.post { beat() }
        Thread({
            var reported = 0L
            while (true) {
                Thread.sleep(1000)
                val late = SystemClock.uptimeMillis() - lastBeat
                if (late > 2000 && lastBeat != reported) {
                    reported = lastBeat
                    val stack = Looper.getMainLooper().thread.stackTrace.joinToString("\n  ")
                    Log.w(TAG, "main thread blocked for $late ms:\n  $stack")
                }
            }
        }, "GamePadWatchdog").apply { isDaemon = true }.start()
    }
}
