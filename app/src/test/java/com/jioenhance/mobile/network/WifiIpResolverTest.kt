package com.jioenhance.mobile.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the physical-LAN detection rules: VPN, cellular, WARP, Tailscale and CGNAT interfaces
 * must never be mistaken for the Wi-Fi address of the phone.
 */
class WifiIpResolverTest {

    private fun candidate(
        name: String,
        ipv4: String?,
        prefix: Int? = 24,
        ipv6: List<String> = emptyList(),
        up: Boolean = true,
        loopback: Boolean = false,
        pointToPoint: Boolean = false,
    ) = CandidateInterfaceAddress(name, ipv4, prefix, ipv6, up, loopback, pointToPoint)

    @Test
    fun `tunnel and cellular interfaces are excluded`() {
        assertTrue(WifiIpResolver.isExcludedInterfaceName("tun0"))
        assertTrue(WifiIpResolver.isExcludedInterfaceName("wg0"))
        assertTrue(WifiIpResolver.isExcludedInterfaceName("ppp0"))
        assertTrue(WifiIpResolver.isExcludedInterfaceName("tailscale0"))
        assertTrue(WifiIpResolver.isExcludedInterfaceName("rmnet_data0"))
        assertTrue(WifiIpResolver.isExcludedInterfaceName("ccmni0"))
        assertTrue(WifiIpResolver.isExcludedInterfaceName("warp-tun"))
        assertFalse(WifiIpResolver.isExcludedInterfaceName("wlan0"))
        assertFalse(WifiIpResolver.isExcludedInterfaceName("ap0"))
        assertFalse(WifiIpResolver.isExcludedInterfaceName("eth0"))
    }

    @Test
    fun `vpn style addresses are not valid LAN addresses`() {
        assertFalse(WifiIpResolver.isValidPhysicalLanIpv4("172.16.0.2"))
        assertFalse(WifiIpResolver.isValidPhysicalLanIpv4("100.101.102.103"))
        assertFalse(WifiIpResolver.isValidPhysicalLanIpv4("169.254.10.20"))
        assertFalse(WifiIpResolver.isValidPhysicalLanIpv4("127.0.0.1"))
        assertFalse(WifiIpResolver.isValidPhysicalLanIpv4("8.8.8.8"))
        assertTrue(WifiIpResolver.isValidPhysicalLanIpv4("192.168.29.45"))
        assertTrue(WifiIpResolver.isValidPhysicalLanIpv4("10.0.0.7"))
    }

    @Test
    fun `ipv4 parsing rejects malformed octets`() {
        assertNull(WifiIpResolver.parseIpv4Octets("192.168.1"))
        assertNull(WifiIpResolver.parseIpv4Octets("192.168.01.1"))
        assertNull(WifiIpResolver.parseIpv4Octets("192.168.1.256"))
        assertNull(WifiIpResolver.parseIpv4Octets("not-an-ip"))
        assertNotNull(WifiIpResolver.parseIpv4Octets("192.168.1.10"))
    }

    @Test
    fun `subnet maths is correct for a slash 24 network`() {
        assertEquals("255.255.255.0", WifiIpResolver.prefixToSubnetMask(24))
        assertEquals("255.255.0.0", WifiIpResolver.prefixToSubnetMask(16))
        assertEquals("255.255.255.252", WifiIpResolver.prefixToSubnetMask(30))
        assertEquals("192.168.29.0", WifiIpResolver.computeNetworkAddress("192.168.29.45", 24))
        assertEquals("192.168.0.0", WifiIpResolver.computeNetworkAddress("192.168.29.45", 16))
    }

    @Test
    fun `same subnet detection follows the prefix length`() {
        assertTrue(WifiIpResolver.isSameSubnet("192.168.29.45", "192.168.29.10", 24))
        assertFalse(WifiIpResolver.isSameSubnet("192.168.29.45", "192.168.30.10", 24))
        assertTrue(WifiIpResolver.isSameSubnet("192.168.29.45", "192.168.30.10", 16))
    }

    @Test
    fun `the best LAN interface is the physical Wi-Fi one`() {
        val candidates = listOf(
            candidate("tun0", "172.16.0.2"),
            candidate("rmnet_data0", "10.120.5.6"),
            candidate("wlan0", "192.168.29.45"),
            candidate("ap0", "192.168.43.1"),
        )
        val resolved = WifiIpResolver.selectBestLanConfig(candidates, explicitGatewayIp = "192.168.29.1")
        assertNotNull(resolved)
        assertEquals("wlan0", resolved!!.interfaceName)
        assertEquals("192.168.29.45", resolved.phoneIpv4)
        assertEquals(24, resolved.prefixLength)
        assertEquals("255.255.255.0", resolved.subnetMask)
        assertEquals("192.168.29.1", resolved.gatewayIpv4)
        assertTrue(resolved.suggestedStbIpv4.startsWith("192.168.29."))
        assertFalse(resolved.suggestedStbIpv4 == "192.168.29.45")
        assertFalse(resolved.suggestedStbIpv4 == "192.168.29.1")
    }

    @Test
    fun `a hotspot ap interface is preferred over an ethernet interface`() {
        val candidates = listOf(
            candidate("eth0", "10.10.0.5"),
            candidate("ap0", "192.168.43.1"),
        )
        val resolved = WifiIpResolver.selectBestLanConfig(candidates)
        assertNotNull(resolved)
        assertEquals("ap0", resolved!!.interfaceName)
    }

    @Test
    fun `no usable interface yields no configuration`() {
        val candidates = listOf(
            candidate("tun0", "172.16.0.2"),
            candidate("rmnet0", "10.120.5.6"),
            candidate("lo", "127.0.0.1", loopback = true),
        )
        assertNull(WifiIpResolver.selectBestLanConfig(candidates))
    }

    @Test
    fun `the suggested STB address never collides with the phone or the gateway`() {
        val suggestion = WifiIpResolver.suggestNonCollidingStbIp("192.168.29.1", "192.168.29.1", 24)
        assertFalse(suggestion == "192.168.29.1")
        assertTrue(WifiIpResolver.isSameSubnet(suggestion, "192.168.29.1", 24))
    }

    @Test
    fun `IPv6 detection keeps only globally routable addresses`() {
        val candidates = listOf(
            candidate("wlan0", "192.168.29.45", ipv6 = listOf("fe80::1234", "2401:db00::1", "fd00::5")),
        )
        val resolved = WifiIpResolver.selectBestLanConfig(candidates)
        assertNotNull(resolved)
        assertTrue(resolved!!.hasIpv6OnLan)
        assertTrue(resolved.ipv6Addresses.contains("2401:db00::1"))
        assertTrue(resolved.ipv6Addresses.contains("fd00::5"))
        assertFalse(resolved.ipv6Addresses.contains("fe80::1234"))
    }
}
