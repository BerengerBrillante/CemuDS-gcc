// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Playing without any Wi-Fi around (at the beach): the console that runs the game makes its own
 * network with Wi-Fi Direct, and the other devices join it. No camera nor password needed for a
 * device with CemuDS-gcc: it sees the console by name. The same network also works as a plain
 * Wi-Fi network (its name and password are shown, and as a QR code), for any other device.
 *
 * In a Wi-Fi Direct group the console that made it is always 192.168.49.1, which the receiver
 * asks directly (see GamePadReceiver.discover).
 */
object WifiDirect {
    private const val TAG = "WifiDirect"

    /** The runtime permission Wi-Fi Direct needs on this Android version. */
    val permission: String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.NEARBY_WIFI_DEVICES
        else Manifest.permission.ACCESS_FINE_LOCATION

    private var manager: WifiP2pManager? = null
    private var channel: WifiP2pManager.Channel? = null

    private fun init(context: Context): Pair<WifiP2pManager, WifiP2pManager.Channel>? {
        val m = manager ?: context.applicationContext.getSystemService(WifiP2pManager::class.java)
            ?.also { manager = it } ?: return null
        val c = channel ?: m.initialize(context.applicationContext, Looper.getMainLooper(), null)
            ?.also { channel = it } ?: return null
        return m to c
    }

    // ---- The console that runs the game: make the network ----

    /** The network made by this console: its name and password, or null. */
    data class Network(val name: String, val password: String)

    private val _network = MutableStateFlow<Network?>(null)
    val network: StateFlow<Network?> = _network.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    @SuppressLint("MissingPermission") // asked by the screen before calling
    fun createNetwork(context: Context) {
        val (m, c) = init(context) ?: run { _error.value = "Wi-Fi Direct is not available"; return }
        _error.value = null
        // An old group (from a previous game) would keep its own name: start from scratch.
        m.removeGroup(c, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = create(m, c)
            override fun onFailure(reason: Int) = create(m, c)
        })
    }

    @SuppressLint("MissingPermission")
    private fun create(m: WifiP2pManager, c: WifiP2pManager.Channel) {
        m.createGroup(c, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = readGroup(m, c, attempts = 10)
            override fun onFailure(reason: Int) {
                _error.value = "Wi-Fi Direct refused (${reasonText(reason)})"
            }
        })
    }

    /** The group's name and password come a moment after it is made. */
    @SuppressLint("MissingPermission")
    private fun readGroup(m: WifiP2pManager, c: WifiP2pManager.Channel, attempts: Int) {
        m.requestGroupInfo(c) { group ->
            if (group != null && group.isGroupOwner && !group.networkName.isNullOrEmpty()) {
                _network.value = Network(group.networkName, group.passphrase ?: "")
                Log.i(TAG, "network ${group.networkName} made")
            } else if (attempts > 0) {
                android.os.Handler(Looper.getMainLooper()).postDelayed({ readGroup(m, c, attempts - 1) }, 500)
            } else {
                _error.value = "Wi-Fi Direct did not start"
            }
        }
    }

    fun stopNetwork(context: Context) {
        val (m, c) = init(context) ?: return
        m.removeGroup(c, null)
        _network.value = null
    }

    /** QR code text a camera app understands as "join this Wi-Fi". */
    fun Network.qrText(): String {
        fun esc(s: String) = s.replace(Regex("""([\\;,:"])"""), "\\\\$1")
        return "WIFI:T:WPA;S:${esc(name)};P:${esc(password)};;"
    }

    /** This console's IPv4 addresses, to type by hand on a device that does not find it. */
    fun localAddresses(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
    } catch (_: Exception) {
        emptyList()
    }

    // ---- The device that plays: find the consoles nearby and join one ----

    private val _peers = MutableStateFlow<List<WifiP2pDevice>>(emptyList())
    val peers: StateFlow<List<WifiP2pDevice>> = _peers.asStateFlow()

    private var receiver: BroadcastReceiver? = null

    @SuppressLint("MissingPermission")
    fun startLookingForConsoles(context: Context) {
        val (m, c) = init(context) ?: return
        if (receiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    m.requestPeers(c) { list ->
                        // The consoles that already made their network first.
                        _peers.value = list?.deviceList.orEmpty().sortedByDescending { it.isGroupOwner }
                    }
                }
            }
            context.applicationContext.registerReceiver(r, IntentFilter(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION))
            receiver = r
        }
        m.discoverPeers(c, null)
    }

    fun stopLookingForConsoles(context: Context) {
        val (m, c) = init(context) ?: return
        receiver?.let {
            try {
                context.applicationContext.unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        receiver = null
        m.stopPeerDiscovery(c, null)
    }

    /** Joins the console's group; Android may ask the user to confirm. */
    @SuppressLint("MissingPermission")
    fun join(context: Context, device: WifiP2pDevice, onResult: (String?) -> Unit) {
        val (m, c) = init(context) ?: run { onResult("Wi-Fi Direct is not available"); return }
        val config = WifiP2pConfig().apply {
            deviceAddress = device.deviceAddress
            // The console keeps the group: this device only joins it.
            groupOwnerIntent = 0
        }
        m.connect(c, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = onResult(null)
            override fun onFailure(reason: Int) = onResult("Wi-Fi Direct refused (${reasonText(reason)})")
        })
    }

    private fun reasonText(reason: Int) = when (reason) {
        WifiP2pManager.P2P_UNSUPPORTED -> "not supported"
        WifiP2pManager.BUSY -> "busy"
        else -> "error $reason"
    }
}
