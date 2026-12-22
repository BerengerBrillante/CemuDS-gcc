// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import info.cemu.cemu.common.android.inputdevice.listGameControllers
import info.cemu.cemu.common.android.inputdevice.toControllerInfo
import info.cemu.cemu.nativeinterface.NativeInput
import info.cemu.cemu.nativeinterface.NativeInput.VPADButton

/**
 * On the console that runs the game (GamePad position = Stream out): the device that receives the
 * stream is the Wii U GamePad.
 *
 * Its buttons go straight into the emulated GamePad, the way the on-screen buttons do, so the
 * user's own controllers and mappings are never changed:
 * - if one of the first two players is already a Wii U GamePad, the device shares it (the
 *   console's controller and the device both drive it);
 * - otherwise the first free GamePad slot becomes a Wii U GamePad while the device is connected,
 *   and goes back to "disabled" when it leaves.
 *
 * The device sends a standard layout (see GamePadReceiver): Android key codes and axes.
 */
object StreamPads {
    private const val TAG = "StreamPads"

    /** Emulated controller the device drives, or -1. */
    @Volatile private var slot = -1
    /** Whether [slot] was free and set to GamePad for the device (to undo when it leaves). */
    private var slotCreated = false
    private var connectedCount = 0

    /**
     * While a device is connected it is the "device" controller (motion and vibration): the
     * console's own sensors and motor are left out, the device's are used (see
     * DeviceMotionHandler and DeviceControllerCallbacks).
     */
    @Volatile private var loggedMotion = false

    @Volatile
    var isDeviceRemote = false
        private set
    private var previousDeviceIndex = -1

    /** Where the game's vibration goes while [isDeviceRemote] (set by the emulation screen). */
    @Volatile
    var rumbleSink: ((milliseconds: Int, amplitude: Int) -> Unit)? = null

    /** Whether the console's own sensors were on (to put back when the device leaves). */
    @Volatile
    var isLocalMotionActive = false

    /** The controllers to give Cemu (the stream needs none of its own). */
    fun allControllerInfos(): Array<NativeInput.ControllerInfo> =
        listGameControllers().map { it.toControllerInfo() }.toTypedArray()

    private fun pickSlot(): Int {
        for (i in 0 until NativeInput.MAX_VPAD_CONTROLLERS) {
            if (!NativeInput.isControllerDisabled(i) &&
                NativeInput.getControllerType(i) == NativeInput.EmulatedControllerType.VPAD
            ) return i
        }
        for (i in 0 until NativeInput.MAX_VPAD_CONTROLLERS) {
            if (NativeInput.isControllerDisabled(i)) {
                NativeInput.setControllerType(i, NativeInput.EmulatedControllerType.VPAD)
                slotCreated = true
                return i
            }
        }
        return -1
    }

    @Suppress("UNUSED_PARAMETER")
    fun connect(player: Int) {
        connectedCount++
        if (slot < 0) slot = pickSlot()
        // A GamePad plugged in by streaming: its sound on, at 50 %, unless the user already set it.
        if (!info.cemu.cemu.nativeinterface.NativeSettings.getAudioDeviceEnabled(false)) {
            info.cemu.cemu.nativeinterface.NativeSettings.setAudioDeviceEnabled(true, false)
            info.cemu.cemu.nativeinterface.NativeSettings.setAudioDeviceVolume(50, false)
        }
        if (slot >= 0 && !isDeviceRemote) {
            previousDeviceIndex = NativeInput.getDeviceControllerIndex()
            NativeInput.setDeviceControllerIndex(slot)
            NativeInput.setDeviceMotionEnabled(true)
            NativeInput.setDeviceMotionRemote(true)
            isDeviceRemote = true
            loggedMotion = false
        }
        Log.i(TAG, "stream device -> controller ${slot + 1} (shared: ${!slotCreated})")
    }

    @Suppress("UNUSED_PARAMETER")
    fun disconnect(player: Int) {
        releaseAll()
        connectedCount = (connectedCount - 1).coerceAtLeast(0)
        if (connectedCount > 0) return
        if (isDeviceRemote) {
            isDeviceRemote = false
            NativeInput.setDeviceMotionRemote(false)
            if (previousDeviceIndex >= 0) NativeInput.setDeviceControllerIndex(previousDeviceIndex)
            NativeInput.setDeviceMotionEnabled(isLocalMotionActive)
        }
        if (slotCreated && slot >= 0) {
            NativeInput.setControllerType(slot, NativeInput.EmulatedControllerType.DISABLED)
        }
        slot = -1
        slotCreated = false
    }

    private fun releaseAll() {
        val s = slot
        if (s < 0) return
        KEY_TO_BUTTON.values.forEach { NativeInput.onOverlayButton(s, it, false) }
        listOf(
            VPADButton.ZL, VPADButton.ZR,
            VPADButton.UP, VPADButton.DOWN, VPADButton.LEFT, VPADButton.RIGHT,
        ).forEach { NativeInput.onOverlayButton(s, it, false) }
        STICK_IDS.forEach { NativeInput.onOverlayAxis(s, it, 0f) }
    }

