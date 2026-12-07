package com.jioenhance.mobile.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.jioenhance.mobile.data.models.StbAssetId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Progress emitted while a remote asset is being fetched.
 */
sealed interface AssetDownloadProgress {
    data class Started(val asset: StbAssetId, val totalBytes: Long, val resumedFrom: Long) : AssetDownloadProgress
    data class Running(val bytesRead: Long, val totalBytes: Long) : AssetDownloadProgress
    data class Completed(val asset: StbAssetId, val file: File, val sha256: String) : AssetDownloadProgress
    data class Failed(val asset: StbAssetId, val reason: String) : AssetDownloadProgress
}

/**
 * Outcome of validating a downloaded or imported asset.
 */
sealed interface AssetValidationResult {
    data class Valid(
        val sha256: String,
        val sizeBytes: Long,
        val signerDescription: String,
        val signerMatchesExpectation: Boolean,
    ) : AssetValidationResult

    data class Invalid(val reason: String) : AssetValidationResult
}

/**
 * On-demand asset manager for the binaries documented by the `stb-enhance` project.
 *
 * Design rules enforced here:
 * - Nothing is bundled in the APK. Assets are fetched at runtime from the official upstream
 *   project URL (or imported by the user through the Storage Access Framework), because the
 *   upstream project does not grant redistribution rights for its binaries.
 * - Downloads are resumable (HTTP `Range`), cancellable and retryable.
 * - Git LFS pointer files are rejected: they are text stubs, not the real binary.
 * - Every file is validated (container magic + central directory + SHA-256) before it can be
 *   handed to the ADB installer, and the APK signing certificate is reported.
 */
