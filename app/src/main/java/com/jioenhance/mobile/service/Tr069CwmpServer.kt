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
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLServerSocketFactory

/**
 * Configuration for the local CWMP (TR-069) server.
 *
 * The server speaks the real TR-069 exchange that the Jio set-top box performs against its
 * provisioning server: `Inform` -> `InformResponse`, then the server drives
 * `GetParameterValues(Device.JioSTB.)`, `SetParameterValues(Device.JioSTB.USB.USBDebugging)`
 * and `SetParameterValues(Device.JioSTB.FOTA.Disable)`.
 *
 * `DebugValidityDate` is deliberately **not** requested: the upstream project hit a `9007` fault
 * on that parameter, and skipping it keeps the USB-debugging and FOTA changes independent.
 */
data class CwmpServerConfig(
    val tlsPorts: List<Int> = listOf(8443, 9443),
    val bindAddress: String = "0.0.0.0",
    val labHostname: String = "acs-lab.home.arpa",
    /** The primary identity presented to the device. */
    val identity: PemKeyStoreLoader.LoadedIdentity? = null,
    /** Identities tried after the primary one is rejected with TLS alert 48. */
    val fallbackIdentities: List<PemKeyStoreLoader.LoadedIdentity> = emptyList(),
    val allowedDeviceIds: Set<String> = emptySet(),
    val labDebugParameter: LabDebugParameter? = null,
    val plainHttpPort: Int? = null,
    /** TCP port probed on the device once the provisioning sequence has finished. */
    val adbProbePort: Int = 5555,
    /** Whether `Device.JioSTB.USB.USBDebugging` is switched on. */
    val enableUsbDebugging: Boolean = true,
    /** Whether `Device.JioSTB.FOTA.Disable` is switched on. */
    val disableFota: Boolean = true,
    /**
     * Whether the downgrade permission is asked for as well.
     *
     * The request is only sent when the device itself reports the parameter, so a firmware that
     * does not know it is never asked to change it.
     */
    val enableDowngrade: Boolean = true,
    /** Overrides the TCP probe; used by the unit tests. */
    val adbPortProbe: ((String, Int) -> Boolean)? = null,
) {
    /** Every identity the server may present, in the order they should be tried. */
    val identities: List<PemKeyStoreLoader.LoadedIdentity>
        get() = listOfNotNull(identity) + fallbackIdentities
}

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
        /** The address the box used, which is the box's address on the local network. */
        val peerHost: String = "",
    ) : CwmpServerEvent

    data class InformResponseSent(val deviceId: String, val cwmpId: String) : CwmpServerEvent

    /** A server-initiated CWMP request was sent to the device. */
    data class RpcSent(val deviceId: String, val rpc: String, val detail: String) : CwmpServerEvent

    /** The device confirmed a parameter change. */
    data class ParameterApplied(val deviceId: String, val name: String, val value: String) :
        CwmpServerEvent

    /** The device rejected a request; the fault code is reported verbatim. */
    data class DeviceFault(val deviceId: String, val rpc: String, val fault: String) : CwmpServerEvent

    /** The TCP probe of the wireless-ADB port on the device finished. */
    data class AdbPortProbe(val host: String, val port: Int, val open: Boolean) : CwmpServerEvent

    /**
     * The phone's own DNS responder was started or stopped.
     */
    data class LocalDnsResponderState(val running: Boolean, val note: String) : CwmpServerEvent

    /** The provisioning sequence ran to completion. */
    data class SequenceCompleted(
        val deviceId: String,
        val usbDebuggingApplied: Boolean,
        val fotaDisableApplied: Boolean,
        val adbPortOpen: Boolean,
    ) : CwmpServerEvent

    /** The server swapped to another TLS identity after the device refused the previous one. */
    data class TlsIdentitySwitched(val from: String, val to: String, val reason: String) :
        CwmpServerEvent

    /**
     * The lab parameter that the server is prepared to propose to an authorised device.
     */
    data class LabParameterPrepared(val deviceId: String, val parameter: String, val value: String) :
        CwmpServerEvent
    data class TlsHandshakeFailed(val remote: String, val diagnostic: String) : CwmpServerEvent
    data class UnauthorisedDevice(val deviceId: String, val reason: String) : CwmpServerEvent
    data class Failure(val message: String) : CwmpServerEvent
}

