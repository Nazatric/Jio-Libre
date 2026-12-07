package com.jioenhance.mobile.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class AssetKind { APK, DEX, BACKUP }

/**
 * Downloads the exact binaries from Adityaraj3136/stb-enhance into app storage
 * and validates their magic bytes before they are used.
 *
 * No GitHub release is involved: raw.githubusercontent.com serves the real
 * files, and stb-enhance has no Git LFS attributes.
 */
class StbAssetRepository(
    context: Context,
    private val client: OkHttpClient = defaultClient()
) {
    private val root = File(context.filesDir, "stb-assets")
    private val apkDir = File(root, "apks")
    private val backupDir = File(root, "backup")

    init {
        apkDir.mkdirs()
        backupDir.mkdirs()
    }

    fun cachedApk(fileName: String): File = File(apkDir, fileName)

    fun cachedRootFile(fileName: String): File = File(root, fileName)

    fun cachedBackup(fileName: String): File = File(backupDir, fileName)

    fun findCached(fileName: String): File? {
        val candidates = listOf(cachedApk(fileName), cachedBackup(fileName), cachedRootFile(fileName))
        return candidates.firstOrNull { it.isFile && it.length() > 0 }
    }

    fun isApkReady(apk: StbApk): Boolean {
        val file = cachedApk(apk.fileName)
        return file.isFile && validate(file, AssetKind.APK) == null
    }

    suspend fun ensureApk(
        apk: StbApk,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): File = ensure(
        fileName = apk.fileName,
        url = StbCatalog.apkUrl(apk.fileName),
        kind = AssetKind.APK,
        target = cachedApk(apk.fileName),
        onProgress = onProgress
    )

    suspend fun ensureRootAsset(
        fileName: String,
        kind: AssetKind,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): File = ensure(
        fileName = fileName,
        url = StbCatalog.rootAssetUrl(fileName),
        kind = kind,
        target = when (kind) {
            AssetKind.BACKUP -> cachedBackup(fileName)
            else -> cachedRootFile(fileName)
        },
        onProgress = onProgress
    )

    private suspend fun ensure(
        fileName: String,
        url: String,
        kind: AssetKind,
        target: File,
        onProgress: (Long, Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        if (target.isFile && validate(target, kind) == null) return@withContext target

        target.delete()
        val temp = File(target.parentFile, "$fileName.part")
        temp.delete()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "JioEnhance/1.0")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Download failed for $fileName: HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("Empty body for $fileName")
            val total = body.contentLength()
            body.byteStream().use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        onProgress(copied, total)
                    }
                    output.flush()
                }
            }
        }

        val problem = validate(temp, kind)
        if (problem != null) {
            temp.delete()
            throw IOException(problem)
        }

        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        target
    }

    /** Returns null when valid, otherwise a human-readable reason. */
    fun validate(file: File, kind: AssetKind): String? = validateFile(file, kind)

    fun apkSizeHint(apk: StbApk): Long = cachedApk(apk.fileName).length()

    companion object {
        fun validateFile(file: File, kind: AssetKind): String? {
            if (!file.isFile) return "File is missing: ${file.name}"
            if (file.length() <= 0) return "File is empty: ${file.name}"
            val header = ByteArray(16)
            val read = file.inputStream().use { it.read(header) }
            if (read < 4) return "File is too small: ${file.name}"

            return when (kind) {
                AssetKind.APK -> {
                    val zip = read >= 4 &&
                        header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
                        header[2] == 0x03.toByte() && header[3] == 0x04.toByte()
                    when {
                        !zip -> "${file.name} is not a valid APK (missing ZIP header)"
                        file.length() < 10_000 -> "${file.name} is suspiciously small"
                        else -> null
                    }
                }

                AssetKind.DEX -> {
                    val magic = String(header, 0, minOf(read, 4), Charsets.US_ASCII)
                    when {
                        magic != "dex\n" -> "${file.name} is not a DEX file"
                        file.length() < 1_000 -> "${file.name} is suspiciously small"
                        else -> null
                    }
                }

                AssetKind.BACKUP -> {
                    val magic = String(header, 0, minOf(read, 14), Charsets.US_ASCII)
                    when {
                        magic != "ANDROID BACKUP" -> "${file.name} is not an Android backup"
                        file.length() < 100 -> "${file.name} is suspiciously small"
                        else -> null
                    }
                }
            }
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
