package com.jioenhance.mobile.ui.wizard

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jioenhance.mobile.ui.LocalAppContainer
import com.jioenhance.mobile.ui.simulator.ProvisioningStageStatus
import com.jioenhance.mobile.ui.theme.JioStatusColors

/**
 * Screen 2 — Guided Setup & interactive TV screen simulator.
 */
@Composable
fun SetupWizardScreen(
    onContinueToRunner: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = LocalAppContainer.current
    val viewModel: SetupWizardViewModel = viewModel(factory = SetupWizardViewModel.factory(container))
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var keyPicker by remember { mutableStateOf<android.net.Uri?>(null) }
    var certPicker by remember { mutableStateOf<android.net.Uri?>(null) }

    val privateKeyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        keyPicker = uri
        val cert = certPicker
        if (uri != null && cert != null) {
            viewModel.importPemPair(uri, cert)
        }
    }
    val certificateLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        certPicker = uri
        val key = keyPicker
        if (uri != null && key != null) {
            viewModel.importPemPair(key, uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Guided setup", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Fill in the real network values, point your lab ACS hostname at this phone and " +
                "verify the whole provisioning chain before you change anything on the set-top box.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // --------------------------------------------------------------- network fields
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Network configuration", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { viewModel.detectNetwork() }) {
                        Icon(Icons.Filled.Dns, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Detect")
                    }
                    OutlinedButton(onClick = { viewModel.applyDetectedValuesToStb() }) {
                        Text("Use detected values")
                    }
                }
                NetworkField(
                    label = "Phone LAN IPv4",
                    value = state.network.phoneIp,
                    enabled = false,
                    onValueChange = {},
                )
                NetworkField(
                    label = "Router gateway",
                    value = state.network.gateway,
                    onValueChange = { value -> viewModel.updateNetwork { it.copy(gateway = value) } },
                )
                NetworkField(
                    label = "Network prefix length",
                    value = state.network.prefixLength,
                    onValueChange = { value -> viewModel.updateNetwork { it.copy(prefixLength = value) } },
                )
                NetworkField(
                    label = "Subnet mask",
                    value = state.network.subnetMask,
                    enabled = false,
                    onValueChange = {},
                )
                NetworkField(
                    label = "Jio STB IPv4",
                    value = state.network.stbIp,
                    onValueChange = { value -> viewModel.updateNetwork { it.copy(stbIp = value) } },
                )
                NetworkField(
                    label = "Primary DNS",
                    value = state.network.dns1,
                    onValueChange = { value -> viewModel.updateNetwork { it.copy(dns1 = value) } },
                )
                NetworkField(
                    label = "Secondary DNS",
                    value = state.network.dns2,
                    onValueChange = { value -> viewModel.updateNetwork { it.copy(dns2 = value) } },
                )
                state.network.issues.forEach { issue ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = JioStatusColors.warning,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(issue, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (state.network.issues.isEmpty() && state.network.detected) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = JioStatusColors.success,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            "The static configuration is consistent with the detected network.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        // --------------------------------------------------------------- NextDNS
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("NextDNS configuration", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = "Your API key is stored in the Android Keystore on this phone and is never " +
                        "written to a log file or to shared storage.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = state.nextDns.profileId,
                    onValueChange = { value -> viewModel.updateNextDns { it.copy(profileId = value) } },
                    label = { Text("NextDNS profile ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.nextDns.apiKey,
                    onValueChange = { value -> viewModel.saveNextDnsApiKey(value) },
                    label = { Text("NextDNS API key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.nextDns.linkedIpUrl,
                    onValueChange = { value -> viewModel.updateNextDns { it.copy(linkedIpUrl = value) } },
                    label = { Text("Linked IP update URL (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.nextDns.labHostname,
                    onValueChange = { value -> viewModel.updateNextDns { it.copy(labHostname = value) } },
                    label = { Text("Lab ACS hostname you control") },
                    singleLine = true,
                    supportingText = {
                        Text("Only hostnames in a domain you own are accepted — carrier production domains are refused.")
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.verifyNextDnsCredentials() },
                        enabled = !state.nextDns.busy,
                    ) { Text("Verify") }
                    OutlinedButton(
                        onClick = { viewModel.refreshNextDnsRewrites() },
                        enabled = !state.nextDns.busy,
                    ) { Text("List rewrites") }
                    OutlinedButton(
                        onClick = { viewModel.applyNextDnsRewrite(state.network.stbIp) },
                        enabled = !state.nextDns.busy && state.network.stbIp.isNotBlank(),
                    ) { Text("Point to STB") }
                }
                if (state.nextDns.busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                state.nextDns.profile?.let { profile ->
                    HorizontalDivider()
                    Text("Profile: ${profile.name}", style = MaterialTheme.typography.bodyMedium)
                    Text("DoT hostname: ${profile.dotHostname}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Resolver IPs: ${profile.dnsIpv4Primary}, ${profile.dnsIpv4Secondary}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (state.nextDns.message.isNotBlank()) {
                    Text(state.nextDns.message, style = MaterialTheme.typography.bodySmall)
                }
                state.nextDns.error?.let { error ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            Icons.Filled.Error,
                            contentDescription = null,
                            tint = JioStatusColors.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(error, style = MaterialTheme.typography.bodySmall, color = JioStatusColors.error)
                    }
                }
                state.nextDns.rewrites.forEach { rewrite ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(rewrite.name, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${rewrite.type} → ${rewrite.content}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        TextButton(onClick = { viewModel.removeNextDnsRewrite(rewrite.id) }) {
                            Text("Remove")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { viewModel.refreshLinkedIp() }) { Text("Update linked IP") }
                    OutlinedButton(onClick = { viewModel.persistNextDnsSettings() }) { Text("Save on phone") }
                }
            }
        }

        // --------------------------------------------------------------- CWMP lab server
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Local provisioning diagnostic server", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = "A TR-069 ACS that you own or are authorised to administer. It answers the " +
                        "Inform → InformResponse exchange over TLS and reports exactly what it sees. " +
                        "It never impersonates the carrier's ACS and never bypasses device access controls.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = state.cwmp.ports,
                    onValueChange = { value -> viewModel.updateCwmp { it.copy(ports = value) } },
                    label = { Text("TLS ports") },
                    supportingText = { Text("8443 and 9443 are the conventional CWMP ports.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.cwmp.bindAddress,
                    onValueChange = { value -> viewModel.updateCwmp { it.copy(bindAddress = value) } },
                    label = { Text("Bind address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.cwmp.authorisedDeviceId,
                    onValueChange = { value -> viewModel.updateCwmp { it.copy(authorisedDeviceId = value) } },
                    label = { Text("Authorised lab device ID") },
                    supportingText = {
                        Text("Only this identifier receives management requests; every other device gets a diagnostic-only reply.")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.cwmp.labParameterName,
                    onValueChange = { value -> viewModel.updateCwmp { it.copy(labParameterName = value) } },
                    label = { Text("Lab parameter name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.cwmp.labParameterValue,
                    onValueChange = { value -> viewModel.updateCwmp { it.copy(labParameterValue = value) } },
                    label = { Text("Lab parameter value (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { privateKeyLauncher.launch(arrayOf("application/x-pem-file", "application/octet-stream", "*/*")) },
                    ) {
                        Icon(Icons.Filled.Upload, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Private key")
                    }
                    OutlinedButton(
                        onClick = { certificateLauncher.launch(arrayOf("application/x-pem-file", "application/octet-stream", "*/*")) },
                    ) { Text("Certificate chain") }
                    OutlinedButton(
                        onClick = { viewModel.generateLabCertificate("acs-lab.home.arpa") },
                    ) { Text("Self-signed lab cert") }
                }
                state.cwmp.certificateDescription.forEach { description ->
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.startCwmpServer() },
                        enabled = !state.cwmp.serverRunning,
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Start server")
                    }
                    OutlinedButton(
                        onClick = { viewModel.stopCwmpServer() },
                        enabled = state.cwmp.serverRunning,
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Stop")
                    }
                    OutlinedButton(onClick = { viewModel.runProvisioningSelfTest() }) {
                        Text("Run 5-stage self-test")
                    }
                }
                HorizontalDivider()
                Text("Provisioning event tracker", style = MaterialTheme.typography.titleSmall)
                state.trackerStages.forEach { stage ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = when (stage.status) {
                                ProvisioningStageStatus.PASSED -> Icons.Filled.CheckCircle
                                ProvisioningStageStatus.FAILED -> Icons.Filled.Error
                                ProvisioningStageStatus.RUNNING -> Icons.Filled.PlayArrow
                                ProvisioningStageStatus.PENDING -> Icons.Filled.Dns
                            },
                            contentDescription = null,
                            tint = when (stage.status) {
                                ProvisioningStageStatus.PASSED -> JioStatusColors.success
                                ProvisioningStageStatus.FAILED -> JioStatusColors.error
                                ProvisioningStageStatus.RUNNING -> MaterialTheme.colorScheme.primary
                                ProvisioningStageStatus.PENDING -> MaterialTheme.colorScheme.outline
                            },
                            modifier = Modifier.size(18.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${stage.stage.order}. ${stage.stage.label}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (stage.detail.isNotBlank()) {
                                Text(
                                    text = stage.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            stage.durationMs?.let {
                                Text(
                                    text = "${it} ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                state.cwmp.log.takeLast(12).forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Next step", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "When the network values and the DNS configuration are correct, continue to the " +
                        "1-Click setup runner. It takes a safety backup before it changes anything.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onContinueToRunner, modifier = Modifier.fillMaxWidth()) {
                    Text("Continue to the 1-Click setup runner")
                }
                AssistChip(
                    onClick = {},
                    label = { Text("Android TV runs the same TR-069 exchange the carrier uses") },
                )
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun NetworkField(
    label: String,
    value: String,
    enabled: Boolean = true,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
}
