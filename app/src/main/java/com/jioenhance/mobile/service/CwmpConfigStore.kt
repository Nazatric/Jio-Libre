package com.jioenhance.mobile.service

import android.content.Intent
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Transportable representation of the CWMP server configuration.
 *
 * The TLS key material travels as PEM text inside the intent extra so that it can be handed to
 * the foreground service without ever being written to shared storage or logged.
 */
object CwmpConfigStore {

    const val EXTRA_PAYLOAD = "com.jioenhance.mobile.extra.CWMP_CONFIG"

    /** The ports the upstream project listens on for the TR-069 endpoint. */
    val DEFAULT_TLS_PORTS = listOf(8443, 9443)

    /** The TCP port the box opens for wireless ADB once the provisioning exchange has run. */
    const val DEFAULT_ADB_PROBE_PORT = 5555

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    data class SerializedConfig(
        val tlsPorts: List<Int> = DEFAULT_TLS_PORTS,
        val bindAddress: String = "0.0.0.0",
        val labHostname: String = "acs-lab.home.arpa",
        val privateKeyPem: String? = null,
        val certificateChainPem: String? = null,
        val allowedDeviceIds: List<String> = emptyList(),
        val labParameterName: String? = null,
        val labParameterValue: String? = null,
        val plainHttpPort: Int? = null,
    )

    fun toConfig(payload: SerializedConfig): CwmpServerConfig {
        val identity = if (!payload.privateKeyPem.isNullOrBlank() && !payload.certificateChainPem.isNullOrBlank()) {
            runCatching {
                PemKeyStoreLoader.load(payload.privateKeyPem, payload.certificateChainPem)
            }.getOrNull()
        } else {
            null
        }
        return CwmpServerConfig(
            tlsPorts = payload.tlsPorts.ifEmpty { DEFAULT_TLS_PORTS },
            bindAddress = payload.bindAddress,
            labHostname = payload.labHostname,
            identity = identity,
            allowedDeviceIds = payload.allowedDeviceIds.toSet(),
            labDebugParameter = if (payload.labParameterName.isNullOrBlank()) {
                null
            } else {
                LabDebugParameter(payload.labParameterName, payload.labParameterValue.orEmpty())
            },
            plainHttpPort = payload.plainHttpPort,
            adbProbePort = DEFAULT_ADB_PROBE_PORT,
        )
    }

    fun encode(payload: SerializedConfig): String = json.encodeToString(SerializedConfig.serializer(), payload)

    fun decode(text: String): SerializedConfig? {
        return runCatching { json.decodeFromString(SerializedConfig.serializer(), text) }.getOrNull()
    }

    fun fromIntent(intent: Intent): CwmpServerConfig? {
        val raw = intent.getStringExtra(EXTRA_PAYLOAD) ?: return null
        val payload = decode(raw) ?: return null
        return toConfig(payload)
    }
}
