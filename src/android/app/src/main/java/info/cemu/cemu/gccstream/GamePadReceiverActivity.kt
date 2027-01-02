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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import info.cemu.cemu.common.ui.components.ActivityContent
import info.cemu.cemu.common.ui.components.ScreenContent
import info.cemu.cemu.common.ui.components.SettingsColumns
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.emulation.input.MultiFingerDoubleTap
import info.cemu.cemu.nativeinterface.NativeSettings.FullscreenScaling
import info.cemu.cemu.settings.general.PAD_SCALINGS
import info.cemu.cemu.settings.general.padScalingToString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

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
    // CemuDS-gcc: can change from the menu (the device then joins as another player). Kept for the next time.
    private var player by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player = prefs().getInt(PREF_PLAYER, 0).coerceIn(0, 7)
        sensors.strength = prefs().getFloat(PREF_VIBRATION, 1f)
        scaling = prefs().getInt(PREF_SCALING, FullscreenScaling.KEEP_ASPECT_RATIO)
        colors = StreamColors.ofCommand(prefs().getInt(PREF_COLORS, StreamColors().toCommand()))
        touchMode = TouchControlsMode.of(prefs().getInt(PREF_TOUCH_CONTROLS, 0))
        hasController = ReceiverTouchControls.hasController()
        getSystemService(android.hardware.input.InputManager::class.java)?.registerInputDeviceListener(controllerWatcher, null)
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
                    is State.Playing -> {
                        PlayScreen(s)
                        androidx.activity.compose.BackHandler {
                            if (menuOpen && menuPage != MenuPage.MAIN) {
                                menuPage = if (menuPage == MenuPage.COLORS) MenuPage.DISPLAY else MenuPage.MAIN
                            } else {
                                menuPage = MenuPage.MAIN
                                menuOpen = !menuOpen
                            }
                        }
                        if (menuOpen) PlayMenu()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        getSystemService(android.hardware.input.InputManager::class.java)?.unregisterInputDeviceListener(controllerWatcher)
        GamePadStreamSettings.wifiLock?.release()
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

    /**
     * Every address of the local networks (at most 254 each), this device's own hotspot included:
     * some consoles never receive the message sent to everybody, but answer when asked directly.
     */
    private fun neighbours(): List<InetAddress> = LocalNetworks.all()
        .filter { it.address.isSiteLocalAddress && !it.isWifiDirect }
        .flatMap { LocalNetworks.neighbours(it.address, it.prefix) }
        .distinct()

    /** Why the last try did not work, shown on the search screen. */
    private var problem by mutableStateOf<String?>(null)

    @Composable
    private fun SearchScreen() {
        var typedProblem by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) {
            var round = 0
            while (state == State.Searching) {
                // One by one only now and then, and while nothing is found: it is a lot of messages.
                val oneByOne = if (consoles.isEmpty() && round++ % 5 == 0) neighbours() else emptyList()
                val extra = gateways() + listOfNotNull(typedAddress) + oneByOne
                val answered = withContext(Dispatchers.IO) { GamePadReceiver.discover(applicationContext, extra) }
                // The address typed by hand did not answer: a direct connection tells why.
                val typed = typedAddress?.takeIf { address -> answered.none { it.address == address } }
                val probe = typed?.let { withContext(Dispatchers.IO) { GamePadReceiver.probe(applicationContext, it) } }
                typedProblem = when (probe) {
                    GamePadReceiver.Companion.Probe.ThisDevice ->
                        tr("This is this device's own address: type the address of the console that runs the game.")
                    GamePadReceiver.Companion.Probe.NotStreaming ->
                        tr("The console is there, but no game is streaming: start a game on it, with \"Stream out\" on.")
                    GamePadReceiver.Companion.Probe.NoAnswer ->
                        tr("No answer from this address. Check it, or this network keeps its devices apart: then use \"No Wi-Fi around?\".")
                    else -> null
                }
                consoles = answered + listOfNotNull((probe as? GamePadReceiver.Companion.Probe.Found)?.console)
            }
        }
        var showAddressDialog by remember { mutableStateOf(false) }
        problem?.let { why -> LaunchedEffect(why) { kotlinx.coroutines.delay(15_000); problem = null } }
        if (showAddressDialog) {
            AddressDialog(onDismiss = { showAddressDialog = false })
        }
        ScreenContent(appBarText = tr("Create a WiiU Gamepad"), navigateBack = ::finish) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                if (consoles.isEmpty()) CircularProgressIndicator(Modifier.size(24.dp))
                Text(
                    tr("Looking for a console streaming its GamePad screen (Settings, Emulated devices, Wii U GamePad, Stream out)…"),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            problem?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 12.dp))
            }
            SettingsColumns(
                left = {
                    ConnectionFrame(tr("Without pairing code")) {
                        Text(tr("Anybody on this network can then watch the screen and touch it."))
                        FoundConsoles(consoles.filter { !it.needsCode })
                    }
                    ConnectionFrame(tr("No Wi-Fi around?")) { WifiDirectConsoles(::savedCode) }
                },
                right = {
                    ConnectionFrame(tr("With a pairing code")) {
                        Text(tr("The code is shown on the console's screen while the game waits, and in Settings, Emulated devices, Wii U GamePad."))
                        FoundConsoles(consoles.filter { it.needsCode })
                    }
                    ConnectionFrame(tr("Console's address")) {
                        Text(tr("Shown on the console, under Wii U GamePad."))
                        val own = LocalNetworks.all().filter { !it.isWifiDirect }.map { it.address.hostAddress }
                        if (consoles.isEmpty() && own.isNotEmpty()) {
                            Text(tr("This device's address: {0}. Both devices must be on the same network: their addresses start the same way.", own.joinToString(", ")))
                        }
                        typedAddress?.hostAddress?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                        typedProblem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Button(onClick = { showAddressDialog = true }) { Text(tr("Enter the console's address")) }
                    }
                },
            )
        }
    }

    /** The consoles that answered: a tap connects to one. */
    @Composable
    private fun FoundConsoles(found: List<StreamingConsole>) {
        found.forEach { console ->
            Button(onClick = { choose(console) }, modifier = Modifier.fillMaxWidth()) {
                Text(console.name + "  (" + console.address.hostAddress + ")")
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
                    Text(tr("Shown on the console, under Wii U GamePad."))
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
                        if (s.wrongCode) tr("Wrong code. The code is shown on the console's screen while the game waits, and in Settings, Emulated devices, Wii U GamePad.")
                        else tr("The code is shown on the console's screen while the game waits, and in Settings, Emulated devices, Wii U GamePad.")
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
                modifier = Modifier.filling(s.width, s.height, scaling),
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
                            if (!touchLocked) {
                                receiver?.sendTouch(action, event.x / view.width, event.y / view.height)
                            }
                            true
                        }
                    }
                },
            )
            // They would hide a part of the image while its colours are being set.
            val isSettingColors = menuOpen && menuPage == MenuPage.COLORS
            if (touchMode.isShown(hasController) && !isSettingColors) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context -> ReceiverTouchControls(context, touchListener).also { touchControls = it } },
                    update = { it.setImageSize(s.width, s.height, scaling) },
                    onRelease = { if (touchControls === it) touchControls = null },
                )
            }
        }
    }

    // ---- Touch controls, for a device without a controller ----

    private var touchControls: ReceiverTouchControls? = null
    private var hasController by mutableStateOf(true)
    private var touchMode by mutableStateOf(TouchControlsMode.AUTOMATIC)

    private val controllerWatcher = object : android.hardware.input.InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) { hasController = ReceiverTouchControls.hasController() }
        override fun onInputDeviceRemoved(id: Int) { hasController = ReceiverTouchControls.hasController() }
        override fun onInputDeviceChanged(id: Int) { hasController = ReceiverTouchControls.hasController() }
    }

    private val touchListener = object : ReceiverTouchControls.Listener {
        override fun onButton(keyCode: Int, down: Boolean) {
            setButton(keyCode, down)
        }

        override fun onStick(axis: Int, x: Float, y: Float) {
            axes[axis] = x
            axes[axis + 1] = y
            receiver?.sendInput(buttons, axes)
        }

        override fun onReleaseAll() {
            buttons = 0
            axes.fill(0f)
            receiver?.sendInput(buttons, axes)
        }

        override fun onScreen(action: Int, x: Float, y: Float) {
            if (!touchLocked) receiver?.sendTouch(action, x, y)
        }

        override fun onMenu() {
            menuPage = MenuPage.MAIN
            menuOpen = true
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

    private fun resolution() =
        StreamResolution.ofHeight(prefs().getInt(PREF_RESOLUTION, StreamResolution.P480.height))

    private var colors by mutableStateOf(StreamColors())

    private fun changeColors(chosen: StreamColors) {
        if (chosen == colors) return
        colors = chosen
        receiver?.sendCommand(GamePadStreamServer.CMD_COLORS, chosen.toCommand())
    }

    private fun saveColors() = prefs().edit().putInt(PREF_COLORS, colors.toCommand()).apply()

    private fun signed(value: Int) = if (value > 0) "+$value" else "$value"

    @Composable
    private fun ColorSlider(
        label: String,
        ends: Pair<String, String>?,
        value: Int,
        limits: IntRange,
        change: (Int) -> StreamColors,
    ) {
        MenuItem(label) {
            androidx.compose.material3.Slider(
                value = value.toFloat(),
                valueRange = limits.first.toFloat()..limits.last.toFloat(),
                // Every 5, so that the middle is easy to find again.
                steps = (limits.last - limits.first) / 5 - 1,
                onValueChange = { changeColors(change(Math.round(it))) },
                onValueChangeFinished = ::saveColors,
            )
            if (ends != null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(ends.first, style = MaterialTheme.typography.bodySmall)
                    Text(ends.second, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    /** Size and quality of the image, as chosen in the menu. */
    private fun sendImageChoices(to: GamePadReceiver) {
        val resolution = resolution()
        val quality = prefs().getInt(PREF_QUALITY, QUALITY_BALANCED)
        to.sendCommand(GamePadStreamServer.CMD_RESOLUTION, resolution.height)
        isPeeking = false
        to.sendCommand(GamePadStreamServer.CMD_VIEW, view.toCommand(viewZoom))
        to.sendCommand(GamePadStreamServer.CMD_COLORS, colors.toCommand())
        to.sendCommand(GamePadStreamServer.CMD_BIT_RATE, resolution.bitRate(QUALITY_BIT_RATES[quality]))
    }

    /** [retry]: back after a lost session, so it keeps trying until the user leaves. */
    private fun connect(console: StreamingConsole, code: Int, retry: Boolean = false) {
        currentConsole = console
        currentCode = code
        problem = null
        state = State.Connecting(console)
        receiver?.stop()
        var wasPlaying = retry
        // CemuDS-gcc: an old session that ends late (player changed) must not end the new one.
        var self: GamePadReceiver? = null
        val r = GamePadReceiver(console, player, code, object : GamePadReceiver.Listener {
            override fun onConnected(width: Int, height: Int) {
                if (console.needsCode) saveCode(console, code)
                wasPlaying = true
                runOnUiThread {
                    state = State.Playing(width, height)
                    receiver?.let {
                        sensors.start(it)
                        it.audio.setVolume(prefs().getInt(PREF_VOLUME, DEFAULT_VOLUME))
                        it.sendCommand(
                            GamePadStreamServer.CMD_WHOLE_SOUND, if (prefs().getBoolean(PREF_WHOLE_SOUND, true)) 1 else 0,
                        )
                        it.sendCommand(
                            GamePadStreamServer.CMD_SENSITIVITY, prefs().getInt(PREF_SENSITIVITY, GyroCentre.DEFAULT_SENSITIVITY),
                        )
                        sendImageChoices(it)
                    }
                }
            }

            override fun onResized(width: Int, height: Int) = runOnUiThread {
                if (receiver === self && state is State.Playing) state = State.Playing(width, height)
            }

            override fun onGame(gameId: Int) = runOnUiThread {
                if (receiver === self) this@GamePadReceiverActivity.onGame(gameId)
            }

            override fun onSplit(screen: SplitScreen, isForAll: Boolean) = runOnUiThread {
                if (receiver === self) {
                    split = screen
                    isSplitForAll = isForAll
                    updateAutomaticView()
                }
            }

            override fun onScaling(scaling: Int, chosenAt: Long) = runOnUiThread {
                if (receiver === self) this@GamePadReceiverActivity.onScaling(scaling, chosenAt)
            }

            override fun onPlayer(player: Int) = runOnUiThread {
                if (receiver === self) onPlayerGiven(player)
            }

            override fun onRumble(milliseconds: Int, amplitude: Int) =
                sensors.vibrate(milliseconds, amplitude)

            override fun onDisconnected(reason: GamePadReceiver.Reason?) {
                runOnUiThread {
                    if (receiver == null || receiver !== self || isFinishing) return@runOnUiThread
                    sensors.stop()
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
                        else -> {
                            problem = tr("Could not connect to {0}.", console.address.hostAddress ?: console.name)
                            state = State.Searching
                        }
                    }
                }
            }
        }, bind = { socket ->
            LocalNetworks.networkFor(applicationContext, console.address)?.bindSocket(socket)
        })
        self = r
        receiver = r
        r.start()
    }

    private fun prefs() = getSharedPreferences("gcc_gamepad_receiver", Context.MODE_PRIVATE)

    // Remembered per console name: Android may change the address, the name stays.
    private fun savedCode(console: StreamingConsole): Int? = savedCode(console.name)

    private fun savedCode(consoleName: String): Int? =
        prefs().getInt("code_" + consoleName, 0).takeIf { it in 100000..999999 }

    private fun saveCode(console: StreamingConsole, code: Int) =
        prefs().edit().putInt("code_" + console.name, code).apply()

    // ---- Controller: sent in the standard layout (see StreamPads) ----

    private var buttons = 0
    private val axes = FloatArray(StreamPads.STANDARD_AXES.size)

    private fun isController(source: Int) =
        source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK ||
            source and InputDevice.SOURCE_DPAD == InputDevice.SOURCE_DPAD

    // The buttons Android cancelled while they were held.
    private val heldButtons = info.cemu.cemu.emulation.input.HeldButtons { _, keyCode -> setButton(keyCode, false) }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            heldButtons.releaseAll()
            touchControls?.releaseAll()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val r = receiver
        if (state !is State.Playing || r == null || !isController(event.source)) return super.dispatchKeyEvent(event)
        if (event.keyCode == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        val down = event.action == KeyEvent.ACTION_DOWN
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return true
        if (heldButtons.keeps("", event.keyCode, down, event.isCanceled, hasWindowFocus())) return true
        return setButton(event.keyCode, down) || super.dispatchKeyEvent(event)
    }

    /** False when it is not a button of the GamePad. */
    private fun setButton(keyCode: Int, down: Boolean): Boolean {
        val value = if (down) 1f else 0f
        when (keyCode) {
            // The triggers and the directions always go as axes.
            KeyEvent.KEYCODE_BUTTON_L2 -> axes[4] = value
            KeyEvent.KEYCODE_BUTTON_R2 -> axes[5] = value
            KeyEvent.KEYCODE_DPAD_LEFT -> axes[6] = if (down) -1f else 0f
            KeyEvent.KEYCODE_DPAD_RIGHT -> axes[6] = value
            KeyEvent.KEYCODE_DPAD_UP -> axes[7] = if (down) -1f else 0f
            KeyEvent.KEYCODE_DPAD_DOWN -> axes[7] = value
            else -> {
                val i = StreamPads.STANDARD_KEYS.indexOf(keyCode)
                if (i < 0) return false
                buttons = if (down) buttons or (1 shl i) else buttons and (1 shl i).inv()
            }
        }
        receiver?.sendInput(buttons, axes)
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

    // ---- CemuDS-gcc: the menu of the Back button ----

    private var menuOpen by mutableStateOf(false)
    private var touchLocked by mutableStateOf(false)

    private enum class MenuPage { MAIN, DISPLAY, COLORS, SOUND, CONTROLLER }

    private var menuPage by mutableStateOf(MenuPage.MAIN)

    // Kept for each game: another one may not be split.
    private var view by mutableStateOf(StreamView.FULL)
    private var viewZoom by mutableStateOf(true)

    /** How the image fills this device's screen, when it is not 16:9. */
    private var scaling by mutableStateOf(FullscreenScaling.KEEP_ASPECT_RATIO)

    private fun changeScaling(value: Int) {
        scaling = value
        prefs().edit().putInt(PREF_SCALING, value).apply()
    }

    /** Each choice made on the console is taken once; the console is then told what this device shows. */
    private fun onScaling(value: Int, chosenAt: Long) {
        if (value in PAD_SCALINGS && chosenAt != 0L && chosenAt != prefs().getLong(PREF_SCALING_CHOSEN_AT, 0)) {
            prefs().edit().putLong(PREF_SCALING_CHOSEN_AT, chosenAt).apply()
            changeScaling(value)
        }
        if (value != scaling) receiver?.sendCommand(GamePadStreamServer.CMD_SCALING, scaling)
    }

    /** Centred. Zoomed, it goes past the edges of the screen. */
    private fun Modifier.filling(width: Int, height: Int, scaling: Int) = layout { measurable, constraints ->
        val (w, h) = ReceiverTouchControls.sizeOnScreen(constraints.maxWidth, constraints.maxHeight, width, height, scaling)
        val image = measurable.measure(Constraints.fixed(w.roundToInt(), h.roundToInt()))
        layout(constraints.maxWidth, constraints.maxHeight) {
            image.place((constraints.maxWidth - image.width) / 2, (constraints.maxHeight - image.height) / 2)
        }
    }

    /** The quarter follows the player's number. */
    private var viewIsAutomatic by mutableStateOf(false)

    /** No view was chosen on this device for the game: it has the one the console gives. */
    private var viewIsGiven = false

    /** From the console. Null with an older one. */
    private var split by mutableStateOf<SplitScreen?>(null)
    private var isSplitForAll = false

    /** Three fingers: the whole TV for a moment, for the game's menus. */
    private var isPeeking = false

    private fun automaticView() = split?.partOf(player) ?: StreamView.quarterOf(player) ?: StreamView.FULL

    private fun sendView() {
        receiver?.sendCommand(
            GamePadStreamServer.CMD_VIEW, (if (isPeeking) StreamView.FULL else view).toCommand(viewZoom),
        )
    }

    private fun updateAutomaticView() {
        val newView = when {
            viewIsAutomatic -> automaticView()
            viewIsGiven -> if (isSplitForAll) automaticView() else StreamView.FULL
            else -> return
        }
        if (newView == view) return
        view = newView
        isPeeking = false
        sendView()
    }

    private val threeFingerTap = MultiFingerDoubleTap(3) {
        if (view != StreamView.FULL) {
            isPeeking = !isPeeking
            sendView()
        }
    }
    private var gameId: Int? = null
    private var currentConsole: StreamingConsole? = null
    private var currentCode = 0

    /** Two quick taps with two fingers, as on the console. */
    private val doubleTap = MultiFingerDoubleTap(2) { swapScreens() }
    private var fingerOnControls = false

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) fingerOnControls = false
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            touchControls?.let { controls ->
                val place = IntArray(2).also(controls::getLocationInWindow)
                val i = event.actionIndex
                if (controls.isOnControl(event.getX(i) - place[0], event.getY(i) - place[1])) fingerOnControls = true
            }
        }
        // Two thumbs on the buttons are not the gesture.
        if (state is State.Playing && !menuOpen && !fingerOnControls) {
            doubleTap.onTouchEvent(event)
            threeFingerTap.onTouchEvent(event)
        }
        return super.dispatchTouchEvent(event)
    }

    private fun swapScreens() {
        receiver?.sendCommand(GamePadStreamServer.CMD_SWAP_SCREENS, 0)
    }

    /**
     * Another device already is the player we asked for: we became this one. Not kept for the next
     * time, where our own player may be free.
     */
    private fun onPlayerGiven(given: Int) {
        if (given == player) return
        val text = tr("Player {0} is taken: this GamePad is player {1}", player + 1, given + 1)
        player = given
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun changePlayer(newPlayer: Int) {
        val console = currentConsole ?: return
        prefs().edit().putInt(PREF_PLAYER, newPlayer).apply()
        if (newPlayer == player) return
        player = newPlayer
        sensors.stop()
        val old = receiver
        receiver = null
        old?.stop()
        connect(console, currentCode)
    }

    @Composable
    private fun MenuItem(
        label: String,
        modifier: Modifier = Modifier,
        onClick: (() -> Unit)? = null,
        content: @Composable () -> Unit = {},
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                .let { if (onClick != null) it.clickable(onClick = onClick) else it }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            content()
        }
    }

    @Composable
    private fun viewName(of: StreamView): String = streamViewToString(of)

    private fun showView(newView: StreamView, zoom: Boolean, automatic: Boolean = false) {
        view = newView
        viewZoom = zoom
        viewIsAutomatic = automatic
        viewIsGiven = false
        isPeeking = false
        sendView()
        gameId?.let {
            prefs().edit().putInt(PREF_VIEW + it, if (automatic) VIEW_AUTOMATIC else newView.toCommand(zoom)).apply()
        }
    }

    /** The console told which game it runs: the view chosen for it last time comes back. */
    private fun onGame(id: Int) {
        gameId = id
        val saved = prefs().getInt(PREF_VIEW + id, StreamView.FULL.toCommand(true))
        viewIsAutomatic = saved == VIEW_AUTOMATIC
        viewIsGiven = !prefs().contains(PREF_VIEW + id)
        isPeeking = false
        if (viewIsAutomatic) {
            view = automaticView()
        } else {
            val (savedView, savedZoom) = StreamView.ofCommand(saved)
            view = savedView
            viewZoom = savedZoom
        }
        sendView()
    }

    @Composable
    private fun Choice(label: String, chosen: Boolean, modifier: Modifier = Modifier, onPick: () -> Unit) {
        val padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)
        if (chosen) Button(onClick = onPick, modifier = modifier, contentPadding = padding) { Text(label, maxLines = 1) }
        else androidx.compose.material3.OutlinedButton(onClick = onPick, modifier = modifier, contentPadding = padding) {
            Text(label, maxLines = 1)
        }
    }

    /** The whole image, or this player's part of the TV in a split screen game. */
    @Composable
    private fun ViewChoice() {
        @Composable
        fun Pair(first: StreamView, second: StreamView) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(first, second).forEach { choice ->
                    Choice(viewName(choice), choice == view && !viewIsAutomatic, Modifier.weight(1f)) {
                        showView(choice, viewZoom)
                    }
                }
            }
        }
        MenuItem(tr("1 player")) {
            Choice(viewName(StreamView.FULL), view == StreamView.FULL, Modifier.fillMaxWidth()) {
                showView(StreamView.FULL, viewZoom)
            }
        }
        MenuItem(tr("Split screen")) {
            val mine = automaticView()
            val count = split?.let { "  ·  " + tr("Players: {0}", it.players.size) }.orEmpty()
            Choice(tr("Automatic") + count + "  ·  " + viewName(mine), viewIsAutomatic, Modifier.fillMaxWidth()) {
                showView(mine, viewZoom, automatic = true)
            }
        }
        MenuItem(tr("Split screen, 3 or 4 players")) {
            Pair(StreamView.TOP_LEFT, StreamView.TOP_RIGHT)
            Pair(StreamView.BOTTOM_LEFT, StreamView.BOTTOM_RIGHT)
        }
        MenuItem(tr("Split screen, 2 players")) {
            Pair(StreamView.TOP, StreamView.BOTTOM)
            Pair(StreamView.LEFT, StreamView.RIGHT)
            if (view.isHalf) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    Choice(tr("Black bars"), !viewZoom, Modifier.weight(1f)) { showView(view, false) }
                    Choice(tr("Zoom"), viewZoom, Modifier.weight(1f)) { showView(view, true) }
                }
                Text(tr("Zoom fills the screen, but cuts the edges"), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (view != StreamView.FULL) {
            Text(
                tr("Double tap with three fingers: the whole screen, or back to this part"),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            Text(
                tr("While a device shows a part of the TV, no device shows the GamePad screen"),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }

    @Composable
    private fun PlayMenu() {
        var askQuit by remember { mutableStateOf(false) }
        var askPlayer by remember { mutableStateOf(false) }
        var latency by remember { mutableStateOf(-1) }
        var fps by remember { mutableStateOf(0) }
        var vibration by remember { mutableStateOf(sensors.strength) }
        var sensitivity by remember {
            mutableStateOf(prefs().getInt(PREF_SENSITIVITY, GyroCentre.DEFAULT_SENSITIVITY))
        }
        var volume by remember { mutableStateOf(prefs().getInt(PREF_VOLUME, DEFAULT_VOLUME)) }
        var wholeSound by remember { mutableStateOf(prefs().getBoolean(PREF_WHOLE_SOUND, true)) }
        var quality by remember { mutableStateOf(prefs().getInt(PREF_QUALITY, QUALITY_BALANCED)) }
        var chosenResolution by remember { mutableStateOf(resolution()) }
        LaunchedEffect(Unit) {
            while (true) {
                latency = receiver?.latencyMs ?: -1
                fps = receiver?.framesPerSecond ?: 0
                kotlinx.coroutines.delay(500)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                // The image must be seen as it is while its display is being set.
                .background(
                    if (menuPage == MenuPage.DISPLAY || menuPage == MenuPage.COLORS) Color.Transparent
                    else Color.Black.copy(alpha = 0.4f),
                )
                .clickable { menuOpen = false },
        ) {
            androidx.compose.material3.Surface(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(380.dp)
                    .clickable(enabled = false) {},
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                ) {
                    when (menuPage) {
                        MenuPage.MAIN -> {
                            // Greyed out: Cemu has no Wii U Home menu to open.
                            MenuItem(
                                tr("Wii U Home button") + " (" + tr("not in Cemu") + ")",
                                modifier = Modifier.alpha(0.5f),
                            )
                            MenuItem(tr("Swap screens"), onClick = {
                                menuOpen = false
                                swapScreens()
                            }) {
                                Text(tr("Or double tap with two fingers"), style = MaterialTheme.typography.bodySmall)
                            }
                            MenuItem(tr("Display") + "  ›", onClick = { menuPage = MenuPage.DISPLAY }) {
                                Text(
                                    viewName(view) + "  ·  ${chosenResolution.height}p",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            MenuItem(tr("Sound") + "  ›", onClick = { menuPage = MenuPage.SOUND }) {
                                Text("$volume%", style = MaterialTheme.typography.bodySmall)
                            }
                            MenuItem(tr("Controller") + "  ›", onClick = { menuPage = MenuPage.CONTROLLER }) {
                                Text(tr("Player {0}", player + 1), style = MaterialTheme.typography.bodySmall)
                            }
                            MenuItem(tr("Connection")) {
                                Text(currentConsole?.name ?: "", style = MaterialTheme.typography.bodySmall)
                                (state as? State.Playing)?.let {
                                    Text("${it.width} × ${it.height}", style = MaterialTheme.typography.bodySmall)
                                }
                                Text(
                                    tr("Latency: {0}", if (latency < 0) "…" else "$latency ms") + "  ·  " + tr("{0} images/s", fps),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            MenuItem(tr("Leave the GamePad"), onClick = { askQuit = true })
                        }

                        MenuPage.DISPLAY -> {
                            MenuItem("‹  " + tr("Display"), onClick = { menuPage = MenuPage.MAIN })
                            ViewChoice()
                            MenuItem(tr("GamePad screen scaling")) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    PAD_SCALINGS.forEach { choice ->
                                        Choice(padScalingToString(choice), choice == scaling) {
                                            changeScaling(choice)
                                            receiver?.sendCommand(GamePadStreamServer.CMD_SCALING, choice)
                                        }
                                    }
                                }
                            }
                            MenuItem(tr("Colours") + "  ›", onClick = { menuPage = MenuPage.COLORS }) {
                                Text(
                                    listOf(
                                        tr("Colour strength: {0}%", colors.saturation),
                                        tr("Temperature: {0}", signed(colors.warmth)),
                                        tr("Tint: {0}", signed(colors.tint)),
                                    ).joinToString("  ·  "),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            MenuItem(tr("Resolution")) {
                                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StreamResolution.entries.forEach { choice ->
                                        val onPick = {
                                            chosenResolution = choice
                                            prefs().edit().putInt(PREF_RESOLUTION, choice.height).apply()
                                            receiver?.let(::sendImageChoices)
                                            Unit
                                        }
                                        val label = "${choice.height}p"
                                        if (choice == chosenResolution) Button(onClick = onPick) { Text(label) }
                                        else androidx.compose.material3.OutlinedButton(onClick = onPick) { Text(label) }
                                    }
                                }
                                Text(
                                    tr("720p and 1080p: use a graphic pack for more detail, and a good 5 GHz Wi-Fi"),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            MenuItem(tr("Bit rate")) {
                                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(tr("Smooth"), tr("Balanced"), tr("Sharp")).forEachIndexed { i, label ->
                                        val chosen = i == quality
                                        val onPick = {
                                            quality = i
                                            prefs().edit().putInt(PREF_QUALITY, i).apply()
                                            receiver?.let(::sendImageChoices)
                                            Unit
                                        }
                                        if (chosen) Button(onClick = onPick) { Text(label) }
                                        else androidx.compose.material3.OutlinedButton(onClick = onPick) { Text(label) }
                                    }
                                }
                            }
                        }

                        MenuPage.COLORS -> {
                            MenuItem("‹  " + tr("Colours"), onClick = { menuPage = MenuPage.DISPLAY })
                            ColorSlider(
                                tr("Colour strength: {0}%", colors.saturation), null,
                                colors.saturation, StreamColors.SATURATIONS,
                            ) { colors.copy(saturation = it) }
                            ColorSlider(
                                tr("Temperature: {0}", signed(colors.warmth)), tr("Colder") to tr("Warmer"),
                                colors.warmth, StreamColors.BALANCES,
                            ) { colors.copy(warmth = it) }
                            ColorSlider(
                                tr("Tint: {0}", signed(colors.tint)), tr("Greener") to tr("Pinker"),
                                colors.tint, StreamColors.BALANCES,
                            ) { colors.copy(tint = it) }
                            if (colors != StreamColors()) {
                                MenuItem(tr("The game's own colours"), onClick = {
                                    changeColors(StreamColors())
                                    saveColors()
                                })
                            }
                        }

                        MenuPage.SOUND -> {
                            MenuItem("‹  " + tr("Sound"), onClick = { menuPage = MenuPage.MAIN })
                            MenuItem(tr("Sound: {0}%", volume)) {
                                androidx.compose.material3.Slider(
                                    value = volume / 100f,
                                    onValueChange = {
                                        volume = (it * 100).toInt()
                                        receiver?.audio?.setVolume(volume)
                                    },
                                    onValueChangeFinished = {
                                        prefs().edit().putInt(PREF_VOLUME, volume).apply()
                                    },
                                )
                                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(true to tr("Whole game"), false to tr("This screen only")).forEach { (whole, label) ->
                                        val onPick = {
                                            wholeSound = whole
                                            prefs().edit().putBoolean(PREF_WHOLE_SOUND, whole).apply()
                                            receiver?.sendCommand(GamePadStreamServer.CMD_WHOLE_SOUND, if (whole) 1 else 0)
                                            Unit
                                        }
                                        if (whole == wholeSound) Button(onClick = onPick) { Text(label) }
                                        else androidx.compose.material3.OutlinedButton(onClick = onPick) { Text(label) }
                                    }
                                }
                                Text(tr("Many games leave the GamePad silent"), style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        MenuPage.CONTROLLER -> {
                            MenuItem("‹  " + tr("Controller"), onClick = { menuPage = MenuPage.MAIN })
                            MenuItem(tr("Player {0}", player + 1), onClick = { askPlayer = true }) {
                                Text(tr("Change the player this GamePad plays as"), style = MaterialTheme.typography.bodySmall)
                            }
                            MenuItem(tr("Touch controls")) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(tr("Automatic"), tr("Always"), tr("Never")).forEachIndexed { i, label ->
                                        Choice(label, i == touchMode.ordinal) {
                                            touchMode = TouchControlsMode.of(i)
                                            prefs().edit().putInt(PREF_TOUCH_CONTROLS, i).apply()
                                        }
                                    }
                                }
                                Text(
                                    tr("Automatic: shown when no controller is connected"),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            MenuItem(tr("Recenter the motion"), onClick = {
                                receiver?.sendCommand(GamePadStreamServer.CMD_RECENTER, 0)
                                menuOpen = false
                            }) {
                                Text(tr("Hold the device straight, then tap"), style = MaterialTheme.typography.bodySmall)
                            }
                            MenuItem(tr("Set this position as the centre"), onClick = {
                                receiver?.sendCommand(GamePadStreamServer.CMD_SET_CENTRE, 0)
                                menuOpen = false
                            }) {
                                Text(
                                    tr("Hold the device as you like to play, then tap. Kept for this game."),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            MenuItem(tr("Usual centre"), onClick = {
                                receiver?.sendCommand(GamePadStreamServer.CMD_CLEAR_CENTRE, 0)
                                menuOpen = false
                            })
                            MenuItem(tr("Motion sensitivity: {0}%", sensitivity)) {
                                androidx.compose.material3.Slider(
                                    value = sensitivity.toFloat(),
                                    valueRange = GyroCentre.MIN_SENSITIVITY.toFloat()..GyroCentre.MAX_SENSITIVITY.toFloat(),
                                    steps = GyroCentre.SENSITIVITY_SLIDER_STEPS,
                                    onValueChange = { sensitivity = Math.round(it) },
                                    onValueChangeFinished = {
                                        prefs().edit().putInt(PREF_SENSITIVITY, sensitivity).apply()
                                        receiver?.sendCommand(GamePadStreamServer.CMD_SENSITIVITY, sensitivity)
                                    },
                                )
                            }
                            MenuItem(tr("Vibration: {0}%", (vibration * 100).toInt())) {
                                androidx.compose.material3.Slider(
                                    value = vibration,
                                    onValueChange = { vibration = it },
                                    onValueChangeFinished = {
                                        sensors.strength = vibration
                                        prefs().edit().putFloat(PREF_VIBRATION, vibration).apply()
                                        sensors.vibrate(400, 255)
                                    },
                                )
                            }
                            MenuItem(tr("Lock the touch screen")) {
                                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        tr("Touches are ignored, buttons still work"),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    androidx.compose.material3.Switch(checked = touchLocked, onCheckedChange = { touchLocked = it })
                                }
                            }
                        }
                    }
                }
            }
        }
        if (askQuit) {
            AlertDialog(
                onDismissRequest = { askQuit = false },
                title = { Text(tr("Leave the GamePad?")) },
                text = { Text(tr("This device stops being the GamePad. The game goes on on the console.")) },
                confirmButton = { TextButton(onClick = { finish() }) { Text(tr("Leave")) } },
                dismissButton = { TextButton(onClick = { askQuit = false }) { Text(tr("Cancel")) } },
            )
        }
        if (askPlayer) {
            AlertDialog(
                onDismissRequest = { askPlayer = false },
                title = { Text(tr("Play as")) },
                text = {
                    Column {
                        (0 until GamePadStreamServer.MAX_PLAYERS).forEach { p ->
                            TextButton(onClick = {
                                askPlayer = false
                                menuOpen = false
                                changePlayer(p)
                            }) { Text(tr("Player {0}", p + 1) + if (p == player) "  ✓" else "") }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { askPlayer = false }) { Text(tr("Cancel")) } },
            )
        }
    }

    companion object {
        private const val PREF_PLAYER = "player"
        private const val PREF_SCALING = "menu_scaling"
        private const val PREF_SCALING_CHOSEN_AT = "menu_scaling_chosen_at"
        private const val PREF_VIBRATION = "menu_vibration"
        private const val PREF_SENSITIVITY = "menu_motion_sensitivity"
        private const val PREF_TOUCH_CONTROLS = "menu_touch_controls"
        private const val PREF_VOLUME = "menu_pad_volume"
        private const val DEFAULT_VOLUME = 50
        private const val PREF_QUALITY = "menu_quality"
        private const val PREF_RESOLUTION = "menu_resolution"
        private const val PREF_COLORS = "menu_colors"
        private const val PREF_WHOLE_SOUND = "menu_whole_sound"
        /** Followed by the game's number. */
        private const val PREF_VIEW = "view_"
        private const val VIEW_AUTOMATIC = -1
        private const val QUALITY_BALANCED = 1
        private val QUALITY_BIT_RATES = intArrayOf(4_000_000, GamePadStreamSettings.BIT_RATE, 15_000_000)

        fun intent(context: Context) =
            Intent(context, GamePadReceiverActivity::class.java)
    }
}
