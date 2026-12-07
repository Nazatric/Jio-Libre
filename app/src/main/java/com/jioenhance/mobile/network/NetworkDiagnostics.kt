package com.jioenhance.mobile.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

data class NetworkDiagnosticsReport(
    val hasWifiOrHotspotLan: Boolean,
    val lanConfig: ResolvedLanConfig?,
    val vpnActive: Boolean,
    val vpnInterfaceNames: List<String>,
    val cellularActive: Boolean,
    val ipv6Available: Boolean,
    val systemDnsServers: List<String>,
    val stbTargetIp: String?,
    val stbPortProbe: PortProbeReport?,
    val dnsResolutionCheckHost: String?,
    val dnsResolvedAddresses: List<String>,
    val warnings: List<String>,
    val troubleshootingSteps: List<String>,
)

class NetworkDiagnostics(
    private val prober: AdbPortProber = AdbPortProber.DEFAULT,
) {
    suspend fun inspect(
        context: Context,
        stbIp: String? = null,
        stbPort: Int = 5555,
        dnsCheckHostname: String? = null,
    ): NetworkDiagnosticsReport = withContext(Dispatchers.IO) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val systemIfaces = WifiIpResolver.enumerateSystemInterfaces()
        val lanConfig = WifiIpResolver.resolveFromAndroidContext(context)

        var vpnActive = false
        var cellularActive = false
        val dnsServers = mutableListOf<String>()

        if (cm != null) {
            @Suppress("DEPRECATION")
            for (net in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    vpnActive = true
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    cellularActive = true
                }
                val lp: LinkProperties? = cm.getLinkProperties(net)
                lp?.dnsServers?.forEach { addr ->
                    addr.hostAddress?.substringBefore('%')?.let { host ->
                        if (host !in dnsServers) dnsServers += host
                    }
                }
            }
        }

        val vpnIfaces = systemIfaces
            .filter { it.isUp && !it.isLoopback && isVpnLikeInterface(it.interfaceName, it.ipv4Address) }
            .map { it.interfaceName }
            .distinct()
        if (vpnIfaces.isNotEmpty()) {
            vpnActive = true
        }

        val ipv6Available = lanConfig?.hasIpv6OnLan == true || dnsServers.any { ':' in it }

        val cleanStbIp = stbIp?.trim()?.takeIf { it.isNotEmpty() }
        val probeReport = if (cleanStbIp != null) {
            prober.probe(cleanStbIp, stbPort, timeoutMs = 1_500)
        } else {
            null
        }

        val cleanDnsHost = dnsCheckHostname?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedDns = if (cleanDnsHost != null) {
            runCatching {
                InetAddress.getAllByName(cleanDnsHost).mapNotNull { addr ->
                    when (addr) {
                        is Inet4Address -> addr.hostAddress
                        is Inet6Address -> addr.hostAddress?.substringBefore('%')
                        else -> addr.hostAddress
                    }
                }.distinct()
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        buildReportFromRaw(
            lanConfig = lanConfig,
            vpnActive = vpnActive,
            vpnIfaces = vpnIfaces,
            cellularActive = cellularActive,
            ipv6Available = ipv6Available,
            dnsServers = dnsServers,
            stbTargetIp = cleanStbIp,
            stbPortProbe = probeReport,
            dnsCheckHost = cleanDnsHost,
            dnsResolved = resolvedDns,
        )
    }

    companion object {
        fun isVpnLikeInterface(name: String, ipv4: String?): Boolean {
            val lower = name.trim().lowercase()
            val nameMatch = lower.startsWith("tun") ||
                lower.startsWith("wg") ||
                lower.startsWith("ppp") ||
                lower.startsWith("utun") ||
                lower.contains("tailscale") ||
                lower.contains("warp") ||
                lower.contains("vpn")
            val ipMatch = ipv4 != null && (
                WifiIpResolver.isCloudflareWarpIpv4(ipv4) ||
                    WifiIpResolver.isCgnatOrTailscaleIpv4(ipv4)
                )
            return nameMatch || ipMatch
        }

        fun buildReportFromRaw(
            lanConfig: ResolvedLanConfig?,
            vpnActive: Boolean,
            vpnIfaces: List<String>,
            cellularActive: Boolean,
            ipv6Available: Boolean,
            dnsServers: List<String>,
            stbTargetIp: String?,
            stbPortProbe: PortProbeReport?,
            dnsCheckHost: String?,
            dnsResolved: List<String>,
        ): NetworkDiagnosticsReport {
            val warnings = mutableListOf<String>()
            val steps = mutableListOf<String>()

            if (lanConfig == null) {
                warnings += "No physical Wi-Fi, Ethernet, or Mobile Hotspot LAN IPv4 address detected."
                steps += "Connect your phone to the same Wi-Fi router as your Jio STB, or enable your phone's Wi-Fi Hotspot and connect the STB to it."
            }
            if (vpnActive) {
                val ifaceLabel = if (vpnIfaces.isNotEmpty()) " (${vpnIfaces.joinToString()})" else ""
                warnings += "Active VPN tunnel detected$ifaceLabel. VPN routing can hijack local LAN packets to 192.168.x.x / 10.x.x.x."
                steps += "Pause WireGuard, Cloudflare WARP, Tailscale, or commercial VPN apps before connecting to your STB."
            }
            if (ipv6Available) {
                warnings += "IPv6 connectivity / IPv6 DNS servers detected on this network. Android TV prefers IPv6 AAAA DNS resolvers over static IPv4 DNS settings."
                steps += "If testing custom router DNS or NextDNS Linked IP, ensure IPv6 DNS is also configured or disable SLAAC/DHCPv6 DNS announcements on your lab router."
            }
            if (lanConfig != null && stbTargetIp != null) {
                if (!WifiIpResolver.isValidPhysicalLanIpv4(stbTargetIp)) {
                    warnings += "Entered STB IP ($stbTargetIp) is not a valid private RFC1918 LAN IPv4 address."
                } else if (!WifiIpResolver.isSameSubnet(lanConfig.phoneIpv4, stbTargetIp, lanConfig.prefixLength)) {
                    warnings += "Subnet mismatch: Phone (${lanConfig.phoneIpv4}/${lanConfig.prefixLength}) and STB ($stbTargetIp) are on different subnets."
                    steps += "Connect both your phone and Jio STB to the exact same router SSID (avoid Guest Wi-Fi with AP/client isolation)."
                }
            }
            if (stbPortProbe != null) {
                when (stbPortProbe.state) {
                    PortProbeState.OPEN -> Unit
                    PortProbeState.CLOSED_HOST_ALIVE -> {
                        warnings += "STB ($stbTargetIp) responded on the LAN, but TCP port ${stbPortProbe.port} is closed."
                        steps += "Verify USB/Network Debugging is enabled on the STB, or wake the STB from deep sleep."
                    }
                    PortProbeState.UNREACHABLE -> {
                        warnings += "STB ($stbTargetIp:${stbPortProbe.port}) did not respond within timeout."
                        steps += "Verify the STB IP address on TV under Settings -> Network & Internet, disable Guest Wi-Fi isolation, and confirm the STB is powered on."
                    }
                }
            }

            return NetworkDiagnosticsReport(
                hasWifiOrHotspotLan = lanConfig != null,
                lanConfig = lanConfig,
                vpnActive = vpnActive,
                vpnInterfaceNames = vpnIfaces,
                cellularActive = cellularActive,
                ipv6Available = ipv6Available,
                systemDnsServers = dnsServers,
                stbTargetIp = stbTargetIp,
                stbPortProbe = stbPortProbe,
                dnsResolutionCheckHost = dnsCheckHost,
                dnsResolvedAddresses = dnsResolved,
                warnings = warnings,
                troubleshootingSteps = steps,
            )
        }

        /**
         * Validates candidate static IP fields for the Interactive TV Screen Simulator.
         * Never recommends 0.0.0.0 as DNS 2 if Android TV's IpConfiguration validator would reject it;
         * recommends a valid secondary DNS (either same local DNS resolver or explicit NextDNS secondary).
         */
        fun validateStaticIpSuggestion(
            stbIp: String,
            gatewayIp: String,
            prefixLength: Int,
            dns1: String,
            dns2: String,
        ): List<String> {
            val issues = mutableListOf<String>()
            if (!WifiIpResolver.isValidPhysicalLanIpv4(stbIp)) {
                issues += "STB IP ($stbIp) must be a valid private LAN IPv4 address."
            }
            if (!WifiIpResolver.isValidPhysicalLanIpv4(gatewayIp)) {
                issues += "Gateway ($gatewayIp) must be a valid private LAN IPv4 address."
            }
            if (prefixLength !in 8..30) {
                issues += "Network prefix length ($prefixLength) must be between 8 and 30 (typically 24)."
            }
            if (WifiIpResolver.isValidPhysicalLanIpv4(stbIp) &&
                WifiIpResolver.isValidPhysicalLanIpv4(gatewayIp) &&
                !WifiIpResolver.isSameSubnet(stbIp, gatewayIp, prefixLength)
            ) {
                issues += "STB IP ($stbIp) and Gateway ($gatewayIp) are not in the same /$prefixLength subnet."
            }
            if (stbIp.trim() == gatewayIp.trim()) {
                issues += "STB IP cannot be identical to the Gateway IP."
            }
            if (WifiIpResolver.parseIpv4Octets(dns1) == null || dns1.trim() == "0.0.0.0") {
                issues += "Primary DNS ($dns1) must be a valid reachable IPv4 DNS resolver."
            }
            if (dns2.isNotBlank() && WifiIpResolver.parseIpv4Octets(dns2) == null) {
                issues += "Secondary DNS ($dns2) must be a valid IPv4 address or left matching DNS 1."
            }
            return issues
        }
    }
}
