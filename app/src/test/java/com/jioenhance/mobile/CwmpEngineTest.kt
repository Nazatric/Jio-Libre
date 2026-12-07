package com.jioenhance.mobile

import com.jioenhance.mobile.network.CwmpEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CwmpEngineTest {

    private val inform = """
        <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
            xmlns:cwmp="urn:dslforum-org:cwmp-1-2">
          <soapenv:Header>
            <cwmp:ID soapenv:mustUnderstand="1">77</cwmp:ID>
          </soapenv:Header>
          <soapenv:Body>
            <cwmp:Inform>
              <DeviceId><Manufacturer>Jio</Manufacturer></DeviceId>
            </cwmp:Inform>
          </soapenv:Body>
        </soapenv:Envelope>
    """.trimIndent()

    private fun bodyOf(engine: CwmpEngine, method: String, cookie: String?, payload: String): String {
        val headers = if (cookie == null) emptyMap() else mapOf("cookie" to "session=$cookie")
        val response = engine.handle(method, "/acs", headers, payload.toByteArray(Charsets.UTF_8))
        assertTrue("Expected HTTP 200, got ${response.status} (${String(response.body)})", response.status == 200)
        return String(response.body, Charsets.UTF_8)
    }

    @Test
    fun fullSessionEndsWithNoContent() {
        val engine = CwmpEngine(preferredRoot = CwmpEngine.ROOT_JIOSTB)

        val informResponse = engine.handle(
            "POST",
            "/acs",
            emptyMap(),
            inform.toByteArray(Charsets.UTF_8)
        )
        assertEquals(200, informResponse.status)
        val cookie = informResponse.sessionCookie
        assertNotNull(cookie)
        val informBody = String(informResponse.body, Charsets.UTF_8)
        assertTrue(informBody.contains("cwmp:InformResponse"))
        assertTrue(informBody.contains(">77</cwmp:ID>"))

        val discovery = bodyOf(engine, "POST", cookie, "")
        assertTrue(discovery.contains("cwmp:GetParameterValues"))
        assertTrue(discovery.contains("Device.JioSTB."))

        val discoveryResponse = """
            <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                xmlns:cwmp="urn:dslforum-org:cwmp-1-2">
              <soapenv:Body>
                <cwmp:GetParameterValuesResponse>
                  <ParameterList>
                    <ParameterValueStruct>
                      <Name>Device.JSTB.USB.USBDebugging</Name>
                      <Value xsi:type="xsd:boolean">true</Value>
                    </ParameterValueStruct>
                    <ParameterValueStruct>
                      <Name>Device.JSTB.USB.DebugValidityDate</Name>
                      <Value xsi:type="xsd:dateTime">2024-05-01T00:00:00Z</Value>
                    </ParameterValueStruct>
                    <ParameterValueStruct>
                      <Name>Device.JSTB.FOTA.Disable</Name>
                      <Value xsi:type="xsd:boolean">false</Value>
                    </ParameterValueStruct>
                  </ParameterList>
                </cwmp:GetParameterValuesResponse>
              </soapenv:Body>
            </soapenv:Envelope>
        """.trimIndent()

        val usb = bodyOf(engine, "POST", cookie, discoveryResponse)
        assertTrue(usb.contains("Device.JSTB.USB.USBDebugging"))
        assertTrue(usb.contains(">true</Value>"))
        assertTrue(usb.contains("xsd:boolean"))

        val date = bodyOf(
            engine,
            "POST",
            cookie,
            "<cwmp:SetParameterValuesResponse><Status>0</Status></cwmp:SetParameterValuesResponse>"
        )
        assertTrue(date.contains("Device.JSTB.USB.DebugValidityDate"))
        assertTrue(date.contains("2037-01-01T00:00:00Z"))

        val fota = bodyOf(
            engine,
            "POST",
            cookie,
            "<cwmp:SetParameterValuesResponse><Status>0</Status></cwmp:SetParameterValuesResponse>"
        )
        assertTrue(fota.contains("Device.JSTB.FOTA.Disable"))

        val finalResponse = engine.handle(
            "POST",
            "/acs",
            mapOf("cookie" to "session=$cookie"),
            "<cwmp:SetParameterValuesResponse/>".toByteArray(Charsets.UTF_8)
        )
        assertEquals(204, finalResponse.status)
        assertEquals(0, engine.activeSessions)
    }

    @Test
    fun discoveryFaultRetriesTheOtherBranchBeforeSetting() {
        val engine = CwmpEngine(preferredRoot = CwmpEngine.ROOT_JIOSTB)
        val cookie = engine.handle("POST", "/acs", emptyMap(), inform.toByteArray())
            .sessionCookie
        assertNotNull(cookie)

        val firstDiscovery = bodyOf(engine, "POST", cookie!!, "")
        assertTrue(firstDiscovery.contains("Device.JioSTB."))

        val emptyResponse = """
            <cwmp:GetParameterValuesResponse>
              <ParameterList/>
            </cwmp:GetParameterValuesResponse>
        """.trimIndent()

        val retry = bodyOf(engine, "POST", cookie, emptyResponse)
        assertTrue(retry.contains("cwmp:GetParameterValues"))
        assertTrue(retry.contains("Device.JSTB."))
    }

    @Test
    fun networkCheckIsAnsweredBeforeSoap() {
        val engine = CwmpEngine()
        val response = engine.handle(
            "POST",
            "/common/v1/network/check",
            emptyMap(),
            ByteArray(0)
        )
        assertEquals(200, response.status)
        assertEquals("application/json", response.contentType)
        assertTrue(String(response.body).contains("\"Network\":\""))
    }

    @Test
    fun unknownPostWithoutSessionIsNoContent() {
        val engine = CwmpEngine()
        val response = engine.handle(
            "POST",
            "/acs",
            mapOf("cookie" to "session=deadbeef"),
            "<hello/>".toByteArray()
        )
        assertEquals(204, response.status)
        assertNull(response.sessionCookie)
    }

    @Test
    fun getIsNoContent() {
        val engine = CwmpEngine()
        val response = engine.handle("GET", "/acs", emptyMap(), ByteArray(0))
        assertEquals(204, response.status)
    }
}
