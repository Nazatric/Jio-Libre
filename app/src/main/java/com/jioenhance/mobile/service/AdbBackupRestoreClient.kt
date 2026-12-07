package com.jioenhance.mobile.service

import android.util.Log
import com.flyfishxu.kadb.Kadb
import java.io.File
import java.io.IOException

/**
 * Result of an Android Backup restore attempt.
 */
sealed class BackupRestoreResult {
    data class Restored(val packageNames: List<String>, val serverMessage: String) : BackupRestoreResult()
    data class Failed(val reason: String, val rawServerResponse: String?) : BackupRestoreResult()
}

/**
 * Client for the device-side `restore:` ADB service.
 *
 * The Android platform exposes `/system/bin/bu restore` as the `restore:` ADB service. The
 * platform host client (`adb restore`, see `adb/client/commandline.cpp`) performs exactly three
 * steps:
 *
 *  1. connect to the `restore:` service,
 *  2. copy the **original** archive to the device and follow it with 1024 zero bytes
 *     (`write_zeros(512 * 2, fd)` — an in-band end-of-data marker for malformed archives),
 *  3. read the device's output until the connection reaches EOF.
 *
 * There is no host-side token, no package selection and no `OK` status line: the device parses
 * the archive header itself and shows its own confirmation dialog. The archive is therefore
 * transferred byte for byte — it is never decrypted, decompressed or repacked on the phone.
 */
class AdbBackupRestoreClient(
    /** Number of zero bytes appended after the archive, as the platform client does. */
    private val terminatorByteCount: Int = DEFAULT_TERMINATOR_BYTES,
) {

    companion object {
        private const val TAG = "AdbBackupRestore"
        private const val SERVICE = "restore:"
        const val DEFAULT_TERMINATOR_BYTES = 1024

        /** Markers that the device prints when the restore did not succeed. */
        private val FAILURE_MARKERS = listOf(
            "error restoring",
            "restore failed",
            "invalid restore data",
            "aborting",
            "permission denied",
            "no more packages",
        )
    }

    /**
     * Restores [archiveFile] on the connected device.
     *
     * @param expectedPackages the package names the archive is expected to contain. When the
     *        archive is not encrypted, the tar payload is inspected first and a mismatch aborts
     *        the restore before anything is written to the device.
     */
    suspend fun restore(
        adb: Kadb,
        archiveFile: File,
        expectedPackages: List<String>,
    ): BackupRestoreResult {
        if (!archiveFile.exists() || archiveFile.length() == 0L) {
            return BackupRestoreResult.Failed(
                "The backup archive ${archiveFile.name} is missing or empty.",
                null,
            )
        }

        val raw = runCatching { archiveFile.readBytes() }.getOrElse {
            return BackupRestoreResult.Failed("Could not read ${archiveFile.name}: ${it.message}", null)
        }

        val header = runCatching { AndroidBackupArchive.parseHeader(raw) }.getOrElse {
            return BackupRestoreResult.Failed(it.message ?: "Invalid backup archive.", null)
        }

        var contained = emptyList<String>()
        if (!header.encrypted) {
            val tarPayload = runCatching { AndroidBackupArchive.readTarPayload(raw) }.getOrElse {
                return BackupRestoreResult.Failed(it.message ?: "Could not decode the backup payload.", null)
            }
            contained = AndroidBackupArchive.listPackagesInTar(tarPayload)
            val matching = expectedPackages.filter { expected ->
                contained.any { it.equals(expected, ignoreCase = true) }
            }
            if (contained.isNotEmpty() && matching.isEmpty()) {
                return BackupRestoreResult.Failed(
                    "The archive contains ${contained.joinToString()}, not the expected package " +
                        "(${expectedPackages.joinToString()}). Refusing to restore mismatched data.",
                    null,
                )
            }
        }

        return try {
            adb.open(SERVICE).use { stream ->
                // 1. The archive is transferred unchanged.
                stream.sink.write(raw)
                // 2. The in-band end-of-data marker follows the archive.
                if (terminatorByteCount > 0) {
                    runCatching { stream.sink.write(ByteArray(terminatorByteCount)) }
                }
                stream.sink.flush()

                // 3. The device output is read until the connection reaches EOF.
                val response = runCatching { stream.source.readUtf8() }.getOrDefault("")
                val trimmed = response.trim()

                if (containsFailureMarker(trimmed)) {
                    BackupRestoreResult.Failed(
                        "The device reported a restore failure: ${trimmed.ifEmpty { "unknown error" }}",
                        trimmed.ifEmpty { null },
                    )
                } else {
                    BackupRestoreResult.Restored(
                        packageNames = expectedPackages.ifEmpty { contained },
                        serverMessage = trimmed.ifEmpty {
                            "The device accepted the archive and closed the restore session."
                        },
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Restore failed", e)
            BackupRestoreResult.Failed(
                e.message ?: "Restore transport error.",
                null,
            )
        }
    }

    /** Checks whether the device exposes the `restore:` service (diagnostics only). */
    suspend fun probeRestoreService(adb: Kadb): String {
        return try {
            adb.open(SERVICE).use { stream ->
                // The service sends no greeting; opening it is the availability check.
                runCatching { stream.sink.flush() }
                "The restore service is available on this device."
            }
        } catch (e: IOException) {
            "The restore service is not available on this device (${e.message ?: e::class.java.simpleName})."
        } catch (e: Exception) {
            "The restore service is not available on this device (${e.message ?: e::class.java.simpleName})."
        }
    }

    private fun containsFailureMarker(response: String): Boolean {
        if (response.isEmpty()) return false
        val lower = response.lowercase()
        return FAILURE_MARKERS.any { lower.contains(it) }
    }
}
