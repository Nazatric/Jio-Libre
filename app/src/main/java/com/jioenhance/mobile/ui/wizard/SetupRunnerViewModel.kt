package com.jioenhance.mobile.ui.wizard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jioenhance.mobile.AppContainer
import com.jioenhance.mobile.adb.AdbConnectionState
import com.jioenhance.mobile.data.AssetDownloadProgress
import com.jioenhance.mobile.data.models.PhaseStepResult
import com.jioenhance.mobile.data.models.SetupPreset
import com.jioenhance.mobile.data.models.StbAssetId
import com.jioenhance.mobile.data.models.StbPackageCatalog
import com.jioenhance.mobile.service.SetupEvent
import com.jioenhance.mobile.service.SetupRunRequest
import com.jioenhance.mobile.service.StbEnhanceExecutor
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class RunnerUiState(
    val host: String = "",
    val port: String = "5555",
    val connectionState: AdbConnectionState = AdbConnectionState.DISCONNECTED,
    val connectionMessage: String = "",
    val preset: SetupPreset = SetupPreset.FULL_SUITE,
    val selectedPackages: Set<String> = emptySet(),
    val selectedAssets: Set<StbAssetId> = StbAssetId.entries
        .filter { it.selectableInPhase9 && it.defaultSelected }
        .toSet(),
    val optInAccessibility: Boolean = false,
    val showAuthSimulator: Boolean = false,
    val phaseResults: List<PhaseStepResult> = emptyList(),
    val logs: List<String> = emptyList(),
    val running: Boolean = false,
    val downloading: Boolean = false,
    val downloadProgress: Map<String, Float> = emptyMap(),
    val summary: SetupEvent.Summary? = null,
    val backupLabel: String = "",
    val backupCreated: Boolean = false,
    val error: String? = null,
    val monetHomeVerified: Boolean = false,
)

/**
 * Drives Screen 3 — the 1-Click `stb-enhance` setup runner.
 */
class SetupRunnerViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(RunnerUiState())
    val uiState: StateFlow<RunnerUiState> = _uiState.asStateFlow()

    private var runJob: Job? = null
    private var downloadJob: Job? = null

    private val executor = StbEnhanceExecutor(
        adb = container.adbConnectionManager,
        assetRepository = container.assetRepository,
    )

    init {
        viewModelScope.launch {
            container.preferencesRepository.preferencesFlow.collect { prefs ->
                _uiState.value = _uiState.value.copy(
                    host = if (_uiState.value.host.isBlank()) prefs.lastStbIp else _uiState.value.host,
                    port = if (_uiState.value.port == "5555") prefs.lastStbPort.toString() else _uiState.value.port,
                )
            }
        }
        viewModelScope.launch {
            container.adbConnectionManager.status.collect { status ->
                _uiState.value = _uiState.value.copy(
                    connectionState = status.state,
                    connectionMessage = status.message,
                    host = status.host.ifBlank { _uiState.value.host },
                    port = status.port.toString().ifBlank { _uiState.value.port },
                )
            }
        }
        viewModelScope.launch {
            container.adbConnectionManager.events.collect { event ->
                appendLog(event)
            }
        }
    }

    fun updateHost(value: String) {
        _uiState.value = _uiState.value.copy(host = value)
    }

    fun updatePort(value: String) {
        _uiState.value = _uiState.value.copy(port = value)
    }

    fun updateBackupLabel(value: String) {
        _uiState.value = _uiState.value.copy(backupLabel = value)
    }

    fun selectPreset(preset: SetupPreset) {
        _uiState.value = _uiState.value.copy(preset = preset)
    }

    fun togglePackage(packageName: String) {
        val current = _uiState.value.selectedPackages
        _uiState.value = _uiState.value.copy(
            selectedPackages = if (packageName in current) current - packageName else current + packageName,
        )
    }

    fun toggleAsset(assetId: StbAssetId) {
        val current = _uiState.value.selectedAssets
        _uiState.value = _uiState.value.copy(
            selectedAssets = if (assetId in current) current - assetId else current + assetId,
        )
    }

    fun setOptInAccessibility(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(optInAccessibility = enabled)
    }

    fun connect() {
        val host = _uiState.value.host.trim()
        val port = _uiState.value.port.trim().toIntOrNull() ?: 5555
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(error = null)
            val status = container.adbConnectionManager.connect(host, port)
            if (status.state == AdbConnectionState.CONNECTED) {
                container.preferencesRepository.setLastConnectionTarget(host, port)
                _uiState.value = _uiState.value.copy(showAuthSimulator = true)
            }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            container.adbConnectionManager.disconnect("Disconnected by the user")
        }
    }

    fun dismissAuthSimulator() {
        _uiState.value = _uiState.value.copy(showAuthSimulator = false)
    }

    fun onAuthSimulatorAccepted() {
        _uiState.value = _uiState.value.copy(showAuthSimulator = false)
        appendLog("Authorisation confirmed. The phone's ADB identity is trusted by the set-top box.")
    }

    fun onAuthSimulatorRejected() {
        _uiState.value = _uiState.value.copy(
            showAuthSimulator = false,
            error = "The authorisation rehearsal was rejected, so nothing was changed on the set-top box.",
        )
    }

    /** Downloads the assets required by the selected preset. */
    fun downloadRequiredAssets() {
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(downloading = true, downloadProgress = emptyMap())
            val baseUrl = "https://raw.githubusercontent.com/Adityaraj3136/stb-enhance/main"
            val required = requiredAssets()
            for (asset in required) {
                if (container.assetRepository.isDownloaded(asset)) {
                    appendLog("${asset.displayName} is already on this phone.")
                    continue
                }
                appendLog("Downloading ${asset.displayName}…")
                container.assetRepository.download(asset, baseUrl).collect { progress ->
                    when (progress) {
                        is AssetDownloadProgress.Started -> {
                            _uiState.value = _uiState.value.copy(
                                downloadProgress = _uiState.value.downloadProgress + (asset.fileName to 0f),
                            )
                        }
                        is AssetDownloadProgress.Running -> {
                            val total = progress.totalBytes.takeIf { it > 0 } ?: 1L
                            val fraction = (progress.bytesRead.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            _uiState.value = _uiState.value.copy(
                                downloadProgress = _uiState.value.downloadProgress + (asset.fileName to fraction),
                            )
                        }
                        is AssetDownloadProgress.Completed -> {
                            _uiState.value = _uiState.value.copy(
                                downloadProgress = _uiState.value.downloadProgress + (asset.fileName to 1f),
                            )
                            appendLog(
                                "${asset.displayName} downloaded and verified (SHA-256 ${progress.sha256.take(16)}…).",
                            )
                        }
                        is AssetDownloadProgress.Failed -> {
                            appendLog("${asset.displayName} could not be downloaded: ${progress.reason}")
                            _uiState.value = _uiState.value.copy(error = progress.reason)
                        }
                    }
                }
            }
            _uiState.value = _uiState.value.copy(downloading = false)
        }
    }

    private fun requiredAssets(): List<StbAssetId> {
        return when (_uiState.value.preset) {
            SetupPreset.FULL_SUITE -> listOf(
                StbAssetId.MONET_LAUNCHER,
                StbAssetId.SMART_REMOTE_SERVICE,
                StbAssetId.INPUT_HELPER_DEX,
                StbAssetId.JIO_SSO_BASE,
                StbAssetId.VOICE_ASSIST_BASE,
                StbAssetId.CAST_DISCOVERY_SWITCH,
                StbAssetId.ADGUARD_DNS,
            ) + _uiState.value.selectedAssets
            SetupPreset.VOICE_AND_MAPPER_ONLY -> listOf(
                StbAssetId.JIO_SSO_BASE,
                StbAssetId.VOICE_ASSIST_BASE,
                StbAssetId.SMART_REMOTE_SERVICE,
                StbAssetId.INPUT_HELPER_DEX,
            )
            SetupPreset.DEBLOAT_AND_SPEED_ONLY -> emptyList()
        }
    }

    /** Creates the safety backup before anything is modified. */
    fun createSafetyBackup() {
        viewModelScope.launch {
            val label = _uiState.value.backupLabel.ifBlank {
                "Pre-setup ${_uiState.value.preset.title}"
            }
            val snapshot = container.packageBackupRepository.captureSnapshot(label, _uiState.value.preset.name)
            snapshot.onSuccess { captured ->
                container.packageBackupRepository.saveSnapshot(captured)
                _uiState.value = _uiState.value.copy(
                    backupCreated = true,
                    backupLabel = label,
                )
                appendLog(
                    "Safety backup stored: ${captured.packages.size} packages and " +
                        "${captured.settings.size} settings captured.",
                )
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(error = "Backup failed: ${error.message}")
            }
        }
    }

    /** Starts the runner. */
    fun startRun() {
        if (_uiState.value.running) return
        runJob?.cancel()
        _uiState.value = _uiState.value.copy(
            running = true,
            phaseResults = emptyList(),
            logs = emptyList(),
            summary = null,
            error = null,
            monetHomeVerified = false,
        )
        appendLog("Starting '${_uiState.value.preset.title}'…")

        val request = SetupRunRequest(
            preset = _uiState.value.preset,
            selectedPackageNames = _uiState.value.selectedPackages,
            selectedAssetIds = _uiState.value.selectedAssets,
            optInDisableAccessibility = _uiState.value.optInAccessibility,
        )

        runJob = viewModelScope.launch {
            executor.execute(request).collect { event ->
                when (event) {
                    is SetupEvent.PhaseStarted -> appendLog("── Phase ${event.phase}: ${event.title} ──")
                    is SetupEvent.Log -> appendLog(event.line)
                    is SetupEvent.PhaseFinished -> {
                        _uiState.value = _uiState.value.copy(
                            phaseResults = _uiState.value.phaseResults + event.result,
                        )
                        appendLog(
                            "Phase ${event.result.phaseNumber}: ${event.result.status.name} — ${event.result.summary}",
                        )
                        event.result.warnings.forEach { appendLog("  ! $it") }
                    }
                    is SetupEvent.PhaseSkipped -> appendLog("Phase ${event.phase} skipped: ${event.reason}")
                    is SetupEvent.Fatal -> {
                        _uiState.value = _uiState.value.copy(error = event.message)
                        appendLog("Aborted: ${event.message}")
                    }
                    is SetupEvent.Summary -> {
                        _uiState.value = _uiState.value.copy(
                            running = false,
                            summary = event,
                            monetHomeVerified = event.monetHomeVerified,
                        )
                        appendLog(
                            "Finished: ${event.results.count { it.status.name == "COMPLETED" }} phase(s) completed, " +
                                "${event.reversibleActions.size} reversible change(s) recorded.",
                        )
                    }
                }
            }
            _uiState.value = _uiState.value.copy(running = false)
        }
    }

    fun cancelRun() {
        runJob?.cancel()
        runJob = null
        _uiState.value = _uiState.value.copy(running = false)
        appendLog("Run cancelled by the user. Changes already applied are listed in the reversible journal.")
    }

    fun retryRun() {
        _uiState.value = _uiState.value.copy(summary = null, error = null)
        startRun()
    }

    fun dismissError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    private fun appendLog(line: String) {
        _uiState.value = _uiState.value.copy(
            logs = (_uiState.value.logs + line).takeLast(400),
        )
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SetupRunnerViewModel(
                    application = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application,
                    container = container,
                )
            }
        }
    }
}
