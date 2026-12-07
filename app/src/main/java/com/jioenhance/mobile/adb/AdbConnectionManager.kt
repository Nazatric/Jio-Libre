package com.jioenhance.mobile.adb

import android.content.Context
import android.util.Log
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.exception.AdbAuthException
import com.flyfishxu.kadb.exception.AdbPairAuthException
import com.flyfishxu.kadb.mdns.KadbMdns
import com.flyfishxu.kadb.mdns.KadbMdnsAndroid
import com.flyfishxu.kadb.mdns.MdnsConfig
import com.flyfishxu.kadb.mdns.MdnsEndpoint
import com.flyfishxu.kadb.mdns.MdnsServiceType
import com.flyfishxu.kadb.shell.AdbShellResponse
import com.jioenhance.mobile.service.AdbBackupRestoreClient
import com.jioenhance.mobile.service.BackupRestoreResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

enum class AdbConnectionState {
    DISCONNECTED,
    CONNECTING,
    AUTH_REQUIRED,
    CONNECTED,
    FAILED,
}

data class AdbConnectionStatus(
    val state: AdbConnectionState = AdbConnectionState.DISCONNECTED,
    val host: String = "",
    val port: Int = 5555,
    val message: String = "",
    val autoReconnectEnabled: Boolean = true,
    val reconnectAttempt: Int = 0,
)

data class AdbShellResult(
    val exitCode: Int,
    val output: String,
    val errorOutput: String,
) {
    val allOutput: String get() = output + errorOutput
    val isSuccess: Boolean get() = exitCode == 0
}

/**
 * Owns the lifetime of the Wireless ADB connection to the Jio STB.
 *
 * Responsibilities:
 * - manual IP/port connect and mDNS discovery (via `kadb-mdns`),
 * - persistent RSA identity (see [AdbIdentityManager]),
 * - connection lifecycle with automatic reconnection,
 * - shell command execution with structured results.
 */
