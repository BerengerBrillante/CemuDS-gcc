// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import info.cemu.cemu.common.android.inputdevice.listGameControllers
import info.cemu.cemu.common.android.inputdevice.toControllerInfo
import info.cemu.cemu.nativeinterface.NativeInput
import info.cemu.cemu.nativeinterface.NativeInput.ClassicButton
import info.cemu.cemu.nativeinterface.NativeInput.ProButton
import info.cemu.cemu.nativeinterface.NativeInput.VPADButton
import info.cemu.cemu.nativeinterface.NativeInput.WiimoteButton
import java.util.concurrent.atomic.AtomicReferenceArray

/**
 * On the console that runs the game (GamePad position = Stream out): the devices that receive the
 * stream are the players' controllers.
 *
 * Their buttons go straight into the emulated controllers, the way the on-screen buttons do, so the
 * user's own controllers and mappings are never changed:
 * - the first player's device is the Wii U GamePad. If one of the first two controllers already is
 *   one, the device shares it (the console's controller and the device both drive it); otherwise
 *   the first free one becomes a Wii U GamePad, and goes back to "disabled" afterwards;
 * - the device of player n drives controller n. The games only know one GamePad: a second one, or
 *   a disabled controller, is lent as a Pro Controller while the device is there.
 *
 * The device sends a standard layout (see GamePadReceiver): Android key codes and axes.
 */
object StreamPads {
    private const val TAG = "StreamPads"

    /** A device that lost its Wi-Fi finds its controller again: the game sees no change. */
    private const val RELEASE_DELAY_MS = 30_000L

    /** Strength of the vibration of the players who have no setting for it: half, as by default. */
    private const val PLAYER_RUMBLE = 128

    private const val PLAYERS = GamePadStreamServer.MAX_PLAYERS

    /** What a device drives: an emulated controller and the ids of its buttons. */
    private class Seat(val controller: Int, val layout: Layout, val isLent: Boolean)

    private val seats = AtomicReferenceArray<Seat?>(PLAYERS)

    // The rest is used by the main thread only.
    private val connected = HashSet<Int>()
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val releases = HashMap<Int, Runnable>()

    /** Emulated controller that is the Wii U GamePad, or -1. */
    private var gamePad = -1
    /** Whether [gamePad] was free and set to GamePad for the devices (to undo when they leave). */
    private var gamePadCreated = false

    /**
     * While the first player's device is connected it is the "device" controller (motion and vibration): the
     * console's own sensors and motor are left out, the device's are used (see
     * DeviceMotionHandler and DeviceControllerCallbacks).
     */
    @Volatile private var loggedMotion = false

    @Volatile
    var isDeviceRemote = false
        private set
    private var previousDeviceIndex = -1

    /** Where the players' vibration goes (set by the emulation screen while it streams). */
    @Volatile
    var rumbleSink: ((player: Int, milliseconds: Int, amplitude: Int) -> Unit)? = null

    /** Whether the console's own sensors were on (to put back when the device leaves). */
    @Volatile
    var isLocalMotionActive = false

    /** The controllers to give Cemu (the stream needs none of its own). */
    fun allControllerInfos(): Array<NativeInput.ControllerInfo> =
        listGameControllers().map { it.toControllerInfo() }.toTypedArray()

    private fun pickGamePad(): Int {
        for (i in 0 until NativeInput.MAX_VPAD_CONTROLLERS) {
            if (!NativeInput.isControllerDisabled(i) &&
                NativeInput.getControllerType(i) == NativeInput.EmulatedControllerType.VPAD
            ) return i
        }
        for (i in 0 until NativeInput.MAX_VPAD_CONTROLLERS) {
            if (NativeInput.isControllerDisabled(i)) {
                NativeInput.setControllerType(i, NativeInput.EmulatedControllerType.VPAD)
                gamePadCreated = true
                return i
            }
        }
        return -1
    }

    private fun openSeat(player: Int): Seat? {
        if (gamePad < 0) gamePad = pickGamePad()
        if (gamePad < 0 && player == 0) return null
        val controller = PlayerSeats.controllerFor(player, gamePad)
        var type = NativeInput.getControllerType(controller)
        val isLent = player != 0 &&
            (type == NativeInput.EmulatedControllerType.DISABLED || type == NativeInput.EmulatedControllerType.VPAD)
        if (isLent) {
            NativeInput.setPlayerLent(controller, true)
            type = NativeInput.EmulatedControllerType.PRO
        }
        return Seat(controller, Layout.of(type), isLent)
    }

