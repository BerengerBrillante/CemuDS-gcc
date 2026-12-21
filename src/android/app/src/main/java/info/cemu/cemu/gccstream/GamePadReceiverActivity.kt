// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import java.net.Inet4Address
import java.net.InetAddress
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import info.cemu.cemu.common.ui.components.ActivityContent
import info.cemu.cemu.common.ui.localization.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "WiiU GamePad Player N" in the games list: this device plays as player N of a console that
 * streams its GamePad screen. It shows the image, and sends back its touches and its controller.
 */
class GamePadReceiverActivity : ComponentActivity() {
    private sealed interface State {
        object Searching : State
        data class AskCode(val console: StreamingConsole, val wrongCode: Boolean) : State
        data class Connecting(val console: StreamingConsole) : State
        data class Playing(val width: Int, val height: Int) : State
    }

    private var state by mutableStateOf<State>(State.Searching)
    private var consoles by mutableStateOf(emptyList<StreamingConsole>())
    private var receiver: GamePadReceiver? = null
    private val sensors by lazy { ReceiverSensors(this) { display?.rotation ?: android.view.Surface.ROTATION_0 } }
    private val player by lazy { intent.getIntExtra(EXTRA_PLAYER, 0) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent {
            ActivityContent {
                when (val s = state) {
                    State.Searching -> SearchScreen()
                    is State.AskCode -> CodeDialog(s)
                    is State.Connecting -> Busy(tr("Connecting to {0}…", s.console.name))
                    is State.Playing -> PlayScreen(s)
                }
            }
        }
    }

    override fun onDestroy() {
        sensors.stop()
        receiver?.stop()
        receiver = null
        super.onDestroy()
    }

    // ---- Screens ----

    /** Address typed by hand, also asked at each search. */
    private var typedAddress by mutableStateOf<InetAddress?>(null)

    /** The gateways of the current networks: on a hotspot, the console that made it. */
    private fun gateways(): List<InetAddress> {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        @Suppress("DEPRECATION")
        return cm.allNetworks.flatMap { network ->
            cm.getLinkProperties(network)?.routes.orEmpty()
                .filter { it.isDefaultRoute && it.gateway is Inet4Address }
                .mapNotNull { it.gateway }
        }.distinct()
    }