class AdbConnectionManager(
    context: Context,
    private val identityManager: AdbIdentityManager = AdbIdentityManager(context),
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val connectionMutex = Mutex()

    private var kadbInstance: Kadb? = null
    private var mdnsInstance: KadbMdns? = null
    private var reconnectJob: Job? = null

    private val _status = MutableStateFlow(AdbConnectionStatus())
    val status: StateFlow<AdbConnectionStatus> = _status.asStateFlow()

    private val _discoveredEndpoints = MutableStateFlow<List<MdnsEndpoint>>(emptyList())
    val discoveredEndpoints: StateFlow<List<MdnsEndpoint>> = _discoveredEndpoints.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var currentHost: String = ""
    private var currentPort: Int = 5555
    private var autoReconnect: Boolean = true

    fun setAutoReconnect(enabled: Boolean) {
        autoReconnect = enabled
        _status.value = _status.value.copy(autoReconnectEnabled = enabled)
    }

    private fun emit(message: String) {
        Log.i(TAG, message)
        _events.tryEmit(message)
    }

    /** Ensures the persistent ADB identity exists before any connection attempt. */
    suspend fun prepareIdentity(): Result<String> {
        return identityManager.ensureIdentityReady().map { snapshot ->
            "ADB identity ready (fingerprint ${snapshot.fingerprintSha256.take(16)}…)"
        }
    }

    /**
     * Connects to the STB over TCP (default port 5555). Returns the resulting state.
     * [pairingCode] is only required the first time the STB has not yet authorized this identity
     * and the user is using Wireless Debugging pairing (port 37099-style pairing flow).
     */
    suspend fun connect(
        host: String,
        port: Int = 5555,
        pairingCode: String? = null,
    ): AdbConnectionStatus = connectionMutex.withLock {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) {
            return@withLock fail("Enter the Jio STB's LAN IP address (Settings → Network & Internet on the TV).")
        }
        if (port !in 1..65535) {
            return@withLock fail("TCP port $port is out of range (1–65535).")
        }

        disconnectInternal(reason = "Reconnecting to $cleanHost:$port")

        currentHost = cleanHost
        currentPort = port
        _status.value = AdbConnectionStatus(
            state = AdbConnectionState.CONNECTING,
            host = cleanHost,
            port = port,
            message = "Opening TCP connection to $cleanHost:$port…",
            autoReconnectEnabled = autoReconnect,
        )

        val identityResult = identityManager.ensureIdentityReady()
        if (identityResult.isFailure) {
            return@withLock fail(
                "Could not prepare the persistent ADB identity: " +
                    (identityResult.exceptionOrNull()?.message ?: "unknown error"),
            )
        }

        val kadb = Kadb.create(
            host = cleanHost,
            port = port,
            connectTimeout = 8_000,
            socketTimeout = 20_000,
        )

        try {
            val probe = withContext(Dispatchers.IO) {
                withTimeoutOrNull(8_000L) {
                    kadb.shell("echo jioenhance_ready")
                }
            }
            if (probe == null) {
                kadb.close()
                return@withLock fail(
                    "Timed out talking to the ADB daemon at $cleanHost:$port. " +
                        "Confirm the TV's Network/USB debugging is enabled and the device is awake.",
                )
            }
            if (!probe.allOutput.contains("jioenhance_ready")) {
                kadb.close()
                return@withLock fail(
                    "Unexpected ADB handshake response from $cleanHost:$port: " +
                        probe.allOutput.trim().take(200),
                )
            }
            kadbInstance = kadb
            _status.value = AdbConnectionStatus(
                state = AdbConnectionState.CONNECTED,
                host = cleanHost,
                port = port,
                message = "Connected to $cleanHost:$port.",
                autoReconnectEnabled = autoReconnect,
            )
            emit("Wireless ADB connected to $cleanHost:$port.")
            scheduleReconnectIfNeeded()
            _status.value
        } catch (e: AdbAuthException) {
            kadb.close()
            val pairingHint = if (!pairingCode.isNullOrBlank()) {
                " A pairing code was supplied but the STB rejected it."
            } else {
                ""
            }
            fail(
                "The STB has not authorized this phone's ADB identity.$pairingHint " +
                    "On the TV: Settings → Device Preferences → Android Settings → " +
                    "Developer options → USB debugging / Wireless debugging → " +
                    "'Pair device with pairing code' (or approve 'Allow USB debugging').",
            )
        } catch (e: AdbPairAuthException) {
            kadb.close()
            fail("ADB pairing failed: ${e.message ?: "the STB refused the pairing code"}")
        } catch (e: IOException) {
            kadb.close()
            fail(
                "Could not reach the ADB daemon at $cleanHost:$port — ${e.message ?: "network error"}. " +
                    "Verify the IP address and that TCP $port is not blocked by the router.",
            )
        } catch (e: Exception) {
            kadb.close()
            fail("ADB connection failed: ${e.message ?: e::class.java.simpleName}")
        }
    }

    /**
     * Performs the Android Wireless Debugging *pairing* handshake (port 5555-style pairing is not
     * used by Jio STBs, which expose plain TCP 5555 ADB; this is offered for lab STBs that
     * advertise `_adb-tls-pairing._tcp`).
     */
    suspend fun pairWithCode(host: String, port: Int, pairingCode: String): Result<Unit> {
        return runCatching {
            identityManager.ensureIdentityReady().getOrThrow()
            withContext(Dispatchers.IO) {
                Kadb.pair(host = host, port = port, pairingCode = pairingCode.trim())
            }
        }.onSuccess {
            emit("Paired with $host:$port using the supplied pairing code.")
        }.onFailure {
            emit("Pairing with $host:$port failed: ${it.message ?: it::class.java.simpleName}")
        }
    }

    /**
     * Closes the current connection.
     *
     * The connection mutex is held for the whole operation, so a reconnect that is already in
     * flight finishes before the session is torn down instead of racing with it.
     */
    suspend fun disconnect(reason: String = "Disconnected by user") {
        connectionMutex.withLock { disconnectInternal(reason) }
    }

    private fun disconnectInternal(reason: String) {
        reconnectJob?.cancel()
        reconnectJob = null
        val old = kadbInstance
        kadbInstance = null
        runCatching { old?.close() }
        _status.value = AdbConnectionStatus(
            state = AdbConnectionState.DISCONNECTED,
            host = currentHost,
            port = currentPort,
            message = reason,
            autoReconnectEnabled = autoReconnect,
        )
    }

    private fun fail(message: String): AdbConnectionStatus {
        _status.value = AdbConnectionStatus(
            state = AdbConnectionState.FAILED,
            host = currentHost,
            port = currentPort,
            message = message,
            autoReconnectEnabled = autoReconnect,
        )
        emit(message)
        scheduleReconnectIfNeeded()
        return _status.value
    }

    private fun scheduleReconnectIfNeeded() {
        if (!autoReconnect) return
        if (currentHost.isEmpty()) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            var attempt = 0
            while (isActive && autoReconnect && kadbInstance == null) {
                attempt += 1
                _status.value = _status.value.copy(
                    state = AdbConnectionState.CONNECTING,
                    reconnectAttempt = attempt,
                    message = "Reconnecting to $currentHost:$currentPort (attempt $attempt)…",
                )
                delay(minOf(60_000L, 3_000L * attempt))
                if (!isActive) return@launch
                val res = connectNoLock(currentHost, currentPort)
                if (res.state == AdbConnectionState.CONNECTED) return@launch
            }
        }
    }

    /**
     * Connection attempt that does not take [connectionMutex] (used by the reconnect loop, which
     * runs after `connect()` already released the lock).
     */
    private suspend fun connectNoLock(host: String, port: Int): AdbConnectionStatus {
        return try {
            identityManager.ensureIdentityReady().getOrThrow()
            val kadb = Kadb.create(host, port, connectTimeout = 6_000, socketTimeout = 15_000)
            val probe = withContext(Dispatchers.IO) {
                withTimeoutOrNull(6_000L) { kadb.shell("echo jioenhance_ready") }
            }
            if (probe == null || !probe.allOutput.contains("jioenhance_ready")) {
                kadb.close()
                AdbConnectionStatus(
                    state = AdbConnectionState.FAILED,
                    host = host,
                    port = port,
                    message = "Reconnect attempt to $host:$port did not complete.",
                    autoReconnectEnabled = autoReconnect,
                )
            } else {
                kadbInstance = kadb
                _status.value = AdbConnectionStatus(
                    state = AdbConnectionState.CONNECTED,
                    host = host,
                    port = port,
                    message = "Reconnected to $host:$port.",
                    autoReconnectEnabled = autoReconnect,
                )
                emit("Reconnected to $host:$port.")
                _status.value
            }
        } catch (e: Exception) {
            AdbConnectionStatus(
                state = AdbConnectionState.FAILED,
                host = host,
                port = port,
                message = "Reconnect failed: ${e.message ?: e::class.java.simpleName}",
                autoReconnectEnabled = autoReconnect,
            )
        }
    }

    /** Executes a shell command on the connected STB. */
    suspend fun shell(command: String, timeoutMs: Long = 30_000L): Result<AdbShellResult> {
        val kadb = kadbInstance
            ?: return Result.failure(IllegalStateException("Not connected to the Jio STB."))
        return withContext(Dispatchers.IO) {
            runCatching {
                val response: AdbShellResponse = withTimeoutOrNull(timeoutMs) { kadb.shell(command) }
                    ?: throw IOException("Shell command timed out after ${timeoutMs} ms: $command")
                AdbShellResult(
                    exitCode = response.exitCode,
                    output = response.output,
                    errorOutput = response.errorOutput,
                )
            }
        }
    }

    /** Returns the output of `getprop` for a single property, or an empty string when unset. */
    suspend fun getProp(name: String): String {
        val res = shell("getprop $name")
        return res.getOrNull()?.output?.trim().orEmpty()
    }

    suspend fun isConnected(): Boolean = kadbInstance?.connectionCheck() == true

    /** Pushes a local file to the STB. */
    suspend fun push(localFile: java.io.File, remotePath: String, mode: Int = 420): Result<Unit> {
        val kadb = kadbInstance
            ?: return Result.failure(IllegalStateException("Not connected to the Jio STB."))
        return withContext(Dispatchers.IO) {
            runCatching { kadb.push(localFile, remotePath, mode) }
        }
    }

    /** Pulls a remote file from the STB into [localFile]. */
    suspend fun pull(remotePath: String, localFile: java.io.File): Result<Unit> {
        val kadb = kadbInstance
            ?: return Result.failure(IllegalStateException("Not connected to the Jio STB."))
        return withContext(Dispatchers.IO) {
            runCatching { kadb.pull(localFile, remotePath) }
        }
    }

    /** Installs an APK on the STB. */
    suspend fun install(apkFile: java.io.File, var vararg options: String): Result<Unit> {
        val kadb = kadbInstance
            ?: return Result.failure(IllegalStateException("Not connected to the Jio STB."))
        return withContext(Dispatchers.IO) {
            runCatching {
                if (options.isEmpty()) {
                    kadb.install(apkFile)
                } else {
                    kadb.install(apkFile, *options)
                }
            }
        }
    }

    /**
     * Restores an Android Backup archive on the STB through the platform `restore:` service.
     *
     * The archive is transferred unchanged: the device parses the archive header itself and
     * shows its own confirmation dialog.
     */
    suspend fun restoreBackup(
        archiveFile: java.io.File,
        expectedPackages: List<String> = emptyList(),
    ): BackupRestoreResult {
        val kadb = kadbInstance
            ?: return BackupRestoreResult.Failed("Not connected to the Jio STB.", null)
        return withContext(Dispatchers.IO) {
            AdbBackupRestoreClient().restore(kadb, archiveFile, expectedPackages)
        }
    }

    // ---------------------------------------------------------------------------------------
    // mDNS discovery
    // ---------------------------------------------------------------------------------------

    /**
     * Starts mDNS discovery for `_adb._tcp`, `_adb-tls-connect._tcp` and `_adb-tls-pairing._tcp`.
     * Jio STBs advertising "Wireless Debugging" are found here; plain TCP 5555 boxes may not
     * advertise any service, so manual IP entry remains the primary path.
     */
    fun startDiscovery() {
        if (mdnsInstance != null) return
        val config = MdnsConfig(
            serviceTypes = setOf(
                MdnsServiceType.ADB,
                MdnsServiceType.TLS_CONNECT,
                MdnsServiceType.TLS_PAIRING,
            ),
            preferIpv4 = true,
        )
        val discovery = KadbMdnsAndroid(appContext, config)
        mdnsInstance = discovery
        scope.launch {
            discovery.state.collect { state ->
                _discoveredEndpoints.value = state.allDevices
                when (state.status) {
                    com.flyfishxu.kadb.mdns.MdnsStatus.STARTING ->
                        emit("Scanning the local network for Wireless ADB services (mDNS)…")
                    com.flyfishxu.kadb.mdns.MdnsStatus.STARTED -> {
                        val count = state.allDevices.size
                        emit(
                            if (count == 0) {
                                "mDNS scan finished: no Wireless ADB service advertised. Use the STB's LAN IP instead."
                            } else {
                                "mDNS scan finished: found $count Wireless ADB endpoint(s)."
                            }
                        )
                    }
                    com.flyfishxu.kadb.mdns.MdnsStatus.FAILED ->
                        emit("mDNS discovery failed on this Wi-Fi network (some routers block multicast). Enter the IP manually.")
                    com.flyfishxu.kadb.mdns.MdnsStatus.STOPPED -> Unit
                }
            }
        }
        runCatching { discovery.start() }
            .onFailure { emit("Could not start mDNS discovery: ${it.message}") }
    }

    fun stopDiscovery() {
        runCatching { mdnsInstance?.close() }
        mdnsInstance = null
        _discoveredEndpoints.value = emptyList()
    }

    companion object {
        private const val TAG = "AdbConnection"
    }
}
