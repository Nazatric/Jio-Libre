package com.jioenhance.mobile.adb

import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import com.flyfishxu.kadb.cert.OkioFilePrivateKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath
import okio.source
import java.io.File

/**
 * One persistent ADB identity per install. The private key is generated once and
 * reused, so the TV only shows "Allow USB debugging?" the first time.
 */
object AdbIdentity {
    @Volatile
    private var configured: File? = null

    @Synchronized
    fun use(keyFile: File) {
        if (configured == keyFile) return
        keyFile.parentFile?.mkdirs()
        KadbCert.configure(OkioFilePrivateKeyStore(keyFile.toOkioPath()))
        KadbCert.ensureReady()
        configured = keyFile
    }
}

data class AdbResult(val output: String, val exitCode: Int) {
    val ok: Boolean get() = exitCode == 0
}

class AdbSession(
    private val kadb: Kadb,
    private val trace: (String) -> Unit = {}
) : AutoCloseable {

    fun run(command: String, logOutput: Boolean = false): AdbResult {
        val response = kadb.shell(command)
        if (logOutput && response.allOutput.isNotBlank()) {
            trace(response.allOutput.trimEnd().takeLast(2_000))
        }
        return AdbResult(response.allOutput, response.exitCode)
    }

    fun install(file: File) {
        kadb.install(file, "-r", "-g")
    }

    fun install(file: File, vararg options: String) {
        kadb.install(file, *options)
    }

    fun push(file: File, remotePath: String) {
        kadb.push(
            file,
            remotePath,
            mode = 420,
            lastModifiedMs = System.currentTimeMillis()
        )
    }

    fun pull(destination: File, remotePath: String) {
        destination.parentFile?.mkdirs()
        kadb.pull(destination, remotePath)
    }

    fun uninstall(packageName: String) {
        kadb.uninstall(packageName)
    }

    /**
     * `adb restore` has no Kadb helper: open the restore service, stream the .ab
     * file, then confirm the on-screen "RESTORE MY DATA" dialog with an input tap
     * after two seconds, exactly like the upstream script.
     */
    fun restoreAndConfirm(file: File, tapX: Int, tapY: Int) {
        val stream = kadb.open("restore:")
        try {
            file.source().use { source -> stream.sink.writeAll(source) }
            stream.sink.flush()
            Thread.sleep(2_000)
            runCatching { run("input tap $tapX $tapY") }
            Thread.sleep(2_000)
        } finally {
            runCatching { stream.close() }
        }
    }

    override fun close() {
        runCatching { kadb.close() }
    }
}

sealed interface AdbConnectResult {
    data class Connected(
        val session: AdbSession,
        val model: String,
        val sdk: Int
    ) : AdbConnectResult

    data class Failed(val message: String) : AdbConnectResult
}

object KadbConnector {

    suspend fun connect(
        host: String,
        port: Int,
        keyFile: File,
        trace: (String) -> Unit = {}
    ): AdbConnectResult = withContext(Dispatchers.IO) {
        val address = host.trim()
        if (address.isEmpty()) {
            return@withContext AdbConnectResult.Failed("Enter the STB IP address first")
        }

        try {
            AdbIdentity.use(keyFile)
        } catch (error: Exception) {
            return@withContext AdbConnectResult.Failed(
                "Could not prepare the ADB key: ${error.message}"
            )
        }

        val kadb = try {
            Kadb.create(
                host = address,
                port = port,
                connectTimeout = 15_000,
                socketTimeout = 0
            )
        } catch (error: Exception) {
            return@withContext AdbConnectResult.Failed(
                "Could not open ${address}:$port (${error.message})"
            )
        }

        val session = AdbSession(kadb, trace)
        try {
            val response = kadb.shell("getprop ro.product.model")
            val model = response.allOutput.trim().ifBlank { "Jio STB" }
            val sdk = kadb.shell("getprop ro.build.version.sdk")
                .allOutput.trim().toIntOrNull() ?: 0
            trace("Connected to $model (SDK $sdk) at $address:$port")
            AdbConnectResult.Connected(session, model, sdk)
        } catch (error: Exception) {
            runCatching { session.close() }
            AdbConnectResult.Failed(
                "ADB handshake failed: ${error.message ?: error.javaClass.simpleName}. " +
                    "Accept the debugging prompt on the TV."
            )
        }
    }
}
