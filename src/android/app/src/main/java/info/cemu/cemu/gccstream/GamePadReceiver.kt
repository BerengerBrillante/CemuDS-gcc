// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.content.Context
import android.net.Network
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import android.view.Surface
import java.io.DataInputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** A console streaming its GamePad screen, as answered to "GCCV?". */
data class StreamingConsole(val address: InetAddress, val name: String, val needsCode: Boolean)

/**
 * The device that plays through the stream: finds the consoles, pairs (SPAKE2, role A), shows
 * the image and sends its touches and its controller. Protocol: docs/GCC_GAMEPAD_STREAM.md.
 */
class GamePadReceiver(
    private val console: StreamingConsole,
    private val player: Int,
    private val code: Int,
    private val listener: Listener,
    /** Ties the connection to the console's network (see [LocalNetworks]). */
    private val bind: (Socket) -> Unit = {},
) {
    interface Listener {
        /** Paired: the image is width x height. */
        fun onConnected(width: Int, height: Int)

        /** The next images have this size. */
        fun onResized(width: Int, height: Int) {}

        /** The game being played: the same number each time. */
        fun onGame(gameId: Int) {}

        /** The player (0-7) the console gave us: the one we asked for may be taken. */
        fun onPlayer(player: Int) {}

        /** How to fill this device's screen, chosen on the console at that time (0: never). */
        fun onScaling(scaling: Int, chosenAt: Long) {}

        /** How the game shares the TV. [isForAll]: our part is shown if no view was chosen here. */
        fun onSplit(screen: SplitScreen, isForAll: Boolean) {}

        /** The session ended; [reason] is null when we closed it ourselves. */
        fun onDisconnected(reason: Reason?)

        /** The game makes the GamePad vibrate ([milliseconds] 0: stop). */
        fun onRumble(milliseconds: Int, amplitude: Int) {}
    }

    enum class Reason { WRONG_CODE, UNREACHABLE, LOST }

    @Volatile
    private var running = true
    private var socket: Socket? = null
    private var output: OutputStream? = null
    private var touchKey: ByteArray? = null
    private var videoKey: ByteArray? = null
    private var sendCounter = 0L

    /** Longest message accepted: a few bytes are enough until the console is paired. */
    private var maxMessage = 1024

    @Volatile
    private var decoder: MediaCodec? = null
    @Volatile
    private var surface: Surface? = null
    var width = 0
        private set
    var height = 0
        private set

    /** The GamePad's sound, played here. */
    val audio = StreamAudioPlayer()

    fun start() {
        Thread(::run, "GamePadReceiver").start()
    }

    /** The surface the image is shown on (null when it is gone). */
    fun setSurface(newSurface: Surface?) {
        synchronized(this) {
            surface = newSurface
            releaseDecoder()
        }
        // A new decoder can only start on a key frame.
        if (newSurface != null) controls.add(GamePadStreamServer.T_KEYFRAME, ByteArray(0))
    }

    fun stop() {
        if (!running) return
        running = false
        try {
            output?.let { writeMessage(it, byteArrayOf(GamePadStreamServer.T_BYE.toByte())) }
        } catch (_: Exception) {
        }
        try { socket?.close() } catch (_: Exception) {}
    }

    private fun run() {
        var reason: Reason? = Reason.UNREACHABLE
        try {
            val s = Socket()
            socket = s
            bind(s)
            s.connect(InetSocketAddress(console.address, GamePadStreamServer.PORT), 3000)
            s.tcpNoDelay = true
            // Small, so that old controls wait in ControlQueue, where the newest replace them.
            s.sendBufferSize = SEND_BUFFER
            // Asks the Wi-Fi to pass the controls before the rest.
            try { s.trafficClass = 0xC0 } catch (_: Exception) {}
            s.soTimeout = 10_000
            val input = DataInputStream(s.getInputStream())
            val out = s.getOutputStream()
            output = out

            val hello = byteArrayOf(GamePadStreamServer.T_HELLO.toByte()) +
                "GCCV".toByteArray(Charsets.US_ASCII) +
                byteArrayOf(GamePadStreamServer.VERSION.toByte(), GamePadStreamServer.HELLO_AUDIO.toByte(), player.toByte())
            writeMessage(out, hello)

            reason = Reason.LOST
            var message = readMessage(input, maxMessage)
            var expectedProof: ByteArray? = null
            if (message[0].toInt() == GamePadStreamServer.T_PAKE_B) {
                val pB = message.copyOfRange(1, 33)
                val alea = ByteArray(64).also { SecureRandom().nextBytes(it) }
                val exchange = PhonePake.demarrer(code, alea)
                val keys = exchange.finir(GamePadStreamServer.PURPOSE_STREAM, pB)
                    ?: throw IllegalStateException("invalid console point")
                writeMessage(out, byteArrayOf(GamePadStreamServer.T_PAKE_A.toByte()) + exchange.pA + keys.cA)
                videoKey = hmac(keys.kmac, "video".toByteArray(Charsets.US_ASCII))
                touchKey = hmac(keys.kmac, "touch".toByteArray(Charsets.US_ASCII))
                expectedProof = keys.cB
                // A wrong code: the console closes the connection without a WELCOME.
                reason = Reason.WRONG_CODE
                message = readMessage(input, maxMessage)
                reason = Reason.LOST
            }
            // The console said it has a code, then lets us in without it: it is not that console.
            if (console.needsCode && expectedProof == null) {
                reason = Reason.WRONG_CODE
                throw IllegalStateException("console without the code it announced")
            }
            if (message[0].toInt() != GamePadStreamServer.T_WELCOME || message.size < 22) {
                throw IllegalStateException("no welcome")
            }
            val withCode = message[1].toInt() == 1
            if (withCode != (expectedProof != null)) throw IllegalStateException("mode mismatch")
            if (expectedProof != null && !MessageDigest.isEqual(expectedProof, message.copyOfRange(2, 18))) {
                // The console does not have our code: it is not the one we paired with.
                reason = Reason.WRONG_CODE
                throw IllegalStateException("console proof refused")
            }
            val b = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN)
            width = b.getShort(18).toInt() and 0xFFFF
            height = b.getShort(20).toInt() and 0xFFFF
            if (width !in 16..4096 || height !in 16..4096) throw IllegalStateException("bad image size")
            maxMessage = MAX_MESSAGE
            GamePadStreamSettings.wifiLock?.acquire()
            listener.onConnected(width, height)

            Thread(::pingLoop, "GamePadReceiver-ping").start()
            Thread({ controlLoop(out) }, "GamePadReceiver-controls").start()
            var lastCounter = 0L
            var lastAudioCounter = 0L
            while (running) {
                message = readMessage(input, maxMessage)
                val type = message[0].toInt()
                // CemuDS-gcc: the console answers each ping, which gives the latency.
                if (type == GamePadStreamServer.T_PING) {
                    val sent = lastPingAt
                    if (sent != 0L) latencyMs = ((System.nanoTime() - sent) / 1_000_000).toInt()
                    continue
                }
                if (type == GamePadStreamServer.T_RUMBLE && message.size == 1 + 4 + 4 + 1 + 8) {
                    val rn = message.size - 8
                    val rk = videoKey
                    if (rk != null &&
                        !MessageDigest.isEqual(hmac(rk, message.copyOf(rn)).copyOf(8), message.copyOfRange(rn, message.size))
                    ) continue
                    val r = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN)
                    val rc = r.getInt(1).toLong() and 0xFFFFFFFFL
                    if (rc <= lastCounter) continue
                    lastCounter = rc
                    listener.onRumble(r.getInt(5).coerceIn(0, MAX_RUMBLE_MS), message[9].toInt() and 0xFF)
                    continue
                }
                if (type == GamePadStreamServer.T_SIZE && message.size == 1 + 4 + 4 + 8) {
                    val sn = message.size - 8
                    val sk = videoKey
                    if (sk != null &&
                        !MessageDigest.isEqual(hmac(sk, message.copyOf(sn)).copyOf(8), message.copyOfRange(sn, message.size))
                    ) continue
                    val z = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN)
                    val sc = z.getInt(1).toLong() and 0xFFFFFFFFL
                    if (sc <= lastCounter) continue
                    lastCounter = sc
                    val newWidth = z.getShort(5).toInt() and 0xFFFF
                    val newHeight = z.getShort(7).toInt() and 0xFFFF
                    if (newWidth !in 16..4096 || newHeight !in 16..4096) continue
                    synchronized(this) {
                        width = newWidth
                        height = newHeight
                        // The next key frame starts a decoder of the new size.
                        config = null
                        releaseDecoder()
                    }
                    listener.onResized(newWidth, newHeight)
                    continue
                }
                if (type == GamePadStreamServer.T_GAME && message.size == 1 + 4 + 4 + 8) {
                    val gn = message.size - 8
                    val gk = videoKey
                    if (gk != null &&
                        !MessageDigest.isEqual(hmac(gk, message.copyOf(gn)).copyOf(8), message.copyOfRange(gn, message.size))
                    ) continue
                    val g = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN)
                    val gc = g.getInt(1).toLong() and 0xFFFFFFFFL
                    if (gc <= lastCounter) continue
                    lastCounter = gc
                    listener.onGame(g.getInt(5))
                    continue
                }
                if (type == GamePadStreamServer.T_PLAYER && message.size == 1 + 4 + 1 + 8) {
                    val pn = message.size - 8
                    val pk = videoKey
                    if (pk != null &&
                        !MessageDigest.isEqual(hmac(pk, message.copyOf(pn)).copyOf(8), message.copyOfRange(pn, message.size))
                    ) continue
                    val pc = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN).getInt(1).toLong() and 0xFFFFFFFFL
                    if (pc <= lastCounter) continue
                    lastCounter = pc
                    val given = message[5].toInt()
                    if (given in 0 until GamePadStreamServer.MAX_PLAYERS) listener.onPlayer(given)
                    continue
                }
                if (type == GamePadStreamServer.T_SPLIT && message.size == 1 + 4 + 1 + 1 + 8) {
                    val sn = message.size - 8
                    val sk = videoKey
                    if (sk != null &&
                        !MessageDigest.isEqual(hmac(sk, message.copyOf(sn)).copyOf(8), message.copyOfRange(sn, message.size))
                    ) continue
                    val sc = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN).getInt(1).toLong() and 0xFFFFFFFFL
                    if (sc <= lastCounter) continue
                    lastCounter = sc
                    val flags = message[6].toInt()
                    listener.onSplit(
                        SplitScreen(SplitScreen.playersOf(message[5].toInt()), flags and GamePadStreamServer.SPLIT_SIDE_BY_SIDE != 0),
                        flags and GamePadStreamServer.SPLIT_FOR_ALL != 0,
                    )
                    continue
                }
                if (type == GamePadStreamServer.T_SCALING && message.size == 1 + 4 + 1 + 8 + 8) {
                    val sn = message.size - 8
                    val sk = videoKey
                    if (sk != null &&
                        !MessageDigest.isEqual(hmac(sk, message.copyOf(sn)).copyOf(8), message.copyOfRange(sn, message.size))
                    ) continue
                    val sb = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN)
                    val sc = sb.getInt(1).toLong() and 0xFFFFFFFFL
                    if (sc <= lastCounter) continue
                    lastCounter = sc
                    listener.onScaling(message[5].toInt(), sb.getLong(6))
                    continue
                }
                if (type == GamePadStreamServer.T_AUDIO && message.size == 1 + 4 + GamePadStreamServer.AUDIO_BLOCK_BYTES + 8) {
                    val an = message.size - 8
                    val ak = videoKey
                    if (ak != null &&
                        !MessageDigest.isEqual(hmac(ak, message.copyOf(an)).copyOf(8), message.copyOfRange(an, message.size))
                    ) continue
                    // The sound has its own counter: it does not queue with the images.
                    val ac = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN).getInt(1).toLong() and 0xFFFFFFFFL
                    if (ac <= lastAudioCounter) continue
                    lastAudioCounter = ac
                    audio.play(message, 5, an - 5)
                    continue
                }
                if (type != GamePadStreamServer.T_VIDEO || message.size < 1 + 4 + 1 + 8 + 8) continue
                val n = message.size - 8
                val key = videoKey
                if (key != null &&
                    !MessageDigest.isEqual(hmac(key, message.copyOf(n)).copyOf(8), message.copyOfRange(n, message.size))
                ) continue
                val v = ByteBuffer.wrap(message).order(ByteOrder.LITTLE_ENDIAN)
                val counter = v.getInt(1).toLong() and 0xFFFFFFFFL
                if (counter <= lastCounter) continue
                lastCounter = counter
                val flags = message[5].toInt()
                val pts = v.getLong(6)
                decode(message.copyOfRange(14, n), flags, pts)
            }
            reason = null
        } catch (e: Exception) {
            if (!running) reason = null
            Log.i(TAG, "session ended: $e")
        } finally {
            running = false
            try { socket?.close() } catch (_: Exception) {}
            synchronized(this) { releaseDecoder() }
            audio.release()
            controls.close()
            listener.onDisconnected(reason)
        }
    }

    private fun pingLoop() {
        while (running) {
            try {
                Thread.sleep(1000)
                output?.let {
                    lastPingAt = System.nanoTime()
                    writeMessage(it, byteArrayOf(GamePadStreamServer.T_PING.toByte()))
                }
            } catch (_: Exception) {
                return
            }
        }
    }

    // ---- Image ----

    private var config: ByteArray? = null

    private fun decode(data: ByteArray, flags: Int, ptsUs: Long) {
        val isConfig = flags and GamePadStreamServer.FLAG_CONFIG != 0
        if (isConfig) config = data
        synchronized(this) {
            val target = surface ?: return
            var codec = decoder
            if (codec == null) {
                // Starts on a key frame, after the configuration.
                if (isConfig || flags and GamePadStreamServer.FLAG_KEY == 0) return
                val sps = config ?: return
                codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                    setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                    setInteger(MediaFormat.KEY_PRIORITY, 0)
                }
                codec.configure(format, target, null, 0)
                codec.start()
                decoder = codec
                val started = codec
                Thread({ showFrames(started) }, "GamePadReceiver-display").start()
                queue(codec, sps, ptsUs, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)
            }
            if (isConfig) return
            queue(codec, data, ptsUs, if (flags and GamePadStreamServer.FLAG_KEY != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
        }
    }

    /**
     * Shows every frame as soon as it is decoded, on its own thread. Done after each image received,
     * a frame waited for the next one to arrive before being shown.
     */
    private fun showFrames(codec: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        try {
            while (decoder === codec) {
                val out = codec.dequeueOutputBuffer(info, 50_000)
                if (out < 0) continue
                codec.releaseOutputBuffer(out, true)
                countFrame()
            }
        } catch (e: IllegalStateException) {
            // The decoder was released meanwhile.
        }
    }

    private fun queue(codec: MediaCodec, data: ByteArray, ptsUs: Long, flags: Int) {
        val index = codec.dequeueInputBuffer(20_000)
        if (index < 0) {
            // The decoder is behind: skip, and ask for a key frame to catch up cleanly.
            controls.add(GamePadStreamServer.T_KEYFRAME, ByteArray(0))
            return
        }
        val buffer = codec.getInputBuffer(index) ?: return
        buffer.clear()
        buffer.put(data)
        codec.queueInputBuffer(index, 0, data.size, ptsUs, flags)
    }

    private fun releaseDecoder() {
        val codec = decoder ?: return
        decoder = null
        try {
            codec.stop()
        } catch (_: Exception) {
        }
        codec.release()
    }

    // ---- Touch and controller ----

    /** x and y from 0 to 1 on the image; action 0 down, 1 move, 2 up. */
    fun sendTouch(action: Int, x: Float, y: Float) {
        val payload = ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN)
            .put(action.toByte())
            .putShort((x.coerceIn(0f, 1f) * 65535).toInt().toShort())
            .putShort((y.coerceIn(0f, 1f) * 65535).toInt().toShort())
            .array()
        // Only the last place of a finger that slides matters.
        if (action == 1) controls.addLatest(GamePadStreamServer.T_TOUCH, payload) { it[0].toInt() == 1 }
        else controls.add(GamePadStreamServer.T_TOUCH, payload)
    }

    /** Buttons (bit i = StreamPads.STANDARD_KEYS[i]) and axes (StreamPads.STANDARD_AXES order). */
    fun sendInput(buttons: Int, axes: FloatArray) {
        val payload = ByteBuffer.allocate(4 + 2 * axes.size).order(ByteOrder.LITTLE_ENDIAN).putInt(buttons)
        axes.forEach { payload.putShort((it.coerceIn(-1f, 1f) * 32767).toInt().toShort()) }
        // The whole state each time: with the same buttons, the newer one says it all.
        if (buttons == lastSentButtons) {
            controls.addLatest(GamePadStreamServer.T_INPUT, payload.array()) {
                ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).int == buttons
            }
        } else {
            lastSentButtons = buttons
            controls.add(GamePadStreamServer.T_INPUT, payload.array())
        }
    }

    // ---- CemuDS-gcc: the menu's commands and the connection info ----

    /** Round trip to the console, in milliseconds (-1 before the first answer). */
    @Volatile var latencyMs = -1
        private set

    /** Images shown per second, over the last second. */
    @Volatile var framesPerSecond = 0
        private set

    @Volatile private var lastPingAt = 0L
    private var frameCount = 0
    private var frameWindowStart = 0L

    private fun countFrame() {
        val now = System.nanoTime()
        if (frameWindowStart == 0L) frameWindowStart = now
        frameCount++
        if (now - frameWindowStart >= 1_000_000_000L) {
            framesPerSecond = frameCount
            frameCount = 0
            frameWindowStart = now
        }
    }

    /** One of GamePadStreamServer's CMD_ values. */
    fun sendCommand(command: Int, value: Int) {
        val payload = ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN)
            .put(command.toByte())
            .putInt(value)
            .array()
        controls.add(GamePadStreamServer.T_COMMAND, payload)
    }

    /** Gyroscope (rad/s) x, y, z then accelerometer (g) x, y, z, already turned like the screen. */
    fun sendMotion(values: FloatArray) {
        controls.addMotion(GamePadStreamServer.T_MOTION, values.copyOf(3)) { gyro ->
            val payload = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            gyro.forEach { payload.putFloat(it) }
            for (i in 3 until 6) payload.putFloat(values[i])
            payload.array()
        }
    }

    private val controls = ControlQueue()
    private var lastSentButtons = 0

    /** Sends what waits in [controls], signed: type ‖ counter ‖ payload ‖ MAC, all in one packet. */
    private fun controlLoop(out: OutputStream) {
        try {
            while (true) {
                val waiting = controls.take() ?: return
                val packet = java.io.ByteArrayOutputStream()
                waiting.forEach { (type, payload) ->
                    val b = ByteBuffer.allocate(1 + 4 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
                        .put(type.toByte())
                        .putInt((++sendCounter).toInt())
                        .put(payload)
                        .array()
                    val key = touchKey
                    val body = b + (if (key == null) ByteArray(8) else hmac(key, b).copyOf(8))
                    packet.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(body.size).array())
                    packet.write(body)
                }
                synchronized(out) {
                    out.write(packet.toByteArray())
                    out.flush()
                }
            }
        } catch (_: Exception) {
            // The session just ended.
        }
    }

    companion object {
        private const val TAG = "GamePadReceiver"
        private const val MAX_MESSAGE = 4 * 1024 * 1024
        private const val MAX_RUMBLE_MS = 10_000
        private const val SEND_BUFFER = 8 * 1024

        /**
         * Asks for streaming consoles, for [timeoutMs]: to everybody, and also straight to [extra]
         * (the gateways, an address typed by hand) and to the Wi-Fi Direct group owner. Some
         * hotspots do not pass the message sent to everybody; the console that made the network is
         * its gateway, so it is still found.
         *
         * Asked once by Android's usual way, then once on each Wi-Fi: a hotspot without Internet
         * is not the usual way when there is also a mobile network.
         */
        fun discover(context: Context, extra: List<InetAddress> = emptyList(), timeoutMs: Int = 1200): List<StreamingConsole> {
            val found = LinkedHashMap<InetAddress, StreamingConsole>()
            val own = LocalNetworks.all()
            val everybody = listOf(InetAddress.getByName("255.255.255.255")) +
                own.map { LocalNetworks.broadcast(it.address, it.prefix) }
            val targets = (everybody + InetAddress.getByName(LocalNetworks.WIFI_DIRECT_OWNER) + extra)
                .distinct().filter { target -> own.none { it.address == target } }
            val sockets = ArrayList<DatagramSocket>()
            try {
                val ask = "GCCV?".toByteArray(Charsets.US_ASCII)
                (listOf<Network?>(null) + LocalNetworks.androidNetworks(context)).forEach { network ->
                    try {
                        val socket = DatagramSocket()
                        sockets.add(socket)
                        network?.bindSocket(socket)
                        socket.broadcast = true
                        socket.soTimeout = 60
                        targets.forEach { target ->
                            try {
                                socket.send(DatagramPacket(ask, ask.size, target, GamePadStreamServer.PORT))
                            } catch (_: Exception) {
                                // No route to that one (not on this network): the others are still asked.
                            }
                        }
                    } catch (e: Exception) {
                        Log.i(TAG, "discovery failed on $network: ${e.message}")
                    }
                }
                val end = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(128)
                while (System.currentTimeMillis() < end) {
                    for (socket in sockets) {
                        val packet = DatagramPacket(buf, buf.size)
                        try {
                            socket.receive(packet)
                        } catch (_: SocketTimeoutException) {
                            continue
                        } catch (_: java.io.IOException) {
                            Thread.sleep(20)
                            continue
                        }
                        consoleOf(packet.address, buf.copyOf(packet.length))?.let { found[packet.address] = it }
                    }
                }
            } finally {
                sockets.forEach { it.close() }
            }
            return found.values.toList()
        }

        private fun consoleOf(address: InetAddress, reply: ByteArray): StreamingConsole? {
            if (reply.size < 7 || String(reply, 0, 5, Charsets.US_ASCII) != "GCCV!") return null
            return StreamingConsole(address, String(reply, 7, reply.size - 7, Charsets.UTF_8), reply[6].toInt() == 1)
        }

        /** What is at an address typed by hand. */
        sealed interface Probe {
            data class Found(val console: StreamingConsole) : Probe
            /** The device is there, but no game streams. */
            data object NotStreaming : Probe
            /** No answer: wrong address, or a network that keeps its devices apart. */
            data object NoAnswer : Probe
            data object ThisDevice : Probe
        }

        /** Asks [address] by a direct connection, which says more than a message without answer. */
        fun probe(context: Context, address: InetAddress): Probe {
            if (LocalNetworks.isOwn(address)) return Probe.ThisDevice
            return try {
                Socket().use { s ->
                    LocalNetworks.networkFor(context, address)?.bindSocket(s)
                    s.connect(InetSocketAddress(address, GamePadStreamServer.PORT), 2500)
                    s.soTimeout = 2500
                    writeMessage(s.getOutputStream(), "GCCV?".toByteArray(Charsets.US_ASCII))
                    val reply = try {
                        readMessage(DataInputStream(s.getInputStream()), 128)
                    } catch (_: Exception) {
                        null // An older version, which does not know this question.
                    }
                    Probe.Found(reply?.let { consoleOf(address, it) } ?: StreamingConsole(address, "Cemu", true))
                }
            } catch (e: java.net.ConnectException) {
                // "Refused" is an answer; a time out or no route is not.
                val refused = generateSequence<Throwable>(e) { it.cause }
                    .any { it is android.system.ErrnoException && it.errno == android.system.OsConstants.ECONNREFUSED }
                Log.i(TAG, "probe: $e")
                if (refused) Probe.NotStreaming else Probe.NoAnswer
            } catch (e: Exception) {
                Log.i(TAG, "probe: $e")
                Probe.NoAnswer
            }
        }

        private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(key, "HmacSHA256"))
                doFinal(data)
            }

        private fun readMessage(input: DataInputStream, max: Int): ByteArray {
            val header = ByteArray(4)
            input.readFully(header)
            val length = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).int
            if (length <= 0 || length > max) throw IllegalStateException("bad length")
            return ByteArray(length).also { input.readFully(it) }
        }

        private fun writeMessage(output: OutputStream, body: ByteArray) {
            val header = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(body.size).array()
            synchronized(output) {
                output.write(header + body)
                output.flush()
            }
        }
    }
}
