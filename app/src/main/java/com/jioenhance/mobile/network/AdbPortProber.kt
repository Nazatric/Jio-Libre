package com.jioenhance.mobile.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException

enum class PortProbeState {
    /** TCP SYN-ACK received; ADB daemon is listening on this port. */
    OPEN,
    /** TCP RST received (Connection refused); host is alive on LAN, but ADB port is closed. */
    CLOSED_HOST_ALIVE,
    /** Timed out or no route; host is unreachable, asleep, or client-isolated. */
    UNREACHABLE,
}

data class PortProbeReport(
    val host: String,
    val port: Int,
    val state: PortProbeState,
    val latencyMs: Long,
    val detail: String,
)

fun interface AdbPortProber {
    suspend fun probe(host: String, port: Int, timeoutMs: Int): PortProbeReport

    companion object {
        val DEFAULT: AdbPortProber = SocketAdbPortProber()
    }
}

class SocketAdbPortProber : AdbPortProber {
    override suspend fun probe(host: String, port: Int, timeoutMs: Int): PortProbeReport =
        withContext(Dispatchers.IO) {
            val cleanHost = host.trim()
            if (cleanHost.isEmpty() || port !in 1..65535) {
                return@withContext PortProbeReport(
                    host = cleanHost,
                    port = port,
                    state = PortProbeState.UNREACHABLE,
                    latencyMs = 0L,
                    detail = "Invalid host or TCP port.",
                )
            }
            val started = System.nanoTime()
            try {
                Socket().use { socket ->
                    socket.tcpNoDelay = true
                    socket.connect(InetSocketAddress(cleanHost, port), timeoutMs.coerceAtLeast(100))
                }
                val ms = (System.nanoTime() - started) / 1_000_000L
                PortProbeReport(
                    host = cleanHost,
                    port = port,
                    state = PortProbeState.OPEN,
                    latencyMs = ms,
                    detail = "TCP port $port is OPEN (${ms} ms).",
                )
            } catch (e: ConnectException) {
                val ms = (System.nanoTime() - started) / 1_000_000L
                PortProbeReport(
                    host = cleanHost,
                    port = port,
                    state = PortProbeState.CLOSED_HOST_ALIVE,
                    latencyMs = ms,
                    detail = "Host $cleanHost is reachable on LAN, but TCP port $port refused connection (ADB disabled or asleep).",
                )
            } catch (e: SocketTimeoutException) {
                val ms = (System.nanoTime() - started) / 1_000_000L
                PortProbeReport(
                    host = cleanHost,
                    port = port,
                    state = PortProbeState.UNREACHABLE,
                    latencyMs = ms,
                    detail = "Timed out after ${timeoutMs} ms reaching $cleanHost:$port.",
                )
            } catch (e: NoRouteToHostException) {
                val ms = (System.nanoTime() - started) / 1_000_000L
                PortProbeReport(
                    host = cleanHost,
                    port = port,
                    state = PortProbeState.UNREACHABLE,
                    latencyMs = ms,
                    detail = "No route to host $cleanHost (check Wi-Fi subnet or AP isolation).",
                )
            } catch (e: IOException) {
                val ms = (System.nanoTime() - started) / 1_000_000L
                PortProbeReport(
                    host = cleanHost,
                    port = port,
                    state = PortProbeState.UNREACHABLE,
                    latencyMs = ms,
                    detail = e.message ?: "Network I/O error probing $cleanHost:$port.",
                )
            }
        }

    /**
     * Scans the local /24 subnet around [phoneIpv4] in parallel bounded coroutines for open port [port].
     */
    fun scanSubnetForOpenPort(
        phoneIpv4: String,
        port: Int = 5555,
        timeoutMs: Int = 450,
        concurrency: Int = 48,
    ): Flow<PortProbeReport> = flow {
        val octets = WifiIpResolver.parseIpv4Octets(phoneIpv4) ?: return@flow
        val prefix = "${octets[0]}.${octets[1]}.${octets[2]}."
        val myLastOctet = octets[3]
        val semaphore = Semaphore(concurrency.coerceIn(4, 128))

        val openHosts = coroutineScope {
            (1..254)
                .filter { it != myLastOctet }
                .map { hostNum ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val candidateIp = "$prefix$hostNum"
                            val res = probe(candidateIp, port, timeoutMs)
                            res.takeIf { it.state == PortProbeState.OPEN }
                        }
                    }
                }
                .awaitAll()
                .filterNotNull()
        }
        for (found in openHosts) {
            emit(found)
        }
    }
}
