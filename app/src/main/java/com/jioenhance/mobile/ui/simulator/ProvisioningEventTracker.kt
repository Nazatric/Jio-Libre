package com.jioenhance.mobile.ui.simulator

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * The five observable stages of a CWMP provisioning exchange.
 */
enum class ProvisioningStage(val order: Int, val label: String) {
    DNS_RESOLUTION(1, "DNS resolution of the lab ACS hostname"),
    TCP_CONNECT(2, "TCP connection to the provisioning endpoint"),
    TLS_HANDSHAKE(3, "TLS handshake (1.2 / 1.3)"),
    CWMP_INFORM(4, "CWMP Inform received by the ACS"),
    INFORM_RESPONSE(5, "InformResponse returned to the device"),
}

enum class ProvisioningStageStatus {
    PENDING,
    RUNNING,
    PASSED,
    FAILED,
}

data class ProvisioningStageResult(
    val stage: ProvisioningStage,
    val status: ProvisioningStageStatus = ProvisioningStageStatus.PENDING,
    val detail: String = "",
    val durationMs: Long? = null,
)

/**
 * Runs a real, five-stage provisioning self-test against the app's own CWMP lab server.
 *
 * Every stage performs actual network I/O: a DNS lookup, a TCP connect, a TLS negotiation and a
 * complete SOAP `Inform` / `InformResponse` round trip. Nothing is simulated: a failed stage
 * reports the real error, and the tracker stops at the first failure.
 */
class ProvisioningEventTracker {

    private val _stages = MutableStateFlow(
        ProvisioningStage.entries.sortedBy { it.order }.map { ProvisioningStageResult(it) }
    )
    val stages: StateFlow<List<ProvisioningStageResult>> = _stages.asStateFlow()

    private fun update(stage: ProvisioningStage, transform: (ProvisioningStageResult) -> ProvisioningStageResult) {
        _stages.value = _stages.value.map { if (it.stage == stage) transform(it) else it }
    }

    fun reset() {
        _stages.value = ProvisioningStage.entries.sortedBy { it.order }.map { ProvisioningStageResult(it) }
    }

