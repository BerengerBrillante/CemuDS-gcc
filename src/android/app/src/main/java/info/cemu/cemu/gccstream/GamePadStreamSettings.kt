// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.content.Context
import android.content.SharedPreferences
import java.security.SecureRandom

/**
 * "GamePad position: Stream out": the GamePad screen is streamed to another device running
 * CemuDS-gcc, which also becomes the Wii U GamePad (see StreamPads).
 *
 * The pairing code is this console's own (Gaming Control Center keeps its code where other apps
 * cannot read it). Six digits, drawn once, kept until the user asks for a new one. The mode
 * without code must be chosen on purpose: then anybody on the Wi-Fi can watch and touch.
 */
object GamePadStreamSettings {
    private const val PREFS = "gcc_gamepad_stream"
    private var prefs: SharedPreferences? = null

    /** Held on both devices while the GamePad is streamed. */
    var wifiLock: StreamWifiLock? = null
        private set

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        wifiLock = StreamWifiLock(context)
    }

    /** Settings, Emulated devices, Wii U GamePad = Stream out (kept here too, for the emulation screen). */
    fun isStreamOut(): Boolean = prefs?.getBoolean("stream_out", false) ?: false

    fun setStreamOut(enabled: Boolean) {
        prefs?.edit()?.putBoolean("stream_out", enabled)?.apply()
    }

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

    /**
     * Stream size and bit rate (step 6 will make them adjustable). The real GamePad is 854 x 480:
     * 848 x 480 (a multiple of 16, which every encoder takes) costs the console less than 720p.
     */
    const val WIDTH = 848
    const val HEIGHT = 480
    const val BIT_RATE = 8_000_000
    const val FRAME_RATE = 60
}
