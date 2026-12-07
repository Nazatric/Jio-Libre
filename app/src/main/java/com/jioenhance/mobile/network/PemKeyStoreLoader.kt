package com.jioenhance.mobile.network

import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import java.io.StringReader
import java.net.Socket
import java.security.GeneralSecurityException
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Security
import java.security.Signature
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager

data class LoadedChain(
    val context: SSLContext,
    val certificates: List<X509Certificate>,
    val key: PrivateKey
)

/**
 * Loads the upstream PEM bundles that contain a leaf certificate, an optional extra certificate
 * and the matching private key (RSA for RILROOTCA, EC for eMudhra).
 *
 * The RILROOTCA bundle is not a real issuer chain: its leaf is self-signed and the RILROOTCA
 * certificate that follows it is unrelated to that signature. The STB only wants the bundle to
 * contain the root, so the certificates are kept in the order they appear and handed to the TLS
 * engine untouched. Java's PKCS12 key store refuses to accept such a chain, so the TLS context is
 * built from a key manager that serves the parsed key and bundle directly.
 */
object PemKeyStoreLoader {
    private const val ALIAS = "stb"

    fun load(pemBytes: ByteArray): LoadedChain {
        ensureProvider()
        val converter = JcaPEMKeyConverter().setProvider(BouncyCastleProvider.PROVIDER_NAME)
        val certificateConverter = JcaX509CertificateConverter().setProvider(BouncyCastleProvider.PROVIDER_NAME)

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

        val leaf = certificates.firstOrNull { matches(it, key) }
            ?: error("PEM private key matches none of its certificates")
        val chain = (listOf(leaf) + certificates.filter { !it.encoded.contentEquals(leaf.encoded) }).toTypedArray()

        val context = SSLContext.getInstance("TLS")
        context.init(arrayOf<KeyManager>(BundleKeyManager(ALIAS, key, chain)), null, SecureRandom())
        return LoadedChain(context, chain.toList(), key)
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

    private fun matches(certificate: X509Certificate, key: PrivateKey): Boolean {
        val algorithm = when (key.algorithm.uppercase()) {
            "RSA" -> "SHA256withRSA"
            "EC", "ECDSA" -> "SHA256withECDSA"
            "DSA" -> "SHA256withDSA"
            else -> return false
        }
        return try {
            val probe = "JioEnhance".toByteArray()
            val signer = Signature.getInstance(algorithm, BouncyCastleProvider.PROVIDER_NAME)
            signer.initSign(key)
            signer.update(probe)
            val signature = signer.sign()

            val verifier = Signature.getInstance(algorithm, BouncyCastleProvider.PROVIDER_NAME)
            verifier.initVerify(certificate.publicKey)
            verifier.update(probe)
            verifier.verify(signature)
        } catch (_: GeneralSecurityException) {
            false
        }
    }

    private fun ensureProvider() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
    }

    /**
     * Serves a single private key and the whole PEM bundle to the TLS engine. The app only ever
     * accepts connections, so the client-side callbacks stay empty.
     */
    private class BundleKeyManager(
        private val alias: String,
        private val key: PrivateKey,
        private val chain: Array<X509Certificate>
    ) : X509ExtendedKeyManager() {
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null

        override fun chooseClientAlias(
            keyType: Array<out String>?,
            issuers: Array<out Principal>?,
            socket: Socket?
        ): String? = null

        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> =
            arrayOf(alias)

        override fun chooseServerAlias(
            keyType: String?,
            issuers: Array<out Principal>?,
            socket: Socket?
        ): String = alias

        override fun getCertificateChain(selectedAlias: String?): Array<X509Certificate>? =
            if (selectedAlias == alias) chain.copyOf() else null

        override fun getPrivateKey(selectedAlias: String?): PrivateKey? =
            if (selectedAlias == alias) key else null

        override fun chooseEngineClientAlias(
            keyType: Array<out String>?,
            issuers: Array<out Principal>?,
            engine: SSLEngine?
        ): String? = null

        override fun chooseEngineServerAlias(
            keyType: String?,
            issuers: Array<out Principal>?,
            engine: SSLEngine?
        ): String = alias
    }
}
