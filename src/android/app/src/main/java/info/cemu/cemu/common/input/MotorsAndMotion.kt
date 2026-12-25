// SPDX-License-Identifier: MPL-2.0
// This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
// If a copy of the MPL was not distributed with this file, You can obtain one at
// https://mozilla.org/MPL/2.0/.

package info.cemu.cemu.common.input

import android.content.Context
import android.util.Log
import info.cemu.cemu.gccstream.GyroCentre
import info.cemu.cemu.nativeinterface.NativeInput
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * CemuDS-gcc: which motors and motion are used, the console's and the controller's. By default the
 * controller's own, and the console's for what the controller does not have. The user can switch each
 * of them on or off; a switch put back where it would be by itself is automatic again.
 */
object MotorsAndMotion {
    private const val TAG = "MotorsAndMotion"
    private const val CONSOLE = "console"

    // One small file per choice: the game and the settings are two processes.
    private var folder: File? = null
    private val sensitivities = ConcurrentHashMap<String, Int>()

    fun init(context: Context) {
        folder = File(context.applicationContext.filesDir, "motors_and_motion")
    }

    private fun file(name: String) = folder?.let { File(it, name.replace(Regex("[^A-Za-z0-9_-]"), "_")) }

    private fun read(name: String): String? =
        runCatching { file(name)?.takeIf { it.exists() }?.readText() }.getOrNull()

    private fun write(name: String, text: String?) {
        val file = file(name) ?: return
        runCatching {
            if (text == null) file.delete()
            else {
                file.parentFile?.mkdirs()
                file.writeText(text)
            }
        }.onFailure { Log.w(TAG, "$name: $it") }
    }

    /** Whether the console is used when the user chose nothing: for whatever the controller lacks. */
    fun isConsoleAutomatic(isControllerOn: Boolean, hasMotion: Boolean, hasRumble: Boolean) =
        !(isControllerOn && hasMotion && hasRumble)

    /** What to keep of the user's [isOn], next to what would happen by itself. */
    internal fun choiceToKeep(isOn: Boolean, automatic: Boolean): Boolean? = isOn.takeIf { it != automatic }

    /** The user's choice for the console, null when automatic. */
    fun consoleChoice(): Boolean? = when (read(CONSOLE)) {
        "on" -> true
        "off" -> false
        else -> null
    }

    fun setConsole(isOn: Boolean, automatic: Boolean) {
        write(CONSOLE, choiceToKeep(isOn, automatic)?.let { if (it) "on" else "off" })
        applyConsole()
    }

    fun applyConsole() = NativeInput.setConsoleUse(
        when (consoleChoice()) {
            null -> 0
            true -> 1
            false -> 2
        }
    )

    private fun offKey(player: Int, descriptor: String) = "off_${player}_$descriptor"

    fun isControllerOff(player: Int, descriptor: String) = read(offKey(player, descriptor)) != null

    /** Off keeps the strength of the vibration for when it is switched on again. */
    fun setController(player: Int, descriptor: String, name: String, isOn: Boolean) {
        val settings = NativeInput.getControllerSettings(player, descriptor, name) ?: NativeInput.ControllerSettings()
        val key = offKey(player, descriptor)
        if (isOn) {
            val rumble = read(key)?.toFloatOrNull() ?: settings.rumble
            write(key, null)
            NativeInput.setControllerSettings(player, descriptor, name, settings.copy(rumble = rumble, motion = true))
        } else {
            if (read(key) == null) write(key, settings.rumble.toString())
            NativeInput.setControllerSettings(player, descriptor, name, settings.copy(rumble = 0f, motion = false))
        }
    }

    /** The player's controller was set up again: what the user switched off stays off. */
    fun reapply(player: Int, descriptor: String, name: String) {
        if (isControllerOff(player, descriptor)) setController(player, descriptor, name, false)
    }

    /** The strength kept while the controller is off. */
    fun keptRumble(player: Int, descriptor: String): Float? = read(offKey(player, descriptor))?.toFloatOrNull()

    fun sensitivity(descriptor: String): Int = sensitivities.getOrPut(descriptor) {
        (read("sensitivity_$descriptor")?.toIntOrNull() ?: GyroCentre.DEFAULT_SENSITIVITY)
            .coerceIn(GyroCentre.MIN_SENSITIVITY, GyroCentre.MAX_SENSITIVITY)
    }

    fun setSensitivity(descriptor: String, percent: Int) {
        sensitivities[descriptor] = percent
        write("sensitivity_$descriptor", percent.toString())
    }
}
