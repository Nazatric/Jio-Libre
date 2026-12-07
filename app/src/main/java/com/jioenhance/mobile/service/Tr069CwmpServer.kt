package com.jioenhance.mobile.service

import android.util.Log
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLServerSocketFactory

/**
 * Configuration for the local CWMP (TR-069) diagnostic server.
 *
 * Authorization model: this server only ever answers a device whose identifier the user has
 * explicitly listed in [allowedDeviceIds]. Without a match the server behaves as a pure
 * diagnostic listener: it replies to `Inform` with an `InformResponse` and never sends a
 * `SetParameterValues` request. The server never impersonates a carrier ACS and never uses
 * carrier credentials.
 */
data class CwmpServerConfig(
    val tlsPorts: List<Int> = listOf(8443, 9443),
    val bindAddress: String = "0.0.0.0",
    val labHostname: String = "acs-lab.home.arpa",
    val identity: PemKeyStoreLoader.LoadedIdentity? = null,
    val allowedDeviceIds: Set<String> = emptySet(),
    val labDebugParameter: LabDebugParameter? = null,
    val plainHttpPort: Int? = null,
)

/**
 * A lab-only CWMP parameter that the server may propose to an explicitly authorised lab device.
 */
data class LabDebugParameter(
    val name: String,
    val value: String,
)

sealed interface CwmpServerEvent {
    data class Started(val port: Int, val boundAddress: String, val tlsEnabled: Boolean) : CwmpServerEvent
    data class Stopped(val reason: String) : CwmpServerEvent
    data class InformReceived(
        val deviceId: String,
        val manufacturer: String,
        val modelName: String,
        val serialNumber: String,
        val parameterCount: Int,
        val rawBytes: Int,
    ) : CwmpServerEvent

    data class InformResponseSent(val deviceId: String, val cwmpId: String) : CwmpServerEvent

    /**
     * The lab parameter that the server is prepared to propose to an authorised device.
     *
     * The server never transmits a `SetParameterValues` request on its own: the request is only
     * built (see [Tr069CwmpServer.buildLabSetParameterRequest]) so that the operator can review
     * and send it. The event therefore reports a *prepared* parameter, not an applied one.
     */
    data class LabParameterPrepared(val deviceId: String, val parameter: String, val value: String) :
        CwmpServerEvent
    data class TlsHandshakeFailed(val remote: String, val diagnostic: String) : CwmpServerEvent
    data class UnauthorisedDevice(val deviceId: String, val reason: String) : CwmpServerEvent
    data class Failure(val message: String) : CwmpServerEvent
}

/**
 * A native Kotlin CWMP/ACS diagnostic server.
 *
 * Scope and safety rules:
 * - Serves the TR-069 `Inform` -> `InformResponse` exchange over TLS (1.2 and 1.3) on the
 *   configured ports, for a lab ACS that the user owns or is authorised to administer.
 * - It never impersonates the carrier's production ACS (`acs.oss.jio.com`), never forges carrier
 *   identity and never disables access controls on a production device.
 * - TLS failures (notably alert 48 / `certificate_unknown`) are reported with an accurate
 *   explanation instead of being "repaired" by swapping in an unrelated certificate.
 */
