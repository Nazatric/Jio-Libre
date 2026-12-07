package com.jioenhance.mobile.network

import kotlinx.coroutines.delay
import java.net.InetSocketAddress
import java.net.Socket

object NetProbe {

    fun isTcpOpen(host: String, port: Int, timeoutMs: Int = 1_500): Boolean {
        if (host.isBlank()) return false
        return try {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Polls until the ADB daemon answers or the timeout elapses. */
    suspend fun awaitPort(
        host: String,
        port: Int,
        timeoutMs: Long = 30_000,
        intervalMs: Long = 1_000
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (isTcpOpen(host, port, 1_200)) return true
            delay(intervalMs)
        }
        return false
    }
}
