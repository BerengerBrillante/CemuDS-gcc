// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
    private const val NAME_PREFIX = "DIRECT-CE-"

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

    /**
     * The network's name and password are not left to Android: they come from this console's
     * name and its pairing code, so a device that knows the code joins it directly (no Wi-Fi
     * Direct invitation, which the Retroid Pocket 5 had refused: INFORMATION_IS_CURRENTLY_UNAVAILABLE).
     */
    @SuppressLint("MissingPermission")
    private fun create(m: WifiP2pManager, c: WifiP2pManager.Channel) {
        m.requestDeviceInfo(c) { me ->
            val name = networkName(me?.deviceName ?: Build.MODEL)
            val code = if (GamePadStreamSettings.isWithoutCode()) null else GamePadStreamSettings.code()
            val config = WifiP2pConfig.Builder()
                .setNetworkName(name)
                .setPassphrase(passphrase(code))
                .enablePersistentMode(false)
                .build()
            createGroup(m, c, config)
        }
    }

    /** Wi-Fi Direct network name of a console, from its Wi-Fi Direct device name. */
    fun networkName(deviceName: String): String =
        NAME_PREFIX + deviceName.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(22)

    /** Network password: from the pairing code, or a fixed one for a console without code. */
    fun passphrase(code: Int?): String = if (code == null) "cemudsgcc" else "cemugcc$code"

    /** Code typed on this device to join a console's network, reused for the pairing. */
    @Volatile
    var lastCode: Int? = null

    @SuppressLint("MissingPermission")
    private fun createGroup(m: WifiP2pManager, c: WifiP2pManager.Channel, config: WifiP2pConfig) {
        m.createGroup(c, config, object : WifiP2pManager.ActionListener {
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

    /**
     * The network may have been made before this app was last closed: Android keeps it. Without
     * this, it would stay on with no button to stop it.
     */
    @SuppressLint("MissingPermission")
    fun refreshNetwork(context: Context) {
        if (context.checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val (m, c) = init(context) ?: return
        m.requestGroupInfo(c) { group ->
            val isOurs = group != null && group.isGroupOwner && group.networkName?.startsWith(NAME_PREFIX) == true
            _network.value = if (isOurs) Network(group!!.networkName, group.passphrase ?: "") else null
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

    // ---- The device that plays: find the consoles nearby and join one ----

    private val _peers = MutableStateFlow<List<WifiP2pDevice>>(emptyList())
    val peers: StateFlow<List<WifiP2pDevice>> = _peers.asStateFlow()

    private var looking = false
    private val handler = android.os.Handler(Looper.getMainLooper())

    /**
     * Asked every 2 s rather than on Android's "peers changed" broadcast: some firmwares (Retroid
     * Pocket 5) send it only to apps with the location permission, which CemuDS-gcc does not ask.
     */
    @SuppressLint("MissingPermission")
    fun startLookingForConsoles(context: Context) {
        val (m, c) = init(context) ?: return
        if (looking) return
        looking = true
        var round = 0
        fun poll() {
            if (!looking) return
            if (round++ % 10 == 0) m.discoverPeers(c, null)
            m.requestPeers(c) { list ->
                // The consoles that already made their network first.
                _peers.value = list?.deviceList.orEmpty().sortedByDescending { it.isGroupOwner }
            }
            handler.postDelayed({ poll() }, 2000)
        }
        poll()
    }

    fun stopLookingForConsoles(context: Context) {
        val (m, c) = init(context) ?: return
        looking = false
        m.stopPeerDiscovery(c, null)
    }

    /** Joins the network of [device] with the console's code ([code] null: console without code). */
    @SuppressLint("MissingPermission")
    fun join(context: Context, device: WifiP2pDevice, code: Int?, onResult: (String?) -> Unit) {
        val (m, c) = init(context) ?: run { onResult("Wi-Fi Direct is not available"); return }
        lastCode = code
        val config = WifiP2pConfig.Builder()
            .setNetworkName(networkName(device.deviceName))
            .setPassphrase(passphrase(code))
            .enablePersistentMode(false)
            .build()
        fun connect() {
            Log.i(TAG, "joining ${networkName(device.deviceName)}")
            m.connect(c, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() = onResult(null)
                override fun onFailure(reason: Int) = onResult("Wi-Fi Direct refused (${reasonText(reason)})")
            })
        }
        // A device that still has its own network (an old one, forgotten) cannot join another, and
        // would look for the console at its own address, 192.168.49.1.
        fun connectOnceAlone(attempts: Int) {
            m.requestGroupInfo(c) { group ->
                if (group == null || attempts == 0) connect()
                else handler.postDelayed({ connectOnceAlone(attempts - 1) }, 300)
            }
        }
        m.requestGroupInfo(c) { group ->
            if (group == null) {
                connect()
            } else {
                Log.i(TAG, "leaving ${group.networkName} first")
                _network.value = null
                m.removeGroup(c, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() = connectOnceAlone(10)
                    override fun onFailure(reason: Int) = connect()
                })
            }
        }
    }

    private fun reasonText(reason: Int) = when (reason) {
        WifiP2pManager.P2P_UNSUPPORTED -> "not supported"
        WifiP2pManager.BUSY -> "busy"
        else -> "error $reason"
    }
}