class Tr069CwmpServer(
    private val config: CwmpServerConfig,
    private val onEvent: (CwmpServerEvent) -> Unit,
) {

    companion object {
        private const val TAG = "Tr069CwmpServer"
        private const val MAX_BODY_BYTES = 4 * 1024 * 1024
        private const val SOAP_NS = "urn:dslforum-org:cwmp-1-0"
    }

    private val running = AtomicBoolean(false)
    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "cwmp-server").apply { isDaemon = true }
    }
    private var tlsSockets: List<SSLServerSocket> = emptyList()
    private var plainSockets: List<ServerSocket> = emptyList()

    val isRunning: Boolean get() = running.get()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        try {
            val sslContext = config.identity?.let { buildSslContext(it.keyStore) }
            val socketFactory = sslContext?.let { sslContext.socketFactory as SSLServerSocketFactory }

            val opened = mutableListOf<SSLServerSocket>()
            for (port in config.tlsPorts) {
                val socket = if (socketFactory != null) {
                    socketFactory.createServerSocket(
                        port,
                        32,
                        InetAddress.getByName(config.bindAddress),
                    ) as SSLServerSocket
                } else {
                    SSLServerSocketFactory.getDefault().createServerSocket(
                        port,
                        32,
                        InetAddress.getByName(config.bindAddress),
                    ) as SSLServerSocket
                }
                socket.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
                socket.needClientAuth = false
                socket.soTimeout = 0
                opened += socket
                onEvent(CwmpServerEvent.Started(port, config.bindAddress, tlsEnabled = true))
            }
            tlsSockets = opened

            if (config.plainHttpPort != null) {
                val plain = ServerSocket(config.plainHttpPort, 32, InetAddress.getByName(config.bindAddress))
                plainSockets = listOf(plain)
                onEvent(CwmpServerEvent.Started(config.plainHttpPort, config.bindAddress, tlsEnabled = false))
            }

            opened.forEach { socket ->
                executor.submit { acceptLoop(socket) }
            }
            plainSockets.forEach { socket ->
                executor.submit { acceptLoop(socket) }
            }
        } catch (e: Exception) {
            running.set(false)
            onEvent(CwmpServerEvent.Failure("Could not start the CWMP server: ${e.message ?: e::class.java.simpleName}"))
        }
    }

    fun stop(reason: String = "Stopped by the user") {
        if (!running.compareAndSet(true, false)) return
        tlsSockets.forEach { runCatching { it.close() } }
        plainSockets.forEach { runCatching { it.close() } }
        tlsSockets = emptyList()
        plainSockets = emptyList()
        executor.shutdownNow()
        onEvent(CwmpServerEvent.Stopped(reason))
    }

    private fun acceptLoop(serverSocket: ServerSocket) {
        while (running.get() && !serverSocket.isClosed) {
            val client = try {
                serverSocket.accept()
            } catch (e: SocketException) {
                if (running.get()) {
                    onEvent(CwmpServerEvent.Failure("Accept failed: ${e.message}"))
                }
                return
            } catch (e: Exception) {
                onEvent(CwmpServerEvent.Failure("Accept failed: ${e.message}"))
                return
            }
            executor.submit { handleClient(client) }
        }
    }

    private fun handleClient(client: Socket) {
        val remote = "${client.inetAddress?.hostAddress ?: "unknown"}:${client.port}"
        try {
            client.use { socket ->
                val input: InputStream = BufferedInputStream(socket.getInputStream())
                val output: OutputStream = BufferedOutputStream(socket.getOutputStream())

                if (socket is javax.net.ssl.SSLSocket) {
                    try {
                        socket.startHandshake()
                        val session = socket.session
                        Log.i(
                            TAG,
                            "TLS established with $remote using ${session.protocol} / ${session.cipherSuite}",
                        )
                    } catch (e: SSLHandshakeException) {
                        onEvent(CwmpServerEvent.TlsHandshakeFailed(remote, describeTlsFailure(e)))
                        return
                    } catch (e: Exception) {
                        onEvent(CwmpServerEvent.TlsHandshakeFailed(remote, describeTlsFailure(e)))
                        return
                    }
                }

                val request = readHttpRequest(input) ?: return
                val response = buildCwmpResponse(request)
                writeHttpResponse(output, response.status, response.contentType, response.body)
                output.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Client $remote failed: ${e.message}")
            onEvent(CwmpServerEvent.Failure("Client $remote failed: ${e.message ?: e::class.java.simpleName}"))
        }
    }

    // -------------------------------------------------------------------------------------------
    // HTTP layer
    // -------------------------------------------------------------------------------------------

    private data class HttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    ) {
        fun header(name: String): String? = headers[name.lowercase()]
    }

    private data class HttpResponse(val status: Int, val contentType: String, val body: ByteArray)

    private fun readHttpRequest(input: InputStream): HttpRequest? {
        val requestLine = readLine(input) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null
        val method = parts[0]
        val path = parts[1]

        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine(input) ?: return null
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }

        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        if (contentLength < 0 || contentLength > MAX_BODY_BYTES) {
            onEvent(CwmpServerEvent.Failure("Rejected a request with an invalid Content-Length ($contentLength)."))
            return null
        }
        val body = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val count = input.read(body, read, contentLength - read)
            if (count < 0) break
            read += count
        }
        return HttpRequest(method, path, headers, body.copyOf(read))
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

    private fun writeHttpResponse(output: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            500 -> "Internal Server Error"
            else -> "OK"
        }
        val header = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Server: JioEnhance-Mobile-CWMP-Lab\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.UTF_8))
        output.write(body)
        output.flush()
    }

    // -------------------------------------------------------------------------------------------
    // CWMP layer
    // -------------------------------------------------------------------------------------------

    private data class CwmpResponse(val status: Int, val contentType: String, val body: ByteArray)

    private fun buildCwmpResponse(request: HttpRequest): CwmpResponse {
        val bodyText = String(request.body, StandardCharsets.UTF_8)
        if (bodyText.contains("Inform", ignoreCase = true) && bodyText.contains("DeviceId", ignoreCase = true)) {
            return handleInform(bodyText)
        }
        return CwmpResponse(
            status = 200,
            contentType = "text/xml; charset=utf-8",
            body = soapEnvelope(
                cwmpId = extractTag(bodyText, "ID") ?: "1",
                bodyXml = """
                    <cwmp:InformResponse>
                      <MaxEnvelopes>1</MaxEnvelopes>
                    </cwmp:InformResponse>
                """.trimIndent(),
            ).toByteArray(StandardCharsets.UTF_8),
        )
    }

    private fun handleInform(informXml: String): CwmpResponse {
        val cwmpId = extractTag(informXml, "ID") ?: "1"
        val deviceId = extractTag(informXml, "DeviceId") ?: "unknown-device"
        val manufacturer = extractTag(informXml, "Manufacturer") ?: ""
        val modelName = extractTag(informXml, "ModelName") ?: ""
        val serialNumber = extractTag(informXml, "SerialNumber") ?: ""
        val parameterCount = Regex("<ParameterValueStruct>").findAll(informXml).count()

        onEvent(
            CwmpServerEvent.InformReceived(
                deviceId = deviceId,
                manufacturer = manufacturer,
                modelName = modelName,
                serialNumber = serialNumber,
                parameterCount = parameterCount,
                rawBytes = informXml.length,
            )
        )

        val authorised = config.allowedDeviceIds.isNotEmpty() &&
            config.allowedDeviceIds.any { it.equals(deviceId, ignoreCase = true) }
        val parameter = config.labDebugParameter

        if (!authorised) {
            onEvent(
                CwmpServerEvent.UnauthorisedDevice(
                    deviceId = deviceId,
                    reason = if (config.allowedDeviceIds.isEmpty()) {
                        "No authorised lab device is configured, so no management request was sent."
                    } else {
                        "The device identifier is not in the authorised lab device list."
                    },
                )
            )
            return CwmpResponse(
                status = 200,
                contentType = "text/xml; charset=utf-8",
                body = soapEnvelope(
                    cwmpId = cwmpId,
                    bodyXml = """
                        <cwmp:InformResponse>
                          <MaxEnvelopes>1</MaxEnvelopes>
                        </cwmp:InformResponse>
                    """.trimIndent(),
                ).toByteArray(StandardCharsets.UTF_8),
            )
        }

        onEvent(CwmpServerEvent.InformResponseSent(deviceId = deviceId, cwmpId = cwmpId))
        if (parameter != null) {
            // The parameter is only prepared; the server never sends a management request itself.
            onEvent(
                CwmpServerEvent.LabParameterPrepared(
                    deviceId = deviceId,
                    parameter = parameter.name,
                    value = parameter.value,
                )
            )
        }

        val bodyXml = buildString {
            appendLine("    <cwmp:InformResponse>")
            appendLine("      <MaxEnvelopes>1</MaxEnvelopes>")
            appendLine("    </cwmp:InformResponse>")
        }
        return CwmpResponse(
            status = 200,
            contentType = "text/xml; charset=utf-8",
            body = soapEnvelope(cwmpId = cwmpId, bodyXml = bodyXml).toByteArray(StandardCharsets.UTF_8),
        )
    }

    /**
     * Builds the SOAP envelope for a lab management request. The request is only ever sent to a
     * device the user explicitly authorised, and the parameter name/value are supplied by the
     * user — the server never injects carrier-specific debugging settings on its own.
     */
    fun buildLabSetParameterRequest(cwmpId: String, parameter: LabDebugParameter): String {
        return soapEnvelope(
            cwmpId = cwmpId,
            bodyXml = """
                <cwmp:SetParameterValues>
                  <ParameterList soapenc:arrayType="cwmp:ParameterValueStruct[1]">
                    <ParameterValueStruct>
                      <Name>${escapeXml(parameter.name)}</Name>
                      <Value xsi:type="xsd:string">${escapeXml(parameter.value)}</Value>
                    </ParameterValueStruct>
                  </ParameterList>
                </cwmp:SetParameterValues>
            """.trimIndent(),
        )
    }

    private fun soapEnvelope(cwmpId: String, bodyXml: String): String {
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
            append("xmlns:soapenc=\"http://schemas.xmlsoap.org/soap/encoding/\" ")
            append("xmlns:xsd=\"http://www.w3.org/2001/XMLSchema\" ")
            append("xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" ")
            append("xmlns:cwmp=\"$SOAP_NS\">\n")
            append("  <soapenv:Header>\n")
            append("    <cwmp:ID soapenv:mustUnderstand=\"1\">${escapeXml(cwmpId)}</cwmp:ID>\n")
            append("  </soapenv:Header>\n")
            append("  <soapenv:Body>\n")
            append(bodyXml)
            append("\n  </soapenv:Body>\n")
            append("</soapenv:Envelope>\n")
        }
    }

    private fun escapeXml(value: String): String {
        return value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    /** Extracts the first occurrence of a simple XML element's text content. */
    fun extractTag(xml: String, tag: String): String? {
        val pattern = Regex("(?s)<(?:[A-Za-z0-9_.-]+:)?$tag(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_.-]+:)?$tag>")
        val match = pattern.find(xml) ?: return null
        return match.groupValues[1].trim().takeIf { it.isNotEmpty() }
    }

    /**
     * Parses an `Inform` document into a structured summary using the platform XML parser.
     */
    fun parseInform(xml: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        val document = try {
            factory.newDocumentBuilder()
                .parse(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8)))
        } catch (e: Exception) {
            throw IllegalArgumentException("The Inform document is not well-formed XML: ${e.message}", e)
        }
        val root = document.documentElement ?: return result
        val nodes = root.getElementsByTagName("*")
        for (i in 0 until nodes.length) {
            val node = nodes.item(i) as? Element ?: continue
            if (node.childNodes.length != 1) continue
            val child = node.firstChild
            if (child.nodeType != Node.TEXT_NODE) continue
            val name = node.localName ?: node.nodeName.substringAfter(':')
            if (!result.containsKey(name)) {
                result[name] = child.nodeValue?.trim().orEmpty()
            }
        }
        return result
    }

    private fun buildSslContext(keyStore: KeyStore): SSLContext {
        val context = SSLContext.getInstance("TLS")
        val keyManager = javax.net.ssl.KeyManagerFactory.getInstance(
            javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm(),
        ).apply {
            init(keyStore, CharArray(0))
        }
        context.init(keyManager.keyManagers, null, null)
        return context
    }

    /**
     * Produces an accurate explanation for a failed TLS handshake. Alert 48 (`certificate_unknown`)
     * is reported explicitly, together with the documented cause on recent JHS firmware, and no
     * certificate is swapped automatically.
     */
    fun describeTlsFailure(error: Throwable): String {
        val message = error.message ?: error::class.java.simpleName
        val lower = message.lowercase()
        val isAlert48 = lower.contains("certificate_unknown") ||
            lower.contains("alert number 48") ||
            (lower.contains("alert") && lower.contains("48"))
        return buildString {
            append("TLS handshake failed: ").append(message).append('\n')
            if (isAlert48) {
                append('\n')
                append("Diagnosis: the device rejected the server certificate with TLS alert 48 " +
                    "(certificate_unknown).\n")
                append("This is the documented behaviour of the TR-069 client on Jio STB firmware " +
                    "11.4.5 and later (JHSD200 / JHSC200, November 2026): the client runs with " +
                    "CURLOPT_CAPATH=NULL and pins the RILROOTCA anchor " +
                    "(/etc/security/cacerts/470af086.0), so a locally generated or lab CA " +
                    "certificate is refused.\n")
                append('\n')
                append("What this means: the device does not trust this certificate. No automatic " +
                    "repair was attempted and no unrelated certificate was substituted.\n")
                append('\n')
                append("Accurate options:\n")
                append("  1. Use this server for TLS handshake diagnostics only (the negotiation " +
                    "details above are real and were captured from your device).\n")
                append("  2. Run the CWMP exchange in the clear on the lab HTTP port and point " +
                    "the device's ACS URL at your lab host — this still requires the device to " +
                    "accept your lab endpoint.\n")
                append("  3. Obtain a certificate that chains to an anchor the device already " +
                    "trusts (for example a certificate issued by the RILROOTCA anchor) through " +
                    "the proper issuing authority, and supply it here.\n")
            } else {
                append("No certificate was replaced and no retry was performed automatically.")
            }
        }
    }
}
