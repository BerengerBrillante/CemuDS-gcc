// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.os.Build
import android.util.Log
import java.io.DataInputStream
import java.io.EOFException
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Sends the GamePad screen to one device running Gaming Control Center, and takes its touches
 * back. Protocol: docs/GCC_GAMEPAD_STREAM.md (TCP 27016 for the session, UDP 27016 to be found).
 *
 * Nothing is sent before pairing (SPAKE2, same code math as Gaming Control Center's phone
 * controller), unless the mode without code was chosen on purpose.
 */
class GamePadStreamServer(
    private val listener: Listener,
    /** Tells one game from another: the devices remember their view for each. */
    private val gameId: Int = 0,
) {
    interface Listener {
        /** A device is paired: the maker of the devices' images, started if needed. Null if it cannot. */
        fun onDeviceReady(): GamePadSplitter?

        /** Whether some device shows a part of the TV ([StreamView]). */
        fun onTvWanted(wanted: Boolean) {}

        /** The last device left: stop encoding. */
        fun onDeviceGone()

        /** The device of this player (0-7) joined or left. */
        fun onPlayerJoined(player: Int)
        fun onPlayerLeft(player: Int)

        /** Its controller: Android key codes and axes, in the standard layout (StreamPads). */
        fun onKey(player: Int, keyCode: Int, isPressed: Boolean)
        fun onAxis(player: Int, axis: Int, value: Float)

        /** Touch on the stream image, x and y from 0 to 1. action: 0 down, 1 move, 2 up. */
        fun onTouch(action: Int, x: Float, y: Float)

        /** Gyroscope (rad/s) x, y, z then accelerometer (g) x, y, z of the device. */
        fun onMotion(player: Int, values: FloatArray)

        /** CemuDS-gcc: a command from the device's menu ([CMD_HOME]...). */
        fun onCommand(player: Int, command: Int, value: Int) {}
    }

    @Volatile
    private var running = false
    private var server: ServerSocket? = null
    private var discovery: DatagramSocket? = null
    private val random = SecureRandom()

    private val lock = Any()

    /** One device per player. */
    private val sessions = HashMap<Int, Session>()

    private val limiter = PairingLimiter(now = android.os.SystemClock::elapsedRealtime)

    /** Devices that are connected but not paired yet: no more than a few at a time. */
    private val pairing = Semaphore(MAX_PAIRING)

    fun start() {
        if (running) return
        running = true
        Thread(::acceptLoop, "GamePadStream-accept").start()
        Thread(::discoveryLoop, "GamePadStream-discovery").start()
    }

    fun stop() {
        running = false
        try { server?.close() } catch (_: Exception) {}
        try { discovery?.close() } catch (_: Exception) {}
        // Each session then leaves the list on its own thread, and tells the listener.
        synchronized(lock) { sessions.values.forEach { it.close() } }
        updateAudio()
    }

    // ---- The GamePad's sound, for the devices that play it (HELLO_AUDIO) ----

    /** The running audio thread's number; 0 when no device wants the sound. */
    @Volatile
    private var audioRun = 0
    private var lastAudioRun = 0

    /** Starts or stops taking the sound from the game, when devices come and go. */
    private fun updateAudio() = synchronized(lock) {
        val wanted = running && sessions.values.any { it.wantsAudio }
        if (wanted == (audioRun != 0)) return@synchronized
        audioRun = if (wanted) ++lastAudioRun else 0
        info.cemu.cemu.nativeinterface.NativeEmulation.setPadAudioStreaming(wanted)
        val run = audioRun
        if (wanted) Thread({ audioLoop(run) }, "GamePadStream-audio").start()
    }

    private fun audioLoop(run: Int) {
        val block = ByteArray(AUDIO_BLOCK_BYTES)
        while (audioRun == run) {
            if (!info.cemu.cemu.nativeinterface.NativeEmulation.readPadAudio(block, 200)) continue
            // Nothing to send while it is silent.
            if (block.all { it.toInt() == 0 }) continue
            synchronized(lock) { sessions.values.toList() }.forEach { it.sendAudio(block) }
        }
    }

    // ---- Discovery: "GCCV?" -> "GCCV!" mode, name ----

    private fun discoveryLoop() {
        try {
            val socket = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(PORT))
            }
            discovery = socket
            val buf = ByteArray(64)
            while (running) {
                val packet = DatagramPacket(buf, buf.size)
                socket.receive(packet)
                if (packet.length < 5 || String(buf, 0, 5, Charsets.US_ASCII) != "GCCV?") continue
                val reply = discoveryReply()
                socket.send(DatagramPacket(reply, reply.size, packet.socketAddress))
            }
        } catch (e: Exception) {
            if (running) Log.w(TAG, "discovery stopped: ${e.message}")
        }
    }

    private fun discoveryReply(): ByteArray {
        // Like Gaming Control Center's PONG: the model only in the mode without code.
        val name = if (GamePadStreamSettings.isWithoutCode()) Build.MODEL else "Cemu"
        return "GCCV!".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(VERSION.toByte(), if (GamePadStreamSettings.isWithoutCode()) 0 else 1) +
            name.take(40).toByteArray(Charsets.UTF_8)
    }

    // ---- Session ----

    private fun acceptLoop() {
        try {
            val socket = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(PORT))
            }
            server = socket
            while (running) {
                val client = socket.accept()
                if (!pairing.tryAcquire()) {
                    try { client.close() } catch (_: Exception) {}
                    continue
                }
                Thread({ handshake(client) }, "GamePadStream-client").start()
            }
        } catch (e: Exception) {
            if (running) Log.w(TAG, "server stopped: ${e.message}")
        }
    }

    private fun handshake(socket: Socket) {
        val address = socket.inetAddress
        var isPairing = true
        var session: Session? = null
        try {
            socket.tcpNoDelay = true
            // Android lets megabytes of images wait here, up to seconds of delay. Small, the late
            // images stay in our queue, which sees them and lowers the bit rate.
            socket.sendBufferSize = SEND_BUFFER
            try { socket.trafficClass = 0xA0 } catch (_: Exception) {}
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            if (limiter.isBlocked(address)) {
                socket.close()
                return
            }
            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val hello = readMessage(input)
            // The discovery question, for the networks that do not pass UDP messages.
            if (hello.size == 5 && String(hello, Charsets.US_ASCII) == "GCCV?") {
                writeMessage(output, discoveryReply())
                socket.close()
                return
            }
            if (hello.size < 8 || hello[0].toInt() != T_HELLO ||
                String(hello, 1, 4, Charsets.US_ASCII) != "GCCV" || hello[5].toInt() != VERSION
            ) {
                socket.close()
                return
            }
            val wantedPlayer = hello[7].toInt()
            if (wantedPlayer !in 0 until MAX_PLAYERS) {
                socket.close()
                return
            }

            val keys: Keys
            val proof: ByteArray
            if (GamePadStreamSettings.isWithoutCode()) {
                keys = Keys(null, null)
                proof = ByteArray(16)
            } else {
                val code = GamePadStreamSettings.code()
                val alea = ByteArray(64).also { random.nextBytes(it) }
                val (y, pB) = PhonePake.messageB(code, alea)
                writeMessage(output, byteArrayOf(T_PAKE_B.toByte()) + pB)
                val a = readMessage(input)
                if (a.size != 1 + 32 + 16 || a[0].toInt() != T_PAKE_A) {
                    socket.close()
                    return
                }
                if (!limiter.take(address)) {
                    socket.close()
                    return
                }
                val pA = a.copyOfRange(1, 33)
                val cA = a.copyOfRange(33, 49)
                val k = PhonePake.secretB(y, code, pA)
                val cles = k?.let { PhonePake.cles(PURPOSE_STREAM, pA, pB, it) }
                if (cles == null || !MessageDigest.isEqual(cles.cA, cA)) {
                    Log.i(TAG, "wrong pairing proof from $address")
                    socket.close()
                    return
                }
                limiter.succeeded(address)
                keys = Keys(hmac(cles.kmac, "video"), hmac(cles.kmac, "touch"))
                proof = cles.cB
            }

            isPairing = false
            pairing.release()
            socket.soTimeout = SILENCE_TIMEOUT_MS
            val wantsAudio = hello[6].toInt() and HELLO_AUDIO != 0
            val newSession = synchronized(lock) {
                // One device per player. A device that lost its Wi-Fi for a moment takes its place
                // back without waiting; another one gets a free player.
                val player = PlayerSeats.seatFor(
                    wantedPlayer, address, sessions.mapValues { it.value.socket.inetAddress }, MAX_PLAYERS,
                )
                if (player == null) {
                    Log.i(TAG, "no player left for $address")
                    return
                }
                val newSession = Session(socket, output, keys, player, wantsAudio)
                session = newSession
                sessions[player]?.close()
                sessions[player] = newSession
                // Told in the order it happened: a device that leaves and comes back at once
                // would otherwise lose its controller.
                listener.onPlayerJoined(player)
                newSession
            }
            val splitter = listener.onDeviceReady()
            if (splitter == null) {
                newSession.close()
                return
            }
            newSession.begin(splitter, proof)
            newSession.startWriter()
            updateAudio()
            newSession.requestKeyFrame()
            Log.i(TAG, "streaming the GamePad screen to $address, player ${newSession.player + 1}")
            newSession.readLoop(input)
        } catch (e: Exception) {
            if (e !is SocketException && e !is EOFException) Log.w(TAG, "session ended: $e")
        } finally {
            if (isPairing) pairing.release()
            try { socket.close() } catch (_: Exception) {}
            var wasLast = false
            synchronized(lock) {
                val entry = sessions.entries.firstOrNull { it.value.socket === socket }
                if (entry != null) {
                    sessions.remove(entry.key)
                    wasLast = sessions.isEmpty()
                    listener.onPlayerLeft(entry.key)
                }
            }
            updateAudio()
            session?.let {
                it.end()
                updateTv()
            }
            if (wasLast) listener.onDeviceGone()
        }
    }

    /** The vibration of this player (0-7), for their device. */
    fun sendRumble(player: Int, milliseconds: Int, amplitude: Int) {
        synchronized(lock) { sessions[player] }?.sendRumble(milliseconds, amplitude)
    }

    private class Scaling(val value: Int, val chosenAt: Long)

    @Volatile
    private var scaling: Scaling? = null

    /** How the image fills the devices' screens, as last chosen on this console. */
    fun setScaling(value: Int, chosenAt: Long) {
        val isNew = scaling?.chosenAt != chosenAt
        scaling = Scaling(value, chosenAt)
        // Only told by a device: sent back, two devices that differ would answer each other for ever.
        if (!isNew) return
        synchronized(lock) { sessions.values.toList() }.forEach { it.sendScaling() }
    }

    private class Split(val screen: SplitScreen, val isForAll: Boolean)

    @Volatile
    private var split: Split? = null

    /** How the game shares the TV. [isForAll]: the devices that chose no view take their part. */
    fun setSplit(screen: SplitScreen, isForAll: Boolean) {
        split = Split(screen, isForAll)
        synchronized(lock) { sessions.values.toList() }.forEach { it.sendSplit() }
    }

    fun hasPlayer(player: Int): Boolean = synchronized(lock) { player in sessions }

    private fun updateTv() = synchronized(lock) {
        listener.onTvWanted(sessions.values.any { it.view != StreamView.FULL })
    }

    /** A device may have come back while the last one was leaving. */
    fun hasDevices(): Boolean = synchronized(lock) { sessions.isNotEmpty() }

    private class Queued(val bytes: ByteArray, val queuedAt: Long) {
        val isImage get() = bytes[0].toInt() == T_VIDEO
    }

    private class Keys(val video: ByteArray?, val touch: ByteArray?)

    private inner class Session(
        val socket: Socket,
        val output: OutputStream,
        val keys: Keys,
        val player: Int,
        val wantsAudio: Boolean,
    ) {
        private var lastButtons = 0
        private val lastAxes = FloatArray(StreamPads.STANDARD_AXES.size)

        // What the device chose in its menu. Only its own thread writes them.
        @Volatile
        var view = StreamView.FULL
            private set
        private var zoom = true
        private var resolution = StreamResolution.P480
        private var colors = StreamColors()
        private val rate = StreamRate(GamePadStreamSettings.BIT_RATE)
        private var splitter: GamePadSplitter? = null

        /** Its own image. Null until the device is welcomed: nothing else may be sent before. */
        @Volatile
        private var image: GamePadSplitter.Output? = null
        private val encoder get() = image?.encoder

        private var sendCounter = 0L
        private var lastTouchCounter = 0L
        private val queue = ArrayBlockingQueue<Queued>(QUEUE_FRAMES)
        @Volatile
        private var closed = false
        // A device that joins only starts on a key frame.
        private var waitingKeyFrame = true

        private fun openOutput(from: GamePadSplitter, size: StreamResolution) =
            from.open(size.width, size.height, rate.current, view, zoom, ::sendVideo)
                .also { it.setColors(colors) }

        fun begin(from: GamePadSplitter, proof: ByteArray) {
            splitter = from
            val first = openOutput(from, resolution)
            val welcome = ByteBuffer.allocate(1 + 1 + 16 + 4).order(ByteOrder.LITTLE_ENDIAN)
                .put(T_WELCOME.toByte())
                .put(if (keys.video == null) 0 else 1)
                .put(proof)
                .putShort(first.encoder.width.toShort())
                .putShort(first.encoder.height.toShort())
                .array()
            synchronized(this) {
                send(welcome, important = true)
                // Before the game: the view may follow the player.
                val seat = ByteBuffer.allocate(1 + 4 + 1).order(ByteOrder.LITTLE_ENDIAN)
                    .put(T_PLAYER.toByte())
                    .putInt((++sendCounter).toInt())
                    .put(player.toByte())
                    .array()
                send(seat + mac(keys.video, seat), important = true)
                val game = ByteBuffer.allocate(1 + 4 + 4).order(ByteOrder.LITTLE_ENDIAN)
                    .put(T_GAME.toByte())
                    .putInt((++sendCounter).toInt())
                    .putInt(gameId)
                    .array()
                send(game + mac(keys.video, game), important = true)
                image = first
                sendScaling()
                sendSplit()
            }
        }

        /** Nothing before the welcome, which sends the last choice. */
        fun sendScaling() = synchronized(this) {
            val chosen = scaling
            if (image == null || chosen == null) return@synchronized
            val body = ByteBuffer.allocate(1 + 4 + 1 + 8).order(ByteOrder.LITTLE_ENDIAN)
                .put(T_SCALING.toByte())
                .putInt((++sendCounter).toInt())
                .put(chosen.value.toByte())
                .putLong(chosen.chosenAt)
                .array()
            send(body + mac(keys.video, body), important = true)
        }

        /** Nothing before the welcome, as [sendScaling]. */
        fun sendSplit() = synchronized(this) {
            val chosen = split
            if (image == null || chosen == null) return@synchronized
            val flags = (if (chosen.screen.isSideBySide) SPLIT_SIDE_BY_SIDE else 0) or
                (if (chosen.isForAll) SPLIT_FOR_ALL else 0)
            val body = ByteBuffer.allocate(1 + 4 + 1 + 1).order(ByteOrder.LITTLE_ENDIAN)
                .put(T_SPLIT.toByte())
                .putInt((++sendCounter).toInt())
                .put(chosen.screen.toMask().toByte())
                .put(flags.toByte())
                .array()
            send(body + mac(keys.video, body), important = true)
        }

        fun requestKeyFrame() {
            encoder?.requestKeyFrame()
        }

        private fun changeResolution(wanted: StreamResolution) {
            val old = image ?: return
            if (wanted == resolution) return
            val new = try {
                openOutput(splitter ?: return, wanted)
            } catch (e: Exception) {
                // This console cannot: the image stays as it is.
                Log.w(TAG, "size refused: $e")
                return
            }
            resolution = wanted
            synchronized(this) {
                image = new
                // The images still waiting are of the old size.
                queue.removeIf { it.isImage }
                waitingKeyFrame = true
                val body = ByteBuffer.allocate(1 + 4 + 4).order(ByteOrder.LITTLE_ENDIAN)
                    .put(T_SIZE.toByte())
                    .putInt((++sendCounter).toInt())
                    .putShort(new.encoder.width.toShort())
                    .putShort(new.encoder.height.toShort())
                    .array()
                send(body + mac(keys.video, body), important = true)
            }
            old.close()
            new.encoder.requestKeyFrame()
            Log.i(TAG, "player ${player + 1}: ${wanted.width} x ${wanted.height}")
        }

        private fun changeView(value: Int) {
            val (newView, newZoom) = StreamView.ofCommand(value)
            view = newView
            zoom = newZoom
            // The TV first: the part is then cut from it.
            updateTv()
            image?.setView(newView, newZoom)
        }

        /** The device left: its image is no longer made. */
        fun end() {
            close()
            synchronized(this) { image.also { image = null } }?.close()
        }

        fun startWriter() {
            Thread({
                var isWelcomed = false
                try {
                    while (!closed) {
                        val message = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                        writeMessage(output, message.bytes)
                        if (!isWelcomed) {
                            isWelcomed = true
                            // Not before: the device refuses any sound that comes before the welcome.
                            if (wantsAudio) Thread(::audioWriter, "GamePadStream-audio-writer").start()
                        }
                        val waited = (System.nanoTime() - message.queuedAt) / 1_000_000
                        applyRate(rate.onSent(waited))
                    }
                } catch (_: Exception) {
                    close()
                }
            }, "GamePadStream-writer").start()
        }

        private fun applyRate(bitRate: Int?) {
            if (bitRate == null) return
            Log.i(TAG, "bit rate: ${bitRate / 1000} kbit/s")
            encoder?.setBitRate(bitRate)
        }

        // Numbered and queued under the same lock: a vibration sent meanwhile would otherwise pass
        // in front, and the device would refuse the image as an old one.
        @Synchronized
        fun sendVideo(source: GamePadEncoder, data: ByteArray, isConfig: Boolean, isKey: Boolean, ptsUs: Long) {
            if (source !== encoder) return
            // After a dropped frame, only a key frame can be decoded again.
            if (waitingKeyFrame && !isKey && !isConfig) return
            if (isKey) {
                // The decoder needs the configuration before a key frame.
                source.config?.let { if (!isConfig) send(videoMessage(it, FLAG_CONFIG, ptsUs), important = true) }
                waitingKeyFrame = false
            }
            val flags = (if (isConfig) FLAG_CONFIG else 0) or (if (isKey) FLAG_KEY else 0)
            if (!send(videoMessage(data, flags, ptsUs), important = isConfig)) {
                // Too slow a Wi-Fi: drop until the next key frame instead of falling behind.
                waitingKeyFrame = true
                queue.clear()
                applyRate(rate.onLate())
                encoder?.requestKeyFrame()
            }
        }

        // Its own queue, thread and counter: the sound never waits behind the images.
        private val audioQueue = ArrayBlockingQueue<ByteArray>(QUEUE_AUDIO)
        private var audioCounter = 0

        /** Called by the audio thread only. */
        fun sendAudio(pcm: ByteArray) {
            if (closed || !wantsAudio) return
            val body = ByteBuffer.allocate(1 + 4 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
                .put(T_AUDIO.toByte())
                .putInt(++audioCounter)
                .put(pcm)
                .array()
            val message = body + mac(keys.video, body)
            // Too slow a Wi-Fi: the oldest sound goes, not the newest.
            while (!audioQueue.offer(message)) audioQueue.poll()
        }

        private fun audioWriter() {
            try {
                while (!closed) {
                    val message = audioQueue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                    writeMessage(output, message)
                }
            } catch (_: Exception) {
                close()
            }
        }

        /** The game's vibration, for the device's motor ([milliseconds] 0: stop). */
        @Synchronized
        fun sendRumble(milliseconds: Int, amplitude: Int) {
            if (encoder == null) return
            val body = ByteBuffer.allocate(1 + 4 + 4 + 1).order(ByteOrder.LITTLE_ENDIAN)
                .put(T_RUMBLE.toByte())
                .putInt((++sendCounter).toInt())
                .putInt(milliseconds)
                .put(amplitude.coerceIn(0, 255).toByte())
                .array()
            send(body + mac(keys.video, body), important = true)
        }

        private fun videoMessage(data: ByteArray, flags: Int, ptsUs: Long): ByteArray {
            val body = ByteBuffer.allocate(1 + 4 + 1 + 8 + data.size).order(ByteOrder.LITTLE_ENDIAN)
                .put(T_VIDEO.toByte())
                .putInt((++sendCounter).toInt())
                .put(flags.toByte())
                .putLong(ptsUs)
                .put(data)
                .array()
            return body + mac(keys.video, body)
        }

        @Synchronized
        fun send(message: ByteArray, important: Boolean): Boolean {
            if (closed) return false
            val queued = Queued(message, System.nanoTime())
            if (queue.offer(queued)) return true
            if (!important) return false
            // Images are lost here: the next ones cannot be decoded before a key frame.
            queue.clear()
            waitingKeyFrame = true
            encoder?.requestKeyFrame()
            return queue.offer(queued)
        }

        fun readLoop(input: DataInputStream) {
            while (!closed) {
                val m = readMessage(input)
                if (m.isEmpty()) continue
                when (m[0].toInt()) {
                    T_TOUCH -> {
                        if (m.size != 1 + 4 + 1 + 2 + 2 + 8 || !checkMac(m)) continue
                        val b = ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN)
                        val counter = b.getInt(1).toLong() and 0xFFFFFFFFL
                        if (counter <= lastTouchCounter) continue
                        lastTouchCounter = counter
                        val action = m[5].toInt()
                        val x = (b.getShort(6).toInt() and 0xFFFF) / 65535f
                        val y = (b.getShort(8).toInt() and 0xFFFF) / 65535f
                        // A part of the TV is not a touch screen; a finger is still lifted.
                        if (action == 2 || action in 0..1 && view == StreamView.FULL) listener.onTouch(action, x, y)
                    }

                    T_KEYFRAME -> {
                        if (m.size != 1 + 4 + 8 || !checkMac(m)) continue
                        val counter = ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN).getInt(1).toLong() and 0xFFFFFFFFL
                        if (counter <= lastTouchCounter) continue
                        lastTouchCounter = counter
                        encoder?.requestKeyFrame()
                    }

                    T_MOTION -> {
                        if (m.size != 1 + 4 + 24 + 8 || !checkMac(m)) continue
                        val b = ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN)
                        val counter = b.getInt(1).toLong() and 0xFFFFFFFFL
                        if (counter <= lastTouchCounter) continue
                        lastTouchCounter = counter
                        val motion = FloatArray(6) { b.getFloat(5 + 4 * it) }
                        // A value that is not a number would stay in Cemu's motion for good.
                        if (motion.all { it.isFinite() }) listener.onMotion(player, motion)
                    }

                    T_INPUT -> {
                        val n = StreamPads.STANDARD_AXES.size
                        if (m.size != 1 + 4 + 4 + 2 * n + 8 || !checkMac(m)) continue
                        val b = ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN)
                        val counter = b.getInt(1).toLong() and 0xFFFFFFFFL
                        if (counter <= lastTouchCounter) continue
                        lastTouchCounter = counter
                        applyInput(b.getInt(5), FloatArray(n) { b.getShort(9 + 2 * it) / 32767f })
                    }

                    T_COMMAND -> {
                        if (m.size != 1 + 4 + 1 + 4 + 8 || !checkMac(m)) continue
                        val b = ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN)
                        val counter = b.getInt(1).toLong() and 0xFFFFFFFFL
                        if (counter <= lastTouchCounter) continue
                        lastTouchCounter = counter
                        val command = m[5].toInt()
                        val value = b.getInt(6)
                        when (command) {
                            CMD_RESOLUTION -> changeResolution(StreamResolution.ofHeight(value))
                            CMD_BIT_RATE -> encoder?.setBitRate(
                                rate.setMax(value.coerceIn(500_000, GamePadStreamSettings.MAX_BIT_RATE)),
                            )
                            CMD_VIEW -> changeView(value)
                            CMD_COLORS -> {
                                colors = StreamColors.ofCommand(value)
                                image?.setColors(colors)
                            }
                            else -> listener.onCommand(player, command, value)
                        }
                    }

                    // Keeps the session alive both ways (the device also stops waiting).
                    T_PING -> send(byteArrayOf(T_PING.toByte()), important = false)
                    T_BYE -> return
                }
            }
        }

        /** Sends Cemu what changed since the last state. */
        private fun applyInput(buttons: Int, axes: FloatArray) {
            StreamPads.STANDARD_KEYS.forEachIndexed { i, key ->
                val bit = 1 shl i
                if ((buttons xor lastButtons) and bit != 0) {
                    listener.onKey(player, key, buttons and bit != 0)
                }
            }
            lastButtons = buttons
            axes.forEachIndexed { i, value ->
                if (value != lastAxes[i]) {
                    listener.onAxis(player, StreamPads.STANDARD_AXES[i], value.coerceIn(-1f, 1f))
                    lastAxes[i] = value
                }
            }
        }

        private fun checkMac(m: ByteArray): Boolean {
            val key = keys.touch ?: return true
            val n = m.size - 8
            return MessageDigest.isEqual(hmac(key, m.copyOf(n)).copyOf(8), m.copyOfRange(n, m.size))
        }

        fun close() {
            if (closed) return
            closed = true
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun mac(key: ByteArray?, body: ByteArray): ByteArray =
        if (key == null) ByteArray(8) else hmac(key, body).copyOf(8)

    companion object {
        private const val TAG = "GamePadStream"
        const val PORT = 27016
        private const val SEND_BUFFER = 64 * 1024
        const val VERSION = 1

        const val T_HELLO = 1
        const val T_PAKE_B = 2
        const val T_PAKE_A = 3
        const val T_WELCOME = 4
        const val T_VIDEO = 5
        const val T_TOUCH = 6
        const val T_KEYFRAME = 7
        const val T_PING = 8
        const val T_BYE = 9
        const val T_INPUT = 10
        const val T_MOTION = 11
        const val T_RUMBLE = 12
        /** CemuDS-gcc: device -> console, a command from the device's menu. */
        const val T_COMMAND = 13
        /** CemuDS-gcc: console -> device, the GamePad's sound (48 kHz, stereo, 16 bits). */
        const val T_AUDIO = 14

        /** CemuDS-gcc: console -> device, the next images have this size (width, height). */
        const val T_SIZE = 15

        /** CemuDS-gcc: console -> device, a number that tells this game from the others. */
        const val T_GAME = 16

        /** CemuDS-gcc: console -> device, the player it became: the one it asked for may be taken. */
        const val T_PLAYER = 17

        /** CemuDS-gcc: console -> device, how to fill its screen, and when this was chosen. */
        const val T_SCALING = 18

        /** CemuDS-gcc: console -> device, the players (one bit each), and the SPLIT_ flags. */
        const val T_SPLIT = 19
        const val SPLIT_SIDE_BY_SIDE = 1
        const val SPLIT_FOR_ALL = 2

        /** Flag of HELLO's 7th byte: this device plays the GamePad's sound. */
        const val HELLO_AUDIO = 1

        /** 12 ms, the size of Cemu's own audio blocks. */
        const val AUDIO_BLOCK_BYTES = 48 * 12 * 4

        /** Presses (value 1) or releases (0) the Wii U Home button. */
        const val CMD_HOME = 1
        /** Recentres the motion. */
        const val CMD_RECENTER = 2
        /** GamePad sound, 0 to 100. */
        const val CMD_PAD_VOLUME = 3
        /** Image quality: bit rate in bits per second. */
        const val CMD_BIT_RATE = 4
        /** The device's position now is the motion's centre, kept for this game. */
        const val CMD_SET_CENTRE = 5
        /** Back to the usual centre for this game. */
        const val CMD_CLEAR_CENTRE = 6
        /** Swaps the TV and the GamePad screens between the console and the device. */
        const val CMD_SWAP_SCREENS = 7
        /** Sound of the device: 1 the whole game, 0 only that of the screen it shows. */
        const val CMD_WHOLE_SOUND = 8
        /** Image height: that of a [StreamResolution]. */
        const val CMD_RESOLUTION = 9
        /** What the device shows: [StreamView.toCommand]. */
        const val CMD_VIEW = 10
        /** Sensitivity of the motion, in percent. */
        const val CMD_SENSITIVITY = 11
        /** How the device fills its screen: NativeSettings.FullscreenScaling. */
        const val CMD_SCALING = 12
        /** Colours of the device's image: [StreamColors.toCommand]. */
        const val CMD_COLORS = 14

        /** The commands about the GamePad's motion. */
        val MOTION_COMMANDS = setOf(CMD_RECENTER, CMD_SET_CENTRE, CMD_CLEAR_CENTRE, CMD_SENSITIVITY)

        const val MAX_PLAYERS = 8

        const val FLAG_CONFIG = 1
        const val FLAG_KEY = 2

        /** SPAKE2 purpose byte: 0 and 1 are Gaming Control Center's join and forget. */
        const val PURPOSE_STREAM = 2

        private const val MAX_PAIRING = 8
        private const val HANDSHAKE_TIMEOUT_MS = 5_000
        private const val SILENCE_TIMEOUT_MS = 10_000
        private const val QUEUE_FRAMES = 6
        private const val QUEUE_AUDIO = 6
        private const val MAX_INCOMING = 1024

        private fun hmac(key: ByteArray, text: String): ByteArray =
            hmac(key, text.toByteArray(Charsets.US_ASCII))

        private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(key, "HmacSHA256"))
                doFinal(data)
            }

        /** Message: length (4, little-endian) then the body. */
        private fun readMessage(input: DataInputStream): ByteArray {
            val header = ByteArray(4)
            input.readFully(header)
            val length = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).int
            if (length < 0 || length > MAX_INCOMING) throw SocketException("message too long")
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
