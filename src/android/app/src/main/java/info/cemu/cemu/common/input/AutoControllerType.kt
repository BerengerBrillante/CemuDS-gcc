// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.input

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.InputDevice
import info.cemu.cemu.emulation.input.ControllerMotionHandler
import info.cemu.cemu.nativeinterface.NativeInput
import info.cemu.cemu.nativeinterface.NativeInput.EmulatedControllerType
import info.cemu.cemu.nativeinterface.NativeInput.WiimoteHold
import info.cemu.cemu.settings.input.controller.InputMapper
import java.io.File

/**
 * CemuDS-gcc: the type of a player's controller, from what the controller can do and not from its
 * brand: player 1 has the Wii U GamePad, a real Wii Remote is a Wii Remote (with the Nunchuk when it
 * is plugged in), anything else is a Pro Controller. Only for the players set to "Automatic": a type
 * chosen by hand is never changed.
 */
object AutoControllerType {
    private const val TAG = "AutoControllerType"
    private const val NINTENDO = 0x057e
    private const val REMOTE_NAME = "Nintendo Wii Remote"
    private const val NUNCHUK_NAME = "Nintendo Wii Remote Nunchuk"

    /** Some consoles announce their controllers again all the time: wait for the list to settle. */
    private const val SETTLE_MS = 1500L

    // One empty file per automatic player: the game and the settings are two processes.
    private var folder: File? = null

    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val holdUpdate = Runnable { updateHolds() }

    fun init(context: Context) {
        folder = File(context.applicationContext.filesDir, "auto_controller_type")
    }

    private fun flag(player: Int) = folder?.let { File(it, "$player") }

    fun isAuto(player: Int): Boolean = flag(player)?.exists() == true

    fun setAuto(player: Int, isAuto: Boolean) {
        val file = flag(player) ?: return
        try {
            if (isAuto) {
                file.parentFile?.mkdirs()
                file.createNewFile()
            } else file.delete()
        } catch (e: java.io.IOException) {
            Log.w(TAG, "player ${player + 1}: $e")
        }
    }

    private fun countDevices(name: String) = InputDevice.getDeviceIds().count { id ->
        InputDevice.getDevice(id)?.let { it.name == name && it.vendorId == NINTENDO } == true
    }

    fun isRemoteConnected() = countDevices(REMOTE_NAME) > 0

    fun typeFor(player: Int, isRealRemote: Boolean): Int = when {
        player == 0 -> EmulatedControllerType.VPAD
        isRealRemote -> EmulatedControllerType.WIIMOTE
        else -> EmulatedControllerType.PRO
    }

    /** The type to start with, before the controller has sent anything. */
    fun startType(player: Int, controllerName: String?): Int = typeFor(
        player,
        controllerName == REMOTE_NAME ||
            (NativeInput.getControllerType(player) == EmulatedControllerType.WIIMOTE && isRemoteConnected()),
    )

    /**
     * Is this controller a real Wii Remote? Through Gaming Control Center it looks like any other pad,
     * but it moves without ever turning: it has no gyro. Null: nothing sure yet.
     */
    fun isRealRemote(isRemoteConnected: Boolean, hasGyroMoved: Boolean, hasAccelMoved: Boolean, hasTiltedWithoutGyro: Boolean): Boolean? = when {
        hasTiltedWithoutGyro -> true
        hasGyroMoved -> false
        isRemoteConnected && hasAccelMoved -> true
        else -> null
    }

    /**
     * Cemu has room for only 7 controllers other than the GamePad, and players 2 to 8 fill it even without
     * any controller. The player who can give up their place to [player]: the last one with nothing connected.
     */
    fun placeToFree(player: Int, types: List<Int>, hasController: (Int) -> Boolean): Int? =
        types.indices.lastOrNull {
            it != player && types[it] != EmulatedControllerType.VPAD &&
                types[it] != EmulatedControllerType.DISABLED && !hasController(it)
        }

    /** Null: only some of the Wii Remotes have a Nunchuk, and nothing says which. */
    fun holdFor(remotes: Int, nunchuks: Int): Int? = when {
        nunchuks == 0 -> WiimoteHold.SIDEWAYS
        nunchuks >= remotes -> WiimoteHold.WITH_NUNCHUK
        else -> null
    }

    private fun currentHold() = holdFor(countDevices(REMOTE_NAME), countDevices(NUNCHUK_NAME))

    /** The automatic players who use this controller. */
    private fun playersOf(controllerName: String) = (0 until NativeInput.MAX_CONTROLLERS).filter { player ->
        isAuto(player) && !NativeInput.isControllerDisabled(player) &&
            NativeInput.getControllerMappings(player).values.any { it.startsWith("$controllerName: ") }
    }

    /** During a game: what the motion of this controller says it is. */
    fun onControllerKnown(descriptor: String, name: String, isRealRemote: Boolean) {
        handler.post {
            val changed = playersOf(name).filter { player ->
                val type = typeFor(player, isRealRemote)
                if (NativeInput.getControllerType(player) == type) return@filter false
                NativeInput.setControllerType(player, type)
                applyHold(player)
                InputMapper.mapAllInputs(descriptor, name, player)
                Log.i(TAG, "player ${player + 1} -> type $type")
                true
            }
            if (changed.isEmpty()) return@post
            GccVirtualPads.updateMotionPlayer()
            NativeInput.saveInputs()
            ControllerMotionHandler.onAssignmentsChanged()
        }
    }

    /** With or without the Nunchuk, for a player who has just become a Wii Remote. */
    fun applyHold(player: Int): Boolean {
        if (NativeInput.getControllerType(player) != EmulatedControllerType.WIIMOTE) return false
        val hold = currentHold() ?: return false
        if (NativeInput.getWiimoteHold(player) == hold) return false
        NativeInput.setWiimoteHold(player, hold)
        Log.i(TAG, "player ${player + 1} -> hold $hold")
        return true
    }

    /** A controller came or left: the Nunchuk may have been plugged in or out. */
    fun onControllersChanged() {
        handler.removeCallbacks(holdUpdate)
        handler.postDelayed(holdUpdate, SETTLE_MS)
    }

    private fun updateHolds() {
        // Without any remote, one that is only reconnecting keeps its Nunchuk.
        if (!isRemoteConnected()) return
        val changed = (0 until NativeInput.MAX_CONTROLLERS).filter { isAuto(it) && applyHold(it) }
        if (changed.isNotEmpty()) NativeInput.saveInputs()
    }
}
