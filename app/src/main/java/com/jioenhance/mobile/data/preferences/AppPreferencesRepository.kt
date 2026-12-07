package com.jioenhance.mobile.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.jioenhance.mobile.data.models.StbModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "jioenhance_prefs")

data class UserPreferencesSnapshot(
    val selectedModel: StbModel = StbModel.JMSD200A,
    val lastStbIp: String = "",
    val lastStbPort: Int = 5555,
    val nextDnsProfileId: String = "",
    val nextDnsLinkedIpUrl: String = "",
    val customLabHostname: String = "acs-lab.home.arpa",
    val upstreamAssetBaseUrl: String = "https://raw.githubusercontent.com/Adityaraj3136/stb-enhance/main",
    val optInDisableAccessibilityLag: Boolean = true,
    val autoReconnectAdb: Boolean = true,
    /** `true` once the upgrade has been run at least once on this phone. */
    val setupCompleted: Boolean = false,
)

/**
 * Stores non-sensitive settings in Jetpack DataStore and sensitive credentials (NextDNS API key)
 * inside Android Keystore-backed EncryptedSharedPreferences. Never logs or exposes raw secrets.
 */
class AppPreferencesRepository(private val context: Context) {

    private object Keys {
        val SELECTED_MODEL = stringPreferencesKey("selected_model")
        val LAST_STB_IP = stringPreferencesKey("last_stb_ip")
        val LAST_STB_PORT = intPreferencesKey("last_stb_port")
        val NEXTDNS_PROFILE_ID = stringPreferencesKey("nextdns_profile_id")
        val NEXTDNS_LINKED_IP_URL = stringPreferencesKey("nextdns_linked_ip_url")
        val CUSTOM_LAB_HOSTNAME = stringPreferencesKey("custom_lab_hostname")
        val UPSTREAM_ASSET_BASE_URL = stringPreferencesKey("upstream_asset_base_url")
        val OPT_IN_DISABLE_ACCESSIBILITY = booleanPreferencesKey("opt_in_disable_accessibility")
        val AUTO_RECONNECT_ADB = booleanPreferencesKey("auto_reconnect_adb")
        val SETUP_COMPLETED = booleanPreferencesKey("setup_completed")
    }

    private val encryptedPrefs: SharedPreferences? by lazy {
        runCatching {
            val masterKey = MasterKey.Builder(context.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context.applicationContext,
                "jioenhance_secure_secrets",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrNull()
    }

    val preferencesFlow: Flow<UserPreferencesSnapshot> = context.dataStore.data.map { prefs ->
        val modelName = prefs[Keys.SELECTED_MODEL]
        val model = StbModel.entries.firstOrNull { it.name == modelName } ?: StbModel.JMSD200A
        UserPreferencesSnapshot(
            selectedModel = model,
            lastStbIp = prefs[Keys.LAST_STB_IP] ?: "",
            lastStbPort = prefs[Keys.LAST_STB_PORT] ?: 5555,
            nextDnsProfileId = prefs[Keys.NEXTDNS_PROFILE_ID] ?: "",
            nextDnsLinkedIpUrl = prefs[Keys.NEXTDNS_LINKED_IP_URL] ?: "",
            customLabHostname = prefs[Keys.CUSTOM_LAB_HOSTNAME] ?: "acs-lab.home.arpa",
            upstreamAssetBaseUrl = prefs[Keys.UPSTREAM_ASSET_BASE_URL]
                ?: "https://raw.githubusercontent.com/Adityaraj3136/stb-enhance/main",
            optInDisableAccessibilityLag = prefs[Keys.OPT_IN_DISABLE_ACCESSIBILITY] ?: true,
            autoReconnectAdb = prefs[Keys.AUTO_RECONNECT_ADB] ?: true,
            setupCompleted = prefs[Keys.SETUP_COMPLETED] ?: false,
        )
    }

    suspend fun setSelectedModel(model: StbModel) {
        context.dataStore.edit { it[Keys.SELECTED_MODEL] = model.name }
    }

    suspend fun setLastConnectionTarget(ip: String, port: Int) {
        context.dataStore.edit {
            it[Keys.LAST_STB_IP] = ip.trim()
            it[Keys.LAST_STB_PORT] = port.coerceIn(1, 65535)
        }
    }

    suspend fun setNextDnsConfig(profileId: String, linkedIpUrl: String, customLabHostname: String) {
        context.dataStore.edit {
            it[Keys.NEXTDNS_PROFILE_ID] = profileId.trim()
            it[Keys.NEXTDNS_LINKED_IP_URL] = linkedIpUrl.trim()
            if (customLabHostname.isNotBlank()) {
                it[Keys.CUSTOM_LAB_HOSTNAME] = customLabHostname.trim().lowercase()
            }
        }
    }

    suspend fun setUpstreamAssetBaseUrl(baseUrl: String) {
        val cleaned = baseUrl.trim().trimEnd('/')
        if (cleaned.startsWith("https://")) {
            context.dataStore.edit { it[Keys.UPSTREAM_ASSET_BASE_URL] = cleaned }
        }
    }

    /** Records that the guided upgrade finished, so the home screen can greet returning users. */
    suspend fun setSetupCompleted(completed: Boolean) {
        context.dataStore.edit { it[Keys.SETUP_COMPLETED] = completed }
    }

    suspend fun setOptInDisableAccessibility(enabled: Boolean) {
        context.dataStore.edit { it[Keys.OPT_IN_DISABLE_ACCESSIBILITY] = enabled }
    }

    fun saveNextDnsApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        encryptedPrefs?.edit()?.apply {
            if (trimmed.isEmpty()) remove(SECRET_NEXTDNS_API_KEY)
            else putString(SECRET_NEXTDNS_API_KEY, trimmed)
            apply()
        }
    }

    fun readNextDnsApiKey(): String {
        return encryptedPrefs?.getString(SECRET_NEXTDNS_API_KEY, "") ?: ""
    }

    fun hasSavedNextDnsApiKey(): Boolean = readNextDnsApiKey().isNotBlank()

    companion object {
        private const val SECRET_NEXTDNS_API_KEY = "nextdns_api_key"
    }
}
