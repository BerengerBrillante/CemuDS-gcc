// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.gccstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class LocalNetworksTest {
    private fun ip(s: String) = InetAddress.getByName(s)

    @Test
    fun `a phone hotspot is asked one by one, without this device`() {
        val all = LocalNetworks.neighbours(ip("10.120.16.206"), 24)
        assertEquals(253, all.size)
        assertTrue(ip("10.120.16.53") in all)
        assertFalse(ip("10.120.16.206") in all)
        assertFalse(ip("10.120.16.255") in all)
    }

    @Test
    fun `a large network stays limited and a small one keeps its size`() {
        assertEquals(253, LocalNetworks.neighbours(ip("172.16.5.9"), 16).size)
        assertEquals(13, LocalNetworks.neighbours(ip("172.20.10.2"), 28).size)
        assertEquals(0, LocalNetworks.neighbours(ip("10.0.0.1"), 32).size)
    }

    @Test
    fun `broadcast and same network follow the prefix`() {
        assertEquals(ip("10.120.16.255"), LocalNetworks.broadcast(ip("10.120.16.206"), 24))
        assertEquals(ip("172.20.10.15"), LocalNetworks.broadcast(ip("172.20.10.2"), 28))
        assertTrue(LocalNetworks.sameNetwork(ip("192.168.1.30"), ip("192.168.1.26"), 24))
        assertFalse(LocalNetworks.sameNetwork(ip("192.168.49.1"), ip("192.168.1.26"), 24))
    }
}
