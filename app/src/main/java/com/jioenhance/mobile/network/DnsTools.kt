package com.jioenhance.mobile.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger

/**
 * A very small DNS client.
 *
 * The app only needs one thing from DNS: the answer for a single `A` record, asked of a specific
 * server so that the answer can be trusted. The system resolver cannot be used for that, because
 * it never tells the app which server answered.
 */
object DnsTools {

    private const val TYPE_A = 1
    private const val CLASS_IN = 1

    private val transactionId = AtomicInteger(0x1000)

    /**
     * Asks [serverAddress] for the `A` records of [hostname].
     *
     * @return the addresses the server answered with; an empty list when the server did not
     *   answer, answered with a different record type, or answered with a failure code.
     */
    suspend fun resolveA(
        serverAddress: String,
        hostname: String,
        timeoutMs: Long = 4_000L,
    ): List<String> = withContext(Dispatchers.IO) {
        val server = runCatching { InetAddress.getByName(serverAddress) }.getOrNull()
            ?: return@withContext emptyList()
        val query = buildQuery(hostname) ?: return@withContext emptyList()

        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = timeoutMs.toInt()
                socket.send(DatagramPacket(query, query.size, server, 53))
                val buffer = ByteArray(1500)
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                parseAnswers(packet.data, packet.length)
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Builds a standard recursive query for one `A` record.
     */
    fun buildQuery(hostname: String): ByteArray? {
        val id = transactionId.incrementAndGet() and 0xFFFF
        val labels = hostname.trim().trimEnd('.').split('.').filter { it.isNotEmpty() }
        if (labels.isEmpty()) return null

        val bytes = ArrayList<Byte>(32 + labels.sumOf { it.length + 1 })
        bytes += (id shr 8).toByte()
        bytes += (id and 0xFF).toByte()
        // Standard query, recursion desired.
        bytes += 0x01.toByte()
        bytes += 0x00.toByte()
        bytes += 0x00.toByte(); bytes += 0x01.toByte() // QDCOUNT
        bytes += 0x00.toByte(); bytes += 0x00.toByte() // ANCOUNT
        bytes += 0x00.toByte(); bytes += 0x00.toByte() // NSCOUNT
        bytes += 0x00.toByte(); bytes += 0x00.toByte() // ARCOUNT
        for (label in labels) {
            val raw = label.toByteArray(Charsets.UTF_8)
            if (raw.size > 63) return null
            bytes += raw.size.toByte()
            raw.forEach { byte -> bytes += byte }
        }
        bytes += 0x00.toByte() // end of the name
        bytes += 0x00.toByte(); bytes += TYPE_A.toByte() // QTYPE
        bytes += 0x00.toByte(); bytes += CLASS_IN.toByte() // QCLASS
        return bytes.toByteArray()
    }

    /**
     * Reads every `A` record out of a DNS answer.
     */
    fun parseAnswers(data: ByteArray, length: Int): List<String> {
        if (length < 12) return emptyList()
        val flags = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
        val responseCode = flags and 0x000F
        if (responseCode != 0) return emptyList()

        val questionCount = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        val answerCount = ((data[6].toInt() and 0xFF) shl 8) or (data[7].toInt() and 0xFF)
        if (answerCount <= 0) return emptyList()

        var offset = 12
        repeat(questionCount) {
            offset = skipName(data, offset) ?: return emptyList()
            offset += 4 // QTYPE and QCLASS
        }

        val addresses = mutableListOf<String>()
        repeat(answerCount) {
            offset = skipName(data, offset) ?: return addresses
            if (offset + 10 > length) return addresses
            val type = ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
            val dataLength = ((data[offset + 8].toInt() and 0xFF) shl 8) or
                (data[offset + 9].toInt() and 0xFF)
            offset += 10
            if (offset + dataLength > length) return addresses
            if (type == TYPE_A && dataLength == 4) {
                val first = data[offset].toInt() and 0xFF
                val second = data[offset + 1].toInt() and 0xFF
                val third = data[offset + 2].toInt() and 0xFF
                val fourth = data[offset + 3].toInt() and 0xFF
                addresses += "$first.$second.$third.$fourth"
            }
            offset += dataLength
        }
        return addresses
    }

    /**
     * Skips a (possibly compressed) name and returns the offset just after it.
     */
    private fun skipName(data: ByteArray, start: Int): Int? {
        var offset = start
        while (true) {
            if (offset >= data.size) return null
            val length = data[offset].toInt() and 0xFF
            when {
                length == 0 -> return offset + 1
                (length and 0xC0) == 0xC0 -> return offset + 2
                else -> {
                    offset += 1 + length
                    if (offset > data.size) return null
                }
            }
        }
    }
}
