package com.jioenhance.mobile.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface

data class CandidateInterfaceAddress(
    val interfaceName: String,
    val ipv4Address: String?,
    val prefixLength: Int?,
    val ipv6Addresses: List<String> = emptyList(),
    val isUp: Boolean = true,
    val isLoopback: Boolean = false,
    val isPointToPoint: Boolean = false,
)

data class ResolvedLanConfig(
    val interfaceName: String,
    val phoneIpv4: String,
    val prefixLength: Int,
    val subnetMask: String,
    val networkAddress: String,
    val gatewayIpv4: String,
    val suggestedStbIpv4: String,
    val hasIpv6OnLan: Boolean,
    val ipv6Addresses: List<String>,
)

/**
 * Resolves the physical Wi-Fi / Ethernet / Hotspot LAN IPv4 address of the Android phone,
 * strictly excluding VPN tunnels (`tun0`, `wg0`, WARP `172.16.0.2`, Tailscale/CGNAT `100.64.0.0/10`),
 * cellular interfaces (`rmnet*`, `ccmni*`, `pdp_ip*`), loopback, link-local, and virtual bridges.
 */
object WifiIpResolver {

    private val EXCLUDED_IFACE_PREFIXES = listOf(
        "tun", "tap", "utun", "ppp", "wg", "tailscale", "ts", "zt", "zerotier",
        "warp", "cloudflare", "openvpn", "nord", "mullvad", "proton",
        "rmnet", "r_rmnet", "ccmni", "pdp", "clat", "v4-rmnet", "wwan", "usb_rmnet",
        "lo", "dummy", "docker", "br-", "veth", "virbr", "vmnet", "vbox", "sit", "ip6tnl",
    )

    private val PREFERRED_WIFI_HOTSPOT_PREFIXES = listOf(
        "wlan", "ap", "swlan", "softap", "eth", "en", "rndis", "ncm", "p2p-wlan",
    )

    fun isExcludedInterfaceName(name: String): Boolean {
        val lower = name.trim().lowercase()
        if (lower.isEmpty()) return true
        return EXCLUDED_IFACE_PREFIXES.any { prefix ->
            lower == prefix || lower.startsWith(prefix) || lower.contains("vpn") || lower.contains("wireguard")
        }
    }

