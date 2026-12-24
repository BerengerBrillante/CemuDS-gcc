// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation.input

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.InputDevice
import info.cemu.cemu.common.android.context.getDeviceVibrator
import info.cemu.cemu.common.android.inputdevice.hasRumble
import info.cemu.cemu.common.android.inputdevice.tryUseVibrator
import java.util.concurrent.ConcurrentHashMap

/**
 * CemuDS-gcc: makes a controller vibrate; a controller without a motor (Gaming Control Center
 * pads, the console's own buttons) makes the console vibrate instead.
 */
object Rumble {
    private fun Vibrator.oneShot(milliseconds: Long, amplitude: Int) {
        val strength = if (hasAmplitudeControl()) amplitude.coerceIn(1, 255) else VibrationEffect.DEFAULT_AMPLITUDE
        vibrate(VibrationEffect.createOneShot(milliseconds, strength))
    }

    // Android can keep the caller waiting (seconds, when the pad does not answer): never the game's
    // input thread. One thread per motor, so that one that hangs does not hold the others.
    private val handlers = ConcurrentHashMap<Any, Handler>()

    /** Runs [block] apart from the game, in place of what [motor] was still waiting to do. */
    fun later(motor: Any, block: () -> Unit) {
        val handler = handlers.getOrPut(motor) {
            Handler(HandlerThread("Rumble").apply { start() }.looper)
        }
        handler.removeCallbacksAndMessages(null)
        handler.post { runCatching(block) }
    }

    fun vibrate(context: Context, device: InputDevice?, milliseconds: Long, amplitude: Int) {
        if (amplitude <= 0) return cancel(context, device)
        if (device != null && device.hasRumble()) {
            device.tryUseVibrator { oneShot(milliseconds, amplitude) }
        } else {
            context.getDeviceVibrator().oneShot(milliseconds, amplitude)
        }
    }

    fun cancel(context: Context, device: InputDevice?) {
        if (device != null && device.hasRumble()) device.tryUseVibrator { cancel() }
        else context.getDeviceVibrator().cancel()
    }

    /** Half a second at [percent], to feel the setting while moving the slider. */
    fun test(context: Context, deviceId: Int?, percent: Int) {
        val device = deviceId?.let { InputDevice.getDevice(it) }
        cancel(context, device)
        vibrate(context, device, 500L, 255 * percent / 100)
    }
}
