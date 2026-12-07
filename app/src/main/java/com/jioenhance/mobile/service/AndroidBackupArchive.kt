package com.jioenhance.mobile.service

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * Reader/parser for the legacy Android Backup (`.ab`) archive format used by `adb backup` /
 * `adb restore`.
 *
 * The header layout is defined by the platform's `PerformAdbRestoreTask`:
 *
 * ```
 * ANDROID BACKUP\n
 * <version>\n
 * <compressed 0|1>\n
 * <encryption>\n                     ("none" or "AES-256")
 * ```
 *
 * When the archive is encrypted, five more lines follow, in this exact order:
 *
 * ```
 * <user password salt (hex)>\n
 * <master key checksum salt (hex)>\n
 * <PBKDF2 rounds>\n
 * <user key IV (hex)>\n
 * <master key blob (hex)>\n
 * ```
 *
 * These are cryptographic material, **not** a plaintext password: an encrypted archive is
 * decrypted by the device using the password that the user typed on the TV.
 *
 * The remaining bytes are the (optionally deflated, optionally AES-256-CBC encrypted) tar
 * payload. The archive is always transferred to the device unchanged — the device parses the
 * header itself.
 */
data class AndroidBackupHeader(
    val magic: String,
    val version: Int,
    val encrypted: Boolean,
    val compressed: Boolean,
    /** The encryption method as written in the header, for example `none` or `AES-256`. */
    val encryptionMethod: String,
    /** Hex-encoded user password salt (encrypted archives only). */
    val userPasswordSaltHex: String? = null,
    /** Hex-encoded master key checksum salt (encrypted archives only). */
    val masterKeyChecksumSaltHex: String? = null,
    /** PBKDF2 iteration count (encrypted archives only). */
    val pbkdf2Rounds: Int? = null,
    /** Hex-encoded IV of the user key (encrypted archives only). */
    val userKeyIvHex: String? = null,
    /** Hex-encoded encrypted master key blob (encrypted archives only). */
    val masterKeyBlobHex: String? = null,
    val bodyOffset: Int,
)

object AndroidBackupArchive {

    private const val MAGIC = "ANDROID BACKUP\n"

    /**
     * Parses the archive header.
     *
     * @throws IllegalArgumentException when the magic is missing or a header field is invalid.
     */
    fun parseHeader(raw: ByteArray): AndroidBackupHeader {
        val text = String(raw, Charsets.ISO_8859_1)
        if (!text.startsWith(MAGIC)) {
            throw IllegalArgumentException("Not an Android Backup archive (missing ANDROID BACKUP magic).")
        }
        var cursor = MAGIC.length
        fun nextLine(): String {
            val end = raw.indexOfByte('\n'.code.toByte(), cursor)
            if (end < 0) throw IllegalArgumentException("Truncated Android Backup header.")
            val line = String(raw, cursor, end - cursor, Charsets.ISO_8859_1)
            cursor = end + 1
            return line
        }
        val version = nextLine().trim().toIntOrNull()
            ?: throw IllegalArgumentException("Invalid Android Backup version field.")
        val compressed = nextLine().trim() == "1"
        val encryptionMethod = nextLine().trim().ifEmpty { "none" }
        val encrypted = !encryptionMethod.equals("none", ignoreCase = true)

        if (!encrypted) {
            return AndroidBackupHeader(
                magic = MAGIC.trimEnd('\n'),
                version = version,
                encrypted = false,
                compressed = compressed,
                encryptionMethod = encryptionMethod,
                bodyOffset = cursor,
            )
        }

        // Encrypted archives carry five lines of cryptographic metadata.
        val userSalt = nextLine().trim()
        val checksumSalt = nextLine().trim()
        val rounds = nextLine().trim().toIntOrNull()
            ?: throw IllegalArgumentException("Invalid PBKDF2 round count in the encrypted archive header.")
        val userIv = nextLine().trim()
        val masterKeyBlob = nextLine().trim()

        return AndroidBackupHeader(
            magic = MAGIC.trimEnd('\n'),
            version = version,
            encrypted = true,
            compressed = compressed,
            encryptionMethod = encryptionMethod,
            userPasswordSaltHex = userSalt,
            masterKeyChecksumSaltHex = checksumSalt,
            pbkdf2Rounds = rounds,
            userKeyIvHex = userIv,
            masterKeyBlobHex = masterKeyBlob,
            bodyOffset = cursor,
        )
    }

    /** Inflates the deflated body of an archive (used when the payload is not encrypted). */
    fun inflateBody(raw: ByteArray, header: AndroidBackupHeader): ByteArray {
        val body = raw.copyOfRange(header.bodyOffset, raw.size)
        if (!header.compressed) return body
        val inflater = Inflater()
        inflater.setInput(body)
        val out = ByteArrayOutputStream(body.size * 3)
        val buffer = ByteArray(16 * 1024)
        try {
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    out.write(buffer, 0, count)
                }
            }
        } finally {
            inflater.end()
        }
        return out.toByteArray()
    }

    /** Reads the whole (possibly inflated) tar payload of an unencrypted archive. */
    fun readTarPayload(raw: ByteArray): ByteArray {
        val header = parseHeader(raw)
        require(!header.encrypted) {
            "Archive payload is encrypted; the tar stream cannot be read without the backup password."
        }
        return inflateBody(raw, header)
    }

    /**
     * Lists the package names contained in an archive's tar payload by scanning the
     * `apps/<package>/` directory entries (no external tar library required).
     */
    fun listPackagesInTar(tarPayload: ByteArray): List<String> {
        val packages = linkedSetOf<String>()
        var offset = 0
        while (offset + 512 <= tarPayload.size) {
            val nameField = String(tarPayload, offset, 100, Charsets.ISO_8859_1).trimEnd('\u0000')
            if (nameField.isEmpty()) break
            val sizeField = String(tarPayload, offset + 124, 12, Charsets.ISO_8859_1).trim()
            val sizeOctal = sizeField.takeWhile { it.isDigit() || it == '\u0000' || it == ' ' }
                .trim { it == '\u0000' || it == ' ' }
            val size = if (sizeOctal.isEmpty()) 0 else sizeOctal.toIntOrNull(8) ?: 0
            if (nameField.startsWith("apps/")) {
                val rest = nameField.removePrefix("apps/")
                val pkg = rest.substringBefore('/')
                if (pkg.isNotEmpty()) packages += pkg
            }
            offset += 512 + ((size + 511) / 512) * 512
        }
        return packages.toList()
    }

    /** Inflates an arbitrary deflate stream (used for ZIP central-directory free checks). */
    fun inflateRaw(input: InputStream): ByteArray {
        InflaterInputStream(input).use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }

    /** Kotlin's ByteArray.indexOf has no start-index overload, so the scan is done by hand. */
    private fun ByteArray.indexOfByte(element: Byte, startIndex: Int): Int {
        for (index in startIndex.coerceAtLeast(0) until size) {
            if (this[index] == element) return index
        }
        return -1
    }
}
