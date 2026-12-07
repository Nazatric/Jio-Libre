package com.jioenhance.mobile.data

import android.content.Context
import com.jioenhance.mobile.StbConstants

class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("jioenhance", Context.MODE_PRIVATE)

    var nextDnsProfile: String
        get() = prefs.getString("nextdns_profile", "") ?: ""
        set(value) = prefs.edit().putString("nextdns_profile", value).apply()

    var nextDnsApiKey: String
        get() = prefs.getString("nextdns_key", "") ?: ""
        set(value) = prefs.edit().putString("nextdns_key", value).apply()

    var linkIpUrl: String
        get() = prefs.getString("link_ip_url", "") ?: ""
        set(value) = prefs.edit().putString("link_ip_url", value).apply()

    var modelName: String
        get() = prefs.getString("model", StbModel.default.name) ?: StbModel.default.name
        set(value) = prefs.edit().putString("model", value).apply()

    var stbIp: String
        get() = prefs.getString("stb_ip", "") ?: ""
        set(value) = prefs.edit().putString("stb_ip", value).apply()

    var presetName: String
        get() = prefs.getString("preset", RunPreset.FULL.name) ?: RunPreset.FULL.name
        set(value) = prefs.edit().putString("preset", value).apply()

    var selectedApps: Set<String>
        get() = prefs.getStringSet("selected_apps", null)
            ?: (StbCatalog.requiredKeys + StbCatalog.apks.filter { it.defaultSelected }.map { it.key }.toSet())
        set(value) = prefs.edit().putStringSet("selected_apps", value).apply()

    var preserveTr069: Boolean
        get() = prefs.getBoolean(
            "preserve_tr069",
            StbModel.fromName(modelName).preserveTr069ByDefault
        )
        set(value) = prefs.edit().putBoolean("preserve_tr069", value).apply()

    var installMonet: Boolean
        get() = prefs.getBoolean("install_monet", true)
        set(value) = prefs.edit().putBoolean("install_monet", value).apply()

    var zeroAccessibility: Boolean
        get() = prefs.getBoolean("zero_accessibility", true)
        set(value) = prefs.edit().putBoolean("zero_accessibility", value).apply()

    var installVoice: Boolean
        get() = prefs.getBoolean("install_voice", true)
        set(value) = prefs.edit().putBoolean("install_voice", value).apply()

    var installRemote: Boolean
        get() = prefs.getBoolean("install_remote", true)
        set(value) = prefs.edit().putBoolean("install_remote", value).apply()

    var installCast: Boolean
        get() = prefs.getBoolean("install_cast", true)
        set(value) = prefs.edit().putBoolean("install_cast", value).apply()

    var adGuardDns: Boolean
        get() = prefs.getBoolean("adguard_dns", false)
        set(value) = prefs.edit().putBoolean("adguard_dns", value).apply()

    var installEssentialApps: Boolean
        get() = prefs.getBoolean("install_essential_apps", true)
        set(value) = prefs.edit().putBoolean("install_essential_apps", value).apply()

    var uiSpeed: Boolean
        get() = prefs.getBoolean("ui_speed", true)
        set(value) = prefs.edit().putBoolean("ui_speed", value).apply()

    var networkTweaks: Boolean
        get() = prefs.getBoolean("network_tweaks", true)
        set(value) = prefs.edit().putBoolean("network_tweaks", value).apply()

    var lastScreenshotPath: String
        get() = prefs.getString("last_screenshot", "") ?: ""
        set(value) = prefs.edit().putString("last_screenshot", value).apply()

    var lastBackupPath: String
        get() = prefs.getString("last_backup", "") ?: ""
        set(value) = prefs.edit().putString("last_backup", value).apply()

    fun resetNetworkFields() {
        prefs.edit().remove("nextdns_profile").remove("nextdns_key").remove("link_ip_url").apply()
    }

    fun resetAll() {
        prefs.edit().clear().apply()
    }

    fun endpointHint(): String = "$STB_ADB_PORT"
}

private const val STB_ADB_PORT = StbConstants.ADB_PORT
