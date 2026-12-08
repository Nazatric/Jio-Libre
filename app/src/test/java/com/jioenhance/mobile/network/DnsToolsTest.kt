package com.jioenhance.mobile.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the small DNS client the app uses to check a rewrite.
 */
class DnsToolsTest {

    @Test
    fun `builds a standard recursive query`() {
        val query = DnsTools.buildQuery("acs.oss.jio.com")
        assertTrue(query != null && query.size > 12)
        val bytes = query!!
        // Transaction id, recursion desired, one question.
        assertEquals(0x01, bytes[2].toInt() and 0xFF)
        assertEquals(0x00, bytes[3].toInt() and 0xFF)
        assertEquals(0x00, bytes[4].toInt() and 0xFF)
        assertEquals(0x01, bytes[5].toInt() and 0xFF)
        // The name is written label by label, closed with a zero byte, and followed by the
        // type and the class.
        val labels = "acs.oss.jio.com".split(".")
        assertEquals(labels.sumOf { it.length + 1 } + 1 + 4, bytes.size - 12)
        assertEquals(3, bytes[12].toInt())
        assertEquals("acs".toByteArray(Charsets.UTF_8)[0], bytes[13])
        assertEquals(0x00, bytes[bytes.size - 5].toInt() and 0xFF) // the name ends here
        assertEquals(0x00, bytes[bytes.size - 4].toInt() and 0xFF) // QTYPE high byte
        assertEquals(0x01, bytes[bytes.size - 3].toInt() and 0xFF) // QTYPE low byte (A)
        assertEquals(0x01, bytes[bytes.size - 1].toInt() and 0xFF) // QCLASS (IN)
    }

    @Test
    fun `rejects an empty hostname`() {
        assertEquals(null, DnsTools.buildQuery("   "))
    }

    @Test
    fun `reads the address out of an answer`() {
        val response = buildResponse(
            transactionId = 0x1234,
            address = byteArrayOf(192.toByte(), 168.toByte(), 43.toByte(), 1.toByte()),
        )
        val addresses = DnsTools.parseAnswers(response, response.size)
        assertEquals(listOf("192.168.43.1"), addresses)
    }

    @Test
    fun `ignores a response that carries a failure code`() {
        val response = buildResponse(
            transactionId = 0x1234,
            address = byteArrayOf(192.toByte(), 168.toByte(), 43.toByte(), 1.toByte()),
            responseCode = 3,
        )
        assertTrue(DnsTools.parseAnswers(response, response.size).isEmpty())
    }

    @Test
    fun `ignores a truncated response`() {
        val response = buildResponse(
            transactionId = 0x1234,
            address = byteArrayOf(10.toByte(), 0.toByte(), 0.toByte(), 1.toByte()),
        )
        assertTrue(DnsTools.parseAnswers(response, 6).isEmpty())
    }

    /**
     * Builds a DNS answer for `acs.oss.jio.com` with a single `A` record.
     */
    private fun buildResponse(
        transactionId: Int,
        address: ByteArray,
        responseCode: Int = 0,
    ): ByteArray {
        val question = "acs.oss.jio.com".split(".")
        val bytes = ArrayList<Byte>()
        bytes += (transactionId shr 8).toByte()
        bytes += (transactionId and 0xFF).toByte()
        bytes += 0x81.toByte()
        bytes += (0x80 or responseCode).toByte()
        bytes += 0x00.toByte(); bytes += 0x01.toByte() // QDCOUNT
        bytes += 0x00.toByte(); bytes += 0x01.toByte() // ANCOUNT
        bytes += 0x00.toByte(); bytes += 0x00.toByte() // NSCOUNT
        bytes += 0x00.toByte(); bytes += 0x00.toByte() // ARCOUNT
        question.forEach { label ->
            bytes += label.length.toByte()
            label.toByteArray(Charsets.UTF_8).forEach { bytes += it }
        }
        bytes += 0x00.toByte()
        bytes += 0x00.toByte(); bytes += 0x01.toByte() // QTYPE A
        bytes += 0x00.toByte(); bytes += 0x01.toByte() // QCLASS IN
        bytes += 0xC0.toByte(); bytes += 0x0C.toByte() // pointer to the question
        bytes += 0x00.toByte(); bytes += 0x01.toByte() // TYPE A
        bytes += 0x00.toByte(); bytes += 0x01.toByte() // CLASS IN
        bytes += 0x00.toByte(); bytes += 0x00.toByte(); bytes += 0x00.toByte(); bytes += 0x3C.toByte()
        bytes += 0x00.toByte(); bytes += 0x04.toByte() // RDLENGTH
        address.forEach { bytes += it }
        return bytes.toByteArray()
    }
}
