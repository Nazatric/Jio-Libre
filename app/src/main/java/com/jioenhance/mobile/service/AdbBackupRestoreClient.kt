package com.jioenhance.mobile.service

import android.util.Log
import com.flyfishxu.kadb.Kadb
import okio.source
import java.io.File
import java.io.IOException

/**
 * Result of a legacy Android Backup restore attempt.
 */
sealed class BackupRestoreResult {
    data class Restored(val packageNames: List<String>, val serverMessage: String) : BackupRestoreResult()
    data class Failed(val reason: String, val rawServerResponse: String?) : BackupRestoreResult()
}

/**
 * Client for the device-side `restore:` ADB service.
 *
 * The Android platform exposes `/system/bin/bu restore` as the `restore:` ADB service on
 * Android 9 / 11 devices (the exact same service that the legacy `adb restore` host command
 * drives). This client reproduces that exchange directly against the STB:
 *
 *  1. open the `restore:` service,
 *  2. read the server greeting (`TOKEN <token>`),
 *  3. answer with `RESTORE <token> <package>`,
 *  4. stream the (decrypted/decompressed) archive payload,
 *  5. read the terminal status line.
 *
 * Every step validates the server response, so a dialect mismatch is reported as an explicit
 * failure with the raw bytes instead of being reported as a success.
 */
class AdbBackupRestoreClient {

    companion object {
        private const val TAG = "AdbBackupRestore"
        private const val SERVICE = "restore:"
    }

    /**
     * Restores [archiveFile] on the connected device.
     *
     * @param expectedPackages the package names the archive is expected to contain. The restore
     *        is only attempted when the archive's tar payload actually contains one of them.
     */
    suspend fun restore(
        adb: Kadb,
        archiveFile: File,
        expectedPackages: List<String>,
    ): BackupRestoreResult {
        val raw = runCatching { archiveFile.readBytes() }.getOrElse {
            return BackupRestoreResult.Failed("Could not read ${archiveFile.name}: ${it.message}", null)
        }
        val header = runCatching { AndroidBackupArchive.parseHeader(raw) }.getOrElse {
            return BackupRestoreResult.Failed(it.message ?: "Invalid backup archive.", null)
        }
        if (header.encrypted) {
            return BackupRestoreResult.Failed(
                "The archive is password-protected ('${header.payload}'). " +
                    "Encrypted `adb restore` payloads are not supported by this client.",
                null,
            )
        }
        val tarPayload = runCatching { AndroidBackupArchive.readTarPayload(raw) }.getOrElse {
            return BackupRestoreResult.Failed(it.message ?: "Could not decode the backup payload.", null)
        }
        val contained = AndroidBackupArchive.listPackagesInTar(tarPayload)
        val matching = expectedPackages.filter { expected -> contained.any { it.equals(expected, true) } }
        if (contained.isNotEmpty() && matching.isEmpty()) {
            return BackupRestoreResult.Failed(
                "The archive contains ${contained.joinToString()}, not the expected package " +
                    "(${expectedPackages.joinToString()}). Refusing to restore mismatched data.",
                null,
            )
        }

        return try {
            adb.open(SERVICE).use { stream ->
                val greeting = stream.source.readUtf8Line()
                if (greeting == null) {
                    return@use BackupRestoreResult.Failed(
                        "The device's restore service closed the connection without greeting.",
                        null,
                    )
                }
                val token = greeting.trim().removePrefix("TOKEN").trim()
                if (token.isEmpty()) {
                    return@use BackupRestoreResult.Failed(
                        "Unexpected greeting from the restore service.",
                        greeting.trim(),
                    )
                }
                val packageArg = matching.firstOrNull() ?: contained.firstOrNull().orEmpty()
                stream.sink.writeUtf8("RESTORE $token $packageArg\n")
                stream.sink.flush()

                stream.sink.writeAll(tarPayload.source())
                stream.sink.flush()

                val status = stream.source.readUtf8Line()?.trim()
                    ?: return@use BackupRestoreResult.Failed(
                        "The restore service closed the connection before reporting a result.",
                        null,
                    )
                if (status.startsWith("OK", ignoreCase = true)) {
                    BackupRestoreResult.Restored(
                        packageNames = matching.ifEmpty { contained },
                        serverMessage = status,
                    )
                } else {
                    BackupRestoreResult.Failed(
                        "The device rejected the restore: $status",
                        status,
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Restore failed", e)
            BackupRestoreResult.Failed(e.message ?: "Restore transport error.", null)
        }
    }

    /** Reads the greeting of the restore service without performing a restore (diagnostics only). */
    suspend fun probeRestoreService(adb: Kadb): String {
        return try {
            adb.open(SERVICE).use { stream ->
                val greeting = stream.source.readUtf8Line()?.trim().orEmpty()
                if (greeting.isEmpty()) {
                    "The restore service returned an empty greeting."
                } else {
                    "Restore service greeting: $greeting"
                }
            }
        } catch (e: Exception) {
            "The restore service is not available on this device (${e.message ?: e::class.java.simpleName})."
        }
    }
}