    @Composable
    private fun SearchScreen() {
        LaunchedEffect(Unit) {
            while (state == State.Searching) {
                val extra = gateways() + listOfNotNull(typedAddress)
                consoles = withContext(Dispatchers.IO) { GamePadReceiver.discover(extra) }
            }
        }
        var showAddressDialog by remember { mutableStateOf(false) }
        if (showAddressDialog) {
            AddressDialog(onDismiss = { showAddressDialog = false })
        }
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(tr("WiiU GamePad Player {0}", player + 1), style = MaterialTheme.typography.headlineMedium)
            Text(tr("Looking for a console streaming its GamePad screen (Controller settings, \"Show the second screen on it\")…"))
            consoles.forEach { console ->
                Text(
                    text = console.name + "  (" + console.address.hostAddress + ")",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { choose(console) }
                        .padding(12.dp),
                )
            }
            if (consoles.isEmpty()) CircularProgressIndicator()
            WifiDirectConsoles()
            TextButton(onClick = { showAddressDialog = true }) {
                Text(tr("Enter the console's address"))
            }
        }
    }

    @Composable
    private fun AddressDialog(onDismiss: () -> Unit) {
        var text by remember { mutableStateOf(typedAddress?.hostAddress ?: "") }
        val valid = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""").matchEntire(text)
            ?.groupValues?.drop(1)?.all { it.toInt() <= 255 } == true
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(tr("Console's address")) },
            text = {
                Column {
                    Text(tr("Shown on the console, under \"Show the second screen on it\"."))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { value -> text = value.filter { it.isDigit() || it == '.' }.take(15) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    typedAddress = InetAddress.getByName(text)
                    onDismiss()
                }) { Text(tr("Search")) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
        )
    }

    @Composable
    private fun CodeDialog(s: State.AskCode) {
        var code by remember { mutableStateOf(savedCode(s.console)?.toString() ?: "") }
        AlertDialog(
            onDismissRequest = { state = State.Searching },
            title = { Text(tr("Pairing code")) },
            text = {
                Column {
                    Text(
                        if (s.wrongCode) tr("Wrong code. The code is shown on the console's screen while the game waits, and in General settings, GamePad position.")
                        else tr("The code is shown on the console's screen while the game waits, and in General settings, GamePad position.")
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { value -> code = value.filter { it.isDigit() }.take(6) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = code.length == 6, onClick = { connect(s.console, code.toInt()) }) {
                    Text(tr("Connect"))
                }
            },
            dismissButton = { TextButton(onClick = { state = State.Searching }) { Text(tr("Cancel")) } },
        )
    }

    @Composable
    private fun Busy(text: String) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator()
            Text(text, modifier = Modifier.padding(16.dp))
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Composable
    private fun PlayScreen(s: State.Playing) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(
                modifier = Modifier.aspectRatio(s.width.toFloat() / s.height),
                factory = { context ->
                    SurfaceView(context).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) {
                                receiver?.setSurface(holder.surface)
                            }

                            override fun surfaceChanged(holder: SurfaceHolder, f: Int, w: Int, h: Int) {}

                            override fun surfaceDestroyed(holder: SurfaceHolder) {
                                receiver?.setSurface(null)
                            }
                        })
                        setOnTouchListener { view, event ->
                            val action = when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> 0
                                MotionEvent.ACTION_MOVE -> 1
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 2
                                else -> return@setOnTouchListener true
                            }
                            receiver?.sendTouch(action, event.x / view.width, event.y / view.height)
                            true
                        }
                    }
                },
            )
        }
    }

    // ---- Session ----

    private fun choose(console: StreamingConsole) {
        if (!console.needsCode) {
            connect(console, 0)
            return
        }
        // A known code (saved, or typed to join the Wi-Fi Direct network) is not asked again.
        val known = savedCode(console) ?: WifiDirect.lastCode
        if (known != null) {
            connect(console, known)
            return
        }
        state = State.AskCode(console, wrongCode = false)
    }

    /** [retry]: back after a lost session, so it keeps trying until the user leaves. */
    private fun connect(console: StreamingConsole, code: Int, retry: Boolean = false) {
        state = State.Connecting(console)
        receiver?.stop()
        var wasPlaying = retry
        val r = GamePadReceiver(console, player, code, object : GamePadReceiver.Listener {
            override fun onConnected(width: Int, height: Int) {
                if (console.needsCode) saveCode(console, code)
                wasPlaying = true
                runOnUiThread {
                    state = State.Playing(width, height)
                    receiver?.let { sensors.start(it) }
                }
            }

            override fun onRumble(milliseconds: Int, amplitude: Int) =
                sensors.vibrate(milliseconds, amplitude)

            override fun onDisconnected(reason: GamePadReceiver.Reason?) {
                runOnUiThread {
                    sensors.stop()
                    if (receiver == null || isFinishing) return@runOnUiThread
                    receiver = null
                    when {
                        reason == GamePadReceiver.Reason.WRONG_CODE ->
                            state = State.AskCode(console, wrongCode = true)
                        // Lost while playing (Wi-Fi hiccup, game reloading): try again by itself.
                        wasPlaying -> {
                            state = State.Connecting(console)
                            window.decorView.postDelayed({
                                if (!isFinishing && state is State.Connecting && receiver == null) {
                                    connect(console, code, retry = true)
                                }
                            }, 1000)
                        }
                        else -> state = State.Searching
                    }
                }
            }
        })
        receiver = r
        r.start()
    }

    private fun prefs() = getSharedPreferences("gcc_gamepad_receiver", Context.MODE_PRIVATE)

    // Remembered per console name: Android may change the address, the name stays.
    private fun savedCode(console: StreamingConsole): Int? =
        prefs().getInt("code_" + console.name, 0).takeIf { it in 100000..999999 }

    private fun saveCode(console: StreamingConsole, code: Int) =
        prefs().edit().putInt("code_" + console.name, code).apply()

    // ---- Controller: sent in the standard layout (see StreamPads) ----

    private var buttons = 0
    private val axes = FloatArray(StreamPads.STANDARD_AXES.size)

    private fun isController(source: Int) =
        source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK ||
            source and InputDevice.SOURCE_DPAD == InputDevice.SOURCE_DPAD

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val r = receiver
        if (state !is State.Playing || r == null || !isController(event.source)) return super.dispatchKeyEvent(event)
        if (event.keyCode == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        val down = event.action == KeyEvent.ACTION_DOWN
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return true
        val value = if (down) 1f else 0f
        when (event.keyCode) {
            // The triggers and the directions always go as axes.
            KeyEvent.KEYCODE_BUTTON_L2 -> axes[4] = value
            KeyEvent.KEYCODE_BUTTON_R2 -> axes[5] = value
            KeyEvent.KEYCODE_DPAD_LEFT -> axes[6] = if (down) -1f else 0f
            KeyEvent.KEYCODE_DPAD_RIGHT -> axes[6] = value
            KeyEvent.KEYCODE_DPAD_UP -> axes[7] = if (down) -1f else 0f
            KeyEvent.KEYCODE_DPAD_DOWN -> axes[7] = value
            else -> {
                val i = StreamPads.STANDARD_KEYS.indexOf(event.keyCode)
                if (i < 0) return super.dispatchKeyEvent(event)
                buttons = if (down) buttons or (1 shl i) else buttons and (1 shl i).inv()
            }
        }
        r.sendInput(buttons, axes)
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val r = receiver
        if (state !is State.Playing || r == null || !isController(event.source) ||
            event.action != MotionEvent.ACTION_MOVE
        ) return super.dispatchGenericMotionEvent(event)
        fun axis(vararg codes: Int): Float {
            val device = event.device ?: return 0f
            val code = codes.firstOrNull { device.getMotionRange(it, event.source) != null } ?: return 0f
            return event.getAxisValue(code)
        }
        axes[0] = axis(MotionEvent.AXIS_X)
        axes[1] = axis(MotionEvent.AXIS_Y)
        axes[2] = axis(MotionEvent.AXIS_Z, MotionEvent.AXIS_RX)
        axes[3] = axis(MotionEvent.AXIS_RZ, MotionEvent.AXIS_RY)
        axes[4] = maxOf(axis(MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE), 0f)
        axes[5] = maxOf(axis(MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS), 0f)
        if (event.device?.getMotionRange(MotionEvent.AXIS_HAT_X, event.source) != null) {
            axes[6] = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            axes[7] = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        }
        r.sendInput(buttons, axes)
        return true
    }

    companion object {
        const val EXTRA_PLAYER = "player"

        fun intent(context: Context, player: Int) =
            Intent(context, GamePadReceiverActivity::class.java).putExtra(EXTRA_PLAYER, player)
    }
}
