package com.jioenhance.mobile

import com.jioenhance.mobile.network.NextDnsJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextDnsJsonTest {

    @Test
    fun rewriteBodyUsesNameAndContent() {
        val body = NextDnsJson.rewriteBody("acs.oss.jio.com", "192.168.1.5")
        assertEquals("{\"name\":\"acs.oss.jio.com\",\"content\":\"192.168.1.5\"}", body)
    }

    @Test
    fun parsesRewriteList() {
        val json = """
            {"data":[
              {"id":"abc123","name":"acs.oss.jio.com","content":"192.168.1.5"},
              {"id":"def456","name":"time.jio.com","content":"192.168.1.5"}
            ]}
        """.trimIndent()

        val rewrites = NextDnsJson.parseRewriteList(json)
        assertEquals(2, rewrites.size)
        assertEquals("abc123", rewrites[0].id)
        assertEquals("acs.oss.jio.com", rewrites[0].name)
        assertEquals("192.168.1.5", rewrites[1].content)
    }

    @Test
    fun parsesCreatedIdAndProfileName() {
        assertEquals(
            "new1",
            NextDnsJson.parseCreatedId("{\"data\":{\"id\":\"new1\"}}")
        )
        assertEquals(
            "Home",
            NextDnsJson.parseProfileName("{\"data\":{\"id\":\"p1\",\"name\":\"Home\"}}")
        )
        assertNull(NextDnsJson.parseCreatedId("{}"))
        assertNull(NextDnsJson.parseProfileName("<html/>"))
    }

    @Test
    fun malformedListIsEmpty() {
        assertEquals(emptyList<Any>(), NextDnsJson.parseRewriteList("not json"))
        assertEquals(emptyList<Any>(), NextDnsJson.parseRewriteList("{\"data\":null}"))
    }
}
