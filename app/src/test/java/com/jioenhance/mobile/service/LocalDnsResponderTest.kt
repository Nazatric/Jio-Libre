package com.jioenhance.mobile.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress

/**
 * Verifies the small DNS responder the phone runs when it is the hotspot.
 *
 * The responder answers the provisioning name with the address of the phone and passes every
 * other query on, so the tests check the two things that can go wrong: reading the question out
 * of a query and writing the answer back.
 */
class LocalDnsResponderTest {

    private val responder = LocalDnsResponder(
        bindAddress = "192.168.43.1",
        rewriteTarget = "192.168.43.1",
        rewrittenHosts = setOf("acs.oss.jio.com"),
    )

    @Test
    fun `reads the name and the type out of a query`() {
        val query = buildQuery("acs.oss.jio.com", type = 1)
        val question = responder.readQuestion(query)
        assertNotNull(question)
        assertEquals("acs.oss.jio.com", question!!.name)
        assertEquals(1, question.type)
    }

    @Test
    fun `the question ends after the name and the type`() {
        val query = buildQuery("acs.oss.jio.com", type = 1)
        val question = responder.readQuestion(query)
        assertNotNull(question)
        // The name is written label by label and closed with a zero byte, then the type and the
        // class follow. Nothing after that belongs to the question.
        assertEquals(query.size, question!!.endOffset)
    }

    @Test
    fun `a query that is too short is refused`() {
        assertNull(responder.readQuestion(ByteArray(8)))
    }

    @Test
    fun `the answer repeats the question and adds the phone address`() {
        val query = buildQuery("acs.oss.jio.com", type = 1)
        val question = responder.readQuestion(query)!!
        val answer = responder.buildAnswer(query, question, InetAddress.getByName("192.168.43.1"))

        // The transaction id is copied over unchanged.
        assertEquals(query[0], answer[0])
        assertEquals(query[1], answer[1])
        // The response bit is set and the answer count is one.
        assertEquals(0x81, answer[2].toInt() and 0xFF)
        assertEquals(0x01, answer[7].toInt() and 0xFF)
        // The address of the phone is at the end.
        assertEquals(192, answer[answer.size - 4].toInt() and 0xFF)
        assertEquals(168, answer[answer.size - 3].toInt() and 0xFF)
        assertEquals(43, answer[answer.size - 2].toInt() and 0xFF)
        assertEquals(1, answer[answer.size - 1].toInt() and 0xFF)
    }

    @Test
    fun `the answer is exactly as long as the question and the answer`() {
        val query = buildQuery("acs.oss.jio.com", type = 1)
        val question = responder.readQuestion(query)!!
        val answer = responder.buildAnswer(query, question, InetAddress.getByName("192.168.43.1"))
        assertEquals(question.endOffset + 16, answer.size)
    }

    /**
     * Builds a query for one name.
     */
    private fun buildQuery(name: String, type: Int): ByteArray {
        val labels = name.split(".")
        val bytes = ArrayList<Byte>()
        bytes += 0x12.toByte()
        bytes += 0x34.toByte()
        bytes += 0x01.toByte() // standard query, recursion desired
        bytes += 0x00.toByte()
        bytes += 0x00.toByte(); bytes += 0x01.toByte() // QDCOUNT
        bytes += 0x00.toByte(); bytes += 0x00.toByte() // ANCOUNT
        bytes += 0x00.toByte(); bytes += 0x00.toByte() // NSCOUNT
        bytes += 0x00.toByte(); bytes += 0x00.toByte() // ARCOUNT
        for (label in labels) {
            bytes += label.length.toByte()
            label.toByteArray(Charsets.UTF_8).forEach { bytes += it }
        }
        bytes += 0x00.toByte() // the name ends here
        bytes += (type shr 8).toByte(); bytes += (type and 0xFF).toByte() // QTYPE
        bytes += 0x00.toByte(); bytes += 0x01.toByte() // QCLASS
        return bytes.toByteArray()
    }
}
