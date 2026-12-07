package com.jioenhance.mobile.ui.wizard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jioenhance.mobile.AppContainer
import com.jioenhance.mobile.adb.AdbConnectionState
import com.jioenhance.mobile.data.models.StbModel
import com.jioenhance.mobile.network.NetworkDiagnostics
import com.jioenhance.mobile.network.PortProbeReport
import com.jioenhance.mobile.network.PortProbeState
import com.jioenhance.mobile.network.ResolvedLanConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * State of the "Welcome & Automatic Diagnostics" screen.
 */
data class WelcomeUiState(
    val selectedModel: StbModel = StbModel.JMSD200A,
    val lanConfig: ResolvedLanConfig? = null,
    val diagnostics: NetworkDiagnosticsReportHolder? = null,
    val probe: PortProbeReport? = null,
    val isRunning: Boolean = false,
    val message: String = "",
    val adbState: AdbConnectionState = AdbConnectionState.DISCONNECTED,
    val adbMessage: String = "",
    val discoveredHosts: List<String> = emptyList(),
    val factoryResetMessages: List<String> = emptyList(),
)

/**
 * Small wrapper so the UI does not depend on the whole diagnostics model.
 */
data class NetworkDiagnosticsReportHolder(
    val vpnActive: Boolean,
    val cellularActive: Boolean,
    val ipv6Available: Boolean,
    val systemDnsServers: List<String>,
    val warnings: List<String>,
    val troubleshootingSteps: List<String>,
)

/**
 * Drives the first screen: model selection, automatic network diagnostics, the stock vs.
 * ADB-enabled action cards and the collapsible troubleshooting section.
 */
class WelcomeViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(WelcomeUiState())
    val uiState: StateFlow<WelcomeUiState> = _uiState.asStateFlow()

    private var scanJob: Job? = null

    init {
        viewModelScope.launch {
            container.preferencesRepository.preferencesFlow.collect { prefs ->
                _uiState.value = _uiState.value.copy(selectedModel = prefs.selectedModel)
            }
        }
        viewModelScope.launch {
            container.adbConnectionManager.status.collect { status ->
                _uiState.value = _uiState.value.copy(
                    adbState = status.state,
                    adbMessage = status.message,
                )
            }
        }
    }

    fun selectModel(model: StbModel) {
        _uiState.value = _uiState.value.copy(selectedModel = model)
        viewModelScope.launch {
            container.preferencesRepository.setSelectedModel(model)
        }
    }

    /** Runs the full automatic diagnostics pass on the real device. */
    fun runDiagnostics(stbIp: String? = null, stbPort: Int = 5555) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isRunning = true, message = "Running automatic diagnostics…")
            val report = container.networkDiagnostics.inspect(
                context = getApplication(),
                stbIp = stbIp?.takeIf { it.isNotBlank() },
                stbPort = stbPort,
            )
            _uiState.value = _uiState.value.copy(
                isRunning = false,
                lanConfig = report.lanConfig,
                probe = report.stbPortProbe,
                diagnostics = NetworkDiagnosticsReportHolder(
                    vpnActive = report.vpnActive,
                    cellularActive = report.cellularActive,
                    ipv6Available = report.ipv6Available,
                    systemDnsServers = report.systemDnsServers,
                    warnings = report.warnings,
                    troubleshootingSteps = report.troubleshootingSteps,
                ),
                message = buildString {
                    append("Diagnostics finished. ")
                    if (report.lanConfig != null) {
                        append("Phone LAN address ${report.lanConfig.phoneIpv4}/${report.lanConfig.prefixLength}. ")
                    }
                    when (report.stbPortProbe?.state) {
                        PortProbeState.OPEN -> append("TCP $stbPort on the STB is open.")
                        PortProbeState.CLOSED_HOST_ALIVE -> append("The STB is on the LAN but port $stbPort is closed.")
                        PortProbeState.UNREACHABLE -> append("The STB did not answer on port $stbPort.")
                        null -> append("No STB address was supplied, so the port probe was skipped.")
                    }
                },
            )
        }
    }

    /** Scans the local /24 subnet for a device with ADB listening on [port]. */
    fun scanSubnet(port: Int = 5555) {
        val lan = _uiState.value.lanConfig
        if (lan == null) {
            _uiState.value = _uiState.value.copy(
                message = "Run the automatic diagnostics first so the phone's LAN address is known.",
            )
            return
        }
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isRunning = true, message = "Scanning the local subnet for ADB…")
            val prober = com.jioenhance.mobile.network.SocketAdbPortProber()
            val found = mutableListOf<String>()
            prober.scanSubnetForOpenPort(lan.phoneIpv4, port).collect { report ->
                found += "${report.host}:${report.port}"
            }
            _uiState.value = _uiState.value.copy(
                isRunning = false,
                discoveredHosts = found,
                message = if (found.isEmpty()) {
                    "No host on this subnet answered ADB on port $port."
                } else {
                    "Found ${found.size} host(s) with ADB open: ${found.joinToString()}"
                },
            )
        }
    }

    fun appendFactoryResetMessage(message: String) {
        _uiState.value = _uiState.value.copy(
            factoryResetMessages = _uiState.value.factoryResetMessages + message,
        )
    }

    fun clearFactoryResetMessages() {
        _uiState.value = _uiState.value.copy(factoryResetMessages = emptyList())
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                WelcomeViewModel(
                    application = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application,
                    container = container,
                )
            }
        }
    }
}