class StbAssetRepository(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        .build(),
) {
    companion object {
        private const val TAG = "StbAssetRepo"
        private const val ASSET_DIR = "stb_apks"
        private const val PART_SUFFIX = ".part"

        /** The file name used for an APK that the user imported from the phone. */
        const val USER_IMPORT_FILE_NAME = "user_import.apk"
        private const val MAX_REDIRECTS = 5
        private const val LFS_POINTER_PREFIX = "version https://git-lfs.github.com/spec/v1"
        private const val BUFFER_SIZE = 64 * 1024
    }

    fun assetDirectory(): File = File(context.filesDir, ASSET_DIR).apply { if (!exists()) mkdirs() }

    fun localFileFor(asset: StbAssetId): File = File(assetDirectory(), asset.fileName)

    fun partialFileFor(asset: StbAssetId): File = File(assetDirectory(), asset.fileName + PART_SUFFIX)

    fun isDownloaded(asset: StbAssetId): Boolean {
        val file = localFileFor(asset)
        if (!file.exists() || file.length() == 0L) return false
        val expected = asset.expectedSizeBytes
        if (expected != null && file.length() != expected) return false
        return true
    }

    fun isPartiallyDownloaded(asset: StbAssetId): Boolean {
        val part = partialFileFor(asset)
        return part.exists() && part.length() > 0L
    }

    fun deletePartial(asset: StbAssetId) {
        partialFileFor(asset).delete()
    }

    /** Builds the canonical upstream download URL for an asset. */
    fun downloadUrl(asset: StbAssetId, baseUrl: String): String {
        val base = baseUrl.trimEnd('/')
        val repoPath = asset.relativeUpstreamPath
        return when {
            repoPath.startsWith("apks/") -> "$base/apks/${repoPath.removePrefix("apks/")}"
            else -> "$base/$repoPath"
        }
    }

    /**
     * Downloads an asset with resume support.
     *
     * @param baseUrl base URL of the upstream project (for example
     *        `https://raw.githubusercontent.com/Adityaraj3136/stb-enhance/main`).
     */
    fun download(asset: StbAssetId, baseUrl: String): Flow<AssetDownloadProgress> = flow {
        val target = localFileFor(asset)
        val partial = partialFileFor(asset)
        val url = downloadUrl(asset, baseUrl)

        var attempt = 0
        var lastError: String? = null

        while (attempt < 3) {
            attempt += 1
            coroutineContext.ensureActive()
            val resumeFrom = if (partial.exists()) partial.length() else 0L
            try {
                val request = Request.Builder().url(url).apply {
                    if (resumeFrom > 0) header("Range", "bytes=$resumeFrom-")
                }.get().build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} ${response.message} for $url")
                    }
                    val body = response.body ?: throw IOException("Empty response body for $url")
                    val declaredLength = body.contentLength().takeIf { it >= 0 }
                        ?: (asset.expectedSizeBytes ?: 0L)
                    val serverSupportsRange = response.code == 206
                    val appendMode = resumeFrom > 0 && serverSupportsRange
                    val startOffset = if (appendMode) resumeFrom else 0L

                    emit(
                        AssetDownloadProgress.Started(
                            asset = asset,
                            totalBytes = if (appendMode) declaredLength + startOffset else declaredLength,
                            resumedFrom = startOffset,
                        )
                    )

                    if (!appendMode && partial.exists()) {
                        partial.delete()
                    }

                    val buffer = ByteArray(BUFFER_SIZE)
                    var total = startOffset
                    val lfsProbe = ByteArrayOutputStreamLimited(LFS_POINTER_PREFIX.length)
                    body.byteStream().use { input ->
                        RandomAccessFile(partial, "rw").use { raf ->
                            raf.seek(startOffset)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read <= 0) break
                                raf.write(buffer, 0, read)
                                total += read
                                if (lfsProbe.size < LFS_POINTER_PREFIX.length) {
                                    lfsProbe.append(buffer, read)
                                }
                                emit(AssetDownloadProgress.Running(total, declaredLength + startOffset))
                            }
                        }
                    }

                    val head = lfsProbe.toStringUtf8()
                    if (head.startsWith(LFS_POINTER_PREFIX)) {
                        partial.delete()
                        emit(
                            AssetDownloadProgress.Failed(
                                asset,
                                "The server returned a Git LFS pointer instead of the binary. " +
                                    "This mirror stores the asset in Git LFS; use the project's official " +
                                    "release URL or import the APK manually.",
                            )
                        )
                        return@flow
                    }

                    if (total == 0L) {
                        partial.delete()
                        emit(AssetDownloadProgress.Failed(asset, "The server returned an empty file."))
                        return@flow
                    }

                    if (asset.expectedSizeBytes != null && total != asset.expectedSizeBytes) {
                        lastError = "Downloaded $total bytes but expected ${asset.expectedSizeBytes} bytes."
                        if (attempt < 3) {
                            partial.delete()
                            continue
                        }
                        partial.delete()
                        emit(AssetDownloadProgress.Failed(asset, lastError!!))
                        return@flow
                    }

                    partial.renameTo(target)

                    when (val validation = validate(asset, target)) {
                        is AssetValidationResult.Valid -> {
                            emit(AssetDownloadProgress.Completed(asset, target, validation.sha256))
                        }
                        is AssetValidationResult.Invalid -> {
                            target.delete()
                            emit(AssetDownloadProgress.Failed(asset, validation.reason))
                        }
                    }
                    return@flow
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e.message ?: e::class.java.simpleName
                Log.w(TAG, "Download attempt $attempt for ${asset.fileName} failed: $lastError")
                if (attempt >= 3) {
                    emit(
                        AssetDownloadProgress.Failed(
                            asset,
                            "Download failed after $attempt attempts: $lastError",
                        )
                    )
                    return@flow
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Imports an asset that the user selected through the Storage Access Framework.
     * The file is copied into the asset directory and validated exactly like a download.
     */
    suspend fun importFromUri(asset: StbAssetId, uri: Uri): AssetValidationResult = withContext(Dispatchers.IO) {
        val target = localFileFor(asset)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output, BUFFER_SIZE) }
            } ?: return@withContext AssetValidationResult.Invalid(
                "The selected file could not be opened (the provider returned no stream).",
            )
        } catch (e: Exception) {
            return@withContext AssetValidationResult.Invalid(
                "Could not copy the selected file: ${e.message ?: e::class.java.simpleName}",
            )
        }
        val validation = validate(asset, target)
        if (validation is AssetValidationResult.Invalid) {
            target.delete()
        }
        validation
    }

    /**
     * Imports an APK that the user picked from the phone.
     *
     * No upstream expectation applies to a user import: the file only has to be a real APK.
     * The signing certificate is still read and reported so the user can see who signed it.
     */
    suspend fun importUserApk(uri: Uri): AssetValidationResult = withContext(Dispatchers.IO) {
        val target = userImportFile()
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output, BUFFER_SIZE) }
            } ?: return@withContext AssetValidationResult.Invalid(
                "The selected file could not be opened (the provider returned no stream).",
            )
        } catch (e: Exception) {
            return@withContext AssetValidationResult.Invalid(
                "Could not copy the selected file: ${e.message ?: e::class.java.simpleName}",
            )
        }
        val validation = validateUserApk(target)
        if (validation is AssetValidationResult.Invalid) {
            target.delete()
        }
        validation
    }

    /** The file an APK imported by the user is written to. */
    fun userImportFile(): File = File(assetDirectory(), USER_IMPORT_FILE_NAME)

    /** Validates a user-supplied APK: it has to be a real, signed APK. */
    fun validateUserApk(file: File): AssetValidationResult {
        if (!file.exists() || file.length() == 0L) {
            return AssetValidationResult.Invalid("The selected file is missing or empty.")
        }
        val zipIssue = validateZipContainer(file)
        if (zipIssue != null) return AssetValidationResult.Invalid(zipIssue)
        if (!hasEntry(file, "AndroidManifest.xml")) {
            return AssetValidationResult.Invalid(
                "The file is a ZIP archive but contains no AndroidManifest.xml, so it is not an APK.",
            )
        }
        val signer = describeApkSigner(file)
            ?: return AssetValidationResult.Invalid(
                "The APK carries no readable signing certificate, so Android would refuse to install it.",
            )
        return AssetValidationResult.Valid(
            sha256 = sha256(file),
            sizeBytes = file.length(),
            signerDescription = "${signer.subject} — ${signer.fingerprint.replace(":", "")}",
            signerMatchesExpectation = true,
        )
    }

    /**
     * Validates a local asset file: container magic, structural integrity, SHA-256 pin and
     * (for APKs) the signing certificate.
     */
    fun validate(asset: StbAssetId, file: File): AssetValidationResult {
        if (!file.exists() || file.length() == 0L) {
            return AssetValidationResult.Invalid("The file is missing or empty.")
        }
        when (file.name.substringAfterLast('.', "")) {
            "apk" -> {
                val zipIssue = validateZipContainer(file)
                if (zipIssue != null) return AssetValidationResult.Invalid(zipIssue)
                if (!hasEntry(file, "AndroidManifest.xml")) {
                    return AssetValidationResult.Invalid(
                        "The file is a ZIP archive but contains no AndroidManifest.xml, so it is not an APK.",
                    )
                }
            }
            "dex" -> {
                val magic = readMagic(file, 4)
                if (magic != "dex\n") {
                    return AssetValidationResult.Invalid(
                        "The file is not a DEX file (expected the 'dex\\n' magic, found '${magic.replace("\n", "\\n")}').",
                    )
                }
            }
            "ab" -> {
                val magic = readMagic(file, 15)
                if (magic != "ANDROID BACKUP\n") {
                    return AssetValidationResult.Invalid(
                        "The file is not an Android Backup archive (expected the 'ANDROID BACKUP' magic).",
                    )
                }
            }
        }

        val digest = sha256(file)
        val expected = asset.expectedSha256
        if (expected != null && !digest.equals(expected, ignoreCase = true)) {
            return AssetValidationResult.Invalid(
                "SHA-256 mismatch. Expected $expected but computed $digest. The download is corrupt " +
                    "or was tampered with; it has been discarded.",
            )
        }

        val signer = describeApkSigner(file)
        if (file.name.endsWith(".apk")) {
            if (signer == null) {
                return AssetValidationResult.Invalid(
                    "The APK carries no readable signing certificate, so Android would refuse to install it.",
                )
            }
            val expectedSigner = asset.expectedSignerSha256
            val matches = expectedSigner == null ||
                signer.fingerprint.equals(expectedSigner, ignoreCase = true)
            if (!matches) {
                return AssetValidationResult.Invalid(
                    "Signing certificate mismatch. Expected ${expectedSigner.replace(":", "")} " +
                        "but the APK is signed by ${signer.fingerprint.replace(":", "")}.",
                )
            }
            return AssetValidationResult.Valid(
                sha256 = digest,
                sizeBytes = file.length(),
                signerDescription = "${signer.subject} — ${signer.fingerprint.replace(":", "")}",
                signerMatchesExpectation = matches,
            )
        }

        return AssetValidationResult.Valid(
            sha256 = digest,
            sizeBytes = file.length(),
            signerDescription = "Not an APK (no signing certificate)",
            signerMatchesExpectation = true,
        )
    }

    data class ApkSignerInfo(val subject: String, val fingerprint: String)

    /** Extracts the APK signing certificate subject and SHA-256 fingerprint via PackageManager. */
    fun describeApkSigner(file: File): ApkSignerInfo? {
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(file.absolutePath, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
            ?: pm.getPackageArchiveInfo(file.absolutePath, android.content.pm.PackageManager.GET_SIGNATURES)
            ?: return null
        val signingInfo = info.signingInfo ?: return null
        val signatures = if (signingInfo.hasMultipleSigners()) {
            signingInfo.apkContentsSigners
        } else {
            signingInfo.signingCertificateHistory
        }
        val cert = signatures?.firstOrNull() ?: return null
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.toByteArray())
        val fingerprint = digest.joinToString(":") { "%02X".format(it) }
        val subject = runCatching { cert.toCharsString() }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "Unknown signer"
        return ApkSignerInfo(subject = subject, fingerprint = fingerprint)
    }

    /**
     * Validates that the file is a well-formed ZIP container: local file header magic, a valid
     * end-of-central-directory record, and a central directory whose offsets stay inside the file.
     */
    fun validateZipContainer(file: File): String? {
        val size = file.length()
        if (size < 22) return "The file is too small to be a valid ZIP/APK container."

        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(4)
            raf.seek(0)
            raf.readFully(header)
            if (header[0] != 'P'.code.toByte() || header[1] != 'K'.code.toByte() ||
                header[2] != 3.toByte() || header[3] != 4.toByte()
            ) {
                return "The file does not start with the ZIP local-file-header magic (PK\\x03\\x04)."
            }

            val eocdOffset = findEocd(raf, size)
                ?: return "The ZIP end-of-central-directory record was not found; the download is truncated."
            raf.seek(eocdOffset)
            val eocd = ByteArray(22)
            raf.readFully(eocd)
            val totalEntries = readU16(eocd, 10)
            val centralDirSize = readU32(eocd, 12)
            val centralDirOffset = readU32(eocd, 16)
            val commentLength = readU16(eocd, 20)

            if (eocdOffset + 22L + commentLength != size) {
                return "The ZIP central directory does not end at the end of the file (trailing data or truncation)."
            }
            if (centralDirOffset.toLong() + centralDirSize.toLong() > eocdOffset) {
                return "The ZIP central directory points outside the file; the archive is corrupted."
            }
            if (centralDirSize == 0L && totalEntries == 0) {
                return "The ZIP archive contains no entries."
            }
            raf.seek(centralDirOffset.toLong())
            val cdMagic = ByteArray(4)
            raf.readFully(cdMagic)
            if (cdMagic[0] != 'P'.code.toByte() || cdMagic[1] != 'K'.code.toByte() ||
                cdMagic[2] != 1.toByte() || cdMagic[3] != 2.toByte()
            ) {
                return "The ZIP central directory header magic is invalid."
            }
        }
        return null
    }

    private fun hasEntry(file: File, entryName: String): Boolean {
        return runCatching {
            java.util.zip.ZipFile(file).use { zip ->
                zip.getEntry(entryName) != null
            }
        }.getOrDefault(false)
    }

    private fun findEocd(raf: RandomAccessFile, size: Long): Long? {
        val maxComment = 65_535
        val searchLength = minOf(size, 22L + maxComment)
        val start = size - searchLength
        val buffer = ByteArray(searchLength.toInt())
        raf.seek(start)
        raf.readFully(buffer)
        for (i in buffer.size - 22 downTo 0) {
            if (buffer[i] == 'P'.code.toByte() && buffer[i + 1] == 'K'.code.toByte() &&
                buffer[i + 2] == 5.toByte() && buffer[i + 3] == 6.toByte()
            ) {
                return start + i
            }
        }
        return null
    }

    private fun readU16(data: ByteArray, offset: Int): Int {
        return (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readU32(data: ByteArray, offset: Int): Long {
        return (data[offset].toLong() and 0xFF) or
            ((data[offset + 1].toLong() and 0xFF) shl 8) or
            ((data[offset + 2].toLong() and 0xFF) shl 16) or
            ((data[offset + 3].toLong() and 0xFF) shl 24)
    }

    private fun readMagic(file: File, length: Int): String {
        RandomAccessFile(file, "r").use { raf ->
            val buffer = ByteArray(minOf(length, raf.length().toInt()))
            raf.readFully(buffer)
            return String(buffer, Charsets.ISO_8859_1)
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/** Tiny helper that keeps only the first N bytes of a stream (used for LFS pointer detection). */
private class ByteArrayOutputStreamLimited(private val limit: Int) {
    private val buffer = ByteArray(limit)
    private var written = 0

    val size: Int get() = written

    fun append(source: ByteArray, count: Int) {
        val allowed = minOf(limit - written, count)
        if (allowed <= 0) return
        System.arraycopy(source, 0, buffer, written, allowed)
        written += allowed
    }

    fun toStringUtf8(): String = String(buffer, 0, written, Charsets.ISO_8859_1)
}
