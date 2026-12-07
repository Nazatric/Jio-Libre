package com.jioenhance.mobile.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.NetworkInterface

data class LanAddress(
    val ip: String,
    val iface: String,
    val vpnActive: Boolean
)

/**
 * Finds the physical Wi-Fi IPv4 address even when a VPN owns the default route.
 * Excludes loopback, link-local, CGNAT/Tailscale (100.64.0.0/10), WARP (172.16.0.2),
 * rmnet/cellular and tunnel interfaces.
 */
object WifiIpResolver {

    fun resolve(context: Context): LanAddress? {
        var vpn = false
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        } catch (_: Exception) {
            // Capabilities are advisory; interface enumeration below still works.
        }

        val found = mutableListOf<LanAddress>()
        val interfaces = try {
            NetworkInterface.getNetworkInterfaces()
        } catch (_: Exception) {
            null
        } ?: return null

        for (nif in interfaces) {
            val name = nif.name.lowercase()
            if (!nif.isUp || nif.isLoopback) continue
            if (name.startsWith("tun") || name.startsWith("wg") || name.startsWith("ppp") ||
                name.startsWith("rmnet") || name.startsWith("dummy") || name.startsWith("lo")
            ) {
                if (name.startsWith("tun") || name.startsWith("wg")) vpn = true
                continue
            }
            for (interfaceAddress in nif.interfaceAddresses) {
                val address = interfaceAddress.address
                if (address !is Inet4Address) continue
                if (address.isLoopbackAddress || !address.isSiteLocalAddress) continue
                val ip = address.hostAddress ?: continue
                if (isExcluded(ip)) continue
                found += LanAddress(ip = ip, iface = name, vpnActive = vpn)
            }
        }

        if (found.isEmpty()) return null
        return found.sortedByDescending { score(it.iface) }.first().copy(vpnActive = vpn)
    }

    fun isExcluded(ip: String): Boolean {
        if (ip == "172.16.0.2") return true
        val parts = ip.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return true
        if (parts[0] == 100 && parts[1] in 64..127) return true
        if (parts[0] == 169 && parts[1] == 254) return true
        return false
    }

    private fun score(name: String): Int = when {
        // The STB joins the phone hotspot, so the soft-AP address is the one
        // the NextDNS rewrite must point at even when Wi-Fi is also connected.
        name.startsWith("ap") -> 5
        name.startsWith("wlan") -> 4
        name.startsWith("eth") -> 2
        else -> 1
    }

    fun subnetPrefix(ip: String): String {
        val cut = ip.lastIndexOf('.')
        return if (cut > 0) ip.substring(0, cut) else ip
    }
}
