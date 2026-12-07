package com.jioenhance.mobile.network

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket

/**
 * TLS front + CWMP ACS in one process.
 *
 * The upstream toolkit runs pass_front.py (:8443/:9443) in front of cwmp_acs.py
 * (:7547). Unrooted Android cannot bind ports below 1024 and does not need the
 * extra hop, so this class terminates TLS and feeds the same [CwmpEngine]
 * directly on 8443, 9443 and 7443.
 */
class CwmpTlsServer(
    private val engine: CwmpEngine,
    private val log: (String) -> Unit,
    private val onClientAddress: (String) -> Unit = {},
    private val onHandshakeSuccess: () -> Unit = {},
    private val onHandshakeFailure: (Throwable) -> Unit = {}
) {
    private val running = AtomicBoolean(false)
    private val sockets = mutableListOf<ServerSocket>()
    private var executor: ExecutorService? = null

    @Volatile
    private var sslContext: SSLContext? = null

    val isRunning: Boolean get() = running.get()

    @Synchronized
    fun start(context: SSLContext, ports: List<Int>): List<Int> {
        stop()
        sslContext = context
        engine.reset()
        val bound = mutableListOf<Int>()
        val pool = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "cwmp-client").apply { isDaemon = true }
        }
        executor = pool
        running.set(true)

        for (port in ports) {
            try {
                val server = context.serverSocketFactory.createServerSocket() as ServerSocket
                server.reuseAddress = true
                server.bind(InetSocketAddress(port), 64)
                server.soTimeout = 1_000
                sockets += server
                bound += port
                pool.execute { acceptLoop(server, port) }
                log("[CWMP] TLS listener on 0.0.0.0:$port")
            } catch (error: Exception) {
                log("[CWMP] Could not listen on $port: ${error.message}")
            }
        }

        if (bound.isEmpty()) {
            running.set(false)
            pool.shutdownNow()
            executor = null
        }
        return bound
    }

    @Synchronized
    fun stop() {
        running.set(false)
        for (socket in sockets) {
            runCatching { socket.close() }
        }
        sockets.clear()
        executor?.shutdownNow()
        executor = null
    }

    private fun acceptLoop(server: ServerSocket, port: Int) {
        while (running.get()) {
            val client = try {
                server.accept()
            } catch (_: SocketTimeoutException) {
                continue
            } catch (_: IOException) {
                break
            }
            try {
                executor?.execute { serve(client, port) }
            } catch (_: Exception) {
                runCatching { client.close() }
            }
        }
    }

    private fun serve(rawSocket: Socket, port: Int) {
        var socket: Socket = rawSocket
        try {
            runCatching { rawSocket.inetAddress?.hostAddress }
                .getOrNull()
                ?.let(onClientAddress)
            val tls = rawSocket as? SSLSocket
            if (tls != null) {
                tls.soTimeout = 60_000
                runCatching {
                    tls.enabledProtocols = tls.supportedProtocols
                        .filter { it.startsWith("TLS", ignoreCase = true) }
                        .toTypedArray()
                }
                runCatching { tls.enabledCipherSuites = tls.supportedCipherSuites }
                tls.startHandshake()
                onHandshakeSuccess()
            }

            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            while (running.get()) {
                val head = readHead(input) ?: break
                if (head.method.isEmpty()) break
                if (head.headers["expect"]?.contains("100-continue", true) == true) {
                    output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    output.flush()
                }
                val body = readBody(input, head.headers)
                val response = try {
                    engine.handle(head.method, head.path, head.headers, body)
                } catch (error: Exception) {
                    log("[CWMP] Handler error: ${error.message}")
                    CwmpHttpResponse(500, ByteArray(0))
                }
                writeResponse(output, response)
            }
        } catch (error: SSLException) {
            onHandshakeFailure(error)
            log("[CWMP] TLS handshake failed on :$port (${error.message})")
        } catch (_: SocketTimeoutException) {
            // Idle keep-alive connection.
        } catch (error: Exception) {
            if (running.get()) log("[CWMP] Client error on :$port (${error.message})")
        } finally {
            runCatching { socket.close() }
        }
    }

    private data class HttpHead(
        val method: String,
        val path: String,
        val headers: Map<String, String>
    )

    private fun readHead(input: BufferedInputStream): HttpHead? {
        val requestLine = readAsciiLine(input) ?: return null
        if (requestLine.isBlank()) return null
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0) ?: return null
        val path = parts.getOrNull(1) ?: "/"
        val headers = LinkedHashMap<String, String>()
        while (true) {
            val line = readAsciiLine(input) ?: return null
            if (line.isEmpty()) break
            val separator = line.indexOf(':')
            if (separator <= 0) continue
            val name = line.substring(0, separator).trim().lowercase()
            val value = line.substring(separator + 1).trim()
            headers[name] = if (headers.containsKey(name)) {
                "${headers[name]}, $value"
            } else {
                value
            }
            if (headers.size > 128) return null
        }
        return HttpHead(method, path, headers)
    }

    private fun readBody(input: BufferedInputStream, headers: Map<String, String>): ByteArray {
        val chunked = headers["transfer-encoding"]?.contains("chunked", true) == true
        var body = if (chunked) {
            readChunked(input)
        } else {
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            if (length <= 0 || length > MAX_BODY_BYTES) {
                if (length > MAX_BODY_BYTES) discard(input, length.toLong())
                ByteArray(0)
            } else {
                readExactly(input, length)
            }
        }
        if (body.isEmpty()) return body
        val encoding = headers["content-encoding"].orEmpty()
        if (encoding.contains("gzip", true)) {
            body = runCatching {
                GZIPInputStream(body.inputStream()).use { it.readBytes() }
            }.getOrDefault(body)
        }
        return body
    }

    private fun readChunked(input: BufferedInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val line = readAsciiLine(input) ?: break
            val size = line.substringBefore(';').trim().toIntOrNull(16) ?: break
            if (size == 0) {
                // Consume trailer headers.
                while (true) {
                    val trailer = readAsciiLine(input) ?: break
                    if (trailer.isEmpty()) break
                }
                break
            }
            if (out.size() + size > MAX_BODY_BYTES) break
            out.write(readExactly(input, size))
            readAsciiLine(input) // trailing CRLF
        }
        return out.toByteArray()
    }

    private fun readExactly(input: InputStream, count: Int): ByteArray {
        val data = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(data, offset, count - offset)
            if (read < 0) throw IOException("Unexpected end of stream")
            offset += read
        }
        return data
    }

    private fun discard(input: InputStream, count: Long) {
        var remaining = count
        val buffer = ByteArray(8 * 1024)
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) return
            remaining -= read
        }
    }

    private fun readAsciiLine(input: InputStream): String? {
        val out = ByteArrayOutputStream(128)
        while (true) {
            val next = input.read()
            if (next < 0) return if (out.size() == 0) null else out.toString("ISO-8859-1")
            if (next == '\n'.code) break
            if (next == '\r'.code) continue
            if (out.size() >= 8 * 1024) throw IOException("Header line too long")
            out.write(next)
        }
        return out.toString("ISO-8859-1")
    }

    private fun writeResponse(output: OutputStream, response: CwmpHttpResponse) {
        val headers = buildString {
            append("HTTP/1.1 ").append(response.status).append(' ')
                .append(response.reason).append("\r\n")
            response.contentType?.let {
                append("Content-Type: ").append(it).append("\r\n")
            }
            response.sessionCookie?.let {
                append("Set-Cookie: session=").append(it).append("; Path=/\r\n")
            }
            append("Content-Length: ").append(response.body.size).append("\r\n")
            append("Connection: keep-alive\r\n")
            append("\r\n")
        }
        output.write(headers.toByteArray(Charsets.US_ASCII))
        if (response.body.isNotEmpty()) output.write(response.body)
        output.flush()
    }

    companion object {
        private const val MAX_BODY_BYTES = 8 * 1024 * 1024
    }
}
