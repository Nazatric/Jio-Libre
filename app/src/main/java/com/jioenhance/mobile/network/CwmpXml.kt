package com.jioenhance.mobile.network

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * CWMP/TR-069 SOAP XML construction and parsing.
 *
 * Mirrors adb_unlock/cwmp_acs.py from Adityaraj3136/stb-enhance:
 *  - the Inform namespace is echoed back, the cwmp:ID is preserved,
 *  - GetParameterValuesResponse values keep their xsi:type so the correct
 *    SetParameterValues value type can be sent back,
 *  - the /common/v1/network/check gate is answered with AES-CBC "FTTH".
 *
 * Everything here is pure Kotlin so it can be unit tested on the JVM.
 */
object CwmpXml {

    const val DEFAULT_NAMESPACE = "urn:dslforum-org:cwmp-1-0"
    private const val NETCHECK_KEY = "6bm2I7pTdBaeABX0"
    private const val NETCHECK_NETWORK = "FTTH"

    private val namespaceRegex = Regex("urn:dslforum-org:cwmp-\\d+-\\d+")
    private val messageIdRegex =
        Regex("<(?:[A-Za-z0-9_-]+:)?ID[^>]*>([^<]+)</(?:[A-Za-z0-9_-]+:)?ID>")
    private val parameterRegex = Regex(
        "<ParameterValueStruct>\\s*<Name>([^<]+)</Name>\\s*" +
            "<Value(?:\\s+xsi:type=\"([^\"]+)\")?[^>]*>([^<]*)</Value>\\s*</ParameterValueStruct>",
        RegexOption.DOT_MATCHES_ALL
    )

    fun extractNamespace(xml: String): String =
        namespaceRegex.find(xml)?.value ?: DEFAULT_NAMESPACE

    fun extractMessageId(xml: String): String =
        messageIdRegex.find(xml)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() } ?: "1"

    fun escape(value: String): String = buildString(value.length + 16) {
        for (ch in value) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    fun wrapEnvelope(namespace: String, messageId: String, body: String): ByteArray {
        val xml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<soapenv:Envelope ")
            append("xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
            append("xmlns:soapenc=\"http://schemas.xmlsoap.org/soap/encoding/\" ")
            append("xmlns:xsd=\"http://www.w3.org/2001/XMLSchema\" ")
            append("xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" ")
            append("xmlns:cwmp=\"").append(escape(namespace)).append("\">\n")
            append("  <soapenv:Header>\n")
            append("    <cwmp:ID soapenv:mustUnderstand=\"1\">")
                .append(escape(messageId)).append("</cwmp:ID>\n")
            append("  </soapenv:Header>\n")
            append("  <soapenv:Body>\n")
            append(body)
            append("\n  </soapenv:Body>\n")
            append("</soapenv:Envelope>\n")
        }
        return xml.toByteArray(Charsets.UTF_8)
    }

    fun informResponse(namespace: String, messageId: String): ByteArray = wrapEnvelope(
        namespace,
        messageId,
        "    <cwmp:InformResponse>\n      <MaxEnvelopes>1</MaxEnvelopes>\n    </cwmp:InformResponse>"
    )

    fun transferCompleteResponse(namespace: String, messageId: String): ByteArray = wrapEnvelope(
        namespace,
        messageId,
        "    <cwmp:TransferCompleteResponse/>"
    )

    fun buildGetParameterValues(
        namespace: String,
        messageId: String,
        names: List<String>
    ): ByteArray {
        val items = names.joinToString("\n") { "        <string>${escape(it)}</string>" }
        val body = buildString {
            append("    <cwmp:GetParameterValues>\n")
            append("      <ParameterNames soapenc:arrayType=\"xsd:string[")
                .append(names.size).append("]\">\n")
            append(items).append('\n')
            append("      </ParameterNames>\n")
            append("    </cwmp:GetParameterValues>")
        }
        return wrapEnvelope(namespace, messageId, body)
    }

    fun buildSetParameterValues(
        namespace: String,
        messageId: String,
        params: List<CwmpParameter>
    ): ByteArray {
        val structs = params.joinToString("\n") { param ->
            buildString {
                append("        <ParameterValueStruct>\n")
                append("          <Name>").append(escape(param.name)).append("</Name>\n")
                append("          <Value xsi:type=\"").append(escape(param.type)).append("\">")
                    .append(escape(param.value)).append("</Value>\n")
                append("        </ParameterValueStruct>")
            }
        }
        val body = buildString {
            append("    <cwmp:SetParameterValues>\n")
            append("      <ParameterList soapenc:arrayType=\"cwmp:ParameterValueStruct[")
                .append(params.size).append("]\">\n")
            append(structs).append('\n')
            append("      </ParameterList>\n")
            append("      <ParameterKey>").append(escape(messageId)).append("</ParameterKey>\n")
            append("    </cwmp:SetParameterValues>")
        }
        return wrapEnvelope(namespace, messageId, body)
    }

    /** Parses every ParameterValueStruct of a GetParameterValuesResponse. */
    fun parseParameters(xml: String): Map<String, CwmpParameter> {
        val result = LinkedHashMap<String, CwmpParameter>()
        for (match in parameterRegex.findAll(xml)) {
            val name = match.groupValues[1].trim()
            if (name.isEmpty()) continue
            val type = match.groupValues[2].trim().ifEmpty { "xsd:string" }
            val value = match.groupValues[3].trim()
            result[name] = CwmpParameter(name = name, type = type, value = value)
        }
        return result
    }

    /**
     * Encrypts "FTTH" exactly like pass_front.py: a random IV, AES-128-CBC with
     * PKCS#7 padding, base64(iv || ciphertext).
     */
    fun forgeNetworkCheck(): String {
        val iv = ByteArray(16)
        java.security.SecureRandom().nextBytes(iv)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        val key = SecretKeySpec(NETCHECK_KEY.toByteArray(Charsets.UTF_8), "AES")
        cipher.init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(iv))
        val encrypted = cipher.doFinal(NETCHECK_NETWORK.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(iv + encrypted)
    }

    fun networkCheckBody(): String = "{\"Network\":\"${forgeNetworkCheck()}\"}"
}

data class CwmpParameter(
    val name: String,
    val type: String,
    val value: String
)
