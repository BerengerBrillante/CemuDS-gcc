package info.cemu.cemu.emulation.input

import android.content.Context
import android.hardware.input.InputManager
import info.cemu.cemu.common.android.inputdevice.listGameControllers
import info.cemu.cemu.common.input.GccVirtualPads
import info.cemu.cemu.common.input.InputDeviceListener
import info.cemu.cemu.common.input.PlayerProfiles
import info.cemu.cemu.nativeinterface.NativeInput

class NativeInputDeviceListener(private val context: Context) {
    private val inputManager
        get() = context.getSystemService(Context.INPUT_SERVICE) as InputManager?

    private val onGccGone = Runnable { refreshControllers() }

    private fun refreshControllers() {
        val gameControllers = listGameControllers()
        val hasChanged = PlayerProfiles.update(gameControllers, onGccGone)
        GccVirtualPads.updateStandIn(gameControllers)
        InputHandler.onControllersChanged(gameControllers.map { GccVirtualPads.stableDescriptor(it) })

        // The devices playing through the GamePad stream stay in the list.
        NativeInput.setControllers(info.cemu.cemu.gccstream.StreamPads.allControllerInfos())
        GccVirtualPads.applyDefaults()
        GccVirtualPads.bindPlayers(gameControllers)
        info.cemu.cemu.common.input.AutoControllerType.onControllersChanged()
        if (hasChanged) ControllerMotionHandler.onAssignmentsChanged()
    }

    private val listener = object : InputDeviceListener {
        override fun onInputDeviceChanged() = refreshControllers()
    }

    fun register() {
        inputManager?.registerInputDeviceListener(listener, null)
        refreshControllers()
    }

    fun unregister() {
        inputManager?.unregisterInputDeviceListener(listener)
        PlayerProfiles.cancel(onGccGone)
    }
}