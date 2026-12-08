package com.jioenhance.mobile.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * A device that answered on the local network.
 */
data class StbScanCandidate(
    val ip: String,
    val openPorts: List<Int>,
) {
    /** `true` when the device answers on the wireless debugging port. */
    val hasAdb: Boolean get() = openPorts.contains(ADB_PORT)

    /** `true` when the device answers on the TR-064 management port. */
    val hasTr064: Boolean get() = openPorts.contains(TR064_PORT)

    companion object {
        const val ADB_PORT = 5555
        const val TR064_PORT = 7547
        const val HTTP_PORT = 8080
        const val CWMP_PORT = 8443
    }
}

/**
 * Looks for the set-top box on the local network.
 *
 * The box is not announced in any way, so the only way to find it is to try the handful of ports
 * it may listen on. The scan is small (one /24) and every connection attempt is short, so it
 * finishes in a couple of seconds and does not disturb anything else on the network.
 */
object StbNetworkScanner {

    /** The ports that are worth trying on a Jio set-top box. */
    val DEFAULT_PORTS = listOf(
        StbScanCandidate.ADB_PORT,
        StbScanCandidate.TR064_PORT,
        StbScanCandidate.HTTP_PORT,
        StbScanCandidate.CWMP_PORT,
    )

    /**
     * Scans the network the phone is on for a set-top box.
     *
     * @param networkAddress the network address, for example `192.168.43.0`
     * @param prefixLength the prefix length of the network
     */
    suspend fun scan(
        networkAddress: String,
        prefixLength: Int,
        ports: List<Int> = DEFAULT_PORTS,
    ): List<StbScanCandidate> = withContext(Dispatchers.IO) {
        val hosts = hostRange(networkAddress, prefixLength)
        if (hosts.isEmpty()) return@withContext emptyList()

        val gate = Semaphore(24)
        coroutineScope {
            hosts.map { host ->
                async {
                    gate.withPermit {
                        val open = ports.filter { port -> isOpen(host, port) }
                        if (open.isEmpty()) null else StbScanCandidate(host, open)
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    /**
     * Checks a single address.
     */
    suspend fun probe(ip: String, ports: List<Int> = DEFAULT_PORTS): StbScanCandidate? =
        withContext(Dispatchers.IO) {
            val open = ports.filter { port -> isOpen(ip, port) }
            if (open.isEmpty()) null else StbScanCandidate(ip, open)
        }

    private fun isOpen(host: String, port: Int): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            true
        }
    }.getOrDefault(false)

    /**
     * The usable host addresses of a network, without the network and broadcast addresses.
     */
    fun hostRange(networkAddress: String, prefixLength: Int): List<String> {
        val network = WifiIpResolver.ipv4ToInt(networkAddress) ?: return emptyList()
        val prefix = prefixLength.coerceIn(8, 30)
        val size = 1 shl (32 - prefix)
        if (size > 1024) return emptyList()
        val mask = (-1 shl (32 - prefix))
        val first = (network and mask) or 1
        val last = (network and mask) or (size - 2)
        if (last < first) return emptyList()
        return (first..last).map { WifiIpResolver.intToIpv4(it) }
    }

    private const val CONNECT_TIMEOUT_MS = 350
}
