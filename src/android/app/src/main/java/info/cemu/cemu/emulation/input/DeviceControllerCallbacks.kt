package info.cemu.cemu.emulation.input

import android.content.Context
import android.os.VibrationEffect
import info.cemu.cemu.common.android.context.getDeviceVibrator
import info.cemu.cemu.nativeinterface.NativeInput

class DeviceControllerCallbacks(context: Context) : NativeInput.DeviceCallbacks {
    private val vibrator = context.getDeviceVibrator()
    fun register() {
        NativeInput.setDeviceCallbacks(this)
    }

    fun unregister() {
        NativeInput.setDeviceCallbacks(null)
        cancelVibration()
    }

    override fun vibrate(milliseconds: Long, amplitude: Int) {
        // GamePad streamed to another device: its motor, not this console's.
        if (info.cemu.cemu.gccstream.StreamPads.vibrate(milliseconds.toInt(), amplitude)) return
        val effect = VibrationEffect.createOneShot(milliseconds, amplitude.coerceIn(1, 255))
        Rumble.later(vibrator) { vibrator.vibrate(effect) }
    }

    override fun vibratePlayer(player: Int, isOn: Boolean) =
        info.cemu.cemu.gccstream.StreamPads.onPlayerRumble(player, isOn)

    override fun cancelVibration() {
        info.cemu.cemu.gccstream.StreamPads.vibrate(0, 0)
        Rumble.later(vibrator) { vibrator.cancel() }
    }
}