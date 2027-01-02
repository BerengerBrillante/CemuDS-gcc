// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation

import android.content.Context
import android.content.SharedPreferences
import info.cemu.cemu.gccstream.StreamView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The part of the TV this console shows in a split screen game, as the devices it streams to can
 * choose theirs. Kept for each game. It changes nothing for the other devices.
 */
object GameView {
    /** [part] is never the whole screen: [isWhole] tells it, so that one gesture brings the part back. */
    data class Choice(
        val part: StreamView = StreamView.TOP_LEFT,
        val zoom: Boolean = true,
        val isWhole: Boolean = true,
    ) {
        val shown get() = if (isWhole) StreamView.FULL else part

        fun with(view: StreamView) = if (view == StreamView.FULL) copy(isWhole = true) else copy(part = view, isWhole = false)

        fun toSaved() = part.toCommand(zoom) or (if (isWhole) WHOLE else 0)

        companion object {
            private const val WHOLE = 0x200

            fun ofSaved(value: Int): Choice {
                val (part, zoom) = StreamView.ofCommand(value)
                if (part == StreamView.FULL) return Choice()
                return Choice(part, zoom, value and WHOLE != 0)
            }
        }
    }

    private const val PREFS = "gcc_game_view"
    private lateinit var prefs: SharedPreferences
    private var gameKey: String? = null

    private val _choice = MutableStateFlow(Choice())
    val choice = _choice.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /** The game being played (its launch path): its last choice comes back. */
    fun setGame(key: String?) {
        gameKey = key
        _choice.value = key?.let { Choice.ofSaved(prefs.getInt(it, Choice().toSaved())) } ?: Choice()
    }

    fun set(choice: Choice) {
        _choice.value = choice
        gameKey?.let { prefs.edit().putInt(it, choice.toSaved()).apply() }
    }

    /** The whole screen, for the game's menus, or back to this player's part. */
    fun toggle() = set(_choice.value.let { it.copy(isWhole = !it.isWhole) })
}
