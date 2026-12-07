package com.jioenhance.mobile.ui.guide

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jioenhance.mobile.AppContainer
import com.jioenhance.mobile.adb.AdbConnectionState
import com.jioenhance.mobile.network.NextDnsApiClient
import com.jioenhance.mobile.network.NextDnsOperationResult
import com.jioenhance.mobile.service.Tr069UnlockService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The four steps of the guided setup. */
enum class GuideStep(val title: String, val oneLiner: String) {
    WIFI(
        title = "Same Wi-Fi",
        oneLiner = "Your phone and the box must sit on the same home Wi-Fi.",
    ),
    NEXTDNS(
        title = "Point the box home",
        oneLiner = "NextDNS sends the box to your phone instead of the carrier's server.",
    ),
    ADDRESS(
        title = "Give the box an address",
        oneLiner = "Your phone keeps the same address, so the box needs to be told about it.",
    ),
    RESTART(
        title = "Restart and listen",
        oneLiner = "One power cycle opens the debug port so the phone can take over.",
    ),
}

/**
 * The state of the guided setup.
 */
data class GuideUiState(
    val stepIndex: Int = 0,
    val done: Set<GuideStep> = emptySet(),
    val phoneIpv4: String? = null,
    val phonePrefixLength: Int? = null,
    val host: String = "",
    val port: Int = 5555,
    val nextDnsProfileId: String = "",
    val nextDnsApiKey: String = "",
    val showApiKeyField: Boolean = false,
    val connectionState: AdbConnectionState = AdbConnectionState.DISCONNECTED,
    val connectionMessage: String = "",
    val busy: Boolean = false,
    val message: String = "",
    val rewriteDone: Boolean = false,
    /** `true` while the local CWMP server is listening for the box. */
    val localServerRunning: Boolean = false,
) {
    val step: GuideStep get() = GuideStep.entries[stepIndex.coerceIn(0, GuideStep.entries.lastIndex)]

    val isLastStep: Boolean get() = stepIndex >= GuideStep.entries.lastIndex
}

/**
 * Drives the four-step guide.
 *
 * Every step explains what to tap on the phone and what to press on the TV remote, and every
 * button performs a real action: a settings redirect, the NextDNS rewrite, or the ADB
 * connection attempt.
 */
class GuideViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(GuideUiState())
    val uiState: StateFlow<GuideUiState> = _uiState.asStateFlow()

    private var networkJob: Job? = null
    private val nextDnsClient = NextDnsApiClient()

    init {
        viewModelScope.launch {
            container.preferencesRepository.preferencesFlow.collect { prefs ->
                _uiState.value = _uiState.value.copy(
                    nextDnsProfileId = prefs.nextDnsProfileId,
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
        _uiState.value = _uiState.value.copy(
            nextDnsApiKey = container.preferencesRepository.readNextDnsApiKey(),
        )
    }

    fun goToStep(index: Int) {
        _uiState.value = _uiState.value.copy(
            stepIndex = index.coerceIn(0, GuideStep.entries.lastIndex),
            message = "",
        )
    }

    fun next() = goToStep(_uiState.value.stepIndex + 1)

    fun back() = goToStep(_uiState.value.stepIndex - 1)

    fun markDone(step: GuideStep) {
        _uiState.value = _uiState.value.copy(done = _uiState.value.done + step)
    }

    fun toggleApiKeyField() {
        _uiState.value = _uiState.value.copy(showApiKeyField = !_uiState.value.showApiKeyField)
    }

    fun updateProfileId(value: String) {
        _uiState.value = _uiState.value.copy(nextDnsProfileId = value.trim())
    }

    fun updateApiKey(value: String) {
        _uiState.value = _uiState.value.copy(nextDnsApiKey = value.trim())
    }

    fun updateHost(value: String) {
        _uiState.value = _uiState.value.copy(host = value.trim())
    }

    fun dismissMessage() {
        _uiState.value = _uiState.value.copy(message = "")
    }

    /** Reads the phone's own Wi-Fi address so the guide can show it. */
    fun refreshPhoneAddress() {
        networkJob?.cancel()
        networkJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(busy = true)
            val report = container.networkDiagnostics.inspect(
                context = getApplication(),
                stbIp = _uiState.value.host.takeIf { it.isNotBlank() },
                stbPort = _uiState.value.port,
            )
            _uiState.value = _uiState.value.copy(
                busy = false,
                phoneIpv4 = report.lanConfig?.phoneIpv4,
                phonePrefixLength = report.lanConfig?.prefixLength,
                message = if (report.lanConfig == null) {
                    "The phone's Wi-Fi address is not available yet. Turn Wi-Fi on and try again."
                } else {
                    ""
                },
            )
        }
    }

    /**
     * Creates the NextDNS rewrite that sends `acs.oss.jio.com` to this phone.
     */
    fun applyAcsRewrite() {
        val profileId = _uiState.value.nextDnsProfileId
        val apiKey = _uiState.value.nextDnsApiKey
        val address = _uiState.value.phoneIpv4

        if (profileId.isBlank()) {
            _uiState.value = _uiState.value.copy(
                message = "Add your NextDNS profile ID first — it is the six characters under " +
                    "Account in the NextDNS app.",
            )
            return
        }
        if (apiKey.isBlank()) {
            _uiState.value = _uiState.value.copy(
                message = "Add your NextDNS API key. Open the advanced section under the field.",
            )
            return
        }
        if (address.isNullOrBlank()) {
            _uiState.value = _uiState.value.copy(
                message = "The phone's Wi-Fi address is not known yet. Tap 'Check my address' first.",
            )
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(busy = true, message = "")
            container.preferencesRepository.saveNextDnsApiKey(apiKey)
            container.preferencesRepository.setNextDnsConfig(
                profileId = profileId,
                linkedIpUrl = "",
                customLabHostname = NextDnsApiClient.ACS_REDIRECT_HOSTNAME,
            )
            when (
                val result = nextDnsClient.upsertRewrite(
                    profileId = profileId,
                    apiKey = apiKey,
                    hostname = NextDnsApiClient.ACS_REDIRECT_HOSTNAME,
                    targetLanIpv4 = address,
                )
            ) {
                is NextDnsOperationResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        busy = false,
                        rewriteDone = true,
                        message = "${NextDnsApiClient.ACS_REDIRECT_HOSTNAME} now points to $address.",
                    )
                    startLocalServer()
                }
                is NextDnsOperationResult.Failure -> {
                    _uiState.value = _uiState.value.copy(
                        busy = false,
                        message = result.userMessage,
                    )
                }
            }
        }
    }

    /**
     * Starts the local CWMP server, which is the endpoint the box now points at.
     */
    fun startLocalServer() {
        runCatching {
            Tr069UnlockService.start(getApplication())
        }.onSuccess {
            _uiState.value = _uiState.value.copy(
                localServerRunning = true,
                message = "The phone is now waiting for the box on ports 8443 and 9443.",
            )
        }.onFailure { error ->
            _uiState.value = _uiState.value.copy(
                message = "The local server could not be started: ${error.message}",
            )
        }
    }

    /** Stops the local CWMP server. */
    fun stopLocalServer() {
        runCatching {
            Tr069UnlockService.stop(getApplication())
        }.onSuccess {
            _uiState.value = _uiState.value.copy(localServerRunning = false)
        }
    }

    /**
     * Connects to the box so the phone can start talking to it.
     */
    fun startListening() {
        val host = _uiState.value.host.trim()
        val port = _uiState.value.port
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(busy = true, message = "")
            val status = container.adbConnectionManager.connect(host, port)
            _uiState.value = _uiState.value.copy(
                busy = false,
                message = if (status.state == AdbConnectionState.CONNECTED) {
                    "Connected to the box."
                } else {
                    status.message.ifBlank { "The box did not answer yet. Give it a minute and try again." }
                },
            )
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                GuideViewModel(
                    application = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application,
                    container = container,
                )
            }
        }
    }
}