    fun connect(player: Int) {
        connected.add(player)
        releases.remove(player)?.let(handler::removeCallbacks)
        val seat = seats.get(player) ?: openSeat(player)?.also { seats.set(player, it) }
        // A GamePad plugged in by streaming: its sound on, at 50 %, unless the user already set it.
        if (!info.cemu.cemu.nativeinterface.NativeSettings.getAudioDeviceEnabled(false)) {
            info.cemu.cemu.nativeinterface.NativeSettings.setAudioDeviceEnabled(true, false)
            info.cemu.cemu.nativeinterface.NativeSettings.setAudioDeviceVolume(50, false)
        }
        if (player == 0 && seat != null && !isDeviceRemote) {
            previousDeviceIndex = NativeInput.getDeviceControllerIndex()
            NativeInput.setDeviceControllerIndex(seat.controller)
            NativeInput.setDeviceMotionEnabled(true)
            NativeInput.setDeviceMotionRemote(true)
            // The device sends its own just after.
            GyroCentre.setSensitivity(GyroCentre.Source.STREAM, GyroCentre.DEFAULT_SENSITIVITY)
            isDeviceRemote = true
            loggedMotion = false
        }
        Log.i(TAG, "stream device of player ${player + 1} -> controller ${(seat?.controller ?: -1) + 1} (lent: ${seat?.isLent})")
    }

    fun disconnect(player: Int) {
        seats.get(player)?.let(::releaseAll)
        connected.remove(player)
        if (player == 0 && isDeviceRemote) {
            isDeviceRemote = false
            NativeInput.setDeviceMotionRemote(false)
            if (previousDeviceIndex >= 0) NativeInput.setDeviceControllerIndex(previousDeviceIndex)
            NativeInput.setDeviceMotionEnabled(isLocalMotionActive)
        }
        // The stream is over: at once.
        if (rumbleSink == null) {
            closeSeat(player)
        } else {
            releases.remove(player)?.let(handler::removeCallbacks)
            releases[player] = Runnable { closeSeat(player) }.also { handler.postDelayed(it, RELEASE_DELAY_MS) }
        }
    }

    private fun closeSeat(player: Int) {
        releases.remove(player)?.let(handler::removeCallbacks)
        val seat = seats.getAndSet(player, null)
        if (seat?.isLent == true) NativeInput.setPlayerLent(seat.controller, false)
        if (connected.isNotEmpty() || (0 until PLAYERS).any { seats.get(it) != null }) return
        if (gamePadCreated && gamePad >= 0) {
            NativeInput.setControllerType(gamePad, NativeInput.EmulatedControllerType.DISABLED)
        }
        gamePad = -1
        gamePadCreated = false
    }

    private fun releaseAll(seat: Seat) {
        seat.layout.buttons.forEach { NativeInput.onOverlayButton(seat.controller, it, false) }
        seat.layout.axes.forEach { NativeInput.onOverlayAxis(seat.controller, it, 0f) }
    }

    /** Motion of the device, stamped with this console's clock (the one Cemu expects). */
    fun onMotion(player: Int, v: FloatArray) {
        // Cemu has one motion, the GamePad's: that of the first player.
        if (player != 0 || !isDeviceRemote) return
        if (!loggedMotion) {
            loggedMotion = true
            Log.i(TAG, "device motion received (controller ${gamePad + 1})")
        }
        val m = v.copyOf()
        GyroCentre.apply(GyroCentre.Source.STREAM, m, NativeInput::usesWheelMotion)
        NativeInput.onDeviceMotion(android.os.SystemClock.elapsedRealtimeNanos(), m[0], m[1], m[2], m[3], m[4], m[5])
    }

    /** True when the vibration went to the device (then the console's motor stays still). */
    fun vibrate(milliseconds: Int, amplitude: Int): Boolean {
        if (!isDeviceRemote) return false
        val sink = rumbleSink ?: return false
        sink(0, milliseconds, amplitude)
        return true
    }

