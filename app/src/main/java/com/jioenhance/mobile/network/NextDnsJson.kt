package com.jioenhance.mobile.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

data class NextDnsRewrite(
    val id: String,
    val name: String,
    val content: String
)

/** Pure JSON helpers so they can be unit tested without Android or OkHttp. */
object NextDnsJson {
    private val json = Json { ignoreUnknownKeys = true }

    fun rewriteBody(name: String, content: String): String = buildJsonObject {
        put("name", name)
        put("content", content)
    }.toString()

    fun parseRewriteList(text: String): List<NextDnsRewrite> {
        val data = dataOf(text) as? JsonArray ?: return emptyList()
        return data.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val content = (obj["content"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            NextDnsRewrite(id = id, name = name, content = content)
        }
    }

    fun parseCreatedId(text: String): String? =
        ((dataOf(text) as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull

    fun parseProfileName(text: String): String? =
        ((dataOf(text) as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull

    private fun dataOf(text: String): Any? {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull()
        return (root as? JsonObject)?.get("data")
    }
}
