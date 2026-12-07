package com.jioenhance.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jioenhance.mobile.data.NextDnsGuide
import com.jioenhance.mobile.data.StbModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: AppUiState,
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    var stbIp by remember(state.stbIp) { mutableStateOf(state.stbIp) }
    var profile by remember(state.nextDnsProfile) { mutableStateOf(state.nextDnsProfile) }
    var apiKey by remember(state.nextDnsKey) { mutableStateOf(state.nextDnsKey) }
    var linkUrl by remember(state.linkIpUrl) { mutableStateOf(state.linkIpUrl) }
    var confirmReset by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val privateDns = NextDnsGuide.privateDnsHost(state.nextDnsProfile)

    ScreenContainer(modifier = modifier) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Phone network", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { viewModel.refreshNetwork() }) {
                        Text("Refresh")
                    }
                }
                InfoRow("Wi-Fi IPv4", state.lanIp ?: "Not found")
                InfoRow("Interface", state.lanInterface.ifBlank { "—" })
                InfoRow("VPN detected", if (state.vpnActive) "Yes" else "No")
                Text(
                    text = "The STB must be on this phone's hotspot, or on the same " +
                        "Wi-Fi network as the phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("STB", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = stbIp,
                    onValueChange = { stbIp = it.trim() },
                    label = { Text("IP address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(onClick = { viewModel.setStbIp(stbIp) }) {
                    Text("Save address")
                }
                SectionLabel("Model")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StbModel.entries.forEach { model ->
                        FilterChip(
                            selected = state.model == model,
                            onClick = { viewModel.setModel(model) },
                            label = { Text(model.display) }
                        )
                    }
                }
                Text(
                    text = state.model.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Keep TR-069 client", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Leave com.jio.tr069client installed so ADB reopens on " +
                                "cold boot. Recommended on JHS and on JMSD200A builds that " +
                                "report JioOS 2.0.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.preserveTr069,
                        onCheckedChange = { viewModel.setPreserveTr069(it) }
                    )
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("NextDNS", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Point acs.oss.jio.com at the phone so the STB reaches the local " +
                        "CWMP server. Create a profile at my.nextdns.io and use its API key.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                StatusPill(
                    label = when {
                        state.nextDnsVerified -> "Rewrite verified"
                        state.nextDnsTarget != null -> "Points at ${state.nextDnsTarget}"
                        else -> "Not verified"
                    },
                    active = state.nextDnsVerified
                )
                if (privateDns.isNotBlank()) {
                    CopyableValue(label = "TV Private DNS hostname", value = privateDns)
                }
                OutlinedTextField(
                    value = profile,
                    onValueChange = { profile = it.trim() },
                    label = { Text("Profile ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it.trim() },
                    label = { Text("API key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = linkUrl,
                    onValueChange = { linkUrl = it.trim() },
                    label = { Text("Linked IP URL (optional)") },
                    singleLine = true,
                    placeholder = { Text("https://link-ip.nextdns.io/…") },
                    modifier = Modifier.fillMaxWidth()
                )
                ActionRow {
                    Button(
                        onClick = {
                            viewModel.saveNextDns(profile, apiKey, linkUrl)
                            viewModel.applyNextDns()
                        },
                        enabled = !state.busy
                    ) {
                        Text("Apply rewrite")
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.saveNextDns(profile, apiKey, linkUrl)
                            viewModel.verifyNextDns()
                        },
                        enabled = !state.busy
                    ) {
                        Text("Verify")
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.saveNextDns(profile, apiKey, linkUrl)
                            viewModel.linkNextDnsIp()
                        },
                        enabled = !state.busy
                    ) {
                        Text("Link IP")
                    }
                    OutlinedButton(
                        onClick = { viewModel.removeNextDnsRewrite() },
                        enabled = !state.busy
                    ) {
                        Text("Remove")
                    }
                    OutlinedButton(
                        onClick = {
                            openUrl(context, NextDnsGuide.setupUrl(profile))
                        }
                    ) {
                        Text("Open NextDNS")
                    }
                }
                Text(
                    text = "The TV's Private DNS field needs the hostname above. If your TV " +
                        "has no Private DNS menu, use the two DNS servers under Linked IP on " +
                        "the NextDNS setup page. Do not enter the phone address as DNS: an " +
                        "unrooted app cannot listen on port 53.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("About", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Jio Libre 1.1.0. A native port of " +
                        "Adityaraj3136/stb-enhance, with the CWMP flow from " +
                        "krishnasen2401/jiostb and the hardware notes from FerroSTB.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "For personal use on hardware you own. No root, no fastboot and no " +
                        "bootloader changes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = { confirmReset = true }) {
                    Text("Reset all settings")
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset settings?") },
            text = {
                Text(
                    "The STB address, NextDNS credentials, model and app selection are cleared. " +
                        "Downloaded APKs stay in app storage."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        viewModel.resetEverything()
                    }
                ) {
                    Text("Reset")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
