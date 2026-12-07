package com.jioenhance.mobile.service

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * A TLS identity that the CWMP server can present to the set-top box.
 */
data class TlsIdentity(
    /** Stable identifier, for example `acs` or `forged`. */
    val name: String,
    /** Where the material came from: `bundled`, `cached` or `downloaded`. */
    val origin: String,
    val identity: PemKeyStoreLoader.LoadedIdentity,
) {
    val leafSubject: String
        get() = identity.descriptions.firstOrNull()?.subject.orEmpty()

    val leafFingerprint: String
        get() = identity.descriptions.firstOrNull()?.sha256Fingerprint.orEmpty()
}

/**
 * Provides the TLS identities used by the local CWMP server.
 *
 * The upstream `stb-enhance` project ships two identities:
 * - `acs_chain.pem` — the local redirect certificate for `acs.oss.jio.com` plus the RILROOTCA
 *   anchor, used for the primary TLS handshake;
 * - `forged_chain.pem` — a leaf re-minted against the eMudhra G3B intermediate that some
 *   firmware builds accept when the first identity is rejected with TLS alert 48.
 *
 * The files are read from (in order): the APK assets, the on-device cache, and finally the
 * upstream project URL. Nothing is written to shared storage and the key material never leaves
 * the app sandbox.
 */
class TlsIdentityProvider(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
) {

    companion object {
        private const val TAG = "TlsIdentityProvider"

        /** Bundled location of the primary ACS chain inside the APK. */
        const val ASSET_ACS_CHAIN = "tls/acs_chain.pem"

        /** Bundled location of the fallback (forged) chain inside the APK. */
        const val ASSET_FORGED_CHAIN = "tls/forged_chain.pem"

        /** On-device cache directory for downloaded identity material. */
        const val CACHE_DIR = "tls_identities"

        /** Upstream project that publishes the identity material. */
        const val UPSTREAM_RAW_BASE = "https://raw.githubusercontent.com/Adityaraj3136/stb-enhance/main"

        const val UPSTREAM_ACS_CHAIN_URL = "$UPSTREAM_RAW_BASE/adb_unlock/acs_chain.pem"
        const val UPSTREAM_FORGED_CHAIN_URL =
            "https://raw.githubusercontent.com/krishnasen2401/jiostb/main/forged_chain.pem"

        private val LFS_POINTER_PREFIX = "version https://git-lfs.github.com/spec/v1"
    }

    data class Descriptor(
        val name: String,
        val assetPath: String,
        val cacheFileName: String,
        val remoteUrl: String,
    )

    val descriptors: List<Descriptor> = listOf(
        Descriptor(
            name = "acs",
            assetPath = ASSET_ACS_CHAIN,
            cacheFileName = "acs_chain.pem",
            remoteUrl = UPSTREAM_ACS_CHAIN_URL,
        ),
        Descriptor(
            name = "forged",
            assetPath = ASSET_FORGED_CHAIN,
            cacheFileName = "forged_chain.pem",
            remoteUrl = UPSTREAM_FORGED_CHAIN_URL,
        ),
    )

    /**
     * Loads every identity that is available, in the order the server should try them.
     *
     * The primary (`acs`) identity always comes first; the forged identity is only used as a
     * fallback after the device rejects the first certificate with TLS alert 48.
     */
    suspend fun loadIdentities(allowDownload: Boolean = true): List<TlsIdentity> =
        withContext(Dispatchers.IO) {
            val loaded = mutableListOf<TlsIdentity>()
            for (descriptor in descriptors) {
                val identity = loadIdentity(descriptor, allowDownload)
                if (identity != null) loaded += identity
            }
            loaded
        }

    /** Loads a single identity, or `null` when the material is unavailable. */
    suspend fun loadIdentity(
        descriptor: Descriptor,
        allowDownload: Boolean = true,
    ): TlsIdentity? = withContext(Dispatchers.IO) {
        readBundled(descriptor)?.let { return@withContext it }
        readCached(descriptor)?.let { return@withContext it }
        if (!allowDownload) return@withContext null
        val downloaded = download(descriptor) ?: return@withContext null
        parse(descriptor.name, downloaded, "downloaded")
    }

    private fun readBundled(descriptor: Descriptor): TlsIdentity? = try {
        context.assets.open(descriptor.assetPath).use { stream ->
            parse(descriptor.name, stream.readBytes().toString(Charsets.UTF_8), "bundled")
        }
    } catch (e: IOException) {
        Log.d(TAG, "No bundled identity for '${descriptor.name}': ${e.message}")
        null
    }

    private fun readCached(descriptor: Descriptor): TlsIdentity? {
        val file = cachedFile(descriptor)
        if (!file.exists() || file.length() == 0L) return null
        return parse(descriptor.name, file.readText(), "cached")
    }

    private fun cachedFile(descriptor: Descriptor): File =
        File(File(context.filesDir, CACHE_DIR), descriptor.cacheFileName)

    private fun download(descriptor: Descriptor): String? = try {
        val request = Request.Builder().url(descriptor.remoteUrl).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "Download of ${descriptor.name} failed with HTTP ${response.code}")
                return null
            }
            val body = response.body?.string().orEmpty()
            if (body.startsWith(LFS_POINTER_PREFIX)) {
                Log.w(TAG, "The upstream ${descriptor.name} file is a Git LFS pointer, not the PEM.")
                return null
            }
            if (!body.contains("BEGIN")) {
                Log.w(TAG, "The upstream ${descriptor.name} file does not contain PEM material.")
                return null
            }
            val target = cachedFile(descriptor)
            target.parentFile?.mkdirs()
            target.writeText(body)
            body
        }
    } catch (e: Exception) {
        Log.w(TAG, "Could not download the ${descriptor.name} identity: ${e.message}")
        null
    }

    private fun parse(name: String, pem: String, origin: String): TlsIdentity? = try {
        TlsIdentity(
            name = name,
            origin = origin,
            identity = PemKeyStoreLoader.loadCombinedPem(pem, alias = "acs-$name"),
        )
    } catch (e: Exception) {
        Log.w(TAG, "The $name identity could not be loaded: ${e.message}")
        null
    }
}
