// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.emulation.input

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import info.cemu.cemu.nativeinterface.NativeInput
import kotlin.math.abs

/**
 * CemuDS-gcc: blowing into the console's microphone presses the GamePad's "blow mic" button.
 * The sound is only measured here, never kept nor sent anywhere.
 */
object MicBlow {
    private const val TAG = "MicBlow"
    private const val PREFS = "gcc_mic_blow"
    private const val KEY_ENABLED = "enabled"
    private const val RATE = 16000
    /** Loud enough to be a breath on the microphone, not a voice in the room. */
    private const val THRESHOLD = 9000
    private const val RELEASE_FRAMES = 4

    @Volatile private var running = false
    private var thread: Thread? = null

    fun isEnabled(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()

    fun hasPermission(context: Context) =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun gamePadIndex(): Int? = (0 until NativeInput.MAX_CONTROLLERS).firstOrNull {
        !NativeInput.isControllerDisabled(it) &&
            NativeInput.getControllerType(it) == NativeInput.EmulatedControllerType.VPAD
    }

    @SuppressLint("MissingPermission")
    fun start(context: Context) {
        if (running || !isEnabled(context) || !hasPermission(context)) return
        running = true
        thread = Thread({
            val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 2048)
            val record = try {
                AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            } catch (e: Exception) {
                Log.w(TAG, "no microphone: $e"); running = false; return@Thread
            }
            val buffer = ShortArray(size / 2)
            var pressed = false
            var quiet = 0
            try {
                record.startRecording()
                while (running) {
                    val n = record.read(buffer, 0, buffer.size)
                    if (n <= 0) continue
                    var sum = 0L
                    for (i in 0 until n) sum += abs(buffer[i].toInt())
                    val loud = sum / n > THRESHOLD
                    val pad = gamePadIndex() ?: continue
                    if (loud) {
                        quiet = 0
                        if (!pressed) { NativeInput.onOverlayButton(pad, NativeInput.VPADButton.MIC, true); pressed = true }
                    } else if (pressed && ++quiet >= RELEASE_FRAMES) {
                        NativeInput.onOverlayButton(pad, NativeInput.VPADButton.MIC, false); pressed = false
                    }
                }
            } finally {
                gamePadIndex()?.let { if (pressed) NativeInput.onOverlayButton(it, NativeInput.VPADButton.MIC, false) }
                try { record.stop() } catch (_: Exception) {}
                record.release()
            }
        }, "MicBlow").apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        thread = null
    }
}
