package com.jioenhance.mobile.data

import android.content.Context
import android.util.Log
import com.jioenhance.mobile.adb.AdbConnectionManager
import com.jioenhance.mobile.adb.StbDeviceInspector
import com.jioenhance.mobile.data.database.JioEnhanceDatabase
import com.jioenhance.mobile.data.database.StbBackupEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * A single `settings` value captured before the setup runner changes anything.
 */
@Serializable
data class SettingSnapshot(
    val namespace: String,
    val key: String,
    val value: String,
)

/**
 * A package's enable state captured before the setup runner changes anything.
 */
@Serializable
data class PackageSnapshot(
    val packageName: String,
    val installed: Boolean,
    val disabled: Boolean,
    val system: Boolean,
)

/**
 * The complete pre-Phase-0 safety snapshot of a Jio STB.
 */
@Serializable
data class StbBackupSnapshot(
    val createdAtEpochMs: Long,
    val label: String,
    val deviceSerial: String,
    val deviceModel: String,
    val firmwareVersion: String,
    val sdkInt: Int,
    val presetName: String,
    val packages: List<PackageSnapshot>,
    val settings: List<SettingSnapshot>,
    val homeActivity: String?,
    val accessibilityEnabled: Boolean,
    val accessibilityServices: List<String>,
    val notificationListeners: String?,
    val privateDnsMode: String?,
    val privateDnsSpecifier: String?,
    val notes: List<String> = emptyList(),
)

@Serializable
data class RestoreAction(
    val category: String,
    val target: String,
    val command: String,
    val succeeded: Boolean,
    val detail: String,
)

@Serializable
data class RestoreReport(
    val restoredAtEpochMs: Long,
    val actions: List<RestoreAction>,
) {
    val successCount: Int get() = actions.count { it.succeeded }
    val failureCount: Int get() = actions.count { !it.succeeded }
}

/**
 * Creates, stores, exports and restores the pre-Phase-0 safety snapshot of a Jio STB.
 *
 * The snapshot is written to the local Room database and can additionally be exported as JSON so
 * the user keeps an offline copy before running the 1-Click setup runner.
 */
