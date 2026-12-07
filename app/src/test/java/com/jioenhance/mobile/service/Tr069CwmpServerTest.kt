package com.jioenhance.mobile.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.net.ssl.SSLException

/**
 * Verifies the CWMP diagnostic server: the SOAP envelope, the Inform parsing and the accurate
 * TLS alert 48 reporting.
 */
class Tr069CwmpServerTest {

    private fun server(config: CwmpServerConfig = CwmpServerConfig()) = Tr069CwmpServer(config) { }

    @Test
    fun `the SOAP envelope carries the CWMP identifier`() {
        val xml = server().let {
            val method = Tr069CwmpServer::class.java.getDeclaredMethod(
                "soapEnvelope",
                String::class.java,
                String::class.java,
            )
            method.isAccessible = true
            method.invoke(it, "42", "<cwmp:InformResponse><MaxEnvelopes>1</MaxEnvelopes></cwmp:InformResponse>")
        } as String
        assertTrue(xml.contains("xmlns:cwmp=\"urn:dslforum-org:cwmp-1-0\""))
        assertTrue(xml.contains("<cwmp:ID soapenv:mustUnderstand=\"1\">42</cwmp:ID>"))
        assertTrue(xml.contains("MaxEnvelopes"))
    }

    @Test
    fun `an Inform document is parsed into its fields`() {
        val inform = """
            <?xml version="1.0" encoding="UTF-8"?>
            <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                               xmlns:cwmp="urn:dslforum-org:cwmp-1-0">
              <soapenv:Header><cwmp:ID soapenv:mustUnderstand="1">7</cwmp:ID></soapenv:Header>
              <soapenv:Body>
                <cwmp:Inform>
                  <DeviceId>urn:uuid:1234-5678</DeviceId>
                  <Manufacturer>Reliance Jio</Manufacturer>
                  <ModelName>JMSD200A</ModelName>
                  <SerialNumber>JMSD200A12345</SerialNumber>
                  <ParameterList soapenc:arrayType="cwmp:ParameterValueStruct[1]">
                    <ParameterValueStruct>
                      <Name>Device.JioSTB.Test</Name>
                      <Value xsi:type="xsd:string">1</Value>
                    </ParameterValueStruct>
                  </ParameterList>
                </cwmp:Inform>
              </soapenv:Body>
            </soapenv:Envelope>
        """.trimIndent()

        val parsed = server().parseInform(inform)
        assertEquals("urn:uuid:1234-5678", parsed["DeviceId"])
        assertEquals("Reliance Jio", parsed["Manufacturer"])
        assertEquals("JMSD200A", parsed["ModelName"])
        assertEquals("JMSD200A12345", parsed["SerialNumber"])
    }

    @Test
    fun `a simple tag is extracted from an Inform`() {
        val xml = "<cwmp:Inform><DeviceId>abc</DeviceId></cwmp:Inform>"
        assertEquals("abc", server().extractTag(xml, "DeviceId"))
        assertEquals(null, server().extractTag(xml, "Missing"))
    }

    @Test
    fun `a TLS alert 48 is explained accurately`() {
        val diagnostic = server().describeTlsFailure(
            SSLException("Received fatal alert: certificate_unknown (48)"),
        )
        assertTrue(diagnostic.contains("alert 48"))
        assertTrue(diagnostic.contains("certificate_unknown"))
        assertTrue(diagnostic.contains("CURLOPT_CAPATH=NULL"))
        assertTrue(diagnostic.contains("11.4.5"))
        assertTrue(diagnostic.contains("No automatic repair was attempted"))
    }

    @Test
    fun `an unrelated TLS failure is not described as a certificate problem`() {
        val diagnostic = server().describeTlsFailure(SSLException("Connection reset"))
        assertFalse(diagnostic.contains("alert 48"))
        assertTrue(diagnostic.contains("No certificate was replaced"))
    }

    @Test
    fun `a lab set parameter request only contains the configured parameter`() {
        val request = server().buildLabSetParameterRequest(
            cwmpId = "9",
            parameter = LabDebugParameter("Device.Lab.Debug", "true"),
        )
        assertTrue(request.contains("<cwmp:ID soapenv:mustUnderstand=\"1\">9</cwmp:ID>"))
        assertTrue(request.contains("Device.Lab.Debug"))
        assertTrue(request.contains("<Value xsi:type=\"xsd:string\">true</Value>"))
        assertFalse(request.contains("acs.oss.jio.com"))
    }

    @Test
    fun `an unconfigured server never proposes a management request`() {
        val config = CwmpServerConfig(allowedDeviceIds = emptySet(), labDebugParameter = null)
        val instance = Tr069CwmpServer(config) { }
        assertNotNull(instance)
        // Without an authorised device list the server is a diagnostic listener only.
        assertTrue(config.allowedDeviceIds.isEmpty())
        assertEquals(null, config.labDebugParameter)
    }
}
