// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.input

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import android.view.InputDevice
import info.cemu.cemu.common.android.inputdevice.listGameControllers
import info.cemu.cemu.emulation.input.Rumble
import info.cemu.cemu.nativeinterface.NativeInput
import info.cemu.cemu.settings.input.controller.InputMapper

/**
 * Controllers created by Gaming Control Center are called "Virtual-P1" to "Virtual-P8": the
 * number is the player they belong to. Android can give the same pad a new descriptor after a
 * reconnection, and Cemu saves its mappings by descriptor, so a mapping made for "Virtual-P2"
 * was lost every time Gaming Control Center recreated the pad. Their name is reliable.
 *
 * When enabled (default):
 *  - "Virtual-Pn" is known to Cemu under a fixed id ([stableDescriptor]), so its mappings,
 *    motion and vibration settings survive reconnections;
 *  - player n gets "Virtual-Pn" with the default mapping, only if player n has no mapping at
 *    all ([bindPlayers]): a mapping made by the user is never changed.
 *  - copies of these pads published by some handheld firmwares (AYN, Retroid) are ignored.
 */
object GccVirtualPads {
    private const val TAG = "GccVirtualPads"
    private const val PREFS = "gcc_virtual_pads"
    private const val KEY_ENABLED = "auto_assign"
    private const val KEY_DEFAULTS_DONE = "default_types_done"
    private const val STABLE_PREFIX = "gcc-virtual-p"

    /**
     * A pad with motion has three nodes ("Virtual-P1", "Virtual-P1 Touchpad" and "Virtual-P1
     * Motion Sensors") that Android merges into one device, named after the node it saw first:
     * the pad itself can be called "Virtual-P1 Touchpad". The number is what counts.
     */
    private val NAME = Regex("^Virtual-P([1-8])(?: .*)?$")

    private var prefs: SharedPreferences? = null

    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /**
     * Once, when Gaming Control Center is on this console: every player gets the type that suits their
     * controller, see [AutoControllerType], so the Virtual-P pads have somewhere to go. Only players
     * that are still disabled change. The console's own vibration starts at 50 % if it was off.
     */
    fun applyDefaults() {
        val context = appContext ?: return
        val prefs = prefs ?: return
        if (prefs.getBoolean(KEY_DEFAULTS_DONE, false)) return
        if (!isEnabled() || !info.cemu.cemu.common.customdrivers.GccDrivers.isAvailable(context)) return
        for (player in 0 until NativeInput.MAX_CONTROLLERS) {
            if (!NativeInput.isControllerDisabled(player)) continue
            NativeInput.setControllerType(player, AutoControllerType.startType(player, null))
            AutoControllerType.setAuto(player, true)
        }
        if (NativeInput.getDeviceRumble() <= 0f) NativeInput.setDeviceRumble(0.5f)
        NativeInput.saveInputs()
        prefs.edit().putBoolean(KEY_DEFAULTS_DONE, true).apply()
        Log.i(TAG, "default player types set for Gaming Control Center")
    }

    fun isEnabled(): Boolean = prefs?.getBoolean(KEY_ENABLED, true) ?: true

