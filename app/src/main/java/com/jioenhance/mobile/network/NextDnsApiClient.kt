package com.jioenhance.mobile.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
data class NextDnsRewriteEntry(
    val id: String,
    val name: String,
    val type: String = "A",
    val content: String,
)

@Serializable
data class NextDnsProfileSummary(
    val id: String,
    val name: String,
    val dnsIpv4Primary: String,
    val dnsIpv4Secondary: String,
    val dotHostname: String,
)

sealed class NextDnsOperationResult<out T> {
    data class Success<T>(val value: T) : NextDnsOperationResult<T>()
    data class Failure(
        val httpStatus: Int?,
        val errorCode: String,
        val userMessage: String,
    ) : NextDnsOperationResult<Nothing>()
}

/**
 * Official NextDNS REST API client (`https://api.nextdns.io`).
 *
 * Security & authorization rules:
 * - Never logs API keys or Linked IP tokens.
 * - `acs.oss.jio.com` may be rewritten: that is the provisioning hostname of the Jio set-top
 *   box, and pointing it at the phone is the whole purpose of the redirect.
 * - Every other carrier-owned production domain stays blocked, so a rewrite can never be used to
 *   hijack an unrelated production service.
 * - Uses official NextDNS endpoints (`GET /profiles/{id}`, `GET /profiles/{id}/rewrites`,
 *   `POST /profiles/{id}/rewrites`, `DELETE /profiles/{id}/rewrites/{rewriteId}` — NextDNS has no PATCH on rewrites).
 */
