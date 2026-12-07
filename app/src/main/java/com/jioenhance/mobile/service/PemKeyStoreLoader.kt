package com.jioenhance.mobile.service

import android.util.Log
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Security
import java.security.cert.X509Certificate
import java.time.Instant
import java.util.Date

/**
 * Loads (and, for lab use, generates) TLS key material for the local CWMP diagnostic server.
 *
 * The loader accepts PEM files that contain either:
 * - a PKCS#8 `PRIVATE KEY` block (`-----BEGIN PRIVATE KEY-----`),
 * - an RSA `RSA PRIVATE KEY` block (`-----BEGIN RSA PRIVATE KEY-----`), or
 * - a `BEGIN EC PRIVATE KEY` block,
 * plus one or more `-----BEGIN CERTIFICATE-----` blocks that form the chain (leaf first).
 *
 * Nothing is ever committed to the repository: the user supplies their own PEM files from the
 * Storage Access Framework, or lets the app generate a throw-away self-signed lab certificate.
 */
object PemKeyStoreLoader {

    private const val TAG = "PemKeyStore"

    data class CertificateDescription(
        val subject: String,
        val issuer: String,
        val serialNumber: String,
        val notBefore: String,
        val notAfter: String,
        val sha256Fingerprint: String,
        val selfSigned: Boolean,
    )

    data class LoadedIdentity(
        val keyStore: KeyStore,
        val privateKey: PrivateKey,
        val chain: List<X509Certificate>,
        val descriptions: List<CertificateDescription>,
    )

    /**
     * Parses a PEM private key and certificate chain into an in-memory [KeyStore].
     */
    fun load(privateKeyPem: String, certificateChainPem: String, alias: String = "acs-lab"): LoadedIdentity {
        val privateKey = parsePrivateKey(privateKeyPem)
        val chain = parseCertificates(certificateChainPem)
        if (chain.isEmpty()) {
            throw IllegalArgumentException(
                "The certificate file does not contain any PEM CERTIFICATE block.",
            )
        }
        val keyStore = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
        }
        keyStore.setKeyEntry(
            alias,
            privateKey,
            CharArray(0),
            chain.toTypedArray(),
        )
        return LoadedIdentity(
            keyStore = keyStore,
            privateKey = privateKey,
            chain = chain,
            descriptions = chain.map { describe(it) },
        )
    }

    fun parsePrivateKey(pem: String): PrivateKey {
        val trimmed = pem.trim()
        require(trimmed.isNotEmpty()) { "The private key file is empty." }
        val converter = JcaPEMKeyConverter().setProvider(BouncyCastleProvider())
        PEMParser(ByteArrayInputStream(trimmed.toByteArray())).use { parser ->
            var obj = parser.readObject()
            while (obj != null) {
                when (obj) {
                    is PEMKeyPair -> return converter.getKeyPair(obj)
                    is PrivateKeyInfoHolder -> return converter.getPrivateKey(obj.info)
                    is org.bouncycastle.asn1.pkcs.PrivateKeyInfo ->
                        return converter.getPrivateKey(obj)
                    else -> Unit
                }
                obj = parser.readObject()
            }
        }
        throw IllegalArgumentException(
            "No supported private key found. Provide a PEM file containing a " +
                "'BEGIN PRIVATE KEY', 'BEGIN RSA PRIVATE KEY' or 'BEGIN EC PRIVATE KEY' block.",
        )
    }

    fun parseCertificates(pem: String): List<X509Certificate> {
        val certificates = mutableListOf<X509Certificate>()
        val converter = JcaX509CertificateConverter().setProvider(BouncyCastleProvider())
        PEMParser(ByteArrayInputStream(pem.trim().toByteArray())).use { parser ->
            var obj = parser.readObject()
            while (obj != null) {
                if (obj is org.bouncycastle.cert.X509CertificateHolder) {
                    certificates += converter.getCertificate(obj)
                }
                obj = parser.readObject()
            }
        }
        return certificates
    }

    fun describe(certificate: X509Certificate): CertificateDescription {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(certificate.encoded)
            .joinToString(":") { "%02X".format(it) }
        return CertificateDescription(
            subject = certificate.subjectDN.name,
            issuer = certificate.issuerDN.name,
            serialNumber = certificate.serialNumber.toString(16).uppercase(),
            notBefore = certificate.notBefore.toInstant().toString(),
            notAfter = certificate.notAfter.toInstant().toString(),
            sha256Fingerprint = digest,
            selfSigned = certificate.subjectDN == certificate.issuerDN,
        )
    }

    /**
     * Generates a throw-away self-signed certificate for a lab ACS. The generated key material is
     * returned to the caller so it can be exported to PEM; it is never written to shared storage.
     */
    fun generateSelfSigned(
        commonName: String,
        organization: String = "JioEnhance Lab",
        validityDays: Long = 365,
        keySize: Int = 2048,
    ): GeneratedIdentity {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(keySize)
        val keyPair: KeyPair = generator.generateKeyPair()
        val now = Instant.now()
        val subject = X500Name("O=$organization, CN=$commonName")
        val serial = BigInteger.valueOf(now.toEpochMilli())
        val builder = JcaX509v3CertificateBuilder(
            subject,
            serial,
            Date.from(now.minusSeconds(3600)),
            Date.from(now.plusSeconds(validityDays * 24 * 3600)),
            subject,
            keyPair.public,
        )
        builder.addExtension(
            Extension.basicConstraints,
            true,
            BasicConstraints(false),
        )
        builder.addExtension(
            Extension.keyUsage,
            true,
            KeyUsage(KeyUsage.digitalSignature or KeyUsage.keyEncipherment),
        )
        builder.addExtension(
            Extension.subjectAlternativeName,
            false,
            GeneralNames(GeneralName(GeneralName.dNSName, commonName)),
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
        val holder = builder.build(signer)
        val certificate = JcaX509CertificateConverter()
            .setProvider(BouncyCastleProvider())
            .getCertificate(holder)

        return GeneratedIdentity(
            privateKeyPem = toPrivateKeyPem(keyPair.private),
            certificatePem = toCertificatePem(certificate),
            description = describe(certificate),
        )
    }

    fun toPrivateKeyPem(privateKey: PrivateKey): String {
        val encoded = privateKey.encoded
        val base64 = java.util.Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(encoded)
        return "-----BEGIN PRIVATE KEY-----\n$base64\n-----END PRIVATE KEY-----\n"
    }

    fun toCertificatePem(certificate: X509Certificate): String {
        val base64 = java.util.Base64.getMimeEncoder(64, "\n".toByteArray())
            .encodeToString(certificate.encoded)
        return "-----BEGIN CERTIFICATE-----\n$base64\n-----END CERTIFICATE-----\n"
    }

    data class GeneratedIdentity(
        val privateKeyPem: String,
        val certificatePem: String,
        val description: CertificateDescription,
    )

    /** Marker wrapper so the PEM parser branch above stays exhaustive. */
    private class PrivateKeyInfoHolder(val info: org.bouncycastle.asn1.pkcs.PrivateKeyInfo)

    init {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
            Log.i(TAG, "BouncyCastle provider registered for PEM/X.509 handling.")
        }
    }
}
