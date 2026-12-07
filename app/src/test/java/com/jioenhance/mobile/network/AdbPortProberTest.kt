package com.jioenhance.mobile.network

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket

/**
 * Exercises the TCP port prober against a real loopback listener.
 */
class AdbPortProberTest {

    @Test
    fun `an open port is reported as open`() = runBlocking {
        val server = ServerSocket(0)
        val port = server.localPort
        try {
            val report = SocketAdbPortProber().probe("127.0.0.1", port, timeoutMs = 2000)
            assertEquals(PortProbeState.OPEN, report.state)
            assertEquals(port, report.port)
            assertTrue(report.latencyMs >= 0)
        } finally {
            server.close()
        }
    }

    @Test
    fun `a closed port on a live host is reported as refused`() = runBlocking {
        val server = ServerSocket(0)
        val port = server.localPort
        server.close()
        val report = SocketAdbPortProber().probe("127.0.0.1", port, timeoutMs = 2000)
        assertEquals(PortProbeState.CLOSED_HOST_ALIVE, report.state)
        assertTrue(report.detail.contains("refused"))
    }

    @Test
    fun `an invalid port is rejected`() = runBlocking {
        val report = SocketAdbPortProber().probe("127.0.0.1", 0, timeoutMs = 500)
        assertEquals(PortProbeState.UNREACHABLE, report.state)
    }

    @Test
    fun `an empty host is rejected`() = runBlocking {
        val report = SocketAdbPortProber().probe("   ", 5555, timeoutMs = 500)
        assertEquals(PortProbeState.UNREACHABLE, report.state)
        assertTrue(report.detail.contains("Invalid host"))
    }
}
