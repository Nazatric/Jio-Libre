package com.jioenhance.mobile.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the helpers the guided setup uses to find the box on the phone's own hotspot.
 */
class SetupNetworkTest {

    @Test
    fun `host range skips the network and the broadcast address`() {
        val hosts = StbNetworkScanner.hostRange("192.168.43.0", 24)
        assertEquals(254, hosts.size)
        assertEquals("192.168.43.1", hosts.first())
        assertEquals("192.168.43.254", hosts.last())
    }

    @Test
    fun `host range of a small network stays inside the network`() {
        val hosts = StbNetworkScanner.hostRange("10.0.0.0", 29)
        assertEquals(listOf("10.0.0.1", "10.0.0.2", "10.0.0.3", "10.0.0.4", "10.0.0.5", "10.0.0.6"), hosts)
    }

    @Test
    fun `host range refuses networks that are too large to scan`() {
        assertTrue(StbNetworkScanner.hostRange("192.168.0.0", 16).isEmpty())
    }

    @Test
    fun `the hotspot address is recognised as the gateway of its own network`() {
        val status = HotspotNetwork.detect()
        // The test machine may or may not run a hotspot, but whatever is found has to be
        // consistent: a private address with a matching prefix.
        val address = status.ipv4
        if (address != null) {
            assertTrue(WifiIpResolver.isValidPhysicalLanIpv4(address))
            assertTrue((status.prefixLength ?: 24) in 8..30)
            assertTrue(status.networkAddress != null)
        }
    }

    @Test
    fun `the suggested box address stays on the hotspot network`() {
        val status = HotspotNetwork.detect()
        val address = status.ipv4 ?: return
        val suggested = status.suggestedBoxAddress
        assertTrue(suggested.isNotBlank())
        assertTrue(WifiIpResolver.isValidPhysicalLanIpv4(suggested))
        assertTrue(
            WifiIpResolver.isSameSubnet(address, suggested, status.prefixLength ?: 24),
        )
        assertFalse(suggested == address)
    }
}
