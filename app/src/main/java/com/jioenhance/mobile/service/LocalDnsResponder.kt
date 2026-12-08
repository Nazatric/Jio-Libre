package com.jioenhance.mobile.service

import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A tiny DNS responder that the phone runs on its own hotspot address.
 *
 * When the phone is the hotspot it is the gateway *and* the DNS server for everything that joins
 * it, so a responder bound to that address sees the queries of the set-top box. The responder
 * answers the provisioning host with the phone's own address and passes every other query on to a
 * public resolver.
 *
 * Android itself usually keeps the DNS port of the hotspot address for itself, so [start] reports
 * clearly when the port cannot be taken and the setup falls back to a rewrite service.
 */
class LocalDnsResponder(
    private val bindAddress: String,
    private val rewriteTarget: String,
    private val rewrittenHosts: Set<String>,
    private val upstreamServers: List<String> = listOf("1.1.1.1", "8.8.8.8"),
) {

    private val running = AtomicBoolean(false)
    private var socket: DatagramSocket? = null
    private var worker: Thread? = null

    val isRunning: Boolean get() = running.get()

    val boundAddress: String get() = bindAddress

    /**
     * Starts the responder.
     *
     * @return `null` when the responder is running, otherwise a message that explains why the
     *   phone cannot answer DNS itself.
     */
    fun start(): String? {
        if (running.get()) return null
        val target = runCatching { InetAddress.getByName(rewriteTarget) }.getOrNull()
            ?: return "The phone's hotspot address ($rewriteTarget) is not a usable IP address."
        if (!target.is4ByteAddress) {
            return "The phone's hotspot address ($rewriteTarget) is not an IPv4 address."
        }

        val bound = try {
            DatagramSocket().apply {
                reuseAddress = true
                bind(java.net.InetSocketAddress(InetAddress.getByName(bindAddress), DNS_PORT))
                soTimeout = 1_000
            }
        } catch (e: SecurityException) {
            return "Android does not allow this app to answer DNS on $bindAddress."
        } catch (e: Exception) {
            return "The DNS port on $bindAddress is already taken by the phone itself " +
                "(${e.message ?: e::class.java.simpleName})."
        }

        socket = bound
        running.set(true)
        worker = Thread({ serve(bound, target) }, "jioenhance-local-dns").apply {
            isDaemon = true
            start()
        }
        Log.i(TAG, "Local DNS responder is listening on $bindAddress:$DNS_PORT")
        return null
    }

    /** Stops the responder. */
    fun stop() {
        if (!running.getAndSet(false)) return
        runCatching { socket?.close() }
        socket = null
        runCatching { worker?.join(500) }
        worker = null
    }

    private fun serve(bound: DatagramSocket, target: InetAddress) {
        val buffer = ByteArray(1500)
        while (running.get()) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                bound.receive(packet)
            } catch (e: Exception) {
                if (running.get() && e !is java.net.SocketTimeoutException) {
                    Log.w(TAG, "DNS receive failed: ${e.message}")
                }
                continue
            }
            val query = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
            val client = packet.address
            val clientPort = packet.port

            val question = readQuestion(query)
            if (question == null) continue
            val (name, type) = question

            val answer = if (type == TYPE_A && rewrittenHosts.any { it.equals(name, ignoreCase = true) }) {
                buildAnswer(query, target)
            } else {
                forward(query)
            }

            if (answer != null) {
                runCatching {
                    bound.send(DatagramPacket(answer, answer.size, client, clientPort))
                }
            }
        }
    }

    /**
     * Sends the query to a public resolver and returns the answer unchanged.
     */
    private fun forward(query: ByteArray): ByteArray? {
        for (server in upstreamServers) {
            val address = runCatching { InetAddress.getByName(server) }.getOrNull() ?: continue
            val answer = runCatching {
                DatagramSocket().use { socket ->
                    socket.soTimeout = 2_500
                    socket.send(DatagramPacket(query, query.size, address, DNS_PORT))
                    val buffer = ByteArray(1500)
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
                }
            }.getOrNull()
            if (answer != null) return answer
        }
        return null
    }

    /**
     * Reads the question name and type out of a query.
     */
    private fun readQuestion(query: ByteArray): Pair<String, Int>? {
        if (query.size < 12) return null
        val labels = mutableListOf<String>()
        var offset = 12
        while (offset < query.size) {
            val length = query[offset].toInt() and 0xFF
            if (length == 0) {
                offset += 1
                break
            }
            if ((length and 0xC0) != 0) return null
            if (offset + 1 + length > query.size) return null
            labels += String(query, offset + 1, length, Charsets.UTF_8)
            offset += 1 + length
        }
        if (offset + 4 > query.size) return null
        val type = ((query[offset].toInt() and 0xFF) shl 8) or (query[offset + 1].toInt() and 0xFF)
        return labels.joinToString(".") to type
    }

    /**
     * Builds the answer for a rewritten name.
     */
    private fun buildAnswer(query: ByteArray, target: InetAddress): ByteArray {
        val questionLength = question.size - 12
        val answer = ByteArray(12 + questionLength + 16)
        // The transaction id and the question are copied over unchanged.
        System.arraycopy(query, 0, answer, 0, 12 + questionLength)
        answer[2] = 0x81.toByte() // response, recursion desired
        answer[3] = 0x80.toByte() // recursion available, no error
        answer[6] = 0x00.toByte()
        answer[7] = 0x01.toByte() // one answer
        var offset = 12 + questionLength
        answer[offset] = 0xC0.toByte() // pointer to the question name
        answer[offset + 1] = 0x0C.toByte()
        answer[offset + 2] = 0x00.toByte()
        answer[offset + 3] = TYPE_A.toByte()
        answer[offset + 4] = 0x00.toByte()
        answer[offset + 5] = CLASS_IN.toByte()
        answer[offset + 6] = 0x00.toByte()
        answer[offset + 7] = 0x00.toByte()
        answer[offset + 8] = 0x00.toByte()
        answer[offset + 9] = 0x3C.toByte() // TTL 60
        answer[offset + 10] = 0x00.toByte()
        answer[offset + 11] = 0x04.toByte() // four address bytes
        val raw = target.address
        for (index in 0 until 4) {
            answer[offset + 12 + index] = raw[index]
        }
        return answer
    }

    companion object {
        private const val TAG = "LocalDnsResponder"
        const val DNS_PORT = 53
        private const val TYPE_A = 1
        private const val CLASS_IN = 1
    }
}
