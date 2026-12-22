// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log

/**
 * Asks Android not to let the Wi-Fi doze between two images while the GamePad is streamed. The
 * power saving holds packets back for up to about a tenth of a second, which shows as stutters
 * whatever the bit rate.
 */
class StreamWifiLock(context: Context) {
    private val lock = context.applicationContext.getSystemService(WifiManager::class.java)?.let {
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        it.createWifiLock(mode, "CemuDS:GamePadStream").apply { setReferenceCounted(false) }
    }

    fun acquire() {
        try {
            lock?.acquire()
        } catch (e: Exception) {
            Log.w("StreamWifiLock", "refused: $e")
        }
    }

    fun release() {
        if (lock?.isHeld == true) lock.release()
    }
}
