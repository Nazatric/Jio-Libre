package com.jioenhance.mobile.network

import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import java.io.StringReader
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Security
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

data class LoadedChain(
    val context: SSLContext,
    val certificates: List<X509Certificate>,
    val key: PrivateKey
)

/**
 * Loads the upstream PEM bundles that contain a leaf certificate, an intermediate and the
 * matching private key (RSA for RILROOTCA, EC for eMudhra).
 */
object PemKeyStoreLoader {
    private const val ALIAS = "stb"
    private val password = CharArray(0)

    fun load(pemBytes: ByteArray): LoadedChain {
        ensureProvider()
        val converter = JcaPEMKeyConverter().setProvider("BC")
        val certificateConverter = JcaX509CertificateConverter().setProvider("BC")

        var privateKey: PrivateKey? = null
        val certificates = mutableListOf<X509Certificate>()

        PEMParser(StringReader(pemBytes.toString(Charsets.UTF_8))).use { parser ->
            while (true) {
                val item = parser.readObject() ?: break
                when (item) {
                    is PEMKeyPair -> privateKey = converter.getKeyPair(item).private
                    is PrivateKeyInfo -> privateKey = converter.getPrivateKey(item)
                    is X509CertificateHolder -> certificates += certificateConverter.getCertificate(item)
                }
            }
        }

        val key = privateKey ?: error("PEM has no private key")
        require(certificates.isNotEmpty()) { "PEM has no certificate" }

        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(null, null)
        keyStore.setKeyEntry(ALIAS, key, password, certificates.toTypedArray())

        val keyManagerFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keyManagerFactory.init(keyStore, password)

        val context = SSLContext.getInstance("TLS")
        context.init(keyManagerFactory.keyManagers, null, SecureRandom())
        return LoadedChain(context, certificates, key)
    }

    fun certificateCount(pemBytes: ByteArray): Int {
        ensureProvider()
        var count = 0
        PEMParser(StringReader(pemBytes.toString(Charsets.UTF_8))).use { parser ->
            while (true) {
                val item = parser.readObject() ?: break
                if (item is X509CertificateHolder) count++
            }
        }
        return count
    }

    private fun ensureProvider() {
        if (Security.getProvider("BC") == null) {
            Security.addProvider(BouncyCastleProvider())
        }
    }
}