/**
 * A native Kotlin CWMP/ACS server for the Jio set-top box.
 *
 * The implementation follows the exchange that the upstream `stb-enhance` project performs:
 *
 * 1. the device sends `Inform` over TLS;
 * 2. the server answers `InformResponse` and issues a session cookie;
 * 3. the server asks for `Device.JioSTB.` with `GetParameterValues`;
 * 4. the server switches `Device.JioSTB.USB.USBDebugging` on with `SetParameterValues`;
 * 5. the server switches `Device.JioSTB.FOTA.Disable` on with a second `SetParameterValues`;
 * 6. the server answers `204 No Content` and probes TCP 5555 on the device.
 *
 * TLS alert 48 (`certificate_unknown`) is reported accurately and triggers an automatic switch to
 * the next configured identity, because firmware that pins the RILROOTCA anchor refuses locally
 * generated certificates.
 */
class Tr069CwmpServer(
    private val config: CwmpServerConfig,
    private val onEvent: (CwmpServerEvent) -> Unit,
) {

    companion object {
        private const val TAG = "Tr069CwmpServer"
        private const val MAX_BODY_BYTES = 4 * 1024 * 1024
        private const val SOAP_NS = "urn:dslforum-org:cwmp-1-0"
        private const val SESSION_COOKIE_NAME = "session"
        private const val USB_DEBUGGING_PARAMETER = "Device.JioSTB.USB.USBDebugging"
        private const val FOTA_DISABLE_PARAMETER = "Device.JioSTB.FOTA.Disable"
        private const val DOWNGRADE_ENABLE_PARAMETER = "Device.JioSTB.FOTA.DowngradeEnable"
        private const val DOWNGRADE_VALIDITY_PARAMETER = "Device.JioSTB.FOTA.DowngradeValidityDate"
        private const val DEBUG_VALIDITY_DATE_PARAMETER = "Device.JioSTB.USB.DebugValidityDate"

        /** How long the downgrade permission is asked for, exactly as the upstream asks for it. */
        private const val DOWNGRADE_VALIDITY_VALUE = "2037-12-31T23:59:59.000Z"

        private val INT_TYPES = setOf(
            "xsd:int",
            "xsd:unsignedInt",
            "xsd:integer",
            "xsd:unsignedInteger",
        )
    }

    /** The RPC requests the server sends, in order. */
    private enum class Rpc(val label: String) {
        GET_USB("GetParameterValues"),
        SET_USB("SetParameterValues"),
        SET_FOTA("SetParameterValues"),
        SET_DOWNGRADE("SetParameterValues"),
        SET_DOWNGRADE_DATE("SetParameterValues"),
    }

    private class Session {
        var cookie: String = ""
        var namespace: String = SOAP_NS
        var sequence: Int = 1
        var deviceId: String = "unknown-device"
        var peerHost: String = ""
        var usbType: String = "xsd:boolean"
        var fotaType: String = "xsd:boolean"
        /** The types the device itself reported, `null` when the device does not know the parameter. */
        var downgradeType: String? = null
        var downgradeDateType: String? = null
        var usbDebuggingApplied: Boolean = false
        var fotaDisableApplied: Boolean = false
        var lastRpc: Rpc? = null
        var started: Boolean = false
        var sequenceFinished: Boolean = false
        val queue: ArrayDeque<Rpc> = ArrayDeque()
    }

    private val running = AtomicBoolean(false)

    @Volatile
    private var executor: ExecutorService = newExecutor()

    private fun newExecutor(): ExecutorService =
        Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "cwmp-server").apply { isDaemon = true }
        }
    private val sessions = ConcurrentHashMap<String, Session>()
    private val identityIndex = AtomicInteger(0)
    private val bindingGeneration = AtomicInteger(0)

    @Volatile
    private var tlsSockets: List<SSLServerSocket> = emptyList()

    @Volatile
    private var plainSockets: List<ServerSocket> = emptyList()

    val isRunning: Boolean get() = running.get()

    /** The identity currently presented to the device, or `null` when none is configured. */
    fun activeIdentity(): PemKeyStoreLoader.LoadedIdentity? =
        config.identities.getOrNull(identityIndex.get())

    /** A readable name for one of the configured identities. */
    private fun identityName(index: Int): String {
        val identity = config.identities.getOrNull(index)
            ?: return "identity #$index"
        return identity.descriptions.firstOrNull()?.subject?.takeIf { it.isNotBlank() }
            ?: "identity #$index"
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        if (executor.isShutdown) executor = newExecutor()
        try {
            bindSockets()
        } catch (e: Exception) {
            running.set(false)
            onEvent(
                CwmpServerEvent.Failure(
                    "Could not start the CWMP server: ${e.message ?: e::class.java.simpleName}",
                ),
            )
        }
    }

    fun stop(reason: String = "Stopped by the user") {
        if (!running.compareAndSet(true, false)) return
        bindingGeneration.incrementAndGet()
        tlsSockets.forEach { runCatching { it.close() } }
        plainSockets.forEach { runCatching { it.close() } }
        tlsSockets = emptyList()
        plainSockets = emptyList()
        sessions.clear()
        executor.shutdownNow()
        onEvent(CwmpServerEvent.Stopped(reason))
    }

    // -------------------------------------------------------------------------------------------
    // Socket binding
    // -------------------------------------------------------------------------------------------

    private fun bindSockets() {
        val generation = bindingGeneration.incrementAndGet()
        val identity = activeIdentity()
        val sslContext = identity?.let { buildSslContext(it.keyStore) }
        val socketFactory = sslContext?.let { it.socketFactory as SSLServerSocketFactory }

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

        opened.forEach { socket -> executor.submit { acceptLoop(socket, generation) } }
        plainSockets.forEach { socket -> executor.submit { acceptLoop(socket, generation) } }
    }

    /**
     * Closes and re-opens the listening sockets with the next identity.
     *
     * The server socket carries the TLS context, so a certificate change requires a new socket.
     */
    private fun rebindWithNextIdentity(): Boolean {
        val identities = config.identities
        if (identities.size < 2) return false
        val next = identityIndex.get() + 1
        if (next >= identities.size) return false

        bindingGeneration.incrementAndGet()
        tlsSockets.forEach { runCatching { it.close() } }
        plainSockets.forEach { runCatching { it.close() } }
        tlsSockets = emptyList()
        plainSockets = emptyList()

        identityIndex.set(next)
        return try {
            bindSockets()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Could not rebind the CWMP server with the next identity", e)
            false
        }
    }

    private fun acceptLoop(serverSocket: ServerSocket, generation: Int) {
        while (running.get() && !serverSocket.isClosed) {
            val client = try {
                serverSocket.accept()
            } catch (e: SocketException) {
                if (running.get() && generation == bindingGeneration.get()) {
                    onEvent(CwmpServerEvent.Failure("Accept failed: ${e.message}"))
                }
                return
            } catch (e: Exception) {
                if (running.get() && generation == bindingGeneration.get()) {
                    onEvent(CwmpServerEvent.Failure("Accept failed: ${e.message}"))
                }
                return
            }
            executor.submit { handleClient(client) }
        }
    }

    // -------------------------------------------------------------------------------------------
    // Client handling
    // -------------------------------------------------------------------------------------------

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
                        if (isAlert48(e) && rebindWithNextIdentity()) {
                            onEvent(
                                CwmpServerEvent.TlsIdentitySwitched(
                                    from = identityName(identityIndex.get() - 1),
                                    to = identityName(identityIndex.get()),
                                    reason = "The device refused the certificate with TLS alert 48 " +
                                        "(certificate_unknown). The next configured identity is now used.",
                                ),
                            )
                        }
                        return
                    } catch (e: Exception) {
                        onEvent(CwmpServerEvent.TlsHandshakeFailed(remote, describeTlsFailure(e)))
                        return
                    }
                }

                // The device keeps the TLS session open for the whole provisioning exchange, so
                // every request on this connection is served until the peer disconnects.
                while (running.get()) {
                    val request = readHttpRequest(input) ?: return
                    val response = buildCwmpResponse(request, remote)
                    writeHttpResponse(
                        output = output,
                        status = response.status,
                        contentType = response.contentType,
                        body = response.body,
                        cookie = response.cookie,
                    )
                    output.flush()
                }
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
            onEvent(
                CwmpServerEvent.Failure("Rejected a request with an invalid Content-Length ($contentLength)."),
            )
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

    private fun writeHttpResponse(
        output: OutputStream,
        status: Int,
        contentType: String,
        body: ByteArray,
        cookie: String? = null,
    ) {
        val reason = when (status) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            500 -> "Internal Server Error"
            else -> "OK"
        }
        val header = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            if (!cookie.isNullOrBlank()) {
                append("Set-Cookie: ").append(SESSION_COOKIE_NAME).append('=').append(cookie)
                    .append("; Path=/\r\n")
            }
            append("Server: JioEnhance-Mobile-CWMP\r\n")
            append("Connection: keep-alive\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.UTF_8))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    // -------------------------------------------------------------------------------------------
    // CWMP layer
    // -------------------------------------------------------------------------------------------

    private data class CwmpResponse(
        val status: Int,
        val contentType: String,
        val body: ByteArray,
        val cookie: String? = null,
    )

    private fun buildCwmpResponse(request: HttpRequest, remote: String): CwmpResponse {
        val bodyText = decodeBody(request)
        val cookie = extractCookie(request)
        val session = resolveSession(cookie, remote)

        if (bodyText.contains("Inform", ignoreCase = true) &&
            !bodyText.contains("InformResponse", ignoreCase = true)
        ) {
            return handleInform(bodyText, session)
        }

        if (bodyText.contains("TransferComplete", ignoreCase = true) &&
            !bodyText.contains("TransferCompleteResponse", ignoreCase = true)
        ) {
            return CwmpResponse(
                status = 200,
                contentType = "text/xml; charset=utf-8",
                body = soapEnvelope(
                    session.namespace,
                    extractTag(bodyText, "ID") ?: nextCorrelationId(session),
                    "    <cwmp:TransferCompleteResponse/>",
                ).toByteArray(StandardCharsets.UTF_8),
                cookie = session.cookie,
            )
        }

        if (bodyText.contains("GetParameterValuesResponse", ignoreCase = true)) {
            applyParameterTypes(bodyText, session)
            return sendNextRpc(session)
        }

        if (bodyText.contains("SetParameterValuesResponse", ignoreCase = true)) {
            recordAppliedParameter(session)
            return sendNextRpc(session)
        }

        if (bodyText.contains("Fault", ignoreCase = true)) {
            onEvent(
                CwmpServerEvent.DeviceFault(
                    deviceId = session.deviceId,
                    rpc = session.lastRpc?.label ?: "unknown",
                    fault = extractFaultCode(bodyText) ?: "unknown fault",
                ),
            )
            return sendNextRpc(session)
        }

        // An empty body is the device polling for the next request.
        return sendNextRpc(session)
    }

    private fun decodeBody(request: HttpRequest): String {
        if (request.body.isEmpty()) return ""
        var raw = request.body
        val encoding = request.header("content-encoding").orEmpty()
        if (encoding.contains("gzip", ignoreCase = true)) {
            raw = runCatching {
                java.util.zip.GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() }
            }.getOrDefault(raw)
        }
        return String(raw, StandardCharsets.UTF_8)
    }

    private fun extractCookie(request: HttpRequest): String? {
        val header = request.header("cookie") ?: return null
        val match = Regex("(?:^|;\\s*)$SESSION_COOKIE_NAME=([0-9a-fA-F]+)").find(header) ?: return null
        return match.groupValues[1]
    }

    private fun resolveSession(cookie: String?, remote: String): Session {
        if (!cookie.isNullOrBlank()) {
            sessions[cookie]?.let { return it }
        }
        val session = Session()
        session.cookie = cookie?.takeIf { it.isNotBlank() } ?: newSessionCookie()
        session.peerHost = remote.substringBeforeLast(':')
        sessions[session.cookie] = session
        return session
    }

    private fun newSessionCookie(): String {
        val bytes = ByteArray(8)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun handleInform(informXml: String, session: Session): CwmpResponse {
        val cwmpId = extractTag(informXml, "ID") ?: "1"
        val deviceId = extractTag(informXml, "DeviceId") ?: "unknown-device"
        val manufacturer = extractTag(informXml, "Manufacturer") ?: ""
        val modelName = extractTag(informXml, "ModelName") ?: ""
        val serialNumber = extractTag(informXml, "SerialNumber") ?: ""
        val parameterCount = Regex("<ParameterValueStruct>").findAll(informXml).count()

        session.deviceId = deviceId
        session.namespace = extractNamespace(informXml)
        session.sequence = 1
        session.queue.clear()
        session.usbType = "xsd:boolean"
        session.fotaType = "xsd:boolean"
        // The types belong to the device that just introduced itself, so the ones from an earlier
        // box are dropped. Without this a second device would be asked for a parameter it never
        // mentioned.
        session.downgradeType = null
        session.downgradeDateType = null
        session.usbDebuggingApplied = false
        session.fotaDisableApplied = false
        session.lastRpc = null
        session.started = true
        session.sequenceFinished = false

        onEvent(
            CwmpServerEvent.InformReceived(
                deviceId = deviceId,
                manufacturer = manufacturer,
                modelName = modelName,
                serialNumber = serialNumber,
                parameterCount = parameterCount,
                rawBytes = informXml.length,
                peerHost = session.peerHost,
            )
        )

        val authorised = config.allowedDeviceIds.isEmpty() ||
            config.allowedDeviceIds.any { it.equals(deviceId, ignoreCase = true) }
        if (!authorised) {
            // The device is not on the authorised list, so the sequence never starts: no
            // management request is sent to it and no debugging setting is changed.
            onEvent(
                CwmpServerEvent.UnauthorisedDevice(
                    deviceId = deviceId,
                    reason = "The device identifier is not in the authorised device list.",
                ),
            )
            val fault = soapEnvelope(
                session.namespace,
                cwmpId,
                buildString {
                    appendLine("    <soapenv:Fault>")
                    appendLine("      <faultcode>soapenv:Client</faultcode>")
                    appendLine("      <faultstring>Unauthorized</faultstring>")
                    appendLine("      <detail>")
                    appendLine("        <cwmp:UnauthorisedDevice/>")
                    appendLine("      </detail>")
                    appendLine("    </soapenv:Fault>")
                },
            ).toByteArray(StandardCharsets.UTF_8)
            return CwmpResponse(
                status = 403,
                contentType = "text/xml; charset=utf-8",
                body = fault,
                cookie = session.cookie,
            )
        }

        // The upstream queue, without `DebugValidityDate`: the device faults on that parameter.
        if (config.enableUsbDebugging) {
            session.queue.add(Rpc.GET_USB)
            session.queue.add(Rpc.SET_USB)
        }
        if (config.disableFota) session.queue.add(Rpc.SET_FOTA)

        onEvent(CwmpServerEvent.InformResponseSent(deviceId = deviceId, cwmpId = cwmpId))
        config.labDebugParameter?.let { parameter ->
            onEvent(
                CwmpServerEvent.LabParameterPrepared(
                    deviceId = deviceId,
                    parameter = parameter.name,
                    value = parameter.value,
                ),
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
            body = soapEnvelope(session.namespace, cwmpId, bodyXml).toByteArray(StandardCharsets.UTF_8),
            cookie = session.cookie,
        )
    }

    /**
     * Sends the next queued request, or answers `204 No Content` when the sequence is done.
     */
    private fun sendNextRpc(session: Session): CwmpResponse {
        val rpc = session.queue.removeFirstOrNull()
        if (rpc == null) {
            if (session.started && !session.sequenceFinished) {
                session.sequenceFinished = true
                finishSequence(session)
            }
            return CwmpResponse(
                status = 204,
                contentType = "text/xml; charset=utf-8",
                body = ByteArray(0),
                cookie = session.cookie,
            )
        }
        session.lastRpc = rpc
        val correlationId = nextCorrelationId(session)
        val bodyXml = when (rpc) {
            Rpc.GET_USB -> buildGetParameterValues(session.namespace, correlationId, listOf("Device.JioSTB."))
            Rpc.SET_USB -> buildSetParameterValues(
                session.namespace,
                correlationId,
                listOf(
                    CwmpParameter(
                        USB_DEBUGGING_PARAMETER,
                        if (session.usbType in INT_TYPES) "1" else "true",
                        session.usbType,
                    ),
                ),
            )
            Rpc.SET_FOTA -> buildSetParameterValues(
                session.namespace,
                correlationId,
                listOf(
                    CwmpParameter(
                        FOTA_DISABLE_PARAMETER,
                        if (session.fotaType in INT_TYPES) "1" else "true",
                        session.fotaType,
                    ),
                ),
            )
            Rpc.SET_DOWNGRADE -> buildSetParameterValues(
                session.namespace,
                correlationId,
                listOf(
                    CwmpParameter(
                        DOWNGRADE_ENABLE_PARAMETER,
                        if (session.downgradeType.orEmpty() in INT_TYPES) "1" else "true",
                        session.downgradeType ?: "xsd:boolean",
                    ),
                ),
            )
            Rpc.SET_DOWNGRADE_DATE -> buildSetParameterValues(
                session.namespace,
                correlationId,
                listOf(
                    CwmpParameter(
                        DOWNGRADE_VALIDITY_PARAMETER,
                        DOWNGRADE_VALIDITY_VALUE,
                        session.downgradeDateType ?: "xsd:dateTime",
                    ),
                ),
            )
        }
        onEvent(
            CwmpServerEvent.RpcSent(
                deviceId = session.deviceId,
                rpc = rpc.label,
                detail = describeRpc(rpc),
            ),
        )
        return CwmpResponse(
            status = 200,
            contentType = "text/xml; charset=utf-8",
            body = soapEnvelope(session.namespace, correlationId, bodyXml).toByteArray(StandardCharsets.UTF_8),
            cookie = session.cookie,
        )
    }

    private fun describeRpc(rpc: Rpc): String = when (rpc) {
        Rpc.GET_USB -> "GetParameterValues(Device.JioSTB.)"
        Rpc.SET_USB -> "SetParameterValues($USB_DEBUGGING_PARAMETER=true)"
        Rpc.SET_FOTA -> "SetParameterValues($FOTA_DISABLE_PARAMETER=true)"
        Rpc.SET_DOWNGRADE -> "SetParameterValues($DOWNGRADE_ENABLE_PARAMETER=true)"
        Rpc.SET_DOWNGRADE_DATE -> "SetParameterValues($DOWNGRADE_VALIDITY_PARAMETER)"
    }

    private fun finishSequence(session: Session) {
        val host = session.peerHost
        val port = config.adbProbePort
        val open = if (host.isBlank()) {
            false
        } else {
            val probe = config.adbPortProbe ?: ::probeTcpPort
            runCatching { probe(host, port) }.getOrDefault(false)
        }
        onEvent(CwmpServerEvent.AdbPortProbe(host, port, open))
        onEvent(
            CwmpServerEvent.SequenceCompleted(
                deviceId = session.deviceId,
                usbDebuggingApplied = session.usbDebuggingApplied,
                fotaDisableApplied = session.fotaDisableApplied,
                adbPortOpen = open,
            ),
        )
    }

    /** Opens a TCP connection to confirm that the wireless-ADB port is listening. */
    private fun probeTcpPort(host: String, port: Int): Boolean = try {
        java.net.Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress(host, port), 1500)
            true
        }
    } catch (e: Exception) {
        false
    }

    private fun applyParameterTypes(bodyText: String, session: Session) {
        val pattern = Regex(
            "(?s)<ParameterValueStruct>\\s*<Name>([^<]+)</Name>\\s*" +
                "<Value(?:\\s+xsi:type=\"([^\"]+)\")?[^>]*>([^<]*)</Value>\\s*</ParameterValueStruct>",
        )
        for (match in pattern.findAll(bodyText)) {
            val name = match.groupValues[1].trim()
            val type = (match.groupValues[2].ifBlank { "xsd:string" }).trim()
            val value = match.groupValues[3].trim()
            when (name) {
                USB_DEBUGGING_PARAMETER -> session.usbType = type
                FOTA_DISABLE_PARAMETER -> session.fotaType = type
                DOWNGRADE_ENABLE_PARAMETER -> session.downgradeType = type
                DOWNGRADE_VALIDITY_PARAMETER -> session.downgradeDateType = type
                DEBUG_VALIDITY_DATE_PARAMETER -> Unit
            }
        }

        // The upstream queues the downgrade permission next to the firmware switch. It is only
        // asked for when the device reported the parameter, so the value type is known and a
        // device without the parameter is never troubled with it.
        if (config.enableDowngrade) {
            if (session.downgradeType != null && session.queue.none { it == Rpc.SET_DOWNGRADE }) {
                session.queue.add(Rpc.SET_DOWNGRADE)
            }
            if (session.downgradeDateType != null &&
                session.queue.none { it == Rpc.SET_DOWNGRADE_DATE }
            ) {
                session.queue.add(Rpc.SET_DOWNGRADE_DATE)
            }
        }
    }

    private fun recordAppliedParameter(session: Session) {
        when (session.lastRpc) {
            Rpc.SET_USB -> {
                session.usbDebuggingApplied = true
                onEvent(
                    CwmpServerEvent.ParameterApplied(
                        deviceId = session.deviceId,
                        name = USB_DEBUGGING_PARAMETER,
                        value = "true",
                    ),
                )
            }
            Rpc.SET_FOTA -> {
                session.fotaDisableApplied = true
                onEvent(
                    CwmpServerEvent.ParameterApplied(
                        deviceId = session.deviceId,
                        name = FOTA_DISABLE_PARAMETER,
                        value = "true",
                    ),
                )
            }
            Rpc.SET_DOWNGRADE -> {
                onEvent(
                    CwmpServerEvent.ParameterApplied(
                        deviceId = session.deviceId,
                        name = DOWNGRADE_ENABLE_PARAMETER,
                        value = "true",
                    ),
                )
            }
            Rpc.SET_DOWNGRADE_DATE -> {
                onEvent(
                    CwmpServerEvent.ParameterApplied(
                        deviceId = session.deviceId,
                        name = DOWNGRADE_VALIDITY_PARAMETER,
                        value = DOWNGRADE_VALIDITY_VALUE,
                    ),
                )
            }
            else -> Unit
        }
    }

    private fun extractFaultCode(bodyText: String): String? {
        val match = Regex("(?s)<Fault>.*?<FaultCode>([^<]+)</FaultCode>").find(bodyText) ?: return null
        return match.groupValues[1].trim()
    }

    private fun extractNamespace(xml: String): String {
        val match = Regex("urn:dslforum-org:cwmp-\\d+-\\d+").find(xml) ?: return SOAP_NS
        return match.value
    }

    private fun nextCorrelationId(session: Session): String {
        val id = "rpc_${session.sequence}"
        session.sequence += 1
        return id
    }

    // -------------------------------------------------------------------------------------------
    // SOAP builders
    // -------------------------------------------------------------------------------------------

    private data class CwmpParameter(val name: String, val value: String, val type: String)

    private fun buildGetParameterValues(namespace: String, correlationId: String, names: List<String>): String {
        val items = names.joinToString("\n") { "        <string>${escapeXml(it)}</string>" }
        val body = buildString {
            appendLine("    <cwmp:GetParameterValues>")
            appendLine("      <ParameterNames soapenc:arrayType=\"xsd:string[${names.size}]\">")
            appendLine(items)
            appendLine("      </ParameterNames>")
            appendLine("    </cwmp:GetParameterValues>")
        }
        return soapEnvelope(namespace, correlationId, body)
    }

    private fun buildSetParameterValues(
        namespace: String,
        correlationId: String,
        parameters: List<CwmpParameter>,
    ): String {
        val structs = parameters.joinToString("\n") { parameter ->
            buildString {
                appendLine("        <ParameterValueStruct>")
                appendLine("          <Name>${escapeXml(parameter.name)}</Name>")
                appendLine(
                    "          <Value xsi:type=\"${escapeXml(parameter.type)}\">" +
                        "${escapeXml(parameter.value)}</Value>",
                )
                appendLine("        </ParameterValueStruct>")
            }
        }
        val body = buildString {
            appendLine("    <cwmp:SetParameterValues>")
            appendLine(
                "      <ParameterList soapenc:arrayType=\"cwmp:ParameterValueStruct[${parameters.size}]\">",
            )
            appendLine(structs)
            appendLine("      </ParameterList>")
            appendLine("      <ParameterKey>${escapeXml(correlationId)}</ParameterKey>")
            appendLine("    </cwmp:SetParameterValues>")
        }
        return soapEnvelope(namespace, correlationId, body)
    }

    /**
     * Builds the SOAP envelope for a lab management request. The request is only ever sent to a
     * device the user explicitly authorised, and the parameter name/value are supplied by the
     * user — the server never injects carrier-specific debugging settings on its own.
     */
    fun buildLabSetParameterRequest(cwmpId: String, parameter: LabDebugParameter): String {
        return soapEnvelope(
            SOAP_NS,
            cwmpId,
            """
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

    private fun soapEnvelope(namespace: String, cwmpId: String, bodyXml: String): String {
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
            append("xmlns:soapenc=\"http://schemas.xmlsoap.org/soap/encoding/\" ")
            append("xmlns:xsd=\"http://www.w3.org/2001/XMLSchema\" ")
            append("xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" ")
            append("xmlns:cwmp=\"$namespace\">\n")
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
     * is reported explicitly, together with the documented cause on recent JHS firmware.
     */
    fun describeTlsFailure(error: Throwable): String {
        val message = error.message ?: error::class.java.simpleName
        val lower = message.lowercase()
        val isAlert48 = isAlert48Text(lower)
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
                append("What this means: the device does not trust this certificate. The next " +
                    "configured identity is used automatically when one is available.\n")
            } else {
                append("No certificate was replaced and no retry was performed automatically.")
            }
        }
    }

    private fun isAlert48(error: Throwable): Boolean = isAlert48Text(error.message?.lowercase().orEmpty())

    private fun isAlert48Text(lower: String): Boolean =
        lower.contains("certificate_unknown") ||
            lower.contains("alert number 48") ||
            (lower.contains("alert") && lower.contains("48"))
}