    /** The game makes this emulated controller vibrate. The first player's goes through [vibrate]. */
    fun onPlayerRumble(controller: Int, isOn: Boolean) {
        val sink = rumbleSink ?: return
        for (player in 1 until PLAYERS) {
            if (seats.get(player)?.controller == controller) sink(player, if (isOn) 5000 else 0, if (isOn) PLAYER_RUMBLE else 0)
        }
    }

    /** CemuDS-gcc: the Home button from the device's menu. */
    fun onHome(player: Int, isPressed: Boolean) {
        val seat = seats.get(player) ?: return
        info.cemu.cemu.emulation.input.HomeButton.set(seat.controller, isPressed)
    }

    fun onKey(player: Int, keyCode: Int, isPressed: Boolean) {
        val seat = seats.get(player) ?: return
        val button = seat.layout.keys[keyCode] ?: return
        NativeInput.onOverlayButton(seat.controller, button, isPressed)
    }

    fun onAxis(player: Int, axis: Int, value: Float) {
        val seat = seats.get(player) ?: return
        val layout = seat.layout
        fun split(ids: Pair<Int, Int>?) {
            if (ids == null) return
            NativeInput.onOverlayAxis(seat.controller, ids.first, (-value).coerceIn(0f, 1f))
            NativeInput.onOverlayAxis(seat.controller, ids.second, value.coerceIn(0f, 1f))
        }
        fun buttons(ids: Pair<Int, Int>) {
            NativeInput.onOverlayButton(seat.controller, ids.first, value < -0.5f)
            NativeInput.onOverlayButton(seat.controller, ids.second, value > 0.5f)
        }
        when (axis) {
            MotionEvent.AXIS_X -> split(layout.leftX)
            MotionEvent.AXIS_Y -> split(layout.leftY)
            MotionEvent.AXIS_Z -> split(layout.rightX)
            MotionEvent.AXIS_RZ -> split(layout.rightY)
            MotionEvent.AXIS_LTRIGGER -> layout.zl?.let { NativeInput.onOverlayButton(seat.controller, it, value > 0.5f) }
            MotionEvent.AXIS_RTRIGGER -> layout.zr?.let { NativeInput.onOverlayButton(seat.controller, it, value > 0.5f) }
            MotionEvent.AXIS_HAT_X -> buttons(layout.padX)
            MotionEvent.AXIS_HAT_Y -> buttons(layout.padY)
        }
    }

