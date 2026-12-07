package com.jioenhance.mobile.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the PEM loader and the lab certificate generator.
 */
class PemKeyStoreLoaderTest {

    @Test
    fun `a generated self-signed certificate is parsed back`() {
        val generated = PemKeyStoreLoader.generateSelfSigned("acs-lab.home.arpa")
        assertTrue(generated.privateKeyPem.contains("BEGIN PRIVATE KEY"))
        assertTrue(generated.certificatePem.contains("BEGIN CERTIFICATE"))
        assertTrue(generated.description.selfSigned)
        assertTrue(generated.description.sha256Fingerprint.length() == 95)

        val loaded = PemKeyStoreLoader.load(generated.privateKeyPem, generated.certificatePem)
        assertEquals(1, loaded.chain.size)
        assertEquals(generated.description.subject, loaded.descriptions.first().subject)
        assertTrue(loaded.keyStore.containsAlias("acs-lab"))
    }

    @Test
    fun `an invalid private key file is rejected with a helpful message`() {
        val error = runCatching {
            PemKeyStoreLoader.load("not a pem file", PemKeyStoreLoader.generateSelfSigned("x").certificatePem)
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error!!.message!!.contains("private key"))
    }

    @Test
    fun `a certificate file without a certificate block is rejected`() {
        val generated = PemKeyStoreLoader.generateSelfSigned("acs-lab.home.arpa")
        val error = runCatching {
            PemKeyStoreLoader.load(generated.privateKeyPem, "no certificate here")
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error!!.message!!.contains("CERTIFICATE"))
    }

    @Test
    fun `the generated certificate is usable for TLS`() {
        val generated = PemKeyStoreLoader.generateSelfSigned("acs-lab.home.arpa")
        val loaded = PemKeyStoreLoader.load(generated.privateKeyPem, generated.certificatePem)
        val context = javax.net.ssl.SSLContext.getInstance("TLS")
        val keyManagers = javax.net.ssl.KeyManagerFactory
            .getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(loaded.keyStore, CharArray(0)) }
            .keyManagers
        context.init(keyManagers, null, null)
        assertNotNull(context.socketFactory)
        assertFalse(loaded.descriptions.isEmpty())
    }
}
