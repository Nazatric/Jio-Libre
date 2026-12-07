package com.jioenhance.mobile

import com.jioenhance.mobile.network.CwmpParameter
import com.jioenhance.mobile.network.CwmpXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class CwmpXmlTest {

    @Test
    fun namespaceAndMessageIdAreEchoed() {
        val inform = """
            <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                xmlns:cwmp="urn:dslforum-org:cwmp-1-2">
              <soapenv:Header>
                <cwmp:ID soapenv:mustUnderstand="1">42</cwmp:ID>
              </soapenv:Header>
              <soapenv:Body><cwmp:Inform/></soapenv:Body>
            </soapenv:Envelope>
        """.trimIndent()

        assertEquals("urn:dslforum-org:cwmp-1-2", CwmpXml.extractNamespace(inform))
        assertEquals("42", CwmpXml.extractMessageId(inform))
    }

    @Test
    fun missingNamespaceUsesDefault() {
        assertEquals(
            CwmpXml.DEFAULT_NAMESPACE,
            CwmpXml.extractNamespace("<xml/>")
        )
        assertEquals("1", CwmpXml.extractMessageId("<xml/>"))
    }

    @Test
    fun escapingProtectsXmlMetacharacters() {
        assertEquals(
            "a&amp;b&lt;c&gt;d&quot;e&apos;f",
            CwmpXml.escape("a&b<c>d\"e'f")
        )
    }

    @Test
    fun parametersKeepTheirXsiType() {
        val response = """
            <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
              <soap:Body>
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
                  </ParameterList>
                </cwmp:GetParameterValuesResponse>
              </soap:Body>
            </soap:Envelope>
        """.trimIndent()

        val parsed = CwmpXml.parseParameters(response)
        assertEquals(2, parsed.size)
        assertEquals("xsd:boolean", parsed["Device.JSTB.USB.USBDebugging"]?.type)
        assertEquals("true", parsed["Device.JSTB.USB.USBDebugging"]?.value)
        assertEquals("xsd:dateTime", parsed["Device.JSTB.USB.DebugValidityDate"]?.type)
    }

    @Test
    fun setParameterValuesCarriesNamesAndTypes() {
        val body = CwmpXml.buildSetParameterValues(
            "urn:dslforum-org:cwmp-1-0",
            "rpc_7",
            listOf(
                CwmpParameter("Device.JioSTB.USB.USBDebugging", "xsd:int", "1"),
                CwmpParameter("Device.JioSTB.FOTA.Disable", "xsd:boolean", "true")
            )
        ).toString(Charsets.UTF_8)

        assertTrue(body.contains("Device.JioSTB.USB.USBDebugging"))
        assertTrue(body.contains("<Value xsi:type=\"xsd:int\">1</Value>"))
        assertTrue(body.contains("Device.JioSTB.FOTA.Disable"))
        assertTrue(body.contains("<ParameterKey>rpc_7</ParameterKey>"))
        assertTrue(body.contains("ParameterValueStruct[2]"))
    }

    @Test
    fun networkCheckIsAesCbcFtth() {
        val json = CwmpXml.networkCheckBody()
        val encoded = requireNotNull(
            Regex("\"Network\":\"([^\"]+)\"").find(json)?.groupValues?.get(1)
        )

        val raw = Base64.getDecoder().decode(encoded)
        assertEquals(16 + 16, raw.size)

        val iv = raw.copyOfRange(0, 16)
        val cipherText = raw.copyOfRange(16, raw.size)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec("6bm2I7pTdBaeABX0".toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv)
        )
        assertEquals("FTTH", String(cipher.doFinal(cipherText), Charsets.UTF_8))
    }
}