    /** The ids Cemu gives to the buttons of one type of controller; pairs are left/right or up/down. */
    private class Layout(
        val keys: Map<Int, Int>,
        val zl: Int?,
        val zr: Int?,
        val padX: Pair<Int, Int>,
        val padY: Pair<Int, Int>,
        val leftX: Pair<Int, Int>,
        val leftY: Pair<Int, Int>,
        val rightX: Pair<Int, Int>?,
        val rightY: Pair<Int, Int>?,
    ) {
        val buttons = keys.values + listOfNotNull(zl, zr) + padX.toList() + padY.toList()
        val axes = listOfNotNull(leftX, leftY, rightX, rightY).flatMap { it.toList() }

        companion object {
            fun of(type: Int): Layout = when (type) {
                NativeInput.EmulatedControllerType.PRO -> PRO
                NativeInput.EmulatedControllerType.CLASSIC -> CLASSIC
                NativeInput.EmulatedControllerType.WIIMOTE -> WIIMOTE
                else -> GAMEPAD
            }

            private val GAMEPAD = Layout(
                mapOf(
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
                ),
                zl = VPADButton.ZL, zr = VPADButton.ZR,
                padX = VPADButton.LEFT to VPADButton.RIGHT, padY = VPADButton.UP to VPADButton.DOWN,
                leftX = VPADButton.STICKL_LEFT to VPADButton.STICKL_RIGHT,
                leftY = VPADButton.STICKL_UP to VPADButton.STICKL_DOWN,
                rightX = VPADButton.STICKR_LEFT to VPADButton.STICKR_RIGHT,
                rightY = VPADButton.STICKR_UP to VPADButton.STICKR_DOWN,
            )

            private val PRO = Layout(
                mapOf(
                    KeyEvent.KEYCODE_BUTTON_A to ProButton.A,
                    KeyEvent.KEYCODE_BUTTON_B to ProButton.B,
                    KeyEvent.KEYCODE_BUTTON_X to ProButton.X,
                    KeyEvent.KEYCODE_BUTTON_Y to ProButton.Y,
                    KeyEvent.KEYCODE_BUTTON_L1 to ProButton.L,
                    KeyEvent.KEYCODE_BUTTON_R1 to ProButton.R,
                    KeyEvent.KEYCODE_BUTTON_START to ProButton.PLUS,
                    KeyEvent.KEYCODE_BUTTON_SELECT to ProButton.MINUS,
                    KeyEvent.KEYCODE_BUTTON_THUMBL to ProButton.STICKL,
                    KeyEvent.KEYCODE_BUTTON_THUMBR to ProButton.STICKR,
                ),
                zl = ProButton.ZL, zr = ProButton.ZR,
                padX = ProButton.LEFT to ProButton.RIGHT, padY = ProButton.UP to ProButton.DOWN,
                leftX = ProButton.STICKL_LEFT to ProButton.STICKL_RIGHT,
                leftY = ProButton.STICKL_UP to ProButton.STICKL_DOWN,
                rightX = ProButton.STICKR_LEFT to ProButton.STICKR_RIGHT,
                rightY = ProButton.STICKR_UP to ProButton.STICKR_DOWN,
            )

            private val CLASSIC = Layout(
                mapOf(
                    KeyEvent.KEYCODE_BUTTON_A to ClassicButton.A,
                    KeyEvent.KEYCODE_BUTTON_B to ClassicButton.B,
                    KeyEvent.KEYCODE_BUTTON_X to ClassicButton.X,
                    KeyEvent.KEYCODE_BUTTON_Y to ClassicButton.Y,
                    KeyEvent.KEYCODE_BUTTON_L1 to ClassicButton.L,
                    KeyEvent.KEYCODE_BUTTON_R1 to ClassicButton.R,
                    KeyEvent.KEYCODE_BUTTON_START to ClassicButton.PLUS,
                    KeyEvent.KEYCODE_BUTTON_SELECT to ClassicButton.MINUS,
                ),
                zl = ClassicButton.ZL, zr = ClassicButton.ZR,
                padX = ClassicButton.LEFT to ClassicButton.RIGHT, padY = ClassicButton.UP to ClassicButton.DOWN,
                leftX = ClassicButton.STICKL_LEFT to ClassicButton.STICKL_RIGHT,
                leftY = ClassicButton.STICKL_UP to ClassicButton.STICKL_DOWN,
                rightX = ClassicButton.STICKR_LEFT to ClassicButton.STICKR_RIGHT,
                rightY = ClassicButton.STICKR_UP to ClassicButton.STICKR_DOWN,
            )

            /** X and Y are 1 and 2; the left triggers are the Nunchuk's C and Z. */
            private val WIIMOTE = Layout(
                mapOf(
                    KeyEvent.KEYCODE_BUTTON_A to WiimoteButton.A,
                    KeyEvent.KEYCODE_BUTTON_B to WiimoteButton.B,
                    KeyEvent.KEYCODE_BUTTON_X to WiimoteButton.ONE,
                    KeyEvent.KEYCODE_BUTTON_Y to WiimoteButton.TWO,
                    KeyEvent.KEYCODE_BUTTON_L1 to WiimoteButton.NUNCHUCK_C,
                    KeyEvent.KEYCODE_BUTTON_START to WiimoteButton.PLUS,
                    KeyEvent.KEYCODE_BUTTON_SELECT to WiimoteButton.MINUS,
                ),
                zl = WiimoteButton.NUNCHUCK_Z, zr = null,
                padX = WiimoteButton.LEFT to WiimoteButton.RIGHT, padY = WiimoteButton.UP to WiimoteButton.DOWN,
                leftX = WiimoteButton.NUNCHUCK_LEFT to WiimoteButton.NUNCHUCK_RIGHT,
                leftY = WiimoteButton.NUNCHUCK_UP to WiimoteButton.NUNCHUCK_DOWN,
                rightX = null, rightY = null,
            )
        }
    }

    /** Buttons of the standard layout, one bit each in the INPUT message (bit i = key i). */
    val STANDARD_KEYS = intArrayOf(
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
        KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
        KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
        KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT,
        KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
    )

    /** Axes of the standard layout, in the order of the INPUT message. */
    val STANDARD_AXES = intArrayOf(
        MotionEvent.AXIS_X, MotionEvent.AXIS_Y,
        MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ,
        MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER,
        MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y,
    )
}