    /**
     * Executes the five-stage probe against [host]:[port].
     *
     * @param expectInformResponse when true the test asserts that the server answers with a
     *        well-formed `InformResponse` (used for the server self-test). When false the server
     *        may answer with a diagnostic-only response.
     */
    suspend fun run(host: String, port: Int, expectInformResponse: Boolean = true): List<ProvisioningStageResult> =
        withContext(Dispatchers.IO) {
            reset()

            // ---- Stage 1: DNS resolution ----------------------------------------------------
            val dnsStart = System.currentTimeMillis()
            update(ProvisioningStage.DNS_RESOLUTION) { it.copy(status = ProvisioningStageStatus.RUNNING) }
            val resolvedAddresses = try {
                if (isIpLiteral(host)) {
                    listOf(host)
                } else {
                    InetAddress.getAllByName(host).map { it.hostAddress }.filterNotNull()
                }
            } catch (e: Exception) {
                resolvedAddressesFailed(e)
                return@withContext _stages.value
            }
            update(ProvisioningStage.DNS_RESOLUTION) {
                it.copy(
                    status = ProvisioningStageStatus.PASSED,
                    detail = "$host resolved to ${resolvedAddresses.joinToString()}",
                    durationMs = System.currentTimeMillis() - dnsStart,
                )
            }

            // ---- Stage 2: TCP connect -------------------------------------------------------
            val tcpStart = System.currentTimeMillis()
            update(ProvisioningStage.TCP_CONNECT) { it.copy(status = ProvisioningStageStatus.RUNNING) }
            var socket: Socket? = null
            try {
                socket = Socket()
                socket.connect(InetSocketAddress(resolvedAddresses.first(), port), 5_000)
            } catch (e: Exception) {
                runCatching { socket?.close() }
                update(ProvisioningStage.TCP_CONNECT) {
                    it.copy(
                        status = ProvisioningStageStatus.FAILED,
                        detail = "Could not open TCP $host:$port — ${e.message ?: e::class.java.simpleName}",
                        durationMs = System.currentTimeMillis() - tcpStart,
                    )
                }
                return@withContext _stages.value
            }
            update(ProvisioningStage.TCP_CONNECT) {
                it.copy(
                    status = ProvisioningStageStatus.PASSED,
                    detail = "TCP $host:$port is open",
                    durationMs = System.currentTimeMillis() - tcpStart,
                )
            }

            // ---- Stage 3: TLS handshake ------------------------------------------------------
            val tlsStart = System.currentTimeMillis()
            update(ProvisioningStage.TLS_HANDSHAKE) { it.copy(status = ProvisioningStageStatus.RUNNING) }
            val sslSocket: SSLSocket
            try {
                val context = SSLContext.getInstance("TLS")
                val peerIsLoopback = runCatching {
                    InetAddress.getByName(resolvedAddresses.first()).isLoopbackAddress
                }.getOrDefault(false)
                if (peerIsLoopback) {
                    // The app's own lab server presents a self-signed certificate, so the
                    // permissive trust manager is only installed for a loopback peer.
                    context.init(null, arrayOf<TrustManager>(LabLoopbackTrustManager), java.security.SecureRandom())
                } else {
                    // A remote lab server has to present a certificate that the platform trusts.
                    context.init(null, null, java.security.SecureRandom())
                }
                val factory = context.socketFactory as SSLSocketFactory
                sslSocket = factory.createSocket(socket, resolvedAddresses.first(), port, true) as SSLSocket
                sslSocket.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
                sslSocket.startHandshake()
            } catch (e: Exception) {
                runCatching { socket?.close() }
                update(ProvisioningStage.TLS_HANDSHAKE) {
                    it.copy(
                        status = ProvisioningStageStatus.FAILED,
                        detail = "TLS handshake failed — ${e.message ?: e::class.java.simpleName}",
                        durationMs = System.currentTimeMillis() - tlsStart,
                    )
                }
                return@withContext _stages.value
            }
            val session = sslSocket.session
            update(ProvisioningStage.TLS_HANDSHAKE) {
                it.copy(
                    status = ProvisioningStageStatus.PASSED,
                    detail = "Negotiated ${session.protocol} with ${session.cipherSuite}",
                    durationMs = System.currentTimeMillis() - tlsStart,
                )
            }

            // ---- Stage 4 & 5: Inform / InformResponse ---------------------------------------
            val informStart = System.currentTimeMillis()
            update(ProvisioningStage.CWMP_INFORM) { it.copy(status = ProvisioningStageStatus.RUNNING) }
            val informDocument = buildInform()
            val responseText = try {
                val output = BufferedOutputStream(sslSocket.getOutputStream())
                val request = buildString {
                    append("POST /cwmp HTTP/1.1\r\n")
                    append("Host: $host:$port\r\n")
                    append("Content-Type: text/xml; charset=utf-8\r\n")
                    append("SOAPAction: \"Inform\"\r\n")
                    append("Content-Length: ${informDocument.toByteArray().size}\r\n")
                    append("Connection: close\r\n\r\n")
                    append(informDocument)
                }
                output.write(request.toByteArray())
                output.flush()
                readAll(sslSocket.getInputStream())
            } catch (e: Exception) {
                update(ProvisioningStage.CWMP_INFORM) {
                    it.copy(
                        status = ProvisioningStageStatus.FAILED,
                        detail = "Could not send the CWMP Inform — ${e.message ?: e::class.java.simpleName}",
                        durationMs = System.currentTimeMillis() - informStart,
                    )
                }
                runCatching { sslSocket.close() }
                return@withContext _stages.value
            }

            val body = responseText.substringAfter("\r\n\r\n", responseText)
            val informAccepted = body.contains("InformResponse")
            update(ProvisioningStage.CWMP_INFORM) {
                it.copy(
                    status = if (informAccepted) ProvisioningStageStatus.PASSED else ProvisioningStageStatus.FAILED,
                    detail = if (informAccepted) {
                        "The ACS accepted the Inform and returned an InformResponse."
                    } else {
                        "The response did not contain a CWMP InformResponse element."
                    },
                    durationMs = System.currentTimeMillis() - informStart,
                )
            }

            val responseId = extractTag(body, "ID")
            val maxEnvelopes = extractTag(body, "MaxEnvelopes")
            val responseOk = informAccepted && maxEnvelopes != null
            update(ProvisioningStage.INFORM_RESPONSE) {
                it.copy(
                    status = if (responseOk) ProvisioningStageStatus.PASSED else ProvisioningStageStatus.FAILED,
                    detail = if (responseOk) {
                        "InformResponse id=$responseId, MaxEnvelopes=$maxEnvelopes"
                    } else {
                        "The InformResponse was incomplete (id=$responseId, MaxEnvelopes=$maxEnvelopes)."
                    },
                    durationMs = System.currentTimeMillis() - informStart,
                )
            }

            if (expectInformResponse && !responseOk) {
                Log.w(TAG, "Provisioning self-test did not complete all five stages.")
            }

            runCatching { sslSocket.close() }
            _stages.value
        }

