// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.net.wifi.p2p.WifiP2pDevice
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import info.cemu.cemu.common.ui.components.SettingsGroupFrame
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.gccstream.WifiDirect.qrText

/** One way to connect the GamePad, in its own frame: used on both devices. */
@Composable
fun ConnectionFrame(title: String, content: @Composable ColumnScope.() -> Unit) {
    SettingsGroupFrame(Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodyMedium) { content() }
        }
    }
}

/** Runs [action] once the Wi-Fi Direct permission is granted (asking for it if needed). */
@Composable
private fun rememberWithWifiDirectPermission(onRefused: () -> Unit, action: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) action() else onRefused()
    }
    return {
        if (ContextCompat.checkSelfPermission(context, WifiDirect.permission) == PackageManager.PERMISSION_GRANTED) {
            action()
        } else {
            launcher.launch(WifiDirect.permission)
        }
    }
}

/**
 * On the console that runs the game: make a network for playing where there is no Wi-Fi. Shows
 * how to join it without a camera (by name from CemuDS-gcc, or the network name and password),
 * and the QR code for phones.
 */
@Composable
fun PlayWithoutWifiSection() {
    val context = LocalContext.current
    val network by WifiDirect.network.collectAsState()
    val error by WifiDirect.error.collectAsState()
    var refused by remember { mutableStateOf(false) }
    val create = rememberWithWifiDirectPermission(onRefused = { refused = true }) {
        refused = false
        WifiDirect.createNetwork(context)
    }

    androidx.compose.runtime.LaunchedEffect(Unit) { WifiDirect.refreshNetwork(context) }

    ConnectionFrame(tr("No Wi-Fi around?")) {
        val current = network
        if (current == null) {
            Text(tr("This console can make its own network. The other devices join it from their \"WiiU GamePad\" icons, by this console's name."))
            Button(onClick = create) { Text(tr("Create a network to play")) }
        } else {
            Text(tr("Network: {0}", current.name), style = MaterialTheme.typography.titleLarge)
            Text(tr("Password: {0}", current.password), style = MaterialTheme.typography.titleLarge)
            Text(tr("CemuDS-gcc finds this console by itself. Another device can also join this network in its Wi-Fi settings, or by scanning this code."))
            QrCode(current.qrText(), Modifier.size(180.dp))
            Button(onClick = { WifiDirect.stopNetwork(context) }) { Text(tr("Stop the network")) }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (refused) Text(tr("Permission refused: the network cannot be made."), color = MaterialTheme.colorScheme.error)
    }
}

/** On the device that plays: the consoles nearby over Wi-Fi Direct, a tap to join one. */
@Composable
fun WifiDirectConsoles(savedCode: (consoleName: String) -> Int?) {
    val context = LocalContext.current
    val peers by WifiDirect.peers.collectAsState()
    var looking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var joining by remember { mutableStateOf<WifiP2pDevice?>(null) }
    joining?.let { device ->
        JoinCodeDialog(
            consoleName = WifiDirect.networkName(device.deviceName),
            onDismiss = { joining = null },
            onJoin = { code ->
                joining = null
                message = tr("Joining {0}…", WifiDirect.networkName(device.deviceName))
                WifiDirect.join(context, device, listOf(code)) { result ->
                    message = if (result == WifiDirect.Join.JOINED) tr("Joined. The console appears above in a few seconds.")
                    else tr("Could not join this network. Check the code, or disconnect this device from its current Wi-Fi and try again.")
                }
            },
        )
    }
    // A console with a code does not say its name on the network: it is saved as "Cemu".
    // The code is only asked when the known ones, and none at all, were refused.
    fun join(device: WifiP2pDevice) {
        message = tr("Joining {0}…", WifiDirect.networkName(device.deviceName))
        val codes = WifiDirect.codesToTry(savedCode(device.deviceName) ?: savedCode("Cemu"), WifiDirect.lastCode)
        WifiDirect.join(context, device, codes) { result ->
            if (result == WifiDirect.Join.JOINED) {
                message = tr("Joined. The console appears above in a few seconds.")
            } else {
                message = null
                joining = device
            }
        }
    }
    val look = rememberWithWifiDirectPermission(onRefused = { message = tr("Permission refused.") }) {
        looking = true
        WifiDirect.startLookingForConsoles(context)
    }
    DisposableEffect(Unit) {
        onDispose { WifiDirect.stopLookingForConsoles(context) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!looking) {
            Button(onClick = look) { Text(tr("Look for consoles nearby (Wi-Fi Direct)")) }
        } else {
            if (peers.isEmpty()) Text(tr("Looking… On the console: Settings, Emulated devices, Wii U GamePad, Stream out, \"Create a network to play\"."))
            peers.forEach { device ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { join(device) }
                        .padding(12.dp),
                ) {
                    // The network's name, as the console shows it.
                    if (device.isGroupOwner) {
                        Text(WifiDirect.networkName(device.deviceName), style = MaterialTheme.typography.titleLarge)
                    } else {
                        Text(device.deviceName + "  (" + tr("no network made yet") + ")")
                    }
                }
            }
        }
        message?.let { Text(it) }
    }
}

@Composable
private fun QrCode(text: String, modifier: Modifier) {
    val bitmap = remember(text) { qrBitmap(text) }
    Image(
        bitmap = bitmap,
        contentDescription = null,
        filterQuality = FilterQuality.None,
        modifier = modifier.background(Color.White).padding(8.dp),
    )
}

private fun qrBitmap(text: String): ImageBitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
    val bitmap = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    for (x in 0 until matrix.width) {
        for (y in 0 until matrix.height) {
            bitmap.setPixel(x, y, if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE)
        }
    }
    return bitmap.asImageBitmap()
}

/** The console's code opens its network (and then pairs). */
@Composable
private fun JoinCodeDialog(consoleName: String, onDismiss: () -> Unit, onJoin: (Int) -> Unit) {
    var code by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(consoleName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Type the code shown on the console's screen."))
                androidx.compose.material3.OutlinedTextField(
                    value = code,
                    onValueChange = { value -> code = value.filter { it.isDigit() }.take(6) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword
                    ),
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                enabled = code.length == 6,
                onClick = { onJoin(code.toInt()) },
            ) { Text(tr("Join")) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(tr("Cancel"))
            }
        },
    )
}
