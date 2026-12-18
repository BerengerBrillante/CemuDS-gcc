package info.cemu.cemu.emulation.input

import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import info.cemu.cemu.common.android.inputevent.isFromPhysicalController
import info.cemu.cemu.common.input.GccVirtualPads
import info.cemu.cemu.nativeinterface.NativeInput

object InputHandler {
    // CemuDS-gcc: the buttons Android cancelled while they were held.
    private val heldButtons = HeldButtons { controller, keyCode ->
        NativeInput.onControllerKey(controller, keyCode, false)
    }

    fun onFocusLost() = heldButtons.releaseAll()

    fun onControllersChanged(controllers: Collection<String>) = heldButtons.keepOnly(controllers)

    fun onKeyEvent(event: KeyEvent, hasFocus: Boolean): Boolean {
        if (!event.isFromPhysicalController()) {
            return false
        }

        val controller = GccVirtualPads.stableDescriptor(event.device)
        val isDown = event.action == KeyEvent.ACTION_DOWN

        if (heldButtons.keeps(controller, event.keyCode, isDown, event.isCanceled, hasFocus)) {
            Log.i("HeldButtons", "button ${event.keyCode} cancelled by Android, still held")
            return true
        }

        NativeInput.onControllerKey(
            controller,
            event.keyCode,
            isDown
        )

        return true
    }

    fun onMotionEvent(event: MotionEvent): Boolean {
        if (!event.isFromPhysicalController()) {
            return false
        }

        val device = event.device
        val actionPointerIndex = event.actionIndex
        for (motionRange in device.motionRanges) {
            val axis = motionRange.axis
            // Both go to the same trigger in Cemu: a BRAKE or GAS that stays at 0 would release it.
            if (axis == MotionEvent.AXIS_BRAKE && device.getMotionRange(MotionEvent.AXIS_LTRIGGER) != null) continue
            if (axis == MotionEvent.AXIS_GAS && device.getMotionRange(MotionEvent.AXIS_RTRIGGER) != null) continue
            val axisValue = event.getAxisValue(axis, actionPointerIndex)
            NativeInput.onControllerAxis(GccVirtualPads.stableDescriptor(device), axis, axisValue)
        }

        return true
    }
}