class PackageBackupRepository(
    context: Context,
    private val adb: AdbConnectionManager,
    private val inspector: StbDeviceInspector = StbDeviceInspector(adb),
) {
    private val appContext = context.applicationContext
    private val database = JioEnhanceDatabase.getInstance(appContext)
    private val json = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = true }

    companion object {
        private const val TAG = "PackageBackup"

        /**
         * The settings that the setup runner may modify. They are captured before Phase 0 so the
         * original values can be restored byte for byte.
         */
        val TRACKED_SETTINGS: List<Pair<String, String>> = listOf(
            "global" to "ota_disable_automatic_update",
            "global" to "development_settings_enabled",
            "global" to "adb_allowed_connection_time",
            "global" to "window_animation_scale",
            "global" to "transition_animation_scale",
            "global" to "animator_duration_scale",
            "global" to "auto_time",
            "global" to "ntp_server",
            "global" to "ntp_server_list",
            "global" to "hdmi_control_enabled",
            "global" to "hdmi_control_one_touch_play_enabled",
            "global" to "device_name",
            "global" to "google_cast_status",
            "global" to "private_dns_mode",
            "global" to "private_dns_specifier",
            "global" to "wifi_scan_always_enabled",
            "global" to "wifi_scan_throttle_enabled",
            "global" to "wifi_wakeup_enabled",
            "global" to "wifi_sleep_policy",
            "global" to "network_avoid_bad_wifi",
            "global" to "stay_on_while_plugged_in",
            "global" to "stb_dream_service",
            "global" to "stb_dream_service_timeout",
            "secure" to "jio_software_update_download",
            "secure" to "accessibility_enabled",
            "secure" to "enabled_accessibility_services",
            "secure" to "screensaver_enabled",
            "secure" to "screensaver_activate_on_dock",
            "secure" to "screensaver_activate_on_sleep",
            "secure" to "jio_dream_service",
            "secure" to "sleep_timeout",
            "secure" to "lockscreen.disabled",
            "secure" to "install_non_market_apps",
            "secure" to "unknown_sources_default_reversed",
            "secure" to "enabled_notification_listeners",
            "secure" to "voice_recognition_service",
            "system" to "screen_off_timeout",
            "system" to "sound_effects_enabled",
        )
    }

    fun observeBackups(): Flow<List<StbBackupEntity>> = database.backupDao().observeAllBackups()

    suspend fun listBackups(): List<StbBackupEntity> = database.backupDao().listAllBackups()

    suspend fun getBackup(id: Long): StbBackupEntity? = database.backupDao().getBackupById(id)

    suspend fun deleteBackup(id: Long) = database.backupDao().deleteBackupById(id)

    /** Captures the current state of the connected STB. */
    suspend fun captureSnapshot(label: String, presetName: String): Result<StbBackupSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                val device = inspector.collect()
                val packages = inspector.listPackages()
                val settings = mutableListOf<SettingSnapshot>()
                for ((namespace, key) in TRACKED_SETTINGS) {
                    val value = adb.shell("settings get $namespace $key").getOrNull()?.output?.trim()
                    if (!value.isNullOrBlank() && !value.equals("null", ignoreCase = true)) {
                        settings += SettingSnapshot(namespace, key, value.removeSurrounding("\""))
                    }
                }

                val accessibilityEnabled = settings
                    .firstOrNull { it.namespace == "secure" && it.key == "accessibility_enabled" }
                    ?.value == "1"

                StbBackupSnapshot(
                    createdAtEpochMs = System.currentTimeMillis(),
                    label = label,
                    deviceSerial = device.serial,
                    deviceModel = device.model,
                    firmwareVersion = device.firmwareDisplayId,
                    sdkInt = device.sdkInt,
                    presetName = presetName,
                    packages = packages.map {
                        PackageSnapshot(
                            packageName = it.packageName,
                            installed = true,
                            disabled = it.isDisabled,
                            system = it.isSystem,
                        )
                    },
                    settings = settings,
                    homeActivity = inspector.currentHomeComponent(),
                    accessibilityEnabled = accessibilityEnabled,
                    accessibilityServices = inspector.enabledAccessibilityServices(),
                    notificationListeners = settings
                        .firstOrNull { it.key == "enabled_notification_listeners" }?.value,
                    privateDnsMode = settings
                        .firstOrNull { it.key == "private_dns_mode" }?.value,
                    privateDnsSpecifier = settings
                        .firstOrNull { it.key == "private_dns_specifier" }?.value,
                    notes = listOf(
                        "Packages that are absent from this list were not installed when the snapshot " +
                            "was taken and are left untouched by a restore.",
                        "Protected packages (TR-069 client, SSO, security server, recovery service) " +
                            "are never modified by the runner, so they never appear as restored.",
                    ),
                )
            }
        }

    /** Persists a snapshot in the local database. */
    suspend fun saveSnapshot(snapshot: StbBackupSnapshot): Long {
        return database.backupDao().insertBackup(
            StbBackupEntity(
                createdAtEpochMs = snapshot.createdAtEpochMs,
                label = snapshot.label,
                deviceSerial = snapshot.deviceSerial,
                deviceModel = snapshot.deviceModel,
                firmwareVersion = snapshot.firmwareVersion,
                sdkInt = snapshot.sdkInt,
                presetName = snapshot.presetName,
                snapshotJson = json.encodeToString(StbBackupSnapshot.serializer(), snapshot),
            )
        )
    }

    fun exportSnapshotJson(snapshot: StbBackupSnapshot): String =
        json.encodeToString(StbBackupSnapshot.serializer(), snapshot)

    fun parseSnapshotJson(text: String): StbBackupSnapshot? {
        return runCatching { json.decodeFromString(StbBackupSnapshot.serializer(), text) }.getOrNull()
    }

    /**
     * Restores the STB to the captured state.
     *
     * - packages that were removed with `pm uninstall -k --user 0` are re-installed with
     *   `cmd package install-existing --user 0`;
     * - packages that were disabled are re-enabled with `pm enable --user 0`;
     * - every tracked setting is written back with `settings put`;
     * - the HOME activity, the accessibility service list and the notification listeners are
     *   restored.
     */
    suspend fun restoreSnapshot(snapshot: StbBackupSnapshot): RestoreReport = withContext(Dispatchers.IO) {
        val actions = mutableListOf<RestoreAction>()

        val currentPackages = inspector.listPackages().associateBy { it.packageName }

        for (pkg in snapshot.packages) {
            val current = currentPackages[pkg.packageName]
            if (current == null) {
                val output = adb.shell("cmd package install-existing --user 0 ${pkg.packageName}")
                val ok = output.isSuccess
                actions += RestoreAction(
                    category = "package",
                    target = pkg.packageName,
                    command = "cmd package install-existing --user 0 ${pkg.packageName}",
                    succeeded = ok,
                    detail = if (ok) {
                        "Re-installed for the current user."
                    } else {
                        "Could not re-install: ${output.exceptionOrNull()?.message ?: "unknown error"}"
                    },
                )
            } else if (!pkg.disabled && current.isDisabled) {
                val output = adb.shell("pm enable --user 0 ${pkg.packageName}")
                val ok = output.isSuccess
                actions += RestoreAction(
                    category = "package",
                    target = pkg.packageName,
                    command = "pm enable --user 0 ${pkg.packageName}",
                    succeeded = ok,
                    detail = if (ok) {
                        "Re-enabled (it was disabled after the snapshot)."
                    } else {
                        "Could not re-enable: ${output.exceptionOrNull()?.message ?: "unknown error"}"
                    },
                )
            }
        }

        for (setting in snapshot.settings) {
            val command = "settings put ${setting.namespace} ${setting.key} ${setting.value}"
            val output = adb.shell(command)
            val ok = output.isSuccess
            actions += RestoreAction(
                category = "setting",
                target = "${setting.namespace}/${setting.key}",
                command = command,
                succeeded = ok,
                detail = if (ok) "Restored to '${setting.value}'." else "Failed to restore.",
            )
        }

        if (!snapshot.homeActivity.isNullOrBlank()) {
            val command = "cmd package set-home-activity ${snapshot.homeActivity}"
            val output = adb.shell(command)
            actions += RestoreAction(
                category = "home",
                target = snapshot.homeActivity,
                command = command,
                succeeded = output.isSuccess,
                detail = if (output.isSuccess) {
                    "HOME activity restored."
                } else {
                    "Could not restore the HOME activity."
                },
            )
        }

        val services = snapshot.accessibilityServices.joinToString(":")
        if (services.isNotEmpty()) {
            val command = "settings put secure enabled_accessibility_services \"$services\""
            val output = adb.shell(command)
            actions += RestoreAction(
                category = "accessibility",
                target = "enabled_accessibility_services",
                command = command,
                succeeded = output.isSuccess,
                detail = if (output.isSuccess) {
                    "Accessibility services restored."
                } else {
                    "Could not restore the accessibility service list."
                },
            )
        }

        if (!snapshot.notificationListeners.isNullOrBlank()) {
            val command = "settings put secure enabled_notification_listeners \"${snapshot.notificationListeners}\""
            val output = adb.shell(command)
            actions += RestoreAction(
                category = "notification",
                target = "enabled_notification_listeners",
                command = command,
                succeeded = output.isSuccess,
                detail = if (output.isSuccess) {
                    "Notification listeners restored."
                } else {
                    "Could not restore the notification listener list."
                },
            )
        }

        Log.i(TAG, "Restore finished: ${actions.count { it.succeeded }} succeeded, ${actions.count { !it.succeeded }} failed.")

        RestoreReport(restoredAtEpochMs = System.currentTimeMillis(), actions = actions)
    }

    /**
     * Exports a snapshot as a JSON document that also contains a human-readable summary, ready to
     * be shared with the user (for example written to a file they pick with SAF).
     */
    fun buildExportDocument(snapshot: StbBackupSnapshot): String {
        val root = buildJsonObject {
            put("schema", "jioenhance.stb-backup")
            put("schemaVersion", 1)
            put("createdAtEpochMs", snapshot.createdAtEpochMs)
            put("label", snapshot.label)
            put("deviceSerial", snapshot.deviceSerial)
            put("deviceModel", snapshot.deviceModel)
            put("firmwareVersion", snapshot.firmwareVersion)
            put("sdkInt", snapshot.sdkInt)
            put("presetName", snapshot.presetName)
            put("homeActivity", snapshot.homeActivity ?: "")
            put("accessibilityEnabled", snapshot.accessibilityEnabled)
            put("privateDnsMode", snapshot.privateDnsMode ?: "")
            put("privateDnsSpecifier", snapshot.privateDnsSpecifier ?: "")
            put(
                "packages",
                JsonArray(
                    snapshot.packages.map {
                        buildJsonObject {
                            put("packageName", it.packageName)
                            put("installed", it.installed)
                            put("disabled", it.disabled)
                            put("system", it.system)
                        }
                    },
                ),
            )
            put(
                "settings",
                JsonArray(
                    snapshot.settings.map {
                        buildJsonObject {
                            put("namespace", it.namespace)
                            put("key", it.key)
                            put("value", it.value)
                        }
                    },
                ),
            )
            put("notes", JsonArray(snapshot.notes.map { JsonPrimitive(it) }))
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }
}