    fun isRfc1918Ipv4(ip: String): Boolean {
        val octets = parseIpv4Octets(ip) ?: return false
        val (a, b, _, _) = octets
        return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168)
    }

    fun isCgnatOrTailscaleIpv4(ip: String): Boolean {
        val octets = parseIpv4Octets(ip) ?: return false
        val (a, b, _, _) = octets
        return a == 100 && b in 64..127
    }

    fun isCloudflareWarpIpv4(ip: String): Boolean = ip.trim() == "172.16.0.2"

    fun isValidPhysicalLanIpv4(ip: String): Boolean {
        val octets = parseIpv4Octets(ip) ?: return false
        if (octets[0] == 127 || octets[0] == 0) return false
        if (octets[0] == 169 && octets[1] == 254) return false
        if (isCgnatOrTailscaleIpv4(ip) || isCloudflareWarpIpv4(ip)) return false
        return isRfc1918Ipv4(ip)
    }

    fun parseIpv4Octets(ip: String): IntArray? {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0..3) {
            val part = parts[i]
            if (part.isEmpty() || (part.length > 1 && part.startsWith('0'))) return null
            val n = part.toIntOrNull() ?: return null
            if (n !in 0..255) return null
            out[i] = n
        }
        return out
    }

    fun ipv4ToInt(ip: String): Int? {
        val o = parseIpv4Octets(ip) ?: return null
        return ((o[0] and 0xFF) shl 24) or
            ((o[1] and 0xFF) shl 16) or
            ((o[2] and 0xFF) shl 8) or
            (o[3] and 0xFF)
    }

    fun intToIpv4(bits: Int): String {
        return "${(bits ushr 24) and 0xFF}.${(bits ushr 16) and 0xFF}.${(bits ushr 8) and 0xFF}.${bits and 0xFF}"
    }

    fun prefixToSubnetMask(prefixLength: Int): String {
        val clamped = prefixLength.coerceIn(8, 30)
        val mask = (-1 shl (32 - clamped))
        return intToIpv4(mask)
    }

    fun computeNetworkAddress(ip: String, prefixLength: Int): String? {
        val ipInt = ipv4ToInt(ip) ?: return null
        val clamped = prefixLength.coerceIn(8, 30)
        val mask = (-1 shl (32 - clamped))
        return intToIpv4(ipInt and mask)
    }

    fun deriveGatewayIfUnknown(phoneIp: String, prefixLength: Int): String {
        val netAddr = computeNetworkAddress(phoneIp, prefixLength) ?: return ""
        val netInt = ipv4ToInt(netAddr) ?: return ""
        val candidateOne = intToIpv4(netInt or 1)
        // If phone itself is .1 (e.g. phone is acting as Mobile Hotspot gateway!), phone IS the gateway.
        return candidateOne
    }

    /**
     * Suggests a safe static IPv4 for the TV Screen Simulator on the actual detected subnet
     * without hardcoding 192.168.29.45 or colliding with phoneIp or gatewayIp.
     */
    fun suggestNonCollidingStbIp(phoneIp: String, gatewayIp: String, prefixLength: Int): String {
        val netAddr = computeNetworkAddress(phoneIp, prefixLength) ?: return phoneIp
        val netInt = ipv4ToInt(netAddr) ?: return phoneIp
        val clamped = prefixLength.coerceIn(16, 30)
        val hostMask = (1 shl (32 - clamped)) - 1
        val maxUsableHost = (hostMask - 1).coerceAtLeast(2)

        val preferredOffsets = listOf(180, 150, 120, 90, 55, 25, 10, 2)
        for (offset in preferredOffsets) {
            if (offset < maxUsableHost) {
                val candidate = intToIpv4(netInt or offset)
                if (candidate != phoneIp && candidate != gatewayIp) {
                    return candidate
                }
            }
        }
        for (offset in 2..maxUsableHost) {
            val candidate = intToIpv4(netInt or offset)
            if (candidate != phoneIp && candidate != gatewayIp) {
                return candidate
            }
        }
        return phoneIp
    }

    fun scoreCandidate(candidate: CandidateInterfaceAddress): Int {
        if (!candidate.isUp || candidate.isLoopback || candidate.isPointToPoint) return -1
        if (isExcludedInterfaceName(candidate.interfaceName)) return -1
        val ip = candidate.ipv4Address ?: return -1
        if (!isValidPhysicalLanIpv4(ip)) return -1

        val octets = parseIpv4Octets(ip) ?: return -1
        var score = 0
        val lower = candidate.interfaceName.lowercase()
        when {
            lower.startsWith("wlan") -> score += 200
            lower.startsWith("ap") || lower.startsWith("swlan") || lower.contains("softap") -> score += 190
            lower.startsWith("eth") || lower.startsWith("en") -> score += 180
            PREFERRED_WIFI_HOTSPOT_PREFIXES.any { lower.startsWith(it) } -> score += 150
            else -> score += 40
        }

        if (octets[0] == 192 && octets[1] == 168) {
            score += 80
            if (octets[2] == 29) score += 15 // Common JioFiber / AirFiber LAN
        } else if (octets[0] == 10) {
            score += 50
        } else if (octets[0] == 172 && octets[1] in 16..31) {
            score += 30
        }
        return score
    }

    fun selectBestLanConfig(
        candidates: List<CandidateInterfaceAddress>,
        explicitGatewayIp: String? = null,
    ): ResolvedLanConfig? {
        val best = candidates
            .map { it to scoreCandidate(it) }
            .filter { it.second >= 0 }
            .maxByOrNull { it.second }
            ?.first ?: return null

        val phoneIp = best.ipv4Address ?: return null
        val prefix = (best.prefixLength ?: 24).takeIf { it in 8..30 } ?: 24
        val mask = prefixToSubnetMask(prefix)
        val networkAddr = computeNetworkAddress(phoneIp, prefix) ?: phoneIp
        val gateway = explicitGatewayIp?.takeIf { isValidPhysicalLanIpv4(it) && isSameSubnet(phoneIp, it, prefix) }
            ?: deriveGatewayIfUnknown(phoneIp, prefix)
        val suggestedStb = suggestNonCollidingStbIp(phoneIp, gateway, prefix)
        val globalOrUlaIpv6 = best.ipv6Addresses.filter { addr ->
            val clean = addr.substringBefore('%').lowercase()
            clean.isNotBlank() && !clean.startsWith("fe80:") && clean != "::1"
        }

        return ResolvedLanConfig(
            interfaceName = best.interfaceName,
            phoneIpv4 = phoneIp,
            prefixLength = prefix,
            subnetMask = mask,
            networkAddress = networkAddr,
            gatewayIpv4 = gateway,
            suggestedStbIpv4 = suggestedStb,
            hasIpv6OnLan = globalOrUlaIpv6.isNotEmpty(),
            ipv6Addresses = globalOrUlaIpv6,
        )
    }

    fun isSameSubnet(ipA: String, ipB: String, prefixLength: Int): Boolean {
        val a = ipv4ToInt(ipA) ?: return false
        val b = ipv4ToInt(ipB) ?: return false
        val clamped = prefixLength.coerceIn(8, 30)
        val mask = (-1 shl (32 - clamped))
        return (a and mask) == (b and mask)
    }

    fun enumerateSystemInterfaces(): List<CandidateInterfaceAddress> {
        val list = mutableListOf<CandidateInterfaceAddress>()
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull() ?: return emptyList()
        while (interfaces.hasMoreElements()) {
            val nif = interfaces.nextElement() ?: continue
            val isUp = runCatching { nif.isUp }.getOrDefault(false)
            val isLoopback = runCatching { nif.isLoopback }.getOrDefault(false)
            val isPtp = runCatching { nif.isPointToPoint }.getOrDefault(false)
            var v4: String? = null
            var prefix: Int? = null
            val v6List = mutableListOf<String>()

            for (ia in nif.interfaceAddresses) {
                val addr = ia.address ?: continue
                when (addr) {
                    is Inet4Address -> {
                        val host = addr.hostAddress
                        if (v4 == null && host != null && !addr.isLoopbackAddress) {
                            v4 = host
                            prefix = ia.networkPrefixLength.toInt().takeIf { it in 1..32 }
                        }
                    }
                    is Inet6Address -> {
                        val host = addr.hostAddress?.substringBefore('%')
                        if (!host.isNullOrBlank() && !addr.isLoopbackAddress) {
                            v6List += host
                        }
                    }
                }
            }
            list += CandidateInterfaceAddress(
                interfaceName = nif.name ?: "",
                ipv4Address = v4,
                prefixLength = prefix,
                ipv6Addresses = v6List,
                isUp = isUp,
                isLoopback = isLoopback,
                isPointToPoint = isPtp,
            )
        }
        return list
    }

    fun resolveFromAndroidContext(context: Context): ResolvedLanConfig? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        var detectedGateway: String? = null
        val linkCandidates = mutableListOf<CandidateInterfaceAddress>()

        if (cm != null) {
            @Suppress("DEPRECATION")
            val networks = cm.allNetworks
            for (net in networks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                if (isVpn) continue
                val isWifiOrEth = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                if (!isWifiOrEth) continue

                val lp: LinkProperties = cm.getLinkProperties(net) ?: continue
                val iface = lp.interfaceName ?: "wlan0"
                var v4: String? = null
                var pfx: Int? = null
                val v6 = mutableListOf<String>()
                for (la in lp.linkAddresses) {
                    val addr = la.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress && v4 == null) {
                        v4 = addr.hostAddress
                        pfx = la.prefixLength
                    } else if (addr is Inet6Address && !addr.isLoopbackAddress) {
                        addr.hostAddress?.substringBefore('%')?.let { v6 += it }
                    }
                }
                for (route in lp.routes) {
                    val gw = route.gateway
                    if (route.isDefaultRoute && gw is Inet4Address && !gw.isLoopbackAddress) {
                        val gwStr = gw.hostAddress
                        if (!gwStr.isNullOrBlank() && gwStr != "0.0.0.0") {
                            detectedGateway = gwStr
                        }
                    }
                }
                linkCandidates += CandidateInterfaceAddress(
                    interfaceName = iface,
                    ipv4Address = v4,
                    prefixLength = pfx,
                    ipv6Addresses = v6,
                    isUp = true,
                    isLoopback = false,
                    isPointToPoint = false,
                )
            }
        }

        // Merge with NetworkInterface enumeration so Mobile Hotspot AP interfaces (`ap0`, `wlan1`, `swlan0`),
        // which Android often omits from ConnectivityManager.allNetworks, are reliably detected!
        val sysCandidates = enumerateSystemInterfaces()
        val combined = (linkCandidates + sysCandidates).distinctBy { "${it.interfaceName}:${it.ipv4Address}" }
        return selectBestLanConfig(combined, explicitGatewayIp = detectedGateway)
    }
}
