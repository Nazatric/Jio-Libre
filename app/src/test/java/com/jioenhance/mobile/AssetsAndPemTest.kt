package com.jioenhance.mobile

import com.jioenhance.mobile.data.AssetKind
import com.jioenhance.mobile.data.StbAssetRepository
import com.jioenhance.mobile.network.PemKeyStoreLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AssetsAndPemTest {

    private fun asset(name: String): ByteArray {
        val candidates = listOf(
            File("src/main/assets/tls/$name"),
            File("app/src/main/assets/tls/$name")
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Missing test asset $name in ${candidates.map { it.absolutePath }}")
        return file.readBytes()
    }

    @Test
    fun rilrootcaChainLoadsCertificateAndKey() {
        val loaded = PemKeyStoreLoader.load(asset("acs_chain.pem"))
        assertEquals(2, loaded.certificates.size)
        assertNotNull(loaded.context)
        assertTrue(loaded.key.algorithm.equals("RSA", ignoreCase = true))
        assertEquals(2, PemKeyStoreLoader.certificateCount(asset("acs_chain.pem")))
    }

    @Test
    fun emudhraChainLoadsCertificateAndKey() {
        val loaded = PemKeyStoreLoader.load(asset("forged_chain.pem"))
        assertEquals(2, loaded.certificates.size)
        assertNotNull(loaded.context)
        assertTrue(
            loaded.key.algorithm.equals("EC", ignoreCase = true) ||
                loaded.key.algorithm.equals("ECDSA", ignoreCase = true)
        )
    }

    @Test
    fun apkMagicBytesAreEnforced() {
        val good = tempFile("good.apk", byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(12_000))
        assertNull(StbAssetRepository.validateFile(good, AssetKind.APK))
        good.delete()

        val bad = tempFile("bad.apk", "<html>rate limited</html>".toByteArray())
        assertNotNull(StbAssetRepository.validateFile(bad, AssetKind.APK))
        bad.delete()

        val tiny = tempFile("tiny.apk", byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(32))
        assertNotNull(StbAssetRepository.validateFile(tiny, AssetKind.APK))
        tiny.delete()
    }

    @Test
    fun dexAndBackupMagicBytesAreEnforced() {
        val dex = tempFile("input_helper.dex", "dex\n035\u0000".toByteArray() + ByteArray(2_000))
        assertNull(StbAssetRepository.validateFile(dex, AssetKind.DEX))
        dex.delete()

        val fakeDex = tempFile("fake.dex", "#!/bin/sh".toByteArray() + ByteArray(2_000))
        assertNotNull(StbAssetRepository.validateFile(fakeDex, AssetKind.DEX))
        fakeDex.delete()

        val backup = tempFile("monet_backup.ab", "ANDROID BACKUP\n5\n1\nnone\n".toByteArray() + ByteArray(200))
        assertNull(StbAssetRepository.validateFile(backup, AssetKind.BACKUP))
        backup.delete()

        val fakeBackup = tempFile("fake.ab", "PK\u0003\u0004".toByteArray() + ByteArray(200))
        assertNotNull(StbAssetRepository.validateFile(fakeBackup, AssetKind.BACKUP))
        fakeBackup.delete()
    }

    private fun tempFile(name: String, bytes: ByteArray): File {
        val file = File.createTempFile("jioenhance-", "-$name")
        file.writeBytes(bytes)
        return file
    }
}