class NextDnsApiClient(
    private val baseUrl: String = "https://api.nextdns.io",
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    companion object {
        /**
         * The provisioning hostname of the Jio set-top box. Redirecting it to the phone is the
         * supported flow: the device then talks to the local CWMP server instead of the carrier
         * provisioning server.
         */
        const val ACS_REDIRECT_HOSTNAME = "acs.oss.jio.com"

        /** Carrier domains that must never be rewritten. */
        private val FORBIDDEN_PRODUCTION_DOMAINS = listOf(
            "jio.com",
            "ril.com",
            "reliancejio.com",
        )

        /** Carrier domains that this app is explicitly allowed to redirect. */
        private val ALLOWED_CARRIER_HOSTNAMES = setOf(
            ACS_REDIRECT_HOSTNAME,
        )

        private val PROFILE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{4,24}$")
        private val HOSTNAME_REGEX = Regex("^(?=.{1,253}$)([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)(?:\\.([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?))+$")

        fun defaultHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }

        fun validateProfileId(profileId: String): String? {
            val clean = profileId.trim()
            if (clean.isEmpty()) return "NextDNS Profile ID is required (for example: abc123)."
            if (!PROFILE_ID_REGEX.matches(clean)) {
                return "NextDNS Profile ID must contain 4–24 alphanumeric characters."
            }
            return null
        }

        /**
         * Validates a rewrite target.
         *
         * `acs.oss.jio.com` is accepted on purpose. Every other carrier domain is refused, and
         * hostnames in a domain the user owns (`.home.arpa`, `.lan`, `.local`, `.internal`,
         * `.test`, …) are accepted as before.
         */
        fun validateAuthorizedLabHostname(hostname: String): String? {
            val clean = hostname.trim().lowercase().trimEnd('.')
            if (clean.isEmpty()) return "DNS rewrite hostname cannot be empty."
            if (!HOSTNAME_REGEX.matches(clean)) {
                return "Hostname '$clean' is not a valid multi-label DNS domain name."
            }
            if (clean in ALLOWED_CARRIER_HOSTNAMES) return null
            val matchesForbidden = FORBIDDEN_PRODUCTION_DOMAINS.any { forbidden ->
                clean == forbidden || clean.endsWith(".$forbidden")
            }
            if (matchesForbidden) {
                return "Refused: '$clean' belongs to production Jio infrastructure and is not the " +
                    "set-top box provisioning host. Only '$ACS_REDIRECT_HOSTNAME' and hostnames in " +
                    "a domain you own may be rewritten."
            }
            return null
        }

        /** `true` when [hostname] is the set-top box provisioning host this app redirects. */
        fun isAcsRedirectHostname(hostname: String): Boolean =
            hostname.trim().lowercase().trimEnd('.') == ACS_REDIRECT_HOSTNAME
    }

    suspend fun verifyCredentialsAndFetchProfile(
        profileId: String,
        apiKey: String,
    ): NextDnsOperationResult<NextDnsProfileSummary> = withContext(Dispatchers.IO) {
        validateProfileId(profileId)?.let { err ->
            return@withContext NextDnsOperationResult.Failure(null, "invalid_profile_id", err)
        }
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext NextDnsOperationResult.Failure(
                null,
                "missing_api_key",
                "NextDNS API Key is required (Account -> API in my.nextdns.io).",
            )
        }

        val cleanProfile = profileId.trim()
        val url = "${baseUrl.trimEnd('/')}/profiles/$cleanProfile"
        val request = Request.Builder()
            .url(url)
            .header("X-Api-Key", cleanKey)
            .header("Accept", "application/json")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext mapHttpError(response.code, rawBody)
                }
                val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                    ?: return@withContext NextDnsOperationResult.Failure(
                        response.code,
                        "malformed_json",
                        "Unexpected response format from NextDNS profile endpoint.",
                    )

                val dataObj = root["data"]?.jsonObject ?: root
                val name = dataObj["name"]?.jsonPrimitive?.content ?: "Profile $cleanProfile"
                val setupIps = extractSetupIpv4List(dataObj)
                val primaryDns = setupIps.getOrNull(0) ?: "45.90.28.0"
                val secondaryDns = setupIps.getOrNull(1) ?: "45.90.30.0"

                NextDnsOperationResult.Success(
                    NextDnsProfileSummary(
                        id = cleanProfile,
                        name = name,
                        dnsIpv4Primary = primaryDns,
                        dnsIpv4Secondary = secondaryDns,
                        dotHostname = "$cleanProfile.dns.nextdns.io",
                    )
                )
            }
        } catch (e: IOException) {
            NextDnsOperationResult.Failure(
                null,
                "network_io_error",
                "Unable to reach NextDNS API: ${e.message ?: "network error"}",
            )
        }
    }

    suspend fun listRewrites(
        profileId: String,
        apiKey: String,
    ): NextDnsOperationResult<List<NextDnsRewriteEntry>> = withContext(Dispatchers.IO) {
        validateProfileId(profileId)?.let { err ->
            return@withContext NextDnsOperationResult.Failure(null, "invalid_profile_id", err)
        }
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext NextDnsOperationResult.Failure(null, "missing_api_key", "NextDNS API Key is required.")
        }

        val url = "${baseUrl.trimEnd('/')}/profiles/${profileId.trim()}/rewrites"
        val request = Request.Builder()
            .url(url)
            .header("X-Api-Key", cleanKey)
            .header("Accept", "application/json")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext mapHttpError(response.code, body)
                }
                val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                    ?: return@withContext NextDnsOperationResult.Failure(
                        response.code,
                        "malformed_json",
                        "Unexpected JSON reading NextDNS rewrites.",
                    )
                val arr: JsonArray = root["data"]?.jsonArray ?: JsonArray(emptyList())
                val entries = arr.mapNotNull { elem ->
                    val obj = elem as? JsonObject ?: return@mapNotNull null
                    val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val content = obj["content"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val type = obj["type"]?.jsonPrimitive?.content ?: "A"
                    NextDnsRewriteEntry(id = id, name = name, type = type, content = content)
                }
                NextDnsOperationResult.Success(entries)
            }
        } catch (e: IOException) {
            NextDnsOperationResult.Failure(null, "network_io_error", "Network error listing rewrites: ${e.message}")
        }
    }

    /**
     * Creates or replaces an A-record rewrite for [hostname] -> [targetLanIpv4] on [profileId].
     * Because NextDNS API does not implement PATCH on `/rewrites/{id}`, existing rewrites matching
     * [hostname] are deleted first before POSTing the updated record, then verified via GET.
     */
    suspend fun upsertRewrite(
        profileId: String,
        apiKey: String,
        hostname: String,
        targetLanIpv4: String,
    ): NextDnsOperationResult<NextDnsRewriteEntry> = withContext(Dispatchers.IO) {
        validateProfileId(profileId)?.let { err ->
            return@withContext NextDnsOperationResult.Failure(null, "invalid_profile_id", err)
        }
        validateAuthorizedLabHostname(hostname)?.let { err ->
            return@withContext NextDnsOperationResult.Failure(null, "unauthorized_hostname", err)
        }
        if (!WifiIpResolver.isValidPhysicalLanIpv4(targetLanIpv4)) {
            return@withContext NextDnsOperationResult.Failure(
                null,
                "invalid_target_ip",
                "Target IP ($targetLanIpv4) must be a valid private LAN IPv4 address.",
            )
        }
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext NextDnsOperationResult.Failure(null, "missing_api_key", "NextDNS API Key is required.")
        }

        val normalizedHost = hostname.trim().lowercase().trimEnd('.')
        val existingRes = listRewrites(profileId, cleanKey)
        if (existingRes is NextDnsOperationResult.Failure) {
            return@withContext existingRes
        }
        val existingList = (existingRes as NextDnsOperationResult.Success).value
        val matching = existingList.filter { it.name.equals(normalizedHost, ignoreCase = true) }

        // If already pointing to exact IP and single record, return verified record immediately
        if (matching.size == 1 && matching.first().content == targetLanIpv4.trim()) {
            return@withContext NextDnsOperationResult.Success(matching.first())
        }

        for (old in matching) {
            val delRes = deleteRewrite(profileId, cleanKey, old.id)
            if (delRes is NextDnsOperationResult.Failure) {
                return@withContext delRes
            }
        }

        val payload = buildJsonObject {
            put("name", normalizedHost)
            put("content", targetLanIpv4.trim())
        }.toString()

        val postUrl = "${baseUrl.trimEnd('/')}/profiles/${profileId.trim()}/rewrites"
        val postReq = Request.Builder()
            .url(postUrl)
            .header("X-Api-Key", cleanKey)
            .header("Accept", "application/json")
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        try {
            httpClient.newCall(postReq).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext mapHttpError(response.code, body)
                }
                val parsed = runCatching { json.parseToJsonElement(body).jsonObject["data"]?.jsonObject }.getOrNull()
                if (parsed != null) {
                    val id = parsed["id"]?.jsonPrimitive?.content ?: ""
                    val name = parsed["name"]?.jsonPrimitive?.content ?: normalizedHost
                    val content = parsed["content"]?.jsonPrimitive?.content ?: targetLanIpv4.trim()
                    if (id.isNotBlank()) {
                        return@withContext NextDnsOperationResult.Success(
                            NextDnsRewriteEntry(id = id, name = name, content = content)
                        )
                    }
                }
            }
            // Re-read list to confirm exact server state when POST returns 204/empty body
            when (val verify = listRewrites(profileId, cleanKey)) {
                is NextDnsOperationResult.Success -> {
                    val created = verify.value.firstOrNull {
                        it.name.equals(normalizedHost, ignoreCase = true) && it.content == targetLanIpv4.trim()
                    }
                    if (created != null) {
                        NextDnsOperationResult.Success(created)
                    } else {
                        NextDnsOperationResult.Failure(
                            null,
                            "verification_failed",
                            "Rewrite POST succeeded, but record was not found on verification read.",
                        )
                    }
                }
                is NextDnsOperationResult.Failure -> verify
            }
        } catch (e: IOException) {
            NextDnsOperationResult.Failure(null, "network_io_error", "Network error creating rewrite: ${e.message}")
        }
    }

    /**
     * Creates or replaces an A-record rewrite. Kept as the historical name of [upsertRewrite].
     */
    suspend fun upsertLabRewrite(
        profileId: String,
        apiKey: String,
        hostname: String,
        targetLanIpv4: String,
    ): NextDnsOperationResult<NextDnsRewriteEntry> =
        upsertRewrite(profileId, apiKey, hostname, targetLanIpv4)

    suspend fun deleteRewrite(
        profileId: String,
        apiKey: String,
        rewriteId: String,
    ): NextDnsOperationResult<Unit> = withContext(Dispatchers.IO) {
        validateProfileId(profileId)?.let { err ->
            return@withContext NextDnsOperationResult.Failure(null, "invalid_profile_id", err)
        }
        val cleanId = rewriteId.trim()
        if (cleanId.isEmpty()) {
            return@withContext NextDnsOperationResult.Failure(null, "invalid_rewrite_id", "Rewrite ID is empty.")
        }
        val url = "${baseUrl.trimEnd('/')}/profiles/${profileId.trim()}/rewrites/$cleanId"
        val req = Request.Builder()
            .url(url)
            .header("X-Api-Key", apiKey.trim())
            .delete()
            .build()

        try {
            httpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful && response.code != 404) {
                    return@withContext mapHttpError(response.code, response.body?.string().orEmpty())
                }
                NextDnsOperationResult.Success(Unit)
            }
        } catch (e: IOException) {
            NextDnsOperationResult.Failure(null, "network_io_error", "Network error deleting rewrite: ${e.message}")
        }
    }

    /**
     * Triggers the optional NextDNS Linked IP update URL (`https://link-ip.nextdns.io/...`)
     * without logging the secret URL path.
     */
    suspend fun refreshLinkedIp(linkedIpUpdateUrl: String): NextDnsOperationResult<String> =
        withContext(Dispatchers.IO) {
            val clean = linkedIpUpdateUrl.trim()
            val parsedUrl = clean.toHttpUrlOrNull()
                ?: return@withContext NextDnsOperationResult.Failure(
                    null,
                    "invalid_linked_ip_url",
                    "Linked IP URL must be a valid HTTPS URL (from NextDNS Setup -> Linked IP).",
                )
            if (parsedUrl.scheme != "https") {
                return@withContext NextDnsOperationResult.Failure(
                    null,
                    "insecure_url",
                    "Linked IP URL must use HTTPS.",
                )
            }
            val req = Request.Builder().url(parsedUrl).get().build()
            try {
                httpClient.newCall(req).execute().use { response ->
                    val body = response.body?.string()?.trim().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext NextDnsOperationResult.Failure(
                            response.code,
                            "linked_ip_failed",
                            "Linked IP update returned HTTP ${response.code}.",
                        )
                    }
                    NextDnsOperationResult.Success(body.ifEmpty { "Linked IP updated." })
                }
            } catch (e: IOException) {
                NextDnsOperationResult.Failure(
                    null,
                    "network_io_error",
                    "Failed to contact Linked IP endpoint: ${e.message}",
                )
            }
        }

    private fun extractSetupIpv4List(dataObj: JsonObject): List<String> {
        val setup = dataObj["setup"]?.jsonObject ?: return emptyList()
        val ipv4Arr = setup["ipv4"]?.jsonArray ?: return emptyList()
        return ipv4Arr.mapNotNull { it.jsonPrimitive.content.takeIf(String::isNotBlank) }
    }

    private fun mapHttpError(code: Int, rawBody: String): NextDnsOperationResult.Failure {
        val apiCode = runCatching {
            val obj = json.parseToJsonElement(rawBody).jsonObject
            val errObj = obj["errors"]?.jsonArray?.firstOrNull()?.jsonObject
            errObj?.get("code")?.jsonPrimitive?.content
        }.getOrNull() ?: "http_$code"

        val msg = when (code) {
            401, 403 -> "Authentication rejected by NextDNS (HTTP $code). Verify your API Key and Profile ID."
            404 -> "NextDNS Profile or Rewrite not found (HTTP 404). Double-check the 6-character Profile ID."
            422, 400 -> "NextDNS rejected parameters ($apiCode). Check the domain name and target IPv4."
            429 -> "NextDNS rate limit reached (HTTP 429). Wait 30 seconds and retry."
            else -> "NextDNS API error HTTP $code ($apiCode)."
        }
        return NextDnsOperationResult.Failure(code, apiCode, msg)
    }
}