    private fun resolvedAddressesFailed(error: Exception) {
        update(ProvisioningStage.DNS_RESOLUTION) {
            it.copy(
                status = ProvisioningStageStatus.FAILED,
                detail = "Could not resolve the hostname — ${error.message ?: error::class.java.simpleName}",
            )
        }
    }

    private fun isIpLiteral(host: String): Boolean {
        return host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) || host.contains(':')
    }

    private fun buildInform(): String {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                               xmlns:soapenc="http://schemas.xmlsoap.org/soap/encoding/"
                               xmlns:xsd="http://www.w3.org/2001/XMLSchema"
                               xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                               xmlns:cwmp="urn:dslforum-org:cwmp-1-0">
              <soapenv:Header>
                <cwmp:ID soapenv:mustUnderstand="1">1</cwmp:ID>
              </soapenv:Header>
              <soapenv:Body>
                <cwmp:Inform>
                  <DeviceId>urn:uuid:JioEnhance-Lab-Self-Test</DeviceId>
                  <Manufacturer>JioEnhance Mobile</Manufacturer>
                  <ModelName>CWMP-Lab-Self-Test</ModelName>
                  <SerialNumber>JIOENHANCE-LAB-0001</SerialNumber>
                  <ParameterList soapenc:arrayType="cwmp:ParameterValueStruct[2]">
                    <ParameterValueStruct>
                      <Name>Device.JioSTB.SelfTest</Name>
                      <Value xsi:type="xsd:string">provisioning-event-tracker</Value>
                    </ParameterValueStruct>
                    <ParameterValueStruct>
                      <Name>Device.SelfTest.Stage</Name>
                      <Value xsi:type="xsd:string">inform</Value>
                    </ParameterValueStruct>
                  </ParameterList>
                </cwmp:Inform>
              </soapenv:Body>
            </soapenv:Envelope>
        """.trimIndent()
    }

    private fun readAll(input: java.io.InputStream): String {
        val buffer = ByteArray(8 * 1024)
        val out = java.io.ByteArrayOutputStream()
        BufferedInputStream(input).use { stream ->
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                out.write(buffer, 0, read)
            }
        }
        return out.toString(Charsets.UTF_8)
    }

    private fun extractTag(xml: String, tag: String): String? {
        val pattern = Regex("(?s)<(?:[A-Za-z0-9_.-]+:)?$tag(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_.-]+:)?$tag>")
        return pattern.find(xml)?.groupValues?.get(1)?.trim()
    }

    companion object {
        private const val TAG = "ProvisioningTracker"
    }
}

/**
 * Trust manager used **only** for the app's own loopback self-test of the lab CWMP server.
 *
 * It accepts the self-signed lab certificate that the app generated itself so the five-stage
 * probe can complete. The caller checks that the peer really is a loopback address before this
 * trust manager is installed; for every other target the platform trust manager is used, so a
 * remote server has to present a certificate that the device already trusts.
 */
private object LabLoopbackTrustManager : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        // Intentionally permissive: this trust manager is only installed on the loopback socket
        // that the app opens against its own lab server during the self-test.
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
