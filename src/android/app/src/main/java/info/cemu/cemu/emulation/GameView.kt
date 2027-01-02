// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation

import android.content.Context
import android.content.SharedPreferences
import android.view.InputDevice
import info.cemu.cemu.common.android.inputdevice.listGameControllers
import info.cemu.cemu.common.input.GccVirtualPads
import info.cemu.cemu.gccstream.SplitPlayers
import info.cemu.cemu.gccstream.SplitScreen
import info.cemu.cemu.gccstream.StreamView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The part of the TV this console shows in a split screen game, as the devices it streams to can
 * choose theirs. Kept for each game.
 */
object GameView {
    /**
     * [part] is never the whole screen: [isWhole] tells it, so that one gesture brings the part back.
     * [isAutomatic]: the devices show their player's part, from the number of players, unless a
     * view was chosen on them. This console starts with the whole screen: the gesture shows its part.
     */
    data class Choice(
        val part: StreamView = StreamView.TOP_LEFT,
        val zoom: Boolean = true,
        val isWhole: Boolean = true,
        val isAutomatic: Boolean = false,
        val isSideBySide: Boolean = false,
    ) {
        fun shown(players: SplitPlayers): StreamView = when {
            isWhole -> StreamView.FULL
            isAutomatic -> players.own?.let(split(players)::partOf) ?: StreamView.FULL
            else -> part
        }

        fun split(players: SplitPlayers) = SplitScreen(players.all, isSideBySide)

        fun with(view: StreamView) =
            if (view == StreamView.FULL) copy(isWhole = true, isAutomatic = false)
            else copy(part = view, isWhole = false, isAutomatic = false)

        fun automatic() = copy(isAutomatic = true, isWhole = true)

        /** When the game starts: a part shown by the gesture last time does not hide its menus. */
        fun atLaunch() = if (isAutomatic) copy(isWhole = true) else this

        fun toSaved() = part.toCommand(zoom) or
            (if (isWhole) WHOLE else 0) or
            (if (isAutomatic) AUTOMATIC else 0) or
            (if (isSideBySide) SIDE_BY_SIDE else 0)

        companion object {
            private const val WHOLE = 0x200
            private const val AUTOMATIC = 0x400
            private const val SIDE_BY_SIDE = 0x800

            fun ofSaved(value: Int): Choice {
                val (part, zoom) = StreamView.ofCommand(value)
                if (part == StreamView.FULL) return Choice()
                return Choice(
                    part, zoom, value and WHOLE != 0, value and AUTOMATIC != 0, value and SIDE_BY_SIDE != 0,
                )
            }
        }
    }

    private const val PREFS = "gcc_game_view"
    private lateinit var prefs: SharedPreferences
    private var gameKey: String? = null

    private val _choice = MutableStateFlow(Choice())
    val choice = _choice.asStateFlow()

    private val _players = MutableStateFlow(SplitPlayers())
    val players = _players.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /** The game being played (its launch path): its last choice comes back. */
    fun setGame(key: String?) {
        gameKey = key
        _players.value = SplitPlayers()
        _choice.value = key?.let { Choice.ofSaved(prefs.getInt(it, Choice().toSaved())).atLaunch() } ?: Choice()
    }

    fun set(choice: Choice) {
        updatePlayers()
        _choice.value = choice
        gameKey?.let { prefs.edit().putInt(it, choice.toSaved()).apply() }
    }

    /** The whole screen, for the game's menus, or back to this player's part. */
    fun toggle() = set(_choice.value.let { it.copy(isWhole = !it.isWhole) })

    /** The devices the game is streamed to, and the controllers of this console as they are now. */
    fun updatePlayers(streamed: Set<Int> = _players.value.streamed) {
        // Gaming Control Center numbers its pads; without them, the controllers that are there.
        val pads = InputDevice.getDeviceIds().toList()
            .mapNotNull { GccVirtualPads.playerOf(InputDevice.getDevice(it)?.name) }.toSet()
        val local = pads.ifEmpty { (0 until listGameControllers().size.coerceIn(1, 8)).toSet() }
        _players.value = SplitPlayers(local, streamed)
    }
}
