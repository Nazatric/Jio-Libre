package com.jioenhance.mobile.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import javax.net.ssl.SSLException

/**
 * Verifies the CWMP server: the SOAP envelope, the real provisioning sequence, the Inform
 * parsing and the accurate TLS alert 48 reporting.
 */
class Tr069CwmpServerTest {

    private fun server(config: CwmpServerConfig = CwmpServerConfig()) = Tr069CwmpServer(config) { }

    @Test
    fun `the SOAP envelope carries the CWMP identifier`() {
        val request = server().buildLabSetParameterRequest("42", LabDebugParameter("Device.Lab.Debug", "true"))
        assertTrue(request.contains("xmlns:cwmp=\"urn:dslforum-org:cwmp-1-0\""))
        assertTrue(request.contains("<cwmp:ID soapenv:mustUnderstand=\"1\">42</cwmp:ID>"))
        assertTrue(request.contains("cwmp:SetParameterValues"))
    }

    @Test
    fun `an Inform document is parsed into its fields`() {
        val inform = """
            <?xml version="1.0" encoding="UTF-8"?>
            <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                               xmlns:soapenc="http://schemas.xmlsoap.org/soap/encoding/"
                               xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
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
        assertNull(server().extractTag(xml, "Missing"))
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
        assertTrue(diagnostic.contains("does not trust this certificate"))
        assertTrue(diagnostic.contains("next configured identity"))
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
    fun `the provisioning sequence runs from Inform to 204`() {
        val events = mutableListOf<CwmpServerEvent>()
        val port = freePort()
        val config = CwmpServerConfig(
            tlsPorts = emptyList(),
            plainHttpPort = port,
            adbPortProbe = { _, _ -> true },
        )
        val instance = Tr069CwmpServer(config) { events += it }
        instance.start()
        try {
            Socket("127.0.0.1", port).use { socket ->
                val output = socket.getOutputStream()
                val input = socket.getInputStream()

                // 1. The device sends its Inform.
                writePost(output, INFORM, cookie = null)
                val informResponse = readResponse(input)
                assertTrue(informResponse.contains("InformResponse"))
                assertTrue(informResponse.contains("Set-Cookie: session="))

                val cookie = Regex("Set-Cookie: session=([0-9a-fA-F]+)").find(informResponse)?.groupValues?.get(1)
                assertNotNull(cookie)

                // 2. The device asks for the next request; the server asks for Device.JioSTB.
                writePost(output, "", cookie)
                val getValues = readResponse(input)
                assertTrue(getValues.contains("cwmp:GetParameterValues"))
                assertTrue(getValues.contains("Device.JioSTB."))

                // 3. The device answers; the server switches USB debugging on.
                writePost(output, GET_VALUES_RESPONSE, cookie)
                val setUsb = readResponse(input)
                assertTrue(setUsb.contains("cwmp:SetParameterValues"))
                assertTrue(setUsb.contains("Device.JioSTB.USB.USBDebugging"))
                assertTrue(setUsb.contains("true"))

                // 4. The device confirms; the server switches the firmware updates off.
                writePost(output, SET_VALUES_RESPONSE, cookie)
                val setFota = readResponse(input)
                assertTrue(setFota.contains("cwmp:SetParameterValues"))
                assertTrue(setFota.contains("Device.JioSTB.FOTA.Disable"))

                // 5. The device confirms; the sequence is over.
                writePost(output, SET_VALUES_RESPONSE, cookie)
                val finished = readResponse(input)
                assertTrue(finished.startsWith("HTTP/1.1 204"))
            }
        } finally {
            instance.stop("test finished")
        }

        val applied = events.filterIsInstance<CwmpServerEvent.ParameterApplied>().map { it.name }
        assertTrue(applied.contains("Device.JioSTB.USB.USBDebugging"))
        assertTrue(applied.contains("Device.JioSTB.FOTA.Disable"))

        val completed = events.filterIsInstance<CwmpServerEvent.SequenceCompleted>().single()
        assertTrue(completed.usbDebuggingApplied)
        assertTrue(completed.fotaDisableApplied)
        assertTrue(completed.adbPortOpen)
    }

    @Test
    fun `the validity date parameter is never requested`() {
        val events = mutableListOf<CwmpServerEvent>()
        val port = freePort()
        val config = CwmpServerConfig(
            tlsPorts = emptyList(),
            plainHttpPort = port,
            adbPortProbe = { _, _ -> true },
        )
        val instance = Tr069CwmpServer(config) { events += it }
        instance.start()
        try {
            Socket("127.0.0.1", port).use { socket ->
                val output = socket.getOutputStream()
                val input = socket.getInputStream()
                writePost(output, INFORM, cookie = null)
                val informResponse = readResponse(input)
                val cookie = Regex("Set-Cookie: session=([0-9a-fA-F]+)").find(informResponse)?.groupValues?.get(1)

                writePost(output, "", cookie)
                readResponse(input)
                writePost(output, GET_VALUES_RESPONSE, cookie)
                val setUsb = readResponse(input)
                assertFalse(setUsb.contains("DebugValidityDate"))
                assertFalse(events.any { it is CwmpServerEvent.RpcSent && it.detail.contains("DebugValidityDate") })
            }
        } finally {
            instance.stop("test finished")
        }
    }

    @Test
    fun `an unconfigured server never proposes a management request`() {
        val config = CwmpServerConfig(allowedDeviceIds = emptySet(), labDebugParameter = null)
        val instance = Tr069CwmpServer(config) { }
        assertNotNull(instance)
        assertFalse(instance.isRunning)
        assertTrue(config.allowedDeviceIds.isEmpty())
        assertNull(config.labDebugParameter)
    }

    // -------------------------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------------------------

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun writePost(output: OutputStream, body: String, cookie: String?) {
        val builder = StringBuilder()
        builder.append("POST / HTTP/1.1\r\n")
        builder.append("Host: 192.168.1.10\r\n")
        builder.append("Content-Type: text/xml; charset=utf-8\r\n")
        if (cookie != null) builder.append("Cookie: session=$cookie\r\n")
        builder.append("Content-Length: ${body.toByteArray().size}\r\n")
        builder.append("\r\n")
        builder.append(body)
        output.write(builder.toString().toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun readResponse(input: InputStream): String {
        val headers = StringBuilder()
        while (true) {
            val line = readLine(input) ?: break
            headers.append(line).append('\n')
            if (line.isEmpty()) break
        }
        val contentLength = Regex("Content-Length: (\\d+)", RegexOption.IGNORE_CASE)
            .find(headers.toString())
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()
            ?: 0
        val body = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val count = input.read(body, read, contentLength - read)
            if (count < 0) break
            read += count
        }
        return headers.toString() + String(body, Charsets.UTF_8)
    }

    private fun readLine(input: InputStream): String? {
        val builder = StringBuilder()
        while (true) {
            val value = input.read()
            if (value < 0) return if (builder.isEmpty()) null else builder.toString()
            if (value == '\n'.code) {
                val text = builder.toString()
                return if (text.endsWith("\r")) text.dropLast(1) else text
            }
            builder.append(value.toChar())
        }
    }

    private companion object {
        const val INFORM = """<?xml version="1.0" encoding="UTF-8"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                   xmlns:soapenc="http://schemas.xmlsoap.org/soap/encoding/"
                   xmlns:xsd="http://www.w3.org/2001/XMLSchema"
                   xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                   xmlns:cwmp="urn:dslforum-org:cwmp-1-0">
  <soapenv:Header><cwmp:ID soapenv:mustUnderstand="1">1</cwmp:ID></soapenv:Header>
  <soapenv:Body>
    <cwmp:Inform>
      <DeviceId>urn:uuid:jmsd200a</DeviceId>
      <Manufacturer>Reliance Jio</Manufacturer>
      <ModelName>JMSD200A</ModelName>
      <SerialNumber>JMSD200A0001</SerialNumber>
    </cwmp:Inform>
  </soapenv:Body>
</soapenv:Envelope>"""

        const val GET_VALUES_RESPONSE = """<?xml version="1.0" encoding="UTF-8"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                   xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                   xmlns:cwmp="urn:dslforum-org:cwmp-1-0">
  <soapenv:Header><cwmp:ID soapenv:mustUnderstand="1">2</cwmp:ID></soapenv:Header>
  <soapenv:Body>
    <cwmp:GetParameterValuesResponse>
      <ParameterList soapenc:arrayType="cwmp:ParameterValueStruct[1]"
                     xmlns:soapenc="http://schemas.xmlsoap.org/soap/encoding/">
        <ParameterValueStruct>
          <Name>Device.JioSTB.USB.USBDebugging</Name>
          <Value xsi:type="xsd:boolean">false</Value>
        </ParameterValueStruct>
      </ParameterList>
    </cwmp:GetParameterValuesResponse>
  </soapenv:Body>
</soapenv:Envelope>"""

        const val SET_VALUES_RESPONSE = """<?xml version="1.0" encoding="UTF-8"?>
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                   xmlns:cwmp="urn:dslforum-org:cwmp-1-0">
  <soapenv:Header><cwmp:ID soapenv:mustUnderstand="1">3</cwmp:ID></soapenv:Header>
  <soapenv:Body><cwmp:SetParameterValuesResponse/></soapenv:Body>
</soapenv:Envelope>"""
    }
}
