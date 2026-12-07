package com.jioenhance.mobile.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class NextDnsApiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    data class RewriteOutcome(val deleted: Int, val created: NextDnsRewrite)
    data class Profile(val id: String, val name: String)

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    fun validate(profileId: String, apiKey: String): Profile {
        val profile = sanitizeProfile(profileId)
        val key = requireKey(apiKey)
        val body = get("https://api.nextdns.io/profiles/$profile", key)
        val name = NextDnsJson.parseProfileName(body) ?: profile
        return Profile(id = profile, name = name)
    }

    fun applyRewrite(
        profileId: String,
        apiKey: String,
        host: String,
        targetIp: String
    ): RewriteOutcome {
        val profile = sanitizeProfile(profileId)
        val key = requireKey(apiKey)
        if (host.isBlank() || targetIp.isBlank()) throw IOException("Host and target IP are required")

        val base = "https://api.nextdns.io/profiles/$profile/rewrites"
        val existing = NextDnsJson.parseRewriteList(get(base, key))
        val conflicts = existing.filter { it.name.equals(host, ignoreCase = true) }

        var deleted = 0
        for (rewrite in conflicts) {
            delete("$base/${rewrite.id}", key)
            deleted++
        }

        val createdBody = post(base, key, NextDnsJson.rewriteBody(host, targetIp))
        val createdId = NextDnsJson.parseCreatedId(createdBody)
            ?: throw IOException("NextDNS did not return a rewrite id: ${createdBody.take(240)}")
        return RewriteOutcome(
            deleted = deleted,
            created = NextDnsRewrite(id = createdId, name = host, content = targetIp)
        )
    }

    /** Returns the first rewrite for [host], or null when the profile has none. */
    fun findRewrite(profileId: String, apiKey: String, host: String): NextDnsRewrite? {
        val profile = sanitizeProfile(profileId)
        val key = requireKey(apiKey)
        val base = "https://api.nextdns.io/profiles/$profile/rewrites"
        return NextDnsJson.parseRewriteList(get(base, key))
            .firstOrNull { it.name.equals(host, ignoreCase = true) }
    }

    /** Removes every rewrite for [host] and returns how many were deleted. */
    fun removeRewrite(profileId: String, apiKey: String, host: String): Int {
        val profile = sanitizeProfile(profileId)
        val key = requireKey(apiKey)
        val base = "https://api.nextdns.io/profiles/$profile/rewrites"
        val existing = NextDnsJson.parseRewriteList(get(base, key))
        var deleted = 0
        for (rewrite in existing.filter { it.name.equals(host, ignoreCase = true) }) {
            delete("$base/${rewrite.id}", key)
            deleted++
        }
        return deleted
    }

    /** Calls the per-profile Linked IP URL the user copies from my.nextdns.io. */
    fun linkIp(linkUrl: String): String {
        val url = linkUrl.trim().toHttpUrl()
        if (!url.host.equals("link-ip.nextdns.io", ignoreCase = true)) {
            throw IOException("Linked-IP URL must start with https://link-ip.nextdns.io/")
        }
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("NextDNS link-ip ${response.code}: ${body.take(240)}")
            }
            return body.ifBlank { "Linked IP accepted (${response.code})" }
        }
    }

    private fun get(url: String, key: String): String {
        val request = Request.Builder()
            .url(url)
            .header("X-Api-Key", key)
            .get()
            .build()
        return execute(request)
    }

    private fun post(url: String, key: String, body: String): String {
        val request = Request.Builder()
            .url(url)
            .header("X-Api-Key", key)
            .post(body.toRequestBody(jsonMedia))
            .build()
        return execute(request)
    }

    private fun delete(url: String, key: String) {
        val request = Request.Builder()
            .url(url)
            .header("X-Api-Key", key)
            .delete()
            .build()
        execute(request)
    }

    private fun execute(request: Request): String {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("NextDNS ${response.code}: ${body.take(300)}")
            }
            return body
        }
    }

    private fun sanitizeProfile(profileId: String): String {
        val value = profileId.trim()
        if (!value.matches(Regex("[A-Za-z0-9_-]{3,64}"))) {
            throw IOException("Profile ID may only contain letters, digits, dash and underscore")
        }
        return value
    }

    private fun requireKey(apiKey: String): String {
        val key = apiKey.trim()
        if (key.length < 8) throw IOException("NextDNS API key is missing or too short")
        return key
    }
}
