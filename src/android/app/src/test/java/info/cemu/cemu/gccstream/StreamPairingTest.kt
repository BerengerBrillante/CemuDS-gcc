// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The real pairing over real sockets. Without Android, GamePadStreamSettings.code() is 0. */
class StreamPairingTest {
    private val local = InetAddress.getLoopbackAddress()

    private fun Socket.send(body: ByteArray) {
        getOutputStream().write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(body.size).array() + body)
    }

    private fun Socket.receive(): ByteArray? = try {
        val input = DataInputStream(getInputStream())
        val header = ByteArray(4).also { input.readFully(it) }
        ByteArray(ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).int).also { input.readFully(it) }
    } catch (_: java.io.IOException) {
        null
    }

    private fun hello(): Socket {
        var socket: Socket? = null
        for (i in 1..50) {
            try { socket = Socket(local, GamePadStreamServer.PORT); break } catch (_: Exception) { Thread.sleep(50) }
        }
        return socket!!.apply {
            soTimeout = 3000
            send(byteArrayOf(1) + "GCCV".toByteArray() + byteArrayOf(1, 0, 0))
        }
    }

    /** False when the console does not even offer to pair. */
    private fun pair(code: Int): Boolean = hello().use { socket ->
        val b = socket.receive() ?: return false
        val exchange = PhonePake.demarrer(code, ByteArray(64) { (it * 7).toByte() })
        val keys = exchange.finir(GamePadStreamServer.PURPOSE_STREAM, b.copyOfRange(1, 33))!!
        socket.send(byteArrayOf(3) + exchange.pA + keys.cA)
        assertNull(socket.receive())
        true
    }

    @Test
    fun onlyTheRightCodeJoinsAndGuessesAreLimited() {
        val joined = LinkedBlockingQueue<Int>()
        val server = GamePadStreamServer(object : GamePadStreamServer.Listener {
            override fun onDeviceReady(attach: (GamePadEncoder) -> Unit) = false
            override fun onDeviceGone() {}
            override fun onPlayerJoined(player: Int) { joined += player }
            override fun onPlayerLeft(player: Int) {}
            override fun onKey(player: Int, keyCode: Int, isPressed: Boolean) {}
            override fun onAxis(player: Int, axis: Int, value: Float) {}
            override fun onTouch(action: Int, x: Float, y: Float) {}
            override fun onMotion(values: FloatArray) {}
        })
        server.start()
        try {
            pair(0)
            assertEquals(0, joined.poll(3, TimeUnit.SECONDS))
            val offered = (1..8).map { pair(100000 + it) }
            assertEquals(List(5) { true } + List(3) { false }, offered)
            assertEquals("the right code waits too", false, pair(0))
            assertNull(joined.poll())
        } finally {
            server.stop()
        }
    }

    /** A console that lets the device in at once, without any code. */
    private fun joinConsoleWithoutCode(needsCode: Boolean): String {
        val result = LinkedBlockingQueue<String>()
        ServerSocket().use { console ->
            console.reuseAddress = true
            console.bind(InetSocketAddress(local, GamePadStreamServer.PORT))
            Thread {
                console.accept().use { socket ->
                    socket.receive()
                    socket.send(byteArrayOf(4, 0) + ByteArray(16) + byteArrayOf(0x50, 3, 0xE0.toByte(), 1))
                    socket.receive()
                }
            }.start()
            val receiver = GamePadReceiver(StreamingConsole(local, "Cemu", needsCode), 0, 123456, object : GamePadReceiver.Listener {
                override fun onConnected(width: Int, height: Int) { result += "connected ${width}x$height" }
                override fun onDisconnected(reason: GamePadReceiver.Reason?) { result += "ended $reason" }
            })
            receiver.start()
            return result.poll(5, TimeUnit.SECONDS).also { receiver.stop() }!!
        }
    }

    @Test
    fun aConsoleCannotSkipTheCodeItAnnounced() =
        assertEquals("ended WRONG_CODE", joinConsoleWithoutCode(needsCode = true))

    @Test
    fun aConsoleWithoutCodeStillWorks() =
        assertEquals("connected 848x480", joinConsoleWithoutCode(needsCode = false))
}
