package com.jioenhance.mobile.ui.setup

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jioenhance.mobile.AppContainer
import com.jioenhance.mobile.adb.AdbConnectionState
import com.jioenhance.mobile.network.DnsTools
import com.jioenhance.mobile.network.HotspotNetwork
import com.jioenhance.mobile.network.HotspotStatus
import com.jioenhance.mobile.network.NextDnsApiClient
import com.jioenhance.mobile.network.NextDnsOperationResult
import com.jioenhance.mobile.network.StbScanCandidate
import com.jioenhance.mobile.network.StbNetworkScanner
import com.jioenhance.mobile.service.CwmpEventBus
import com.jioenhance.mobile.service.CwmpServerEvent
import com.jioenhance.mobile.service.Tr069UnlockService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The pages of the guided setup.
 *
 * Every page is one idea, one animation and one button, in the order the setup has to happen.
 */
enum class SetupPage(
    val title: String,
    val subtitle: String,
) {
    HOTSPOT(
        title = "Turn on the hotspot",
        subtitle = "Your phone becomes the Wi-Fi that the box uses.",
    ),
    CONNECT_TV(
        title = "Join the hotspot on the TV",
        subtitle = "A few presses on the remote and the box is online.",
    ),
    REACH_PHONE(
        title = "Make the box find this phone",
        subtitle = "The box asks where the Jio server is. The answer is: right here.",
    ),
    RESTART(
        title = "Restart the box",
        subtitle = "The box calls the phone as soon as it starts up.",
    ),
    ALLOW(
        title = "Say yes on the TV",
        subtitle = "One small box appears on the screen. Press OK.",
    ),
    DONE(
        title = "The phone is in charge",
        subtitle = "Everything the box can do now lives on your phone.",
    ),
}

/** How the box is going to be pointed at this phone. */
enum class DnsPlan {
    /** Nothing has been decided yet. */
    UNKNOWN,

    /** The phone answers DNS itself, so the box needs nothing else. */
    PHONE_ANSWERS,

    /** A rewrite service sends the box to the phone, so the box needs a DNS server of its own. */
    REWRITE_SERVICE,
}

/** The state of the phone's own DNS responder. */
enum class LocalDnsState { UNKNOWN, RUNNING, BLOCKED }

/**
 * Everything the setup screens show.
 */
data class SetupUiState(
    val pageIndex: Int = 0,
    val donePages: Set<SetupPage> = emptySet(),
    val hotspot: HotspotStatus = HotspotStatus(),
    val stbIp: String = "",
    val stbModel: String = "",
    val stbSerial: String = "",
    val stbDeviceId: String = "",
    val dnsPlan: DnsPlan = DnsPlan.UNKNOWN,
    val localDns: LocalDnsState = LocalDnsState.UNKNOWN,
    val localDnsNote: String = "",
    val profileId: String = "",
    val apiKey: String = "",
    val showApiKey: Boolean = false,
    val resolverPrimary: String = "",
    val resolverSecondary: String = "",
    val rewriteApplied: Boolean = false,
    val rewriteVerified: Boolean = false,
    val verificationNote: String = "",
    val serverRunning: Boolean = false,
    val serverNote: String = "",
    val log: List<String> = emptyList(),
    val boxCalled: Boolean = false,
    val usbDebuggingApplied: Boolean = false,
    val adbPortOpen: Boolean = false,
    val adbState: AdbConnectionState = AdbConnectionState.DISCONNECTED,
    val adbNote: String = "",
    val scanResults: List<StbScanCandidate> = emptyList(),
    val busy: Boolean = false,
    val message: String = "",
) {
    val page: SetupPage get() = SetupPage.entries[pageIndex.coerceIn(0, SetupPage.entries.lastIndex)]

    val isLastPage: Boolean get() = pageIndex >= SetupPage.entries.lastIndex

    /** `true` when the phone is ready to receive the box. */
    val readyForBox: Boolean
        get() = rewriteVerified || (dnsPlan == DnsPlan.PHONE_ANSWERS && localDns == LocalDnsState.RUNNING)
}

/**
 * Drives the guided setup.
 *
 * The view model follows the box instead of guessing: the address of the box is taken from the
 * provisioning call the box makes, and every step reports what really happened.
 */
class SetupWizardViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SetupUiState())
    val uiState: StateFlow<SetupUiState> = _uiState.asStateFlow()

    private val nextDnsClient = NextDnsApiClient()
    private var hotspotJob: Job? = null
    private var verifyJob: Job? = null

    init {
        viewModelScope.launch {
            container.preferencesRepository.preferencesFlow.collect { prefs ->
                _uiState.value = _uiState.value.copy(
                    profileId = _uiState.value.profileId.ifBlank { prefs.nextDnsProfileId },
                )
            }
        }
        _uiState.value = _uiState.value.copy(
            apiKey = container.preferencesRepository.readNextDnsApiKey(),
        )
        viewModelScope.launch {
            CwmpEventBus.events.collect { event -> handleServerEvent(event) }
        }
        viewModelScope.launch {
            CwmpEventBus.state.collect { state ->
                _uiState.value = _uiState.value.copy(
                    serverRunning = state == Tr069UnlockService.ServiceState.RUNNING,
                )
            }
        }
        viewModelScope.launch {
            container.adbConnectionManager.status.collect { status ->
                _uiState.value = _uiState.value.copy(
                    adbState = status.state,
                    adbNote = status.message,
                    stbIp = status.host.ifBlank { _uiState.value.stbIp },
                )
            }
        }
        refreshHotspot()
    }

    // -----------------------------------------------------------------------------------------
    // Navigation
    // -----------------------------------------------------------------------------------------

    fun goToPage(index: Int) {
        _uiState.value = _uiState.value.copy(
            pageIndex = index.coerceIn(0, SetupPage.entries.lastIndex),
            message = "",
        )
    }

    fun goToPage(page: SetupPage) = goToPage(SetupPage.entries.indexOf(page))

    fun next() = goToPage(_uiState.value.pageIndex + 1)

    fun back() = goToPage(_uiState.value.pageIndex - 1)

    fun markDone(page: SetupPage) {
        _uiState.value = _uiState.value.copy(donePages = _uiState.value.donePages + page)
    }

    fun dismissMessage() {
        _uiState.value = _uiState.value.copy(message = "")
    }

    // -----------------------------------------------------------------------------------------
    // The hotspot
    // -----------------------------------------------------------------------------------------

    /**
     * Looks at the phone's own network interfaces to find the hotspot address.
     */
    fun refreshHotspot() {
        hotspotJob?.cancel()
        hotspotJob = viewModelScope.launch {
            val status = withContext(Dispatchers.IO) { HotspotNetwork.detect() }
            _uiState.value = _uiState.value.copy(
                hotspot = status,
                message = when {
                    status.isHotspot -> ""
                    status.ipv4 == null -> "The phone has no Wi-Fi address yet. Turn the hotspot on."
                    else -> "The phone is on ${status.ipv4}, but that does not look like a hotspot."
                },
            )
        }
    }

    // -----------------------------------------------------------------------------------------
    // Pointing the box at this phone
    // -----------------------------------------------------------------------------------------

    /**
     * Starts the phone's own DNS responder on the hotspot address.
     *
     * When it works the box needs nothing else at all: it asks the phone, because the phone is
     * the hotspot, and the phone answers with its own address.
     */
    fun startLocalDns() {
        val status = _uiState.value.hotspot
        val address = status.ipv4
        if (address.isNullOrBlank() || !status.isHotspot) {
            _uiState.value = _uiState.value.copy(
                message = "Turn the hotspot on first, then this phone can answer the box.",
            )
            return
        }
        Tr069UnlockService.startLocalDns(getApplication(), address, address)
    }

    /** Stops the phone's own DNS responder. */
    fun stopLocalDns() {
        Tr069UnlockService.stopLocalDns(getApplication())
    }

    fun toggleApiKey() {
        _uiState.value = _uiState.value.copy(showApiKey = !_uiState.value.showApiKey)
    }

    fun updateProfileId(value: String) {
        _uiState.value = _uiState.value.copy(profileId = value.trim())
    }

    fun updateApiKey(value: String) {
        _uiState.value = _uiState.value.copy(apiKey = value.trim())
    }

    /**
     * Creates the rewrite that sends the box to this phone and then checks that it works.
     */
    fun applyRewrite() {
        val state = _uiState.value
        val target = state.hotspot.ipv4
        if (target.isNullOrBlank()) {
            _uiState.value = _uiState.value.copy(
                message = "The hotspot address is not known yet. Turn the hotspot on and check again.",
            )
            return
        }
        if (state.profileId.isBlank()) {
            val hint = "Add the NextDNS profile ID. It is the six characters under Account " +
                "in the NextDNS app."
            _uiState.value = _uiState.value.copy(message = hint)
            return
        }
        if (state.apiKey.isBlank()) {
            _uiState.value = _uiState.value.copy(message = "Add the NextDNS API key as well.")
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(busy = true, message = "")
            container.preferencesRepository.saveNextDnsApiKey(state.apiKey)
            container.preferencesRepository.setNextDnsConfig(
                profileId = state.profileId,
                linkedIpUrl = "",
                customLabHostname = NextDnsApiClient.ACS_REDIRECT_HOSTNAME,
            )
            when (
                val result = nextDnsClient.upsertRewrite(
                    profileId = state.profileId,
                    apiKey = state.apiKey,
                    hostname = NextDnsApiClient.ACS_REDIRECT_HOSTNAME,
                    targetLanIpv4 = target,
                )
            ) {
                is NextDnsOperationResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        busy = false,
                        rewriteApplied = true,
                        dnsPlan = DnsPlan.REWRITE_SERVICE,
                        message = "The box will now be sent to $target.",
                    )
                    fetchResolvers()
                    verifyRewrite()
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
     * Reads the DNS servers of the profile, so the exact numbers can be typed on the TV.
     */
    private suspend fun fetchResolvers() {
        val state = _uiState.value
        when (
            val result = nextDnsClient.verifyCredentialsAndFetchProfile(
                profileId = state.profileId,
                apiKey = state.apiKey,
            )
        ) {
            is NextDnsOperationResult.Success -> {
                _uiState.value = _uiState.value.copy(
                    resolverPrimary = result.value.dnsIpv4Primary,
                    resolverSecondary = result.value.dnsIpv4Secondary,
                )
            }

            is NextDnsOperationResult.Failure -> Unit
        }
    }

    /**
     * Asks the rewrite service for the provisioning host and checks that it answers with this
     * phone's address.
     */
    fun verifyRewrite() {
        verifyJob?.cancel()
        verifyJob = viewModelScope.launch {
            val state = _uiState.value
            val target = state.hotspot.ipv4
            val servers = listOfNotNull(
                state.resolverPrimary.takeIf { it.isNotBlank() },
                state.resolverSecondary.takeIf { it.isNotBlank() },
            )
            if (target.isNullOrBlank() || servers.isEmpty()) {
                _uiState.value = _uiState.value.copy(
                    rewriteVerified = false,
                    verificationNote = "The rewrite service did not tell us its DNS servers yet.",
                )
                return@launch
            }
            _uiState.value = _uiState.value.copy(busy = true, verificationNote = "Checking…")
            var verified = false
            var detail = ""
            for (server in servers) {
                val answers = DnsTools.resolveA(server, NextDnsApiClient.ACS_REDIRECT_HOSTNAME)
                if (answers.isEmpty()) {
                    detail = "$server did not answer."
                    continue
                }
                if (answers.any { it == target }) {
                    verified = true
                    detail = "$server answers with $target, exactly what the box needs."
                    break
                }
                detail = "$server answered with ${answers.joinToString()}, but the box needs $target."
            }
            _uiState.value = _uiState.value.copy(
                busy = false,
                rewriteVerified = verified,
                verificationNote = detail,
                dnsPlan = if (verified) DnsPlan.REWRITE_SERVICE else _uiState.value.dnsPlan,
            )
        }
    }

    // -----------------------------------------------------------------------------------------
    // The provisioning server
    // -----------------------------------------------------------------------------------------

    /** Starts the local provisioning server the box talks to. */
    fun startServer() {
        Tr069UnlockService.start(getApplication())
    }

    /** Stops the local provisioning server. */
    fun stopServer() {
        Tr069UnlockService.stop(getApplication())
    }

    // -----------------------------------------------------------------------------------------
    // Talking to the box
    // -----------------------------------------------------------------------------------------

    /**
     * Looks for the box on the local network.
     */
    fun scanForBox() {
        val status = _uiState.value.hotspot
        val network = status.networkAddress
        val prefix = status.prefixLength
        if (network.isNullOrBlank() || prefix == null) {
            _uiState.value = _uiState.value.copy(
                message = "The hotspot address is not known yet, so there is nothing to scan.",
            )
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(busy = true, message = "Looking for the box…")
            val found = StbNetworkScanner.scan(network, prefix)
            _uiState.value = _uiState.value.copy(
                busy = false,
                scanResults = found,
                stbIp = _uiState.value.stbIp.ifBlank {
                    found.firstOrNull { it.hasAdb }?.ip ?: found.firstOrNull()?.ip.orEmpty()
                },
                message = if (found.isEmpty()) {
                    "No box answered yet. That is normal before the box is switched on."
                } else {
                    "Found ${found.size} device(s) on the hotspot."
                },
            )
        }
    }

    /**
     * Connects to the box over the wireless debugging port.
     */
    fun connectToBox() {
        val host = _uiState.value.stbIp.trim()
        if (host.isBlank()) {
            _uiState.value = _uiState.value.copy(
                message = "The address of the box is not known yet. Wait for it to call, or scan.",
            )
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(busy = true, message = "")
            val status = container.adbConnectionManager.connect(host, 5555)
            _uiState.value = _uiState.value.copy(
                busy = false,
                adbState = status.state,
                adbNote = status.message,
                message = if (status.state == AdbConnectionState.CONNECTED) {
                    "The phone is now in charge of the box."
                } else {
                    status.message.ifBlank { "The box did not answer yet. Give it a moment." }
                },
            )
            container.preferencesRepository.setLastConnectionTarget(host, 5555)
        }
    }

    // -----------------------------------------------------------------------------------------
    // Events from the provisioning server
    // -----------------------------------------------------------------------------------------

    private fun handleServerEvent(event: CwmpServerEvent) {
        val state = _uiState.value
        when (event) {
            is CwmpServerEvent.Started -> {
                _uiState.value = state.copy(
                    serverRunning = true,
                    serverNote = "Listening on port ${event.port}.",
                    log = state.log + "Listening on port ${event.port}.",
                )
            }

            is CwmpServerEvent.Stopped -> {
                _uiState.value = state.copy(
                    serverRunning = false,
                    serverNote = event.reason,
                    log = state.log + "Stopped: ${event.reason}",
                )
            }

            is CwmpServerEvent.InformReceived -> {
                val peer = event.peerHost.substringBefore(':').trim()
                _uiState.value = state.copy(
                    boxCalled = true,
                    stbIp = peer.ifBlank { state.stbIp },
                    stbModel = event.modelName.ifBlank { state.stbModel },
                    stbSerial = event.serialNumber.ifBlank { state.stbSerial },
                    stbDeviceId = event.deviceId,
                    log = state.log + "The box called from ${peer.ifBlank { "the network" }}.",
                )
            }

            is CwmpServerEvent.ParameterApplied -> {
                _uiState.value = state.copy(
                    usbDebuggingApplied = state.usbDebuggingApplied ||
                        event.name.endsWith("USBDebugging"),
                    log = state.log + "${event.name} is now ${event.value}.",
                )
            }

            is CwmpServerEvent.AdbPortProbe -> {
                _uiState.value = state.copy(
                    adbPortOpen = event.open,
                    log = state.log + if (event.open) {
                        "The box opened its debugging port."
                    } else {
                        "The debugging port is not open yet."
                    },
                )
            }

            is CwmpServerEvent.DeviceFault -> {
                _uiState.value = state.copy(log = state.log + "The box refused a request: ${event.fault}")
            }

            is CwmpServerEvent.TlsIdentitySwitched -> {
                _uiState.value = state.copy(log = state.log + event.reason)
            }

            is CwmpServerEvent.TlsHandshakeFailed -> {
                _uiState.value = state.copy(
                    log = state.log + "The secure connection failed: ${event.diagnostic}",
                )
            }

            is CwmpServerEvent.LocalDnsResponderState -> {
                _uiState.value = state.copy(
                    localDns = if (event.running) LocalDnsState.RUNNING else LocalDnsState.BLOCKED,
                    localDnsNote = event.note,
                    dnsPlan = if (event.running) DnsPlan.PHONE_ANSWERS else state.dnsPlan,
                    log = state.log + event.note,
                )
            }

            is CwmpServerEvent.Failure -> {
                _uiState.value = state.copy(
                    serverNote = event.message,
                    log = state.log + event.message,
                )
            }

            else -> Unit
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SetupWizardViewModel(
                    application = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                        as Application,
                    container = container,
                )
            }
        }
    }
}
