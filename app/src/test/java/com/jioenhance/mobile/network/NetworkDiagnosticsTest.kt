package com.jioenhance.mobile.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the static IP configuration validation and the diagnostics report builder.
 */
class NetworkDiagnosticsTest {

    @Test
    fun `a consistent configuration produces no issues`() {
        val issues = NetworkDiagnostics.validateStaticIpSuggestion(
            stbIp = "192.168.29.180",
            gatewayIp = "192.168.29.1",
            prefixLength = 24,
            dns1 = "192.168.29.1",
            dns2 = "192.168.29.1",
        )
        assertTrue(issues.isEmpty())
    }

    @Test
    fun `a subnet mismatch is reported`() {
        val issues = NetworkDiagnostics.validateStaticIpSuggestion(
            stbIp = "192.168.30.180",
            gatewayIp = "192.168.29.1",
            prefixLength = 24,
            dns1 = "192.168.29.1",
            dns2 = "192.168.29.1",
        )
        assertTrue(issues.any { it.contains("not in the same") })
    }

    @Test
    fun `an invalid prefix length is reported`() {
        val issues = NetworkDiagnostics.validateStaticIpSuggestion(
            stbIp = "192.168.29.180",
            gatewayIp = "192.168.29.1",
            prefixLength = 99,
            dns1 = "192.168.29.1",
            dns2 = "192.168.29.1",
        )
        assertTrue(issues.any { it.contains("prefix length") })
    }

    @Test
    fun `zero as a DNS server is rejected`() {
        val issues = NetworkDiagnostics.validateStaticIpSuggestion(
            stbIp = "192.168.29.180",
            gatewayIp = "192.168.29.1",
            prefixLength = 24,
            dns1 = "0.0.0.0",
            dns2 = "192.168.29.1",
        )
        assertTrue(issues.any { it.contains("0.0.0.0") })
    }

    @Test
    fun `an identical STB and gateway address is rejected`() {
        val issues = NetworkDiagnostics.validateStaticIpSuggestion(
            stbIp = "192.168.29.1",
            gatewayIp = "192.168.29.1",
            prefixLength = 24,
            dns1 = "192.168.29.1",
            dns2 = "192.168.29.1",
        )
        assertTrue(issues.any { it.contains("identical") })
    }

    @Test
    fun `a public address is not accepted as a LAN address`() {
        val issues = NetworkDiagnostics.validateStaticIpSuggestion(
            stbIp = "8.8.8.8",
            gatewayIp = "192.168.29.1",
            prefixLength = 24,
            dns1 = "192.168.29.1",
            dns2 = "192.168.29.1",
        )
        assertTrue(issues.any { it.contains("private LAN IPv4") })
    }

    @Test
    fun `VPN interfaces are recognised by name and by address`() {
        assertTrue(NetworkDiagnostics.isVpnLikeInterface("tun0", "192.168.29.45"))
        assertTrue(NetworkDiagnostics.isVpnLikeInterface("wlan0", "172.16.0.2"))
        assertTrue(NetworkDiagnostics.isVpnLikeInterface("wlan0", "100.100.100.100"))
        assertFalse(NetworkDiagnostics.isVpnLikeInterface("wlan0", "192.168.29.45"))
    }

    @Test
    fun `the report explains a closed ADB port`() {
        val report = NetworkDiagnostics.buildReportFromRaw(
            lanConfig = null,
            vpnActive = false,
            vpnIfaces = emptyList(),
            cellularActive = false,
            ipv6Available = false,
            dnsServers = emptyList(),
            stbTargetIp = "192.168.29.45",
            stbPortProbe = PortProbeReport(
                host = "192.168.29.45",
                port = 5555,
                state = PortProbeState.CLOSED_HOST_ALIVE,
                latencyMs = 3,
                detail = "closed",
            ),
            dnsCheckHost = null,
            dnsResolved = emptyList(),
        )
        assertTrue(report.warnings.any { it.contains("port 5555 is closed") })
        assertTrue(report.troubleshootingSteps.isNotEmpty())
        assertFalse(report.hasWifiOrHotspotLan)
    }

    @Test
    fun `the report explains an unreachable STB`() {
        val report = NetworkDiagnostics.buildReportFromRaw(
            lanConfig = null,
            vpnActive = false,
            vpnIfaces = emptyList(),
            cellularActive = false,
            ipv6Available = false,
            dnsServers = emptyList(),
            stbTargetIp = "192.168.29.45",
            stbPortProbe = PortProbeReport(
                host = "192.168.29.45",
                port = 5555,
                state = PortProbeState.UNREACHABLE,
                latencyMs = 1500,
                detail = "timeout",
            ),
            dnsCheckHost = null,
            dnsResolved = emptyList(),
        )
        assertTrue(report.warnings.any { it.contains("did not respond") })
    }
}