    fun setEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_ENABLED, enabled)?.apply()
    }

    /** Player index (0-7) a controller name belongs to, or null if it is not a GCC pad. */
    fun playerOf(name: String?): Int? =
        NAME.matchEntire(name ?: "")?.groupValues?.get(1)?.toInt()?.minus(1)

    /** The name to show and save: "Virtual-Pn" for GCC pads, without what Android may add to it. */
    fun nameOf(device: InputDevice): String =
        padNumber(device)?.let { "Virtual-P${it + 1}" } ?: device.name

    /** The id Cemu knows this controller by: fixed for GCC pads, the descriptor otherwise. */
    fun stableDescriptor(device: InputDevice): String {
        if (!isEnabled()) return device.descriptor
        val player = padNumber(device) ?: return device.descriptor
        return "$STABLE_PREFIX${player + 1}"
    }

    private fun padNumber(device: InputDevice): Int? =
        playerOf(device.name) ?: if (device.id == standInId) 0 else null

    /** The device that plays as "Virtual-P1" while Gaming Control Center is stopped, see [updateStandIn]. */
    @Volatile
    private var standInId: Int? = null

    /** What [standIn] needs to know about a controller. */
    internal data class Pad(val id: Int, val name: String, val isBuiltIn: Boolean)

    /**
     * Gaming Control Center turns the console's own buttons into "Virtual-P1", and player 1's mapping is
     * made for that pad: with Gaming Control Center stopped, player 1 had no button left. The console's
     * own controller then takes the place of "Virtual-P1", unless a player has a mapping made for it.
     * [mappings]: the mapped buttons of each player, as "controller: button".
     */
    internal fun standIn(pads: List<Pad>, mappings: List<Collection<String>>): Int? {
        if (pads.any { playerOf(it.name) != null }) return null
        if (mappings.firstOrNull()?.any { it.startsWith("Virtual-P1: ") } != true) return null
        val builtIn = pads.firstOrNull { it.isBuiltIn } ?: return null
        if (mappings.any { player -> player.any { it.startsWith("${builtIn.name}: ") } }) return null
        return builtIn.id
    }

    /** During a game only, at each change of controllers. The saved mappings never change. */
    fun updateStandIn(controllers: List<InputDevice>) {
        val id = if (!isEnabled()) null else standIn(
            controllers.map { Pad(it.id, it.name ?: "", isBuiltIn(it)) },
            (0 until NativeInput.MAX_CONTROLLERS).map { NativeInput.getControllerMappings(it).values },
        )
        if (id == standInId) return
        standInId = id
        Log.i(TAG, if (id != null) "no Gaming Control Center pad: the console's controller plays as Virtual-P1" else "Virtual-P1 is back")
    }

    /**
     * Gaming Control Center's own helper devices ("GCC-Hotkeys", "GCC-P1-Keys"...): keyboards with
     * arrow keys, which Android reports like a d-pad. They are not controllers.
     */
    private fun isHelper(device: InputDevice): Boolean = device.name?.startsWith("GCC-") == true

    /** A device to leave out of the controllers: a GCC helper, or a firmware's copy of a GCC pad. */
    fun isIgnored(device: InputDevice): Boolean = isHelper(device) || isFirmwareCopy(device)

    /** Handheld makers whose firmware is known to republish virtual pads: AYN, Retroid. */
    private val HANDHELD_VENDOR_IDS = setOf(0x2020, 0x2022)

    /**
     * A copy of a "Virtual-Pn" pad that a handheld's firmware publishes: same name, the
     * handheld's own vendor id. It is one only if a gamepad with the same name and another
     * vendor is there too (the firmware also gives its vendor id to the first USB device, which
     * can be the real pad). Never the pad to use.
     */
    fun isFirmwareCopy(device: InputDevice): Boolean {
        val player = playerOf(device.name) ?: return false
        val vendor = device.vendorId
        if (vendor == 0 || !isHandheldVendor(vendor)) return false
        return otherDevices(device).any {
            it.vendorId != vendor && isGamepad(it) && playerOf(it.name) == player
        }
    }

    private fun isHandheldVendor(vendor: Int): Boolean =
        vendor in HANDHELD_VENDOR_IDS || otherDevices(null).any {
            !it.isExternal && !it.isVirtual && it.vendorId == vendor &&
                playerOf(it.name) == null && isGamepad(it)
        }

    private fun otherDevices(device: InputDevice?): List<InputDevice> =
        InputDevice.getDeviceIds()
            .filter { it != device?.id }
            .mapNotNull { InputDevice.getDevice(it) }

    /** The console's own buttons, as its firmware gives them. */
    fun isBuiltIn(device: InputDevice) = !device.isExternal && playerOf(device.name) == null && isGamepad(device)

    private fun isGamepad(device: InputDevice) =
        device.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD

    /**
     * Gives player n the pad "Virtual-Pn" with the default mapping, when player n has no
     * mapping at all. A disabled player first gets a type, see [AutoControllerType]. Players that already have a mapping are left alone.
     */
    /** Once per player and pad: vibration at 50 % and motion on, when the saved profile had them off. */
    private fun ensureRumble(player: Int, device: InputDevice) {
        val prefs = prefs ?: return
        val descriptor = stableDescriptor(device)
        val key = "rumble_default_${player}_$descriptor"
        if (prefs.getBoolean(key, false)) return
        val settings = NativeInput.getControllerSettings(player, descriptor, nameOf(device)) ?: return
        if (settings.rumble <= 0f || !settings.motion) {
            NativeInput.setControllerSettings(
                player, descriptor, nameOf(device),
                settings.copy(rumble = if (settings.rumble <= 0f) 0.5f else settings.rumble, motion = true),
            )
        }
        prefs.edit().putBoolean(key, true).apply()
    }

    /**
     * Once per player: a default mapping made without the buttons (see InputMapper.mapAllInputs,
     * AYN Odin 2) has sticks but neither A nor B (ids 1 and 2 for every controller type).
     */
    private fun isMissingButtons(player: Int, device: InputDevice): Boolean {
        val prefs = prefs ?: return false
        val key = "buttons_checked_${player}_${stableDescriptor(device)}"
        if (prefs.getBoolean(key, false)) return false
        prefs.edit().putBoolean(key, true).apply()
        return NativeInput.getControllerMapping(player, 1).isEmpty() &&
            NativeInput.getControllerMapping(player, 2).isEmpty()
    }

    /**
     * Who gets the console's motion and motor: only [holder], the player whose buttons are the
     * console's own, even as a type without motion. When nobody uses these buttons: player 1 if
     * they can have motion, else the Wii U GamePad, which is played on the console's screen.
     * Null: no player.
     */
    internal fun motionPlayer(types: List<Int>, holder: Int?): Int? {
        if (holder != null) return holder
        val first = types.firstOrNull()
        if (first == NativeInput.EmulatedControllerType.WIIMOTE || first == NativeInput.EmulatedControllerType.VPAD) return 0
        return types.indexOf(NativeInput.EmulatedControllerType.VPAD).takeIf { it >= 0 }
            ?: types.indexOfFirst { it != NativeInput.EmulatedControllerType.DISABLED }.takeIf { it >= 0 }
    }

    /** Puts the console's motion and motor back on the right player, see [motionPlayer]. */
    fun updateMotionPlayer(controllers: List<InputDevice> = listGameControllers()) {
        MotorsAndMotion.applyConsole()
        if (info.cemu.cemu.gccstream.StreamPads.isDeviceRemote) return
        val players = 0 until NativeInput.MAX_CONTROLLERS
        val consolePads = controllers.filter(Rumble::isConsole).map { "${nameOf(it)}: " }
        val holder = players.firstOrNull { player ->
            !NativeInput.isControllerDisabled(player) &&
                NativeInput.getControllerMappings(player).values.any { m -> consolePads.any(m::startsWith) }
        }
        val player = motionPlayer(players.map { NativeInput.getControllerType(it) }, holder) ?: return
        if (player == NativeInput.getDeviceControllerIndex()) return
        NativeInput.setDeviceControllerIndex(player)
        NativeInput.saveInputs()
        Log.i(TAG, "console motion -> player ${player + 1}")
    }

    fun bindPlayers(controllers: List<InputDevice>) {
        if (isEnabled()) bindPads(controllers)
        updateMotionPlayer(controllers)
    }

    private fun bindPads(controllers: List<InputDevice>) {
        controllers.forEach { device ->
            val player = playerOf(device.name) ?: return@forEach
            if (player < NativeInput.MAX_CONTROLLERS && !NativeInput.isControllerDisabled(player)) {
                ensureRumble(player, device)
            }
        }
        var changed = false
        controllers.forEach { device ->
            val player = playerOf(device.name) ?: return@forEach
            if (player >= NativeInput.MAX_CONTROLLERS) return@forEach
            if (NativeInput.isControllerDisabled(player)) {
                // No place left for this player: Cemu takes 7 controllers besides the GamePad.
                if (NativeInput.getControllersCount().wpadCount >= NativeInput.MAX_WPAD_CONTROLLERS) return@forEach
                NativeInput.setControllerType(player, AutoControllerType.startType(player, nameOf(device)))
                AutoControllerType.setAuto(player, true)
            } else if (NativeInput.getControllerMappings(player).isNotEmpty() &&
                !isMissingButtons(player, device)
            ) {
                return@forEach
            }
            InputMapper.mapAllInputs(device.id, player)
            ensureRumble(player, device)
            MotorsAndMotion.reapply(player, stableDescriptor(device), nameOf(device))
            Log.i(TAG, "player ${player + 1} -> ${nameOf(device)}")
            changed = true
        }
        if (changed) NativeInput.saveInputs()
    }
}
