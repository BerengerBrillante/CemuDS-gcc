// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.content.Context
import android.content.SharedPreferences
import java.security.SecureRandom

/**
 * "Show the second screen on it": per emulated controller (only offered for a Wii U GamePad),
 * the GamePad screen is streamed to another device running Gaming Control Center.
 *
 * The pairing code is this console's own (Gaming Control Center keeps its code where other apps
 * cannot read it). Six digits, drawn once, kept until the user asks for a new one. The mode
 * without code must be chosen on purpose: then anybody on the Wi-Fi can watch and touch.
 */
object GamePadStreamSettings {
    private const val PREFS = "gcc_gamepad_stream"
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun isEnabled(controllerIndex: Int): Boolean =
        prefs?.getBoolean("controller_$controllerIndex", false) ?: false

    fun setEnabled(controllerIndex: Int, enabled: Boolean) {
        prefs?.edit()?.putBoolean("controller_$controllerIndex", enabled)?.apply()
    }

    /** Whether any controller asks for the stream. */
    fun anyEnabled(): Boolean = (0 until 8).any { isEnabled(it) }

    fun isWithoutCode(): Boolean = prefs?.getBoolean("without_code", false) ?: false

    fun setWithoutCode(value: Boolean) {
        prefs?.edit()?.putBoolean("without_code", value)?.apply()
    }

    fun code(): Int {
        val p = prefs ?: return 0
        val saved = p.getInt("code", 0)
        if (saved in 100000..999999) return saved
        return newCode()
    }

    fun newCode(): Int {
        val code = 100000 + SecureRandom().nextInt(900000)
        prefs?.edit()?.putInt("code", code)?.apply()
        return code
    }

    /** Stream size and bit rate (step 6 will make them adjustable). */
    const val WIDTH = 1280
    const val HEIGHT = 720
    const val BIT_RATE = 8_000_000
    const val FRAME_RATE = 60
}
