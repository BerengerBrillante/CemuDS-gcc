// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.input

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import info.cemu.cemu.gccstream.StreamPads
import info.cemu.cemu.nativeinterface.NativeInput
import java.io.File

/**
 * Two setups for each player: the user's own, and the one for Gaming Control Center. The second is used
 * while "Virtual-Pn" is there. Once Gaming Control Center is stopped, the user's own comes back. What is
 * changed while Gaming Control Center runs is kept for the next time it does.
 *
 * Everything here runs on the main thread.
 */
object PlayerProfiles {
    private const val TAG = "PlayerProfiles"

    /** Gaming Control Center makes its pads again when its settings change: not a stop. */
    private const val GONE_DELAY_MS = 5_000L

    internal enum class Side { OWN, GCC }

    internal enum class Step { NONE, TO_GCC, TO_OWN, MARK_GCC, MARK_OWN }

    /** What the player's buttons are mapped to. */
    internal enum class Mapped { NOTHING, VIRTUAL_PAD, CONSOLE, OTHER }

    /** [hasPad]: this player's "Virtual-Pn" is there. [isGccGone]: none of them is, for any player. */
    internal fun step(side: Side?, hasPad: Boolean, isGccGone: Boolean, mapped: Mapped, hasOwn: Boolean): Step {
        val isOwnMapping = mapped == Mapped.CONSOLE || mapped == Mapped.OTHER
        return when {
            hasPad -> when (side) {
                Side.GCC -> Step.NONE
                Side.OWN -> if (isOwnMapping) Step.TO_GCC else Step.MARK_GCC
                // From before there were two setups. Gaming Control Center holds the console's buttons: a
                // mapping made for them can't have been chosen for it. Any other one can.
                null -> if (mapped == Mapped.CONSOLE) Step.TO_GCC else Step.MARK_GCC
            }
            isGccGone && side != Side.OWN -> when {
                side == Side.GCC && hasOwn -> Step.TO_OWN
                isOwnMapping -> Step.MARK_OWN
                else -> Step.NONE
            }
            else -> Step.NONE
        }
    }

    // Small files: the game and the settings are two processes.
    private var folder: File? = null

    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var hadPads = false
    private var goneAt: Long? = null

    /** The side this process has in memory: the other process may have changed it since. */
    private val loaded = arrayOfNulls<Side>(NativeInput.MAX_CONTROLLERS)

    fun init(context: Context) {
        folder = File(context.applicationContext.filesDir, "player_profiles")
        for (player in loaded.indices) loaded[player] = readSide(player)
    }

    private fun sideFile(player: Int) = folder?.let { File(it, "side$player") }

    private fun ownFile(player: Int) = folder?.let { File(it, "own$player") }

    private fun readSide(player: Int): Side? = runCatching {
        sideFile(player)?.takeIf { it.exists() }?.readText()?.let { text -> Side.entries.firstOrNull { it.name == text } }
    }.getOrNull()

    private fun writeSide(player: Int, side: Side) {
        loaded[player] = side
        runCatching {
            folder?.mkdirs()
            sideFile(player)?.writeText(side.name)
        }.onFailure { Log.w(TAG, "player ${player + 1}: $it") }
    }

    private fun setHasOwn(player: Int, hasOwn: Boolean) = runCatching {
        folder?.mkdirs()
        ownFile(player)?.run { if (hasOwn) writeText("1") else delete() }
    }

    private fun mapped(player: Int, consoleNames: List<String>): Mapped {
        val mappings = NativeInput.getControllerMappings(player).values
        return when {
            mappings.isEmpty() -> Mapped.NOTHING
            mappings.any { it.startsWith("Virtual-P") } -> Mapped.VIRTUAL_PAD
            mappings.any { m -> consoleNames.any { m.startsWith("$it: ") } } -> Mapped.CONSOLE
            else -> Mapped.OTHER
        }
    }

    /**
     * To call at each change of controllers, before anything else looks at the players.
     * [onGone] is called a little after Gaming Control Center's pads have left, to call this again.
     * Returns whether a player changed.
     */
    fun update(controllers: List<InputDevice>, onGone: Runnable? = null): Boolean {
        // The devices of the GamePad stream drive the players as they are now.
        if (folder == null || StreamPads.isDeviceRemote) return false
        for (player in loaded.indices) {
            val side = readSide(player)
            if (side == loaded[player]) continue
            NativeInput.restoreProfile(player, "")
            loaded[player] = side
        }

        val isEnabled = GccVirtualPads.isEnabled()
        val pads = if (isEnabled) controllers.mapNotNull { GccVirtualPads.playerOf(it.name) }.toSet() else emptySet()
        if (onGone != null) handler.removeCallbacks(onGone)
        if (pads.isNotEmpty()) goneAt = null
        else if (hadPads) goneAt = SystemClock.uptimeMillis()
        hadPads = pads.isNotEmpty()
        val wait = goneAt?.let { it + GONE_DELAY_MS - SystemClock.uptimeMillis() } ?: 0
        val isGone = pads.isEmpty() && (onGone == null || !isEnabled || wait <= 0)
        if (pads.isEmpty() && !isGone) handler.postDelayed(onGone!!, wait)

        val consoleNames = controllers.filter(GccVirtualPads::isBuiltIn).mapNotNull { it.name }
        var changed = false
        for (player in loaded.indices) {
            val mapped = mapped(player, consoleNames)
            val hasOwn = ownFile(player)?.exists() == true
            when (step(loaded[player], player in pads, isGone, mapped, hasOwn)) {
                Step.NONE -> {}
                Step.TO_GCC -> changed = toGcc(player) || changed
                Step.TO_OWN -> changed = toOwn(player) || changed
                Step.MARK_GCC -> {
                    setHasOwn(player, false)
                    writeSide(player, Side.GCC)
                }
                Step.MARK_OWN -> {
                    // Chosen while Gaming Control Center was running: to find again with it.
                    if (loaded[player] == Side.GCC && mapped == Mapped.OTHER) NativeInput.stashProfile(player, "gcc$player")
                    writeSide(player, Side.OWN)
                }
            }
        }
        if (changed) NativeInput.saveInputs()
        return changed
    }

    fun cancel(onGone: Runnable) = handler.removeCallbacks(onGone)

    private fun toGcc(player: Int): Boolean {
        if (!NativeInput.stashProfile(player, "own$player")) return false
        setHasOwn(player, true)
        if (!NativeInput.restoreProfile(player, "gcc$player")) {
            // The first time: the same type, and GccVirtualPads gives it the pad's buttons.
            NativeInput.getControllerMappings(player).keys.forEach { NativeInput.clearControllerMapping(player, it) }
        }
        writeSide(player, Side.GCC)
        Log.i(TAG, "player ${player + 1}: Gaming Control Center")
        return true
    }

    private fun toOwn(player: Int): Boolean {
        if (!NativeInput.stashProfile(player, "gcc$player")) return false
        if (!NativeInput.restoreProfile(player, "own$player")) return false
        writeSide(player, Side.OWN)
        Log.i(TAG, "player ${player + 1}: the user's own setup")
        return true
    }
}
