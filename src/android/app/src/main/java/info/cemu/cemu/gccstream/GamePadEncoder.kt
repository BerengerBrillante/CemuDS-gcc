// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Surface

/**
 * H.264 encoder whose input is a Surface: Cemu's renderer draws the GamePad screen straight into
 * it (it is given to Cemu as the GamePad window), so there is no copy nor screen capture.
 *
 * [onFrame] receives each encoded access unit, on the encoder's own thread:
 * (this encoder, data, isConfig, isKeyFrame, presentationTimeUs).
 */
class GamePadEncoder(
    val width: Int,
    val height: Int,
    bitRate: Int,
    frameRate: Int,
    private val onFrame: (GamePadEncoder, ByteArray, Boolean, Boolean, Long) -> Unit,
) {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    val inputSurface: Surface

    /** Its SPS/PPS: a device that joins later needs them too. */
    @Volatile
    var config: ByteArray? = null
        private set
    @Volatile
    private var running = true
    private val thread: Thread

    init {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
            // The colours of an HD image. Without them, small images are marked as BT.601: the
            // other device then shows red and pink closer to orange, and paler colours.
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            // Key frames are asked for when needed (requestKeyFrame): a regular one is several times
            // bigger than the others, and each made the Wi-Fi late.
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 10)
            // Images of a steady size, for the same reason.
            val cbr = MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR
            val capabilities = codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
            if (capabilities.encoderCapabilities.isBitrateModeSupported(cbr)) {
                setInteger(MediaFormat.KEY_BITRATE_MODE, cbr)
            }
            // A frame that does not change is sent again, so a still screen still reaches the
            // device that just joined.
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
            setInteger(MediaFormat.KEY_LATENCY, 1)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()
        codec.start()
        thread = Thread(::drain, "GamePadEncoder").also { it.start() }
    }

    /** CemuDS-gcc: changes the image quality while streaming. */
    fun setBitRate(bitRate: Int) {
        try {
            codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bitRate) })
        } catch (e: IllegalStateException) {
            Log.w(TAG, "bit rate change refused: ${e.message}")
        }
    }

    /** Asks for a key frame now (a device joined, or lost a frame). */
    fun requestKeyFrame() {
        try {
            codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        } catch (e: IllegalStateException) {
            Log.w(TAG, "key frame request refused: ${e.message}")
        }
    }

    private fun drain() {
        val info = MediaCodec.BufferInfo()
        while (running) {
            val index = try {
                codec.dequeueOutputBuffer(info, 50_000L)
            } catch (e: IllegalStateException) {
                break
            }
            if (index < 0) continue
            val buffer = codec.getOutputBuffer(index)
            if (buffer != null && info.size > 0) {
                val data = ByteArray(info.size)
                buffer.position(info.offset)
                buffer.get(data)
                val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                val isKey = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                if (isConfig) config = data
                try {
                    onFrame(this, data, isConfig, isKey, info.presentationTimeUs)
                } catch (e: Exception) {
                    Log.w(TAG, "frame not sent: ${e.message}")
                }
            }
            codec.releaseOutputBuffer(index, false)
        }
    }

    fun release() {
        running = false
        thread.join(500)
        try {
            codec.stop()
        } catch (_: IllegalStateException) {
        }
        codec.release()
        inputSurface.release()
    }

    private companion object {
        const val TAG = "GamePadEncoder"
    }
}
