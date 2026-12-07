package com.jioenhance.mobile.adb

import android.content.Context
import android.util.Log
import com.flyfishxu.kadb.cert.KadbCert
import com.flyfishxu.kadb.cert.KadbIdentitySnapshot
import com.flyfishxu.kadb.cert.OkioFilePrivateKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath
import java.io.File

/**
 * Persistent ADB RSA identity manager.
 *
 * Kadb stores its host identity (PKCS#8 private key + self-signed X.509 certificate) in a
 * [OkioFilePrivateKeyStore] rooted in the app's private `filesDir`. The identity is generated once
 * (RSA 2048) and reused for the lifetime of the install, so the STB keeps trusting this phone
 * across app restarts (ADB authorization is keyed to the public-key fingerprint).
 */
class AdbIdentityManager(private val context: Context) {

    private val mutex = Mutex()

    companion object {
        private const val TAG = "AdbIdentity"
        private const val KEY_FILE_NAME = "adb_identity_rsa.pem"
    }

    private fun keyFile(): File = File(context.filesDir, KEY_FILE_NAME)

    /**
     * Builds a Kadb-backed private key store that persists the identity inside the app sandbox.
     * File permissions are owner-only (0600) so no other app can read the ADB private key.
     */
    fun privateKeyStore(): OkioFilePrivateKeyStore {
        val file = keyFile()
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            file.createNewFile()
        }
        runCatching {
            file.setReadable(false, false)
            file.setWritable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
        }
        return OkioFilePrivateKeyStore(
            privateKeyPath = file.absolutePath.toPath(),
            fileSystem = FileSystem.SYSTEM,
        )
    }

    /**
     * Configures the global [KadbCert] singleton with our persistent store and ensures that an
     * identity exists. Returns the identity snapshot (never the raw private key).
     */
    suspend fun ensureIdentityReady(): Result<KadbIdentitySnapshot> = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                KadbCert.configure(privateKeyStore())
                val snapshot = KadbCert.ensureReady()
                Log.i(
                    TAG,
                    "ADB identity ready: fingerprint=${snapshot.fingerprintSha256.take(12)}… " +
                        "expires=${snapshot.notAfterEpochMillis}",
                )
                snapshot
            }
        }
    }

    /** Rotates the ADB identity (requires re-authorization on the TV). */
    suspend fun rotateIdentity(): Result<KadbIdentitySnapshot> = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                KadbCert.configure(privateKeyStore())
                KadbCert.rotate()
            }
        }
    }

    fun identityExists(): Boolean = keyFile().exists() && keyFile().length() > 0

    fun identityPath(): String = keyFile().absolutePath
}
