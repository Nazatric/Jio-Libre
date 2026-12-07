package com.jioenhance.mobile.ui.wizard

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jioenhance.mobile.AppContainer
import com.jioenhance.mobile.network.NetworkDiagnostics
import com.jioenhance.mobile.network.NextDnsApiClient
import com.jioenhance.mobile.network.NextDnsOperationResult
import com.jioenhance.mobile.network.NextDnsProfileSummary
import com.jioenhance.mobile.network.NextDnsRewriteEntry
import com.jioenhance.mobile.network.ResolvedLanConfig
import com.jioenhance.mobile.service.CwmpConfigStore
import com.jioenhance.mobile.service.PemKeyStoreLoader
import com.jioenhance.mobile.ui.simulator.ProvisioningEventTracker
import com.jioenhance.mobile.ui.simulator.ProvisioningStageResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Editable copy of the static-network configuration that is pushed to the STB.
 */
data class NetworkFormState(
    val phoneIp: String = "",
    val gateway: String = "",
    val prefixLength: String = "24",
    val subnetMask: String = "",
    val stbIp: String = "",
    val dns1: String = "",
    val dns2: String = "",
    val issues: List<String> = emptyList(),
    val detected: Boolean = false,
)

data class NextDnsFormState(
    val profileId: String = "",
    val apiKey: String = "",
    val linkedIpUrl: String = "",
    val labHostname: String = "acs-lab.home.arpa",
    val profile: NextDnsProfileSummary? = null,
    val rewrites: List<NextDnsRewriteEntry> = emptyList(),
    val message: String = "",
    val busy: Boolean = false,
    val error: String? = null,
)

data class CwmpFormState(
    val ports: String = "8443, 9443",
    val bindAddress: String = "0.0.0.0",
    val authorisedDeviceId: String = "",
    val labParameterName: String = "",
    val labParameterValue: String = "",
    val plainHttpPort: String = "",
    val privateKeyPem: String = "",
    val certificateChainPem: String = "",
    val certificateDescription: List<String> = emptyList(),
    val serverRunning: Boolean = false,
    val log: List<String> = emptyList(),
)

data class SetupWizardUiState(
    val network: NetworkFormState = NetworkFormState(),
    val nextDns: NextDnsFormState = NextDnsFormState(),
    val cwmp: CwmpFormState = CwmpFormState(),
    val trackerStages: List<ProvisioningStageResult> = emptyList(),
    val trackerRunning: Boolean = false,
    val serverEvents: List<String> = emptyList(),
)

/**
 * Drives Screen 2: the guided setup with dynamic network fields, the NextDNS configuration and
 * the local CWMP provisioning diagnostic server.
 */
class SetupWizardViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SetupWizardUiState())
    val uiState: StateFlow<SetupWizardUiState> = _uiState.asStateFlow()

    val tracker = ProvisioningEventTracker()

    private val nextDnsClient = NextDnsApiClient()

    init {
        viewModelScope.launch {
            container.preferencesRepository.preferencesFlow.collect { prefs ->
                _uiState.value = _uiState.value.copy(
                    nextDns = _uiState.value.nextDns.copy(
                        profileId = prefs.nextDnsProfileId.ifBlank { _uiState.value.nextDns.profileId },
                        linkedIpUrl = prefs.nextDnsLinkedIpUrl.ifBlank { _uiState.value.nextDns.linkedIpUrl },
                        labHostname = prefs.customLabHostname.ifBlank { _uiState.value.nextDns.labHostname },
                    ),
                )
            }
        }
        viewModelScope.launch {
            tracker.stages.collect { stages ->
                _uiState.value = _uiState.value.copy(trackerStages = stages)
            }
        }
    }

    // ------------------------------------------------------------------ network

    fun detectNetwork() {
        viewModelScope.launch {
            val lan: ResolvedLanConfig? = container.networkDiagnostics.let { diagnostics ->
                val report = diagnostics.inspect(context = getApplication())
                report.lanConfig
            }
            _uiState.value = _uiState.value.copy(
                network = NetworkFormState(
                    phoneIp = lan?.phoneIpv4.orEmpty(),
                    gateway = lan?.gatewayIpv4.orEmpty(),
                    prefixLength = lan?.prefixLength?.toString() ?: "24",
                    subnetMask = lan?.subnetMask.orEmpty(),
                    stbIp = lan?.suggestedStbIpv4.orEmpty(),
                    dns1 = lan?.gatewayIpv4.orEmpty(),
                    dns2 = lan?.gatewayIpv4.orEmpty(),
                    issues = emptyList(),
                    detected = lan != null,
                ),
            )
        }
    }

    fun updateNetwork(transform: (NetworkFormState) -> NetworkFormState) {
        val updated = transform(_uiState.value.network)
        _uiState.value = _uiState.value.copy(
            network = updated.copy(
                issues = validateNetwork(updated),
            ),
        )
    }

    fun validateNetwork(form: NetworkFormState): List<String> {
        return NetworkDiagnostics.validateStaticIpSuggestion(
            stbIp = form.stbIp,
            gatewayIp = form.gateway,
            prefixLength = form.prefixLength.toIntOrNull() ?: -1,
            dns1 = form.dns1,
            dns2 = form.dns2,
        )
    }

    fun applyDetectedValuesToStb() {
        viewModelScope.launch {
            val report = container.networkDiagnostics.inspect(context = getApplication())
            val lan = report.lanConfig
            if (lan == null) {
                updateNetwork { it.copy(issues = listOf("No physical LAN address was detected on this phone.")) }
                return@launch
            }
            updateNetwork {
                it.copy(
                    phoneIp = lan.phoneIpv4,
                    gateway = lan.gatewayIpv4,
                    prefixLength = lan.prefixLength.toString(),
                    subnetMask = lan.subnetMask,
                    stbIp = lan.suggestedStbIpv4,
                    dns1 = lan.gatewayIpv4,
                    dns2 = lan.gatewayIpv4,
                )
            }
        }
    }

    // ------------------------------------------------------------------ NextDNS

    fun updateNextDns(transform: (NextDnsFormState) -> NextDnsFormState) {
        _uiState.value = _uiState.value.copy(nextDns = transform(_uiState.value.nextDns))
    }

    fun saveNextDnsApiKey(key: String) {
        container.preferencesRepository.saveNextDnsApiKey(key)
        updateNextDns { it.copy(apiKey = key) }
    }

    fun verifyNextDnsCredentials() {
        val form = _uiState.value.nextDns
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                nextDns = form.copy(busy = true, message = "Contacting the NextDNS API…", error = null),
            )
            when (val result = nextDnsClient.verifyCredentialsAndFetchProfile(form.profileId, form.apiKey)) {
                is NextDnsOperationResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        nextDns = _uiState.value.nextDns.copy(
                            busy = false,
                            profile = result.value,
                            message = "Authenticated. Profile '${result.value.name}' uses " +
                                "${result.value.dnsIpv4Primary} / ${result.value.dnsIpv4Secondary}.",
                            error = null,
                        ),
                    )
                }
                is NextDnsOperationResult.Failure -> {
                    _uiState.value = _uiState.value.copy(
                        nextDns = _uiState.value.nextDns.copy(
                            busy = false,
                            message = "",
                            error = result.userMessage,
                        ),
                    )
                }
            }
        }
    }

    fun refreshNextDnsRewrites() {
        val form = _uiState.value.nextDns
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                nextDns = form.copy(busy = true, message = "Reading the current rewrites…", error = null),
            )
            when (val result = nextDnsClient.listRewrites(form.profileId, form.apiKey)) {
                is NextDnsOperationResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        nextDns = _uiState.value.nextDns.copy(
                            busy = false,
                            rewrites = result.value,
                            message = "${result.value.size} DNS rewrite(s) configured on this profile.",
                            error = null,
                        ),
                    )
                }
                is NextDnsOperationResult.Failure -> {
                    _uiState.value = _uiState.value.copy(
                        nextDns = _uiState.value.nextDns.copy(busy = false, message = "", error = result.userMessage),
                    )
                }
            }
        }
    }

    fun applyNextDnsRewrite(targetIp: String) {
        val form = _uiState.value.nextDns
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                nextDns = form.copy(busy = true, message = "Updating the DNS rewrite…", error = null),
            )
            when (
                val result = nextDnsClient.upsertLabRewrite(
                    profileId = form.profileId,
                    apiKey = form.apiKey,
                    hostname = form.labHostname,
                    targetLanIpv4 = targetIp,
                )
            ) {
                is NextDnsOperationResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        nextDns = _uiState.value.nextDns.copy(
                            busy = false,
                            message = "${form.labHostname} now resolves to ${result.value.content} " +
                                "(rewrite ${result.value.id}).",
                            error = null,
                        ),
                    )
                }
                is NextDnsOperationResult.Failure -> {
                    _uiState.value = _uiState.value.copy(
                        nextDns = _uiState.value.nextDns.copy(busy = false, message = "", error = result.userMessage),
                    )
                }
            }
        }
    }

    fun removeNextDnsRewrite(rewriteId: String) {
        val form = _uiState.value.nextDns
        viewModelScope.launch {
            when (val result = nextDnsClient.deleteRewrite(form.profileId, form.apiKey, rewriteId)) {
                is NextDnsOperationResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        nextDns = _uiState.value.nextDns.copy(
                            rewrites = _uiState.value.nextDns.rewrites.filterNot { it.id == rewriteId },
                            message = "Rewrite $rewriteId removed.",
                            error = null,
                        ),
                    )
                }
                is NextDnsOperationResult.Failure -> {
                    _uiState.value = _uiState.value.copy(
                        nextDns = _uiState.value.nextDns.copy(error = result.userMessage),
                    )
                }
            }
        }
    }

    fun refreshLinkedIp() {
        val form = _uiState.value.nextDns
        if (form.linkedIpUrl.isBlank()) {
            updateNextDns { it.copy(error = "Paste the Linked IP update URL from NextDNS Setup first.") }
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                nextDns = form.copy(busy = true, message = "Updating the linked IP…", error = null),
            )
            when (val result = nextDnsClient.refreshLinkedIp(form.linkedIpUrl)) {
                is NextDnsOperationResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        nextDns = _uiState.value.nextDns.copy(
                            busy = false,
                            message = "Linked IP updated.",
                            error = null,
                        ),
                    )
                }
                is NextDnsOperationResult.Failure -> {
                    _uiState.value = _uiState.value.copy(
                        nextDns = _uiState.value.nextDns.copy(busy = false, message = "", error = result.userMessage),
                    )
                }
            }
        }
    }

    fun persistNextDnsSettings() {
        val form = _uiState.value.nextDns
        viewModelScope.launch {
            container.preferencesRepository.setNextDnsConfig(
                profileId = form.profileId,
                linkedIpUrl = form.linkedIpUrl,
                customLabHostname = form.labHostname,
            )
            container.preferencesRepository.saveNextDnsApiKey(form.apiKey)
            updateNextDns { it.copy(message = "NextDNS settings saved on this phone.") }
        }
    }

    // ------------------------------------------------------------------ CWMP lab server

    fun updateCwmp(transform: (CwmpFormState) -> CwmpFormState) {
        _uiState.value = _uiState.value.copy(cwmp = transform(_uiState.value.cwmp))
    }

    fun importPemPair(privateKeyUri: Uri, certificateUri: Uri) {
        viewModelScope.launch {
            val keyPem = readText(privateKeyUri)
            val certPem = readText(certificateUri)
            if (keyPem == null || certPem == null) {
                updateCwmp { it.copy(log = it.log + "Could not read the selected PEM files.") }
                return@launch
            }
            val description = runCatching {
                PemKeyStoreLoader.load(keyPem, certPem).descriptions.map {
                    "${it.subject} (issuer ${it.issuer}, SHA-256 ${it.sha256Fingerprint.replace(":", "")})"
                }
            }.getOrElse { error ->
                listOf("The PEM files could not be parsed: ${error.message}")
            }
            updateCwmp {
                it.copy(
                    privateKeyPem = keyPem,
                    certificateChainPem = certPem,
                    certificateDescription = description,
                    log = it.log + "Loaded TLS identity: ${description.size} certificate(s).",
                )
            }
        }
    }

    fun generateLabCertificate(commonName: String) {
        viewModelScope.launch {
            runCatching { PemKeyStoreLoader.generateSelfSigned(commonName) }
                .onSuccess { generated ->
                    updateCwmp {
                        it.copy(
                            privateKeyPem = generated.privateKeyPem,
                            certificateChainPem = generated.certificatePem,
                            certificateDescription = listOf(
                                "${generated.description.subject} (self-signed, " +
                                    "SHA-256 ${generated.description.sha256Fingerprint.replace(":", "")})",
                            ),
                            log = it.log + "Generated a throw-away self-signed lab certificate for '$commonName'.",
                        )
                    }
                }
                .onFailure { error ->
                    updateCwmp { it.copy(log = it.log + "Certificate generation failed: ${error.message}") }
                }
        }
    }

    fun startCwmpServer() {
        val form = _uiState.value.cwmp
        val config = CwmpConfigStore.SerializedConfig(
            tlsPorts = form.ports.split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..65535 },
            bindAddress = form.bindAddress.trim().ifEmpty { "0.0.0.0" },
            labHostname = _uiState.value.nextDns.labHostname,
            privateKeyPem = form.privateKeyPem.ifBlank { null },
            certificateChainPem = form.certificateChainPem.ifBlank { null },
            allowedDeviceIds = listOfNotNull(form.authorisedDeviceId.trim().ifBlank { null }),
            labParameterName = form.labParameterName.trim().ifBlank { null },
            labParameterValue = form.labParameterValue,
            plainHttpPort = form.plainHttpPort.trim().toIntOrNull(),
        )
        com.jioenhance.mobile.service.Tr069UnlockService.start(getApplication(), config)
        updateCwmp {
            it.copy(
                serverRunning = true,
                log = it.log + "CWMP lab server requested on ports ${config.tlsPorts.joinToString()}.",
            )
        }
    }

    fun stopCwmpServer() {
        com.jioenhance.mobile.service.Tr069UnlockService.stop(getApplication())
        updateCwmp { it.copy(serverRunning = false, log = it.log + "CWMP lab server stopped.") }
    }

    fun appendServerEvent(text: String) {
        _uiState.value = _uiState.value.copy(
            serverEvents = (_uiState.value.serverEvents + text).takeLast(120),
        )
    }

    fun runProvisioningSelfTest() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(trackerRunning = true)
            val port = _uiState.value.cwmp.ports.split(",").mapNotNull { it.trim().toIntOrNull() }.firstOrNull() ?: 8443
            tracker.run(host = "127.0.0.1", port = port)
            _uiState.value = _uiState.value.copy(trackerRunning = false)
        }
    }

    private fun readText(uri: Uri): String? {
        return runCatching {
            getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            }
        }.getOrNull()
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SetupWizardViewModel(
                    application = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application,
                    container = container,
                )
            }
        }
    }
}
