package com.jioenhance.mobile.network

/**
 * The phone's own address on the Wi-Fi hotspot it hands out.
 *
 * When the phone is the hotspot it is also the gateway and the DNS server for everything that
 * joins it, so this address is the one the set-top box has to be pointed at.
 */
data class HotspotStatus(
    val ipv4: String? = null,
    val prefixLength: Int? = null,
    val interfaceName: String? = null,
    val networkAddress: String? = null,
    val gatewayIpv4: String? = null,
    /** `true` when the phone looks like the hotspot of the network it is on. */
    val isHotspot: Boolean = false,
    /** Every address the phone owns, so the UI can explain what it found. */
    val candidates: List<String> = emptyList(),
) {
    /** The address the box has to use as its DNS server when the phone answers DNS itself. */
    val dnsServerAddress: String? get() = ipv4

    /** A free address on the hotspot subnet that the box can be given as a static address. */
    val suggestedBoxAddress: String
        get() {
            val address = ipv4 ?: return ""
            val prefix = prefixLength ?: 24
            val gateway = gatewayIpv4.orEmpty()
            val octets = WifiIpResolver.parseIpv4Octets(address) ?: return ""
            // `.50` is the first choice because it is easy to read on a television remote. The
            // phone may already own that address, and on a small network it may not even be
            // inside it, so the next free address is asked for when the simple answer will not do.
            for (host in 50..59) {
                val candidate = "${octets[0]}.${octets[1]}.${octets[2]}.$host"
                if (!WifiIpResolver.isSameSubnet(candidate, address, prefix)) continue
                if (candidate == address || candidate == gateway) continue
                return candidate
            }
            val free = WifiIpResolver.suggestNonCollidingStbIp(address, gateway, prefix)
            return if (free.isNotBlank() && free != address) free else ""
        }
}

/**
 * Works out whether the phone is currently running a Wi-Fi hotspot.
 *
 * A phone that runs a hotspot owns the gateway address of its own little network: the address
 * ends in `.1` and sits in one of the ranges Android uses for the soft access point
 * (`192.168.43.0/24` by default, `192.168.42.0/24` on some builds). A phone that is only a
 * Wi-Fi client of a home router has a different address from that router's gateway, so the two
 * cases never look the same.
 */
object HotspotNetwork {

    /** The ranges Android uses for the soft access point. */
    private val SOFT_AP_PREFIXES = listOf(
        "192.168.43.",
        "192.168.42.",
        "192.168.155.",
        "192.168.196.",
        "192.168.44.",
    )

    fun detect(): HotspotStatus {
        val candidates = WifiIpResolver.enumerateSystemInterfaces()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .filter { !WifiIpResolver.isExcludedInterfaceName(it.interfaceName) }
            .mapNotNull { candidate ->
                val ip = candidate.ipv4Address ?: return@mapNotNull null
                if (!WifiIpResolver.isValidPhysicalLanIpv4(ip)) return@mapNotNull null
                val prefix = (candidate.prefixLength ?: 24).coerceIn(8, 30)
                val network = WifiIpResolver.computeNetworkAddress(ip, prefix) ?: return@mapNotNull null
                val gateway = WifiIpResolver.deriveGatewayIfUnknown(ip, prefix)
                ScoredAddress(
                    candidate = candidate,
                    ip = ip,
                    prefix = prefix,
                    network = network,
                    gateway = gateway,
                    score = score(candidate.interfaceName, ip, gateway),
                )
            }

        val best = candidates.maxByOrNull { it.score }
            ?: return HotspotStatus(candidates = emptyList())

        val isHotspot = best.score >= 60
        return HotspotStatus(
            ipv4 = best.ip,
            prefixLength = best.prefix,
            interfaceName = best.candidate.interfaceName,
            networkAddress = best.network,
            gatewayIpv4 = best.gateway,
            isHotspot = isHotspot,
            candidates = candidates.map { it.ip },
        )
    }

    /**
     * Scores how likely an address is to be the hotspot gateway.
     *
     * `60` is the point at which the phone is treated as the hotspot: the address is the
     * gateway of its own subnet and it sits in one of the soft access point ranges.
     */
    private fun score(interfaceName: String, ip: String, gateway: String): Int {
        var score = 0
        val lower = interfaceName.lowercase()
        val isGateway = ip == gateway
        val looksSoftAp = SOFT_AP_PREFIXES.any { ip.startsWith(it) }

        if (isGateway && looksSoftAp) score += 100
        if (isGateway) score += 70
        if (looksSoftAp) score += 60
        if (lower.startsWith("wlan") || lower.startsWith("ap") || lower.contains("softap")) score += 20
        if (lower.startsWith("eth")) score += 10
        return score
    }

    private data class ScoredAddress(
        val candidate: CandidateInterfaceAddress,
        val ip: String,
        val prefix: Int,
        val network: String,
        val gateway: String,
        val score: Int,
    )
}
