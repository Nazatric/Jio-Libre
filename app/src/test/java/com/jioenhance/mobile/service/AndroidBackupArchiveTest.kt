package com.jioenhance.mobile.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * Verifies the legacy Android Backup archive reader.
 */
class AndroidBackupArchiveTest {

    private fun buildArchive(encrypted: Boolean = false, payload: String = "none"): ByteArray {
        val tar = buildTar()
        val deflated = ByteArrayOutputStream()
        DeflaterOutputStream(deflated, Deflater(Deflater.BEST_COMPRESSION)).use { stream ->
            stream.write(tar)
        }
        val header = buildString {
            append("ANDROID BACKUP\n")
            append("5\n")
            append(if (encrypted) "1" else "0")
            append('\n')
            append(if (encrypted) payload else "none")
            append('\n')
        }.toByteArray()
        return header + deflated.toByteArray()
    }

    private fun buildTar(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tarHeader("apps/", "0", type = '5'))
        out.write(tarHeader("apps/com.klevico.monet/", "0", type = '5'))
        out.write(tarHeader("apps/com.klevico.monet/f/", "0", type = '5'))
        out.write(tarHeader("apps/com.klevico.monet/prefs.xml", "12", type = '0'))
        out.write("prefs-data!".toByteArray())
        out.write(ByteArray(512 - 12))
        out.write(ByteArray(1024))
        return out.toByteArray()
    }

    private fun tarHeader(name: String, size: String, type: Char): ByteArray {
        val header = ByteArray(512)
        val nameBytes = name.toByteArray()
        System.arraycopy(nameBytes, 0, header, 0, nameBytes.size)
        header[100] = '0'.code.toByte()
        header[101] = '0'.code.toByte()
        header[102] = '0'.code.toByte()
        header[103] = '0'.code.toByte()
        header[104] = '0'.code.toByte()
        header[105] = '0'.code.toByte()
        header[106] = '0'.code.toByte()
        header[107] = '0'.code.toByte()
        header[108] = '0'.code.toByte()
        header[109] = '0'.code.toByte()
        header[110] = '0'.code.toByte()
        header[111] = '0'.code.toByte()
        header[116..124].copyOf(8).also { block ->
            val sizeBytes = size.toByteArray()
            System.arraycopy(sizeBytes, 0, block, 0, sizeBytes.size)
            System.arraycopy(block, 0, header, 116, 8)
        }
        header[156] = type.code.toByte()
        // The checksum field is filled with spaces while the checksum is computed.
        for (i in 148 until 156) header[i] = ' '.code.toByte()
        var checksum = 0
        for (byte in header) checksum += byte.toInt() and 0xFF
        val checksumText = "%06o".format(checksum) + "\u0000 "
        System.arraycopy(checksumText.toByteArray(), 0, header, 148, 8)
        return header
    }

    @Test
    fun `the header of an unencrypted archive is parsed`() {
        val raw = buildArchive()
        val header = AndroidBackupArchive.parseHeader(raw)
        assertEquals("ANDROID BACKUP", header.magic)
        assertEquals(5, header.version)
        assertFalse(header.encrypted)
        assertTrue(header.compressed)
        assertEquals("none", header.payload)
        assertNull(header.password)
    }

    @Test
    fun `the header of an encrypted archive exposes the password`() {
        val raw = buildArchive(encrypted = true, payload = "none")
        val header = AndroidBackupArchive.parseHeader(raw)
        assertTrue(header.encrypted)
        assertEquals("none", header.password)
    }

    @Test
    fun `a file without the backup magic is rejected`() {
        val exception = runCatching {
            AndroidBackupArchive.parseHeader("PK".toByteArray())
        }.exceptionOrNull()
        assertNotNull(exception)
        assertTrue(exception!!.message!!.contains("ANDROID BACKUP"))
    }

    @Test
    fun `the tar payload is inflated and the package list is extracted`() {
        val raw = buildArchive()
        val tar = AndroidBackupArchive.readTarPayload(raw)
        assertTrue(tar.isNotEmpty())
        val packages = AndroidBackupArchive.listPackagesInTar(tar)
        assertTrue(packages.contains("com.klevico.monet"))
    }

    @Test
    fun `an encrypted archive cannot be read as a tar payload`() {
        val raw = buildArchive(encrypted = true)
        val exception = runCatching { AndroidBackupArchive.readTarPayload(raw) }.exceptionOrNull()
        assertNotNull(exception)
        assertTrue(exception!!.message!!.contains("encrypted"))
    }
}
