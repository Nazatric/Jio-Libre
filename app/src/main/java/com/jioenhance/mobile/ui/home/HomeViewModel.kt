package com.jioenhance.mobile.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jioenhance.mobile.AppContainer
import com.jioenhance.mobile.adb.AdbConnectionState
import com.jioenhance.mobile.data.models.StbModel
import com.jioenhance.mobile.network.HotspotNetwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The state of the home screen.
 *
 * Everything the user needs at a glance lives here: whether the phone can talk to the box,
 * which model it is, and whether the phone's own network will get in the way.
 */
data class HomeUiState(
    val connectionState: AdbConnectionState = AdbConnectionState.DISCONNECTED,
    val connectionMessage: String = "",
    val host: String = "",
    val port: Int = 5555,
    val model: StbModel = StbModel.JMSD200A,
    val detectedModel: String? = null,
    val firmware: String = "",
    /** The phone's own Wi-Fi address; the box has to be told to use it. */
    val phoneIpv4: String? = null,
    val phonePrefixLength: Int? = null,
    val vpnActive: Boolean = false,
    val cellularActive: Boolean = false,
    val warnings: List<String> = emptyList(),
    /** `true` when the guided upgrade has already been run on this phone. */
    val setupCompleted: Boolean = false,
    /** `true` when the phone is the hotspot the box has to join. */
    val hotspotActive: Boolean = false,
    val checking: Boolean = false,
) {
    val isConnected: Boolean get() = connectionState == AdbConnectionState.CONNECTED

    /** The plain-English headline of the home screen. */
    val headline: String
        get() = when {
            setupCompleted -> "Your set-top box is ready"
            isConnected -> "Connected — ready when you are"
            else -> "Let's set up your set-top box"
        }

    val subHeadline: String
        get() = when {
            setupCompleted && isConnected -> "Everything is installed. Open the TV Hub to control it."
            setupCompleted -> "The upgrade ran before. Reconnect to keep using it."
            isConnected -> "The box is reachable. Follow the guide when you are ready."
            hotspotActive ->
                "Your phone is the hotspot. Six short steps, one page at a time."
            else -> "Six short steps, one page at a time. A hotspot on the phone is enough."
        }
}

/**
 * Drives the home screen.
 */
class HomeViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var checkJob: Job? = null

    init {
        viewModelScope.launch {
            container.preferencesRepository.preferencesFlow.collect { prefs ->
                _uiState.value = _uiState.value.copy(
                    model = prefs.selectedModel,
                    setupCompleted = prefs.setupCompleted,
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

    /**
     * Re-reads the phone's network state and, when the box is reachable, its model and firmware.
     */
    fun refresh() {
        checkJob?.cancel()
        checkJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(checking = true)
            val report = container.networkDiagnostics.inspect(
                context = getApplication(),
                stbIp = _uiState.value.host.takeIf { it.isNotBlank() },
                stbPort = _uiState.value.port,
            )
            val detected = report.lanConfig?.phoneIpv4
            val hotspot = withContext(Dispatchers.IO) { HotspotNetwork.detect() }
            _uiState.value = _uiState.value.copy(
                checking = false,
                hotspotActive = hotspot.isHotspot,
                phoneIpv4 = detected,
                phonePrefixLength = report.lanConfig?.prefixLength,
                vpnActive = report.vpnActive,
                cellularActive = report.cellularActive,
                warnings = report.warnings,
            )
            if (_uiState.value.isConnected) {
                val info = runCatching {
                    container.adbConnectionManager.shell("getprop ro.product.model")
                }.getOrNull()
                val modelName = info?.getOrNull()?.output?.trim().orEmpty()
                if (modelName.isNotEmpty()) {
                    _uiState.value = _uiState.value.copy(
                        detectedModel = StbModel.fromModelProperty(modelName)?.code ?: modelName,
                    )
                }
                val firmware = runCatching {
                    container.adbConnectionManager.shell("getprop ro.build.display.id")
                }.getOrNull()?.getOrNull()?.output?.trim().orEmpty()
                if (firmware.isNotEmpty()) {
                    _uiState.value = _uiState.value.copy(firmware = firmware)
                }
            }
        }
    }

    /** Marks the guided upgrade as finished so the home screen greets returning users. */
    fun markSetupCompleted() {
        viewModelScope.launch {
            container.preferencesRepository.setSetupCompleted(true)
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                HomeViewModel(
                    application = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application,
                    container = container,
                )
            }
        }
    }
}
