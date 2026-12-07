package com.jioenhance.mobile.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jioenhance.mobile.StbConstants
import com.jioenhance.mobile.adb.AdbConnectResult
import com.jioenhance.mobile.adb.AdbSession
import com.jioenhance.mobile.adb.KadbConnector
import com.jioenhance.mobile.data.AppPrefs
import com.jioenhance.mobile.data.AssetKind
import com.jioenhance.mobile.data.EnhancePlan
import com.jioenhance.mobile.data.RunPreset
import com.jioenhance.mobile.data.SetupBus
import com.jioenhance.mobile.data.StbApk
import com.jioenhance.mobile.data.StbAssetRepository
import com.jioenhance.mobile.data.StbCatalog
import com.jioenhance.mobile.data.StbEnhanceExecutor
import com.jioenhance.mobile.data.StbModel
import com.jioenhance.mobile.data.UnlockBus
import com.jioenhance.mobile.network.NetProbe
import com.jioenhance.mobile.network.NextDnsApiClient
import com.jioenhance.mobile.network.WifiIpResolver
import com.jioenhance.mobile.service.Tr069UnlockService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class AppUiState(
    val lanIp: String? = null,
    val lanInterface: String = "",
    val vpnActive: Boolean = false,
    val stbIp: String = "",
    val model: StbModel = StbModel.default,
    val preset: RunPreset = RunPreset.FULL,
    val selectedApps: Set<String> = emptySet(),
    val nextDnsProfile: String = "",
    val nextDnsKey: String = "",
    val linkIpUrl: String = "",
    val preserveTr069: Boolean = true,
    val adbConnected: Boolean = false,
    val adbModel: String = "",
    val busy: Boolean = false,
    val message: String? = null,
    val console: String = "",
    val screenshotPath: String? = null,
    val downloadPercents: Map<String, Int> = emptyMap(),
    val cachedApks: Set<String> = emptySet()
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = AppPrefs(application)
    private val assets = StbAssetRepository(application)
    private val nextDns = NextDnsApiClient()
    private val sessionMutex = Mutex()

    private val _state = MutableStateFlow(
        AppUiState(
            stbIp = prefs.stbIp,
            model = StbModel.fromName(prefs.modelName),
            preset = RunPreset.entries.firstOrNull { it.name == prefs.presetName } ?: RunPreset.FULL,
            selectedApps = prefs.selectedApps,
            nextDnsProfile = prefs.nextDnsProfile,
            nextDnsKey = prefs.nextDnsApiKey,
            linkIpUrl = prefs.linkIpUrl,
            preserveTr069 = prefs.preserveTr069,
            cachedApks = StbCatalog.apks.filter { assets.isApkReady(it) }.map { it.key }.toSet()
        )
    )
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    @Volatile
    private var session: AdbSession? = null

    private var setupJob: Job? = null

    init {
        refreshNetwork()
        viewModelScope.launch {
            UnlockBus.state.collect { unlock ->
                val learned = unlock.stbIp
                if (!learned.isNullOrBlank() && learned != _state.value.stbIp) {
                    prefs.stbIp = learned
                    _state.update { it.copy(stbIp = learned, adbConnected = false) }
                }
            }
        }
    }

    // ------------------------------------------------------------------ network

    fun refreshNetwork() {
        val address = WifiIpResolver.resolve(getApplication())
        _state.update {
            it.copy(
                lanIp = address?.ip,
                lanInterface = address?.iface.orEmpty(),
                vpnActive = address?.vpnActive == true
            )
        }
    }

    fun setStbIp(value: String) {
        prefs.stbIp = value.trim()
        _state.update { it.copy(stbIp = value.trim(), adbConnected = false) }
    }

    fun setModel(model: StbModel) {
        prefs.modelName = model.name
        _state.update { it.copy(model = model, preserveTr069 = prefs.preserveTr069) }
    }

    fun setPreset(preset: RunPreset) {
        prefs.presetName = preset.name
        _state.update { it.copy(preset = preset) }
    }

    fun toggleApp(key: String) {
        if (StbCatalog.requiredKeys.contains(key)) return
        val next = _state.value.selectedApps.toMutableSet()
        if (!next.add(key)) next.remove(key)
        prefs.selectedApps = next
        _state.update { it.copy(selectedApps = next) }
    }

    fun setPreserveTr069(value: Boolean) {
        prefs.preserveTr069 = value
        _state.update { it.copy(preserveTr069 = value) }
    }

    fun saveNextDns(profile: String, key: String, link: String) {
        prefs.nextDnsProfile = profile.trim()
        prefs.nextDnsApiKey = key.trim()
        prefs.linkIpUrl = link.trim()
        _state.update {
            it.copy(
                nextDnsProfile = profile.trim(),
                nextDnsKey = key.trim(),
                linkIpUrl = link.trim()
            )
        }
    }

    fun applyNextDns() {
        val current = _state.value
        val profile = current.nextDnsProfile.trim()
        val key = current.nextDnsKey.trim()
        val ip = current.lanIp
        if (ip == null) {
            _state.update { it.copy(message = "No Wi-Fi IPv4 address found") }
            return
        }
        if (profile.isEmpty() || key.isEmpty()) {
            _state.update { it.copy(message = "Enter the NextDNS profile ID and API key") }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = "Contacting NextDNS…") }
            try {
                val result = withContext(Dispatchers.IO) {
                    val profileInfo = nextDns.validate(profile, key)
                    val outcome = nextDns.applyRewrite(profile, key, "acs.oss.jio.com", ip)
                    profileInfo to outcome
                }
                _state.update {
                    it.copy(
                        busy = false,
                        message =
                            "acs.oss.jio.com -> $ip on profile " +
                                "${result.first.name.ifBlank { profile }} " +
                                "(replaced ${result.second.deleted})"
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(busy = false, message = error.message ?: "NextDNS failed")
                }
            }
        }
    }

    fun removeNextDnsRewrite() {
        val current = _state.value
        if (current.nextDnsProfile.isBlank() || current.nextDnsKey.isBlank()) {
            _state.update { it.copy(message = "Enter the NextDNS profile ID and API key") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = "Removing NextDNS rewrite…") }
            try {
                val deleted = withContext(Dispatchers.IO) {
                    nextDns.removeRewrite(current.nextDnsProfile, current.nextDnsKey, "acs.oss.jio.com")
                }
                _state.update {
                    it.copy(busy = false, message = "Removed $deleted rewrite(s) for acs.oss.jio.com")
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(busy = false, message = error.message ?: "NextDNS failed")
                }
            }
        }
    }

    fun linkNextDnsIp() {
        val link = _state.value.linkIpUrl.trim()
        if (link.isEmpty()) {
            _state.update { it.copy(message = "Paste the Linked IP URL from my.nextdns.io") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = "Linking public IP…") }
            try {
                val body = withContext(Dispatchers.IO) { nextDns.linkIp(link) }
                _state.update { it.copy(busy = false, message = body.take(160)) }
            } catch (error: Exception) {
                _state.update {
                    it.copy(busy = false, message = error.message ?: "Linked IP failed")
                }
            }
        }
    }

    // ------------------------------------------------------------------- unlock

    fun startUnlock() {
        val model = _state.value.model
        Tr069UnlockService.start(getApplication(), model)
    }

    fun stopUnlock() {
        Tr069UnlockService.stop(getApplication())
    }

    // ---------------------------------------------------------------------- ADB

    private fun keyFile(): File = File(getApplication<Application>().filesDir, "adb/adbkey.pem")

    private suspend fun ensureSession(forceReconnect: Boolean = false): AdbSession? {
        return sessionMutex.withLock {
            if (!forceReconnect) {
                session?.let { return it }
            } else {
                runCatching { session?.close() }
                session = null
            }

            val ip = _state.value.stbIp.trim()
            if (ip.isEmpty()) {
                _state.update { it.copy(message = "Enter the STB IP address first") }
                return null
            }

            _state.update {
                it.copy(busy = true, message = "Connecting to $ip:${StbConstants.ADB_PORT}…")
            }

            return when (val result = KadbConnector.connect(ip, StbConstants.ADB_PORT, keyFile()) { line ->
                appendConsole(line)
            }) {
                is AdbConnectResult.Connected -> {
                    session = result.session
                    _state.update {
                        it.copy(
                            adbConnected = true,
                            adbModel = result.model,
                            busy = false,
                            message = "Connected to ${result.model}"
                        )
                    }
                    result.session
                }

                is AdbConnectResult.Failed -> {
                    _state.update {
                        it.copy(adbConnected = false, busy = false, message = result.message)
                    }
                    null
                }
            }
        }
    }

    fun connectAdb() {
        viewModelScope.launch {
            ensureSession(forceReconnect = true)
        }
    }

    fun disconnectAdb() {
        viewModelScope.launch {
            runCatching { session?.close() }
            session = null
            _state.update { it.copy(adbConnected = false, adbModel = "") }
        }
    }

    fun testAdbPort() {
        val ip = _state.value.stbIp.trim()
        if (ip.isEmpty()) {
            _state.update { it.copy(message = "Enter the STB IP address first") }
            return
        }
        viewModelScope.launch {
            val open = withContext(Dispatchers.IO) { NetProbe.isTcpOpen(ip, StbConstants.ADB_PORT) }
            _state.update {
                it.copy(
                    message = if (open) {
                        "Port 5555 is open on $ip"
                    } else {
                        "Port 5555 is closed on $ip — run the unlock first"
                    }
                )
            }
        }
    }

    // -------------------------------------------------------------------- setup

    fun runSetup() {
        if (SetupBus.state.value.running) return
        val preset = _state.value.preset
        val selected = _state.value.selectedApps

        setupJob = viewModelScope.launch {
            val active = ensureSession() ?: return@launch
            val plan = EnhancePlan.build(preset, selected, _state.value.preserveTr069)
            SetupBus.begin(preset, plan)
            val executor = StbEnhanceExecutor(active, assets) { SetupBus.log(it) }
            val outcome = executor.run(
                plan,
                object : StbEnhanceExecutor.Hooks {
                    override fun onPhase(index: Int, phase: com.jioenhance.mobile.data.EnhancePhase) {
                        SetupBus.phase(index)
                    }

                    override fun onTask(task: com.jioenhance.mobile.data.EnhanceTask) {
                        SetupBus.task(task.label)
                    }

                    override fun onTaskFinished(
                        task: com.jioenhance.mobile.data.EnhanceTask,
                        success: Boolean,
                        detail: String
                    ) {
                        SetupBus.taskDone(!success, task.label)
                    }
                }
            )
            SetupBus.finish(
                if (outcome.success) null else "${outcome.failures.size} step(s) failed"
            )
            _state.update {
                it.copy(
                    message = if (outcome.success) "Setup finished" else "Setup finished with warnings",
                    cachedApks = refreshCached()
                )
            }
        }
    }

    fun cancelSetup() {
        setupJob?.cancel()
        SetupBus.log("[Setup] Cancelled by user")
        SetupBus.finish("Cancelled")
    }

    fun resetSetupLog() {
        if (!SetupBus.state.value.running) SetupBus.reset()
    }

    // --------------------------------------------------------------------- apps

    private fun refreshCached(): Set<String> =
        StbCatalog.apks.filter { assets.isApkReady(it) }.map { it.key }.toSet()

    fun prefetchApk(key: String) {
        val apk = StbCatalog.byKey[key] ?: return
        if (assets.isApkReady(apk)) {
            _state.update { it.copy(cachedApks = refreshCached()) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(downloadPercents = it.downloadPercents + (key to 0)) }
            try {
                withContext(Dispatchers.IO) {
                    assets.ensureApk(apk) { done, total ->
                        if (total > 0) {
                            val percent = ((done * 100) / total).toInt()
                            _state.update {
                                it.copy(downloadPercents = it.downloadPercents + (key to percent))
                            }
                        }
                    }
                }
                _state.update {
                    it.copy(
                        downloadPercents = it.downloadPercents - key,
                        cachedApks = refreshCached(),
                        message = "${apk.label} downloaded"
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        downloadPercents = it.downloadPercents - key,
                        message = error.message ?: "Download failed"
                    )
                }
            }
        }
    }

    fun installSingleApk(key: String) {
        val apk = StbCatalog.byKey[key] ?: return
        viewModelScope.launch {
            val active = ensureSession() ?: return@launch
            _state.update { it.copy(downloadPercents = it.downloadPercents + (key to 0)) }
            try {
                val file = withContext(Dispatchers.IO) {
                    assets.ensureApk(apk) { done, total ->
                        if (total > 0) {
                            val percent = ((done * 100) / total).toInt()
                            _state.update {
                                it.copy(downloadPercents = it.downloadPercents + (key to percent))
                            }
                        }
                    }
                }
                withContext(Dispatchers.IO) { active.install(file) }
                _state.update {
                    it.copy(
                        downloadPercents = it.downloadPercents - key,
                        cachedApks = refreshCached(),
                        message = "${apk.label} installed"
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        downloadPercents = it.downloadPercents - key,
                        message = "Install failed: ${error.message}"
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ console

    private fun appendConsole(line: String) {
        val text = line.trimEnd()
        if (text.isEmpty()) return
        _state.update {
            val combined = if (it.console.isEmpty()) text else it.console + "\n" + text
            it.copy(console = combined.takeLast(40_000))
        }
    }

    fun clearConsole() {
        _state.update { it.copy(console = "") }
    }

    fun runConsole(command: String) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val active = ensureSession() ?: return@launch
            appendConsole("$ $trimmed")
            val result = withContext(Dispatchers.IO) {
                runCatching { active.run(trimmed) }
            }
            result.onSuccess { response ->
                if (response.output.isNotBlank()) appendConsole(response.output.trimEnd())
                appendConsole("[exit ${response.exitCode}]")
            }.onFailure { error ->
                appendConsole("[error] ${error.message}")
                _state.update { it.copy(adbConnected = false) }
            }
        }
    }

    fun captureScreenshot() {
        viewModelScope.launch {
            val active = ensureSession() ?: return@launch
            _state.update { it.copy(busy = true, message = "Capturing screen…") }
            try {
                val stamp = System.currentTimeMillis()
                val remote = "/sdcard/jioenhance-$stamp.png"
                val directory = File(
                    getApplication<Application>().filesDir,
                    "screenshots"
                ).apply { mkdirs() }
                val local = File(directory, "stb-$stamp.png")
                withContext(Dispatchers.IO) {
                    active.run("screencap -p $remote")
                    active.pull(local, remote)
                    active.run("rm -f $remote")
                }
                _state.update {
                    it.copy(busy = false, screenshotPath = local.absolutePath, message = "Screenshot saved")
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(busy = false, message = "Screenshot failed: ${error.message}")
                }
            }
        }
    }

    // ------------------------------------------------------------------- remote

    fun sendKey(keyCode: Int) {
        val active = session ?: run {
            _state.update { it.copy(message = "Connect to the STB first") }
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { active.run("input keyevent $keyCode") }
            }
        }
    }

    fun sendText(text: String) {
        if (text.isEmpty()) return
        val active = session ?: run {
            _state.update { it.copy(message = "Connect to the STB first") }
            return
        }
        val escaped = text.replace(" ", "%s").replace("'", "'\\''")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { active.run("input text '$escaped'") }
            }
            result.onFailure {
                _state.update { state -> state.copy(message = "Text input failed") }
            }
        }
    }

    fun launchPackage(packageName: String) {
        val active = session ?: run {
            _state.update { it.copy(message = "Connect to the STB first") }
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    active.run("monkey -p $packageName -c android.intent.category.LAUNCHER 1")
                }
            }
        }
    }

    // ------------------------------------------------------------------ message

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun resetEverything() {
        viewModelScope.launch {
            runCatching { session?.close() }
            session = null
            prefs.resetAll()
            _state.value = AppUiState(
                cachedApks = refreshCached()
            )
            refreshNetwork()
        }
    }

    override fun onCleared() {
        setupJob?.cancel()
        runCatching { session?.close() }
        session = null
        super.onCleared()
    }
}
