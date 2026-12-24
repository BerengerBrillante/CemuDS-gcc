// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * The networks this device shares with the others: Wi-Fi, its own hotspot, Wi-Fi Direct, a cable.
 *
 * Android's list of networks leaves out the hotspot this device makes itself, so the addresses
 * come from the network interfaces. And when a Wi-Fi has no Internet (often the case of a phone's
 * hotspot), Android sends everything through the mobile network: the sockets are then tied to
 * the Wi-Fi they are meant for ([networkFor]).
 */
object LocalNetworks {
    data class Local(val address: Inet4Address, val prefix: Int, val interfaceName: String) {
        val isWifiDirect get() = interfaceName.startsWith("p2p") || address.hostAddress == WIFI_DIRECT_OWNER
    }

    /** Address of the group owner in a Wi-Fi Direct group: always this one on Android. */
    const val WIFI_DIRECT_OWNER = "192.168.49.1"

    private val notShared = listOf("rmnet", "v4-", "ccmni", "pdp", "tun", "ppp", "dummy", "clat")

    fun all(): List<Local> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .filter { nif -> notShared.none { nif.name.startsWith(it) } }
            .flatMap { nif ->
                nif.interfaceAddresses.mapNotNull { a ->
                    (a.address as? Inet4Address)?.let { Local(it, a.networkPrefixLength.toInt(), nif.name) }
                }
            }
    } catch (_: Exception) {
        emptyList()
    }

    fun isOwn(address: InetAddress): Boolean = all().any { it.address == address }

    private fun toInt(a: InetAddress) = a.address.fold(0) { n, b -> (n shl 8) or (b.toInt() and 0xff) }

    private fun fromInt(n: Int): InetAddress =
        InetAddress.getByAddress(byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()))

    private fun mask(prefix: Int) = if (prefix <= 0) 0 else -1 shl (32 - prefix.coerceAtMost(32))

    fun sameNetwork(a: InetAddress, b: InetAddress, prefix: Int): Boolean =
        a is Inet4Address && b is Inet4Address && toInt(a) and mask(prefix) == toInt(b) and mask(prefix)

    /** The address that reaches everybody on the network of [own]. */
    fun broadcast(own: InetAddress, prefix: Int): InetAddress = fromInt(toInt(own) or mask(prefix).inv())

    /** Every other address of the network of [own]; on a large network, only the nearest 254. */
    fun neighbours(own: InetAddress, prefix: Int): List<InetAddress> {
        val p = prefix.coerceIn(24, 32)
        val me = toInt(own)
        val first = me and mask(p)
        val last = me or mask(p).inv()
        return (first + 1 until last).filter { it != me }.map(::fromInt)
    }

    /** The networks of Android's list that are not mobile. */
    @Suppress("DEPRECATION")
    fun androidNetworks(context: Context): List<Network> {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        return cm.allNetworks.filter { n ->
            val c = cm.getNetworkCapabilities(n)
            c != null && !c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
    }

    /** The network [target] is on, or null: then Android's usual choice is the right one. */
    fun networkFor(context: Context, target: InetAddress): Network? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        return androidNetworks(context).firstOrNull { n ->
            cm.getLinkProperties(n)?.linkAddresses.orEmpty().any { sameNetwork(it.address, target, it.prefixLength) }
        }
    }
}
