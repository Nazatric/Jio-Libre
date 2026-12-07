package com.jioenhance.mobile.ui.upgrade

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jioenhance.mobile.AppContainer
import com.jioenhance.mobile.adb.AdbConnectionState
import com.jioenhance.mobile.data.models.PhaseStepResult
import com.jioenhance.mobile.data.models.SetupPreset
import com.jioenhance.mobile.data.models.StbAssetId
import com.jioenhance.mobile.service.SetupEvent
import com.jioenhance.mobile.service.SetupRunRequest
import com.jioenhance.mobile.service.StbEnhanceExecutor
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The state of the upgrade tab.
 */
data class UpgradeUiState(
    val connectionState: AdbConnectionState = AdbConnectionState.DISCONNECTED,
    val connectionMessage: String = "",
    val host: String = "",
    val port: Int = 5555,
    val preset: SetupPreset = SetupPreset.FULL_SUITE,
    val selectedAssets: Set<StbAssetId> = StbAssetId.entries
        .filter { it.selectableInPhase9 && it.defaultSelected }
        .toSet(),
    val selectedPackages: Set<String> = emptySet(),
    val showCustomizeSheet: Boolean = false,
    val running: Boolean = false,
    val backupRunning: Boolean = false,
    val backupDone: Boolean = false,
    val backupSummary: String = "",
    val phaseResults: List<PhaseStepResult> = emptyList(),
    val currentPhase: Int = 0,
    val currentPhaseTitle: String = "",
    val currentPhaseDetail: String = "",
    val logs: List<String> = emptyList(),
    val error: String? = null,
    val finished: Boolean = false,
) {
    val isConnected: Boolean get() = connectionState == AdbConnectionState.CONNECTED

    /** The number of phases the selected preset runs. */
    val totalPhases: Int get() = preset.includedPhaseNumbers.size.coerceAtLeast(1)

    /** Progress across the whole preset, from 0 to 1. */
    val progress: Float
        get() = (phaseResults.size.toFloat() / totalPhases.toFloat()).coerceIn(0f, 1f)
}

/**
 * Drives the upgrade tab.
 *
 * The user presses one button: the app takes a safety backup first and then runs the selected
 * preset, reporting every phase as it goes.
 */
class UpgradeViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(UpgradeUiState())
    val uiState: StateFlow<UpgradeUiState> = _uiState.asStateFlow()

    private var runJob: Job? = null

    private val executor = StbEnhanceExecutor(
        adb = container.adbConnectionManager,
        assetRepository = container.assetRepository,
    )

    init {
        viewModelScope.launch {
            container.preferencesRepository.preferencesFlow.collect { prefs ->
                _uiState.value = _uiState.value.copy(
                    host = _uiState.value.host.ifBlank { prefs.lastStbIp },
                    port = if (_uiState.value.host.isBlank()) prefs.lastStbPort else _uiState.value.port,
                )
            }
        }
        viewModelScope.launch {
            container.adbConnectionManager.status.collect { status ->
                _uiState.value = _uiState.value.copy(
                    connectionState = status.state,
                    connectionMessage = status.message,
                    host = status.host.ifBlank { _uiState.value.host },
                    port = status.port.takeIf { it > 0 } ?: _uiState.value.port,
                )
            }
        }
    }

    fun updateHost(value: String) {
        _uiState.value = _uiState.value.copy(host = value.trim())
    }

    fun selectPreset(preset: SetupPreset) {
        _uiState.value = _uiState.value.copy(preset = preset)
    }

    fun toggleAsset(assetId: StbAssetId) {
        val current = _uiState.value.selectedAssets
        _uiState.value = _uiState.value.copy(
            selectedAssets = if (assetId in current) current - assetId else current + assetId,
        )
    }

    fun togglePackage(packageName: String) {
        val current = _uiState.value.selectedPackages
        _uiState.value = _uiState.value.copy(
            selectedPackages = if (packageName in current) {
                current - packageName
            } else {
                current + packageName
            },
        )
    }

    fun showCustomizeSheet() {
        _uiState.value = _uiState.value.copy(showCustomizeSheet = true)
    }

    fun hideCustomizeSheet() {
        _uiState.value = _uiState.value.copy(showCustomizeSheet = false)
    }

    fun connect() {
        val host = _uiState.value.host.trim()
        val port = _uiState.value.port
        viewModelScope.launch {
            val status = container.adbConnectionManager.connect(host, port)
            if (status.state == AdbConnectionState.CONNECTED) {
                container.preferencesRepository.setLastConnectionTarget(host, port)
            }
        }
    }

    fun dismissError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    /**
     * The single action of this screen: take a safety backup and run the preset.
     */
    fun backupAndUpgrade() {
        if (_uiState.value.running) return
        runJob?.cancel()
        _uiState.value = _uiState.value.copy(
            running = true,
            backupRunning = true,
            backupDone = false,
            phaseResults = emptyList(),
            logs = emptyList(),
            error = null,
            finished = false,
            currentPhase = 0,
            currentPhaseTitle = "",
            currentPhaseDetail = "",
        )

        val preset = _uiState.value.preset
        runJob = viewModelScope.launch {
            appendLog("Taking a safety backup…")
            val snapshot = container.packageBackupRepository.captureSnapshot(
                label = "Before ${preset.title}",
                presetName = preset.title,
            )
            snapshot.onSuccess { captured ->
                container.packageBackupRepository.saveSnapshot(captured)
                _uiState.value = _uiState.value.copy(
                    backupRunning = false,
                    backupDone = true,
                    backupSummary = "Backed up ${captured.packages.size} apps and " +
                        "${captured.settings.size} settings.",
                )
                appendLog(_uiState.value.backupSummary)
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    backupRunning = false,
                    error = "The safety backup failed: ${error.message}",
                    running = false,
                )
                appendLog("The safety backup failed: ${error.message}")
                return@launch
            }

            val request = SetupRunRequest(
                preset = preset,
                selectedPackageNames = _uiState.value.selectedPackages,
                selectedAssetIds = _uiState.value.selectedAssets,
            )
            appendLog("Running '${preset.title}'…")
            executor.execute(request).collect { event ->
                when (event) {
                    is SetupEvent.PhaseStarted -> {
                        _uiState.value = _uiState.value.copy(
                            currentPhase = event.phase,
                            currentPhaseTitle = event.title,
                            currentPhaseDetail = event.detail,
                        )
                        appendLog("Step ${event.phase}: ${event.title}")
                    }
                    is SetupEvent.Log -> appendLog(event.line)
                    is SetupEvent.PhaseFinished -> {
                        _uiState.value = _uiState.value.copy(
                            phaseResults = _uiState.value.phaseResults + event.result,
                        )
                        appendLog("${event.result.status.name.lowercase().replaceFirstChar { it.uppercase() }}: ${event.result.summary}")
                        event.result.warnings.forEach { appendLog("Note: $it") }
                    }
                    is SetupEvent.PhaseSkipped -> appendLog("Step ${event.phase} skipped: ${event.reason}")
                    is SetupEvent.Fatal -> {
                        _uiState.value = _uiState.value.copy(error = event.message)
                        appendLog("Stopped: ${event.message}")
                    }
                    is SetupEvent.Summary -> {
                        _uiState.value = _uiState.value.copy(
                            running = false,
                            finished = true,
                        )
                        appendLog("Finished. ${event.results.size} step(s) completed.")
                    }
                }
            }
            _uiState.value = _uiState.value.copy(running = false, finished = true)
            container.preferencesRepository.setSetupCompleted(true)
        }
    }

    fun cancel() {
        runJob?.cancel()
        runJob = null
        _uiState.value = _uiState.value.copy(running = false, backupRunning = false)
        appendLog("Stopped. The changes that were already made stay on the box.")
    }

    private fun appendLog(line: String) {
        _uiState.value = _uiState.value.copy(
            logs = (_uiState.value.logs + line).takeLast(200),
        )
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                UpgradeViewModel(
                    application = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application,
                    container = container,
                )
            }
        }
    }
}
