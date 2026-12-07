package com.jioenhance.mobile.service

import android.util.Log
import org.bouncycastle.asn1.ASN1ObjectIdentifier
import org.bouncycastle.asn1.ASN1Sequence
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.asn1.x9.X9ObjectIdentifiers
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.StringReader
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
     *
     * The private key is verified against the leaf certificate: signing a probe value with the
     * key and verifying it with the certificate's public key proves that the key really belongs
     * to the certificate that will be presented to the device. A mismatch is rejected here
     * instead of surfacing later as an opaque TLS handshake failure.
     */
    fun load(privateKeyPem: String, certificateChainPem: String, alias: String = "acs-lab"): LoadedIdentity {
        val privateKey = parsePrivateKey(privateKeyPem)
        val chain = parseCertificates(certificateChainPem)
        if (chain.isEmpty()) {
            throw IllegalArgumentException(
                "The certificate file does not contain any PEM CERTIFICATE block.",
            )
        }
        requireKeyMatchesCertificate(privateKey, chain.first())
        return buildIdentity(privateKey, chain, alias)
    }

    /**
     * Parses a single PEM file that contains the private key *and* the certificate chain.
     *
     * The upstream `acs_chain.pem` / `forged_chain.pem` files are stored that way, so the app
     * can consume them without the user having to split them by hand.
     */
    fun loadCombinedPem(pem: String, alias: String = "acs"): LoadedIdentity {
        val trimmed = pem.trim()
        require(trimmed.isNotEmpty()) { "The PEM file is empty." }

        var rawKey: Any? = null
        val chain = mutableListOf<X509Certificate>()
        val converter = JcaPEMKeyConverter().setProvider(BouncyCastleProvider())
        val certificateConverter = JcaX509CertificateConverter().setProvider(BouncyCastleProvider())

        PEMParser(StringReader(trimmed)).use { parser ->
            var obj = parser.readObject()
            while (obj != null) {
                when (obj) {
                    is PEMKeyPair -> if (rawKey == null) rawKey = obj
                    is org.bouncycastle.asn1.pkcs.PrivateKeyInfo -> if (rawKey == null) rawKey = obj
                    is org.bouncycastle.asn1.sec.ECPrivateKey -> if (rawKey == null) rawKey = obj
                    is org.bouncycastle.cert.X509CertificateHolder ->
                        chain += certificateConverter.getCertificate(obj)
                    else -> Unit
                }
                obj = parser.readObject()
            }
        }

        if (chain.isEmpty()) {
            throw IllegalArgumentException("The PEM file does not contain any certificate.")
        }
        val key = buildPrivateKey(rawKey, converter)
        requireKeyMatchesCertificate(key, chain.first())
        return buildIdentity(key, chain, alias)
    }

    /**
     * Turns whatever the PEM parser produced into a [PrivateKey].
     *
     * Three shapes are supported: a PKCS#8 `PrivateKeyInfo`, a PKCS#1 `PEMKeyPair` and a SEC1
     * `ECPrivateKey`. The SEC1 structure is not a PKCS#8 container, so it is re-wrapped with the
     * curve parameters it carries (a named-curve OID or explicit `ECParameters`).
     */
    private fun buildPrivateKey(raw: Any?, converter: JcaPEMKeyConverter): PrivateKey {
        when (raw) {
            is org.bouncycastle.asn1.pkcs.PrivateKeyInfo -> return converter.getPrivateKey(raw)
            is org.bouncycastle.asn1.sec.ECPrivateKey ->
                return converter.getPrivateKey(ecPrivateKeyToPrivateKeyInfo(raw))
            is PEMKeyPair -> {
                // BouncyCastle hands back a PKCS#8 `PrivateKeyInfo` for every PEM key pair and
                // converts a SEC1 EC key on the fly, so the info is used directly. The key pair
                // conversion is the fallback for the older PKCS#1 shape.
                return runCatching { converter.getPrivateKey(raw.privateKeyInfo) }
                    .getOrElse { converter.getKeyPair(raw).private }
            }
        }
        throw IllegalArgumentException(
            "No supported private key found. Provide a PEM file containing a " +
                "'BEGIN PRIVATE KEY', 'BEGIN RSA PRIVATE KEY' or 'BEGIN EC PRIVATE KEY' block.",
        )
    }

    private fun buildIdentity(
        privateKey: PrivateKey,
        chain: List<X509Certificate>,
        alias: String,
    ): LoadedIdentity {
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

    /**
     * Verifies that [privateKey] is the private half of [certificate]'s public key.
     *
     * The check is performed cryptographically (sign + verify) so it also works for EC keys and
     * for any other key type that the platform can sign with.
     */
    fun requireKeyMatchesCertificate(privateKey: PrivateKey, certificate: X509Certificate) {
        if (!keyMatchesCertificate(privateKey, certificate)) {
            throw IllegalArgumentException(
                "The private key does not match the leaf certificate " +
                    "(${certificate.subjectDN.name}). The certificate chain and the key file " +
                    "belong to different identities, so the TLS handshake would fail.",
            )
        }
    }

    /** Returns `true` when [privateKey] signs a value that [certificate]'s public key verifies. */
    fun keyMatchesCertificate(privateKey: PrivateKey, certificate: X509Certificate): Boolean {
        val algorithm = signatureAlgorithmFor(privateKey) ?: return false
        val probe = "jioenhance-key-pairing-probe".toByteArray(Charsets.UTF_8)

        // The platform provider is tried first; BouncyCastle is the fallback because the key
        // itself may have been produced by BouncyCastle.
        for (provider in listOf<java.security.Provider?>(null, BouncyCastleProvider())) {
            val verified = runCatching {
                val signer = if (provider == null) {
                    java.security.Signature.getInstance(algorithm)
                } else {
                    java.security.Signature.getInstance(algorithm, provider)
                }
                signer.initSign(privateKey)
                signer.update(probe)
                val signed = signer.sign()

                val verifier = if (provider == null) {
                    java.security.Signature.getInstance(algorithm)
                } else {
                    java.security.Signature.getInstance(algorithm, provider)
                }
                verifier.initVerify(certificate.publicKey)
                verifier.update(probe)
                verifier.verify(signed)
            }
            if (verified.getOrNull() == true) return true
            Log.w(
                TAG,
                "Key/certificate pairing check failed with " +
                    "${provider?.name ?: "the platform provider"}: ${verified.exceptionOrNull()?.message}",
            )
        }
        return false
    }

    private fun signatureAlgorithmFor(privateKey: PrivateKey): String? = when (privateKey.algorithm.uppercase()) {
        "RSA" -> "SHA256withRSA"
        "EC", "ECDSA" -> "SHA256withECDSA"
        "DSA" -> "SHA256withDSA"
        else -> null
    }

    fun parsePrivateKey(pem: String): PrivateKey {
        val trimmed = pem.trim()
        require(trimmed.isNotEmpty()) { "The private key file is empty." }
        val converter = JcaPEMKeyConverter().setProvider(BouncyCastleProvider())
        var rawKey: Any? = null
        PEMParser(StringReader(trimmed)).use { parser ->
            var obj = parser.readObject()
            while (obj != null) {
                when (obj) {
                    is PEMKeyPair -> if (rawKey == null) rawKey = obj
                    is org.bouncycastle.asn1.pkcs.PrivateKeyInfo -> if (rawKey == null) rawKey = obj
                    is org.bouncycastle.asn1.sec.ECPrivateKey -> if (rawKey == null) rawKey = obj
                    else -> Unit
                }
                obj = parser.readObject()
            }
        }
        return buildPrivateKey(rawKey, converter)
    }

    /**
     * Converts a `BEGIN EC PRIVATE KEY` structure into a PKCS#8 [PrivateKeyInfo].
     *
     * BouncyCastle's PEM parser returns the raw SEC1 `ECPrivateKey` for that block type, which
     * the key converter cannot consume directly.
     */
    private fun ecPrivateKeyToPrivateKeyInfo(
        ecKey: org.bouncycastle.asn1.sec.ECPrivateKey,
    ): org.bouncycastle.asn1.pkcs.PrivateKeyInfo {
        val parameters = ecKey.parametersObject
        val algorithmIdentifier = when (parameters) {
            // A named curve: the parameters are the curve OID.
            is ASN1ObjectIdentifier -> AlgorithmIdentifier(X9ObjectIdentifiers.id_ecPublicKey, parameters)
            // Explicit parameters: the parameters are the ECParameters sequence itself.
            is ASN1Sequence -> AlgorithmIdentifier(X9ObjectIdentifiers.id_ecPublicKey, parameters)
            else -> throw IllegalArgumentException(
                "The EC private key does not contain usable curve parameters, so it cannot be " +
                    "converted into a PKCS#8 key.",
            )
        }
        return org.bouncycastle.asn1.pkcs.PrivateKeyInfo(algorithmIdentifier, ecKey)
    }

    fun parseCertificates(pem: String): List<X509Certificate> {
        val certificates = mutableListOf<X509Certificate>()
        val converter = JcaX509CertificateConverter().setProvider(BouncyCastleProvider())
        PEMParser(StringReader(pem.trim())).use { parser ->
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

    init {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
            Log.i(TAG, "BouncyCastle provider registered for PEM/X.509 handling.")
        }
    }
}
