package info.cemu.cemu.emulation.input

import android.content.Context
import android.hardware.input.InputManager
import android.os.VibrationEffect
import android.view.InputDevice
import info.cemu.cemu.common.android.inputdevice.listGameControllers
import info.cemu.cemu.common.android.inputdevice.tryUseVibrator
import info.cemu.cemu.common.input.GccVirtualPads
import info.cemu.cemu.common.input.InputDeviceListener
import info.cemu.cemu.nativeinterface.NativeInput
import java.util.concurrent.ConcurrentHashMap

class ControllerCallbacks(private val context: Context) : NativeInput.ControllerCallbacks {
    private val inputManager
        get() = context.getSystemService(Context.INPUT_SERVICE) as InputManager?

    @Volatile
    private var inputs = mapOf<String, InputDevice>()

    /**
     * CemuDS-gcc: the device each vibration was started with. Android only stops a vibration for the
     * very InputDevice that started it, and hands out a new one each time a pad is announced again
     * (all the time on the AYN Thor): stopped with the new one, the motor kept running.
     */
    private val vibrating = ConcurrentHashMap<String, InputDevice>()

    private fun refreshControllers() {
        inputs = listGameControllers().associateBy { GccVirtualPads.stableDescriptor(it) }
    }

    private val inputDeviceListener = object : InputDeviceListener {
        override fun onInputDeviceChanged() = refreshControllers()
    }

    fun register() {
        inputManager?.registerInputDeviceListener(inputDeviceListener, null)
        refreshControllers()
        NativeInput.setControllerCallbacks(this)
    }

    fun unregister() {
        inputManager?.unregisterInputDeviceListener(inputDeviceListener)
        NativeInput.setControllerCallbacks(null)
    }


    override fun vibrateController(
        descriptor: String, milliseconds: Long, amplitude: Int
    ) {
        val device = inputs[descriptor] ?: return
        Rumble.later(descriptor) {
            val previous = vibrating.put(descriptor, device)
            if (previous != null && previous !== device) Rumble.cancel(context, previous)
            Rumble.vibrate(context, device, milliseconds, amplitude)
        }
    }

    override fun cancelControllerVibration(descriptor: String) {
        Rumble.later(descriptor) {
            val device = vibrating.remove(descriptor) ?: inputs[descriptor] ?: return@later
            Rumble.cancel(context, device)
        }
    }
}