    /** Motion of the device, stamped with this console's clock (the one Cemu expects). */
    fun onMotion(v: FloatArray) {
        if (!isDeviceRemote) return
        if (!loggedMotion) {
            loggedMotion = true
            Log.i(TAG, "device motion received (controller ${slot + 1})")
        }
        val m = v.copyOf()
        GyroCentre.apply(m)
        NativeInput.onDeviceMotion(android.os.SystemClock.elapsedRealtimeNanos(), m[0], m[1], m[2], m[3], m[4], m[5])
    }

    /** True when the vibration went to the device (then the console's motor stays still). */
    fun vibrate(milliseconds: Int, amplitude: Int): Boolean {
        if (!isDeviceRemote) return false
        val sink = rumbleSink ?: return false
        sink(milliseconds, amplitude)
        return true
    }

    @Suppress("UNUSED_PARAMETER")
    /** CemuDS-gcc: the Home button from the device's menu. */
    fun onHome(isPressed: Boolean) {
        val s = slot
        if (s < 0) return
        info.cemu.cemu.emulation.input.HomeButton.set(s, isPressed)
    }

    fun onKey(player: Int, keyCode: Int, isPressed: Boolean) {
        val s = slot
        if (s < 0) return
        val button = KEY_TO_BUTTON[keyCode] ?: return
        NativeInput.onOverlayButton(s, button, isPressed)
    }

    @Suppress("UNUSED_PARAMETER")
    fun onAxis(player: Int, axis: Int, value: Float) {
        val s = slot
        if (s < 0) return
        fun split(negative: Int, positive: Int) {
            NativeInput.onOverlayAxis(s, negative, (-value).coerceIn(0f, 1f))
            NativeInput.onOverlayAxis(s, positive, value.coerceIn(0f, 1f))
        }
        fun buttons(negative: Int, positive: Int) {
            NativeInput.onOverlayButton(s, negative, value < -0.5f)
            NativeInput.onOverlayButton(s, positive, value > 0.5f)
        }
        when (axis) {
            MotionEvent.AXIS_X -> split(VPADButton.STICKL_LEFT, VPADButton.STICKL_RIGHT)
            MotionEvent.AXIS_Y -> split(VPADButton.STICKL_UP, VPADButton.STICKL_DOWN)
            MotionEvent.AXIS_Z -> split(VPADButton.STICKR_LEFT, VPADButton.STICKR_RIGHT)
            MotionEvent.AXIS_RZ -> split(VPADButton.STICKR_UP, VPADButton.STICKR_DOWN)
            MotionEvent.AXIS_LTRIGGER -> NativeInput.onOverlayButton(s, VPADButton.ZL, value > 0.5f)
            MotionEvent.AXIS_RTRIGGER -> NativeInput.onOverlayButton(s, VPADButton.ZR, value > 0.5f)
            MotionEvent.AXIS_HAT_X -> buttons(VPADButton.LEFT, VPADButton.RIGHT)
            MotionEvent.AXIS_HAT_Y -> buttons(VPADButton.UP, VPADButton.DOWN)
        }
    }

    private val KEY_TO_BUTTON = mapOf(
        KeyEvent.KEYCODE_BUTTON_A to VPADButton.A,
        KeyEvent.KEYCODE_BUTTON_B to VPADButton.B,
        KeyEvent.KEYCODE_BUTTON_X to VPADButton.X,
        KeyEvent.KEYCODE_BUTTON_Y to VPADButton.Y,
        KeyEvent.KEYCODE_BUTTON_L1 to VPADButton.L,
        KeyEvent.KEYCODE_BUTTON_R1 to VPADButton.R,
        KeyEvent.KEYCODE_BUTTON_START to VPADButton.PLUS,
        KeyEvent.KEYCODE_BUTTON_SELECT to VPADButton.MINUS,
        KeyEvent.KEYCODE_BUTTON_THUMBL to VPADButton.STICKL,
        KeyEvent.KEYCODE_BUTTON_THUMBR to VPADButton.STICKR,
    )

    private val STICK_IDS = intArrayOf(
        VPADButton.STICKL_UP, VPADButton.STICKL_DOWN, VPADButton.STICKL_LEFT, VPADButton.STICKL_RIGHT,
        VPADButton.STICKR_UP, VPADButton.STICKR_DOWN, VPADButton.STICKR_LEFT, VPADButton.STICKR_RIGHT,
    )

    /** Buttons of the standard layout, one bit each in the INPUT message (bit i = key i). */
    val STANDARD_KEYS = KEY_TO_BUTTON.keys.toIntArray()

    /** Axes of the standard layout, in the order of the INPUT message. */
    val STANDARD_AXES = intArrayOf(
        MotionEvent.AXIS_X, MotionEvent.AXIS_Y,
        MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ,
        MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER,
        MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y,
    )
}
