// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/**
 * Plays the GamePad's sound on the device that receives the stream: 48 kHz, stereo, 16 bits.
 * Keeps a small reserve against the Wi-Fi's jitter, and drops what would add delay.
 */
class StreamAudioPlayer {
    private var track: AudioTrack? = null
    private var written = 0
    private var volume = 1f

    @Synchronized
    fun setVolume(percent: Int) {
        volume = percent.coerceIn(0, 100) / 100f
        track?.setVolume(volume)
    }

    @Synchronized
    fun play(pcm: ByteArray, offset: Int, size: Int) {
        val t = track ?: create().also { track = it }
        val buffered = written - t.playbackHeadPosition
        // Nothing left to play (start, or the game was silent): a reserve first.
        if (buffered <= 0) {
            written = t.playbackHeadPosition
            write(t, SILENCE, 0, SILENCE.size)
        } else if (buffered > MAX_BUFFERED_FRAMES) {
            return
        }
        write(t, pcm, offset, size)
    }

    private fun write(t: AudioTrack, data: ByteArray, offset: Int, size: Int) {
        val n = t.write(data, offset, size, AudioTrack.WRITE_NON_BLOCKING)
        if (n > 0) written += n / FRAME_BYTES
    }

    private fun create(): AudioTrack {
        val format = AudioFormat.Builder()
            .setSampleRate(RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val minimum = AudioTrack.getMinBufferSize(
            RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
        )
        written = 0
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minimum, 2 * MAX_BUFFERED_FRAMES * FRAME_BYTES))
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
            .apply {
                // By default Android only starts once the whole buffer is full.
                if (android.os.Build.VERSION.SDK_INT >= 31) setStartThresholdInFrames(RESERVE_FRAMES)
                setVolume(volume)
                play()
            }
    }

    @Synchronized
    fun release() {
        track?.release()
        track = null
    }

    companion object {
        const val RATE = 48_000
        const val FRAME_BYTES = 4
        private const val RESERVE_FRAMES = RATE / 1000 * 36
        private const val MAX_BUFFERED_FRAMES = RATE / 1000 * 96
        private val SILENCE = ByteArray(RESERVE_FRAMES * FRAME_BYTES)
    }
}
