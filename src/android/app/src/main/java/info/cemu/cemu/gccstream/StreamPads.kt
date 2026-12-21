// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.util.Log
import info.cemu.cemu.common.android.inputdevice.listGameControllers
import info.cemu.cemu.common.android.inputdevice.toControllerInfo
import info.cemu.cemu.nativeinterface.NativeInput
import info.cemu.cemu.settings.input.controller.InputMapper

/**
 * On the console that runs the game: the controllers of the devices that play through the
 * GamePad stream. The device of player n is a controller called "gcc-stream-pn", which Cemu
 * maps like any Android controller (so its mapping can be changed in Controller n).
 *
 * The device sends its buttons as Android key codes and its sticks as Android axes, already in a
 * standard layout (see GamePadReceiver): player n gets a default mapping for it only when player n
 * has no mapping yet. A mapping made by the user is never changed.
 */
object StreamPads {
    private const val TAG = "StreamPads"
    private val connected = sortedSetOf<Int>()

    fun descriptor(player: Int) = "gcc-stream-p${player + 1}"
    private fun name(player: Int) = "GamePad stream P${player + 1}"

    private fun infos(): List<NativeInput.ControllerInfo> = synchronized(connected) {
        connected.map {
            NativeInput.ControllerInfo(
                id = -100 - it,
                descriptor = descriptor(it),
                name = name(it),
                hasRumble = false,
                hasMotion = false,
            )
        }
    }

    /** The controllers to give Cemu: the Android ones and the stream ones. */
    fun allControllerInfos(): Array<NativeInput.ControllerInfo> =
        (listGameControllers().map { it.toControllerInfo() } + infos()).toTypedArray()

    private fun refresh() = NativeInput.setControllers(allControllerInfos())

    fun connect(player: Int) {
        if (player !in 0 until NativeInput.MAX_CONTROLLERS) return
        synchronized(connected) { connected.add(player) }
        refresh()
        if (NativeInput.isControllerDisabled(player)) {
            val type = if (player < NativeInput.MAX_VPAD_CONTROLLERS)
                NativeInput.EmulatedControllerType.VPAD
            else
                NativeInput.EmulatedControllerType.PRO
            NativeInput.setControllerType(player, type)
        } else if (NativeInput.getControllerMappings(player).isNotEmpty()) {
            return
        }
        InputMapper.mapStandardInputs(descriptor(player), name(player), player)
        NativeInput.saveInputs()
        Log.i(TAG, "player ${player + 1} -> ${name(player)}")
    }

    fun disconnect(player: Int) {
        // Nothing stays held: the buttons and sticks go back to rest first.
        val d = descriptor(player)
        HELD_KEYS.forEach { NativeInput.onControllerKey(d, it, false) }
        STANDARD_AXES.forEach { NativeInput.onControllerAxis(d, it, 0f) }
        synchronized(connected) { connected.remove(player) }
        refresh()
    }

    fun onKey(player: Int, keyCode: Int, isPressed: Boolean) =
        NativeInput.onControllerKey(descriptor(player), keyCode, isPressed)

    fun onAxis(player: Int, axis: Int, value: Float) =
        NativeInput.onControllerAxis(descriptor(player), axis, value)

    private val HELD_KEYS = intArrayOf(
        android.view.KeyEvent.KEYCODE_BUTTON_A, android.view.KeyEvent.KEYCODE_BUTTON_B,
        android.view.KeyEvent.KEYCODE_BUTTON_X, android.view.KeyEvent.KEYCODE_BUTTON_Y,
        android.view.KeyEvent.KEYCODE_BUTTON_L1, android.view.KeyEvent.KEYCODE_BUTTON_R1,
        android.view.KeyEvent.KEYCODE_BUTTON_START, android.view.KeyEvent.KEYCODE_BUTTON_SELECT,
        android.view.KeyEvent.KEYCODE_BUTTON_THUMBL, android.view.KeyEvent.KEYCODE_BUTTON_THUMBR,
    )

    /** Axes of the standard layout, in the order of the INPUT message. */
    val STANDARD_AXES = intArrayOf(
        android.view.MotionEvent.AXIS_X, android.view.MotionEvent.AXIS_Y,
        android.view.MotionEvent.AXIS_Z, android.view.MotionEvent.AXIS_RZ,
        android.view.MotionEvent.AXIS_LTRIGGER, android.view.MotionEvent.AXIS_RTRIGGER,
        android.view.MotionEvent.AXIS_HAT_X, android.view.MotionEvent.AXIS_HAT_Y,
    )

    /** Buttons of the standard layout, one bit each in the INPUT message (bit i = key i). */
    val STANDARD_KEYS = HELD_KEYS
}
