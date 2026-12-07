package com.jioenhance.mobile.ui.wizard

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jioenhance.mobile.adb.AdbConnectionState
import com.jioenhance.mobile.data.models.StbModel
import com.jioenhance.mobile.network.PortProbeState
import com.jioenhance.mobile.ui.LocalAppContainer
import com.jioenhance.mobile.ui.simulator.TvScreenSimulator
import com.jioenhance.mobile.ui.simulator.TvSimulatorScreen
import com.jioenhance.mobile.ui.simulator.TvSimulatorState
import com.jioenhance.mobile.ui.theme.JioStatusColors

/**
 * Screen 1 — Welcome & Automatic Diagnostics.
 */
@Composable
fun WelcomeScreen(
    onOpenSetup: (StbModel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = LocalAppContainer.current
    val viewModel: WelcomeViewModel = viewModel(factory = WelcomeViewModel.factory(container))
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var modelMenuExpanded by remember { mutableStateOf(false) }
    var troubleshootingExpanded by remember { mutableStateOf(false) }
    var stbIpInput by remember { mutableStateOf("") }

    val simulatorState = remember(state, stbIpInput) {
        TvSimulatorState(
            screen = TvSimulatorScreen.HOME,
            deviceModel = state.selectedModel.code,
            firmware = state.lanConfig?.let { "${it.phoneIpv4}/${it.prefixLength}" }.orEmpty(),
            ipAddress = stbIpInput.ifBlank { state.lanConfig?.suggestedStbIpv4.orEmpty() },
            gateway = state.lanConfig?.gatewayIpv4.orEmpty(),
            subnetMask = state.lanConfig?.subnetMask.orEmpty(),
            dnsServers = state.diagnostics?.systemDnsServers.orEmpty(),
            adbPort = 5555,
            adbPortOpen = state.probe?.state == PortProbeState.OPEN,
            adbAuthorized = state.adbState == AdbConnectionState.CONNECTED,
            installedApps = state.discoveredHosts,
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "JioEnhance Mobile",
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            text = "A native companion for your Reliance Jio set-top box. It talks to the STB over " +
                "Wireless ADB, diagnoses your network, and runs the verified enhancement suite — " +
                "without touching anything that would break your subscription.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // ------------------------------------------------------------------ model selector
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Set-top box model", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "The model decides which firmware rules apply. " +
                        "${StbModel.JMSD200A.code} is the default because it is the most common JioFiber STB.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                androidx.compose.foundation.layout.Box {
                    OutlinedButton(
                        onClick = { modelMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Android, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(state.selectedModel.code)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Filled.ExpandMore, contentDescription = "Choose model")
                    }
                    DropdownMenu(
                        expanded = modelMenuExpanded,
                        onDismissRequest = { modelMenuExpanded = false },
                    ) {
                        StbModel.entries.forEach { model ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(model.code)
                                        Text(
                                            text = model.typicalOs,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                onClick = {
                                    viewModel.selectModel(model)
                                    modelMenuExpanded = false
                                },
                            )
                        }
                    }
                }
                Text(
                    text = state.selectedModel.firmwareNotes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // ------------------------------------------------------------------ diagnostics
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Automatic diagnostics", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = stbIpInput,
                    onValueChange = { stbIpInput = it },
                    label = { Text("Jio STB IP address (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = {
                        Text("Found on the TV under Settings → Network & Internet.")
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.runDiagnostics(stbIpInput) },
                        enabled = !state.isRunning,
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Run diagnostics")
                    }
                    OutlinedButton(
                        onClick = { viewModel.scanSubnet() },
                        enabled = !state.isRunning,
                    ) {
                        Icon(Icons.Filled.Router, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Scan subnet")
                    }
                }
                if (state.isRunning) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (state.message.isNotBlank()) {
                    Text(text = state.message, style = MaterialTheme.typography.bodyMedium)
                }
                state.lanConfig?.let { lan ->
                    HorizontalDivider()
                    DiagnosticRow("Phone LAN address", "${lan.phoneIpv4}/${lan.prefixLength}")
                    DiagnosticRow("Subnet mask", lan.subnetMask)
                    DiagnosticRow("Network address", lan.networkAddress)
                    DiagnosticRow("Gateway", lan.gatewayIpv4)
                    DiagnosticRow("Suggested STB address", lan.suggestedStbIpv4)
                    DiagnosticRow(
                        "IPv6 on this LAN",
                        if (lan.hasIpv6OnLan) lan.ipv6Addresses.joinToString() else "not detected",
                    )
                }
                state.diagnostics?.let { diagnostics ->
                    HorizontalDivider()
                    if (diagnostics.vpnActive) {
                        StatusLine(
                            icon = Icons.Filled.Warning,
                            text = "A VPN tunnel is active. Pause it before connecting to the STB.",
                            tint = JioStatusColors.warning,
                        )
                    }
                    if (diagnostics.ipv6Available) {
                        StatusLine(
                            icon = Icons.Filled.Warning,
                            text = "IPv6 connectivity is present. IPv6 DNS may take precedence over a " +
                                "static IPv4 DNS configuration.",
                            tint = JioStatusColors.warning,
                        )
                    }
                    if (diagnostics.cellularActive) {
                        StatusLine(
                            icon = Icons.Filled.WifiOff,
                            text = "A cellular network is also active; it must not be used for the STB link.",
                            tint = JioStatusColors.info,
                        )
                    }
                    diagnostics.systemDnsServers.forEach { dns ->
                        DiagnosticRow("System DNS", dns)
                    }
                    diagnostics.warnings.forEach { warning ->
                        StatusLine(Icons.Filled.Warning, warning, JioStatusColors.warning)
                    }
                    diagnostics.troubleshootingSteps.forEach { step ->
                        StatusLine(Icons.Filled.ChevronRight, step, JioStatusColors.info)
                    }
                }
                state.discoveredHosts.forEach { host ->
                    DiagnosticRow("ADB host found", host)
                }
            }
        }

        // ------------------------------------------------------------------ action cards
        Text("Choose your starting point", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            ActionCard(
                title = "Stock set-top box",
                description = "No ADB yet. Start with the guided setup to unlock wireless debugging " +
                    "and back up the device before anything else.",
                icon = { Icon(Icons.Filled.Cable, contentDescription = null) },
                actionLabel = "Guided setup",
                modifier = Modifier.weight(1f),
                onAction = { onOpenSetup(state.selectedModel) },
            )
            ActionCard(
                title = "ADB already enabled",
                description = "Wireless debugging is on and the box is reachable. Jump straight to the " +
                    "1-Click setup runner or the everyday TV hub.",
                icon = { Icon(Icons.Filled.Link, contentDescription = null) },
                actionLabel = "Open setup runner",
                modifier = Modifier.weight(1f),
                enabled = state.adbState == AdbConnectionState.CONNECTED,
                onAction = { onOpenSetup(state.selectedModel) },
            )
        }
        if (state.adbState != AdbConnectionState.CONNECTED) {
            StatusLine(
                icon = Icons.Filled.LinkOff,
                text = state.adbMessage.ifBlank {
                    "No active Wireless ADB session. The setup runner needs one before it can change anything."
                },
                tint = JioStatusColors.neutral,
            )
        }

        // ------------------------------------------------------------------ troubleshooting
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Troubleshooting & factory reset", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Simulate the TV interface and rehearse a factory reset before " +
                                "you ever touch the real device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { troubleshootingExpanded = !troubleshootingExpanded }) {
                        Text(if (troubleshootingExpanded) "Hide" else "Show")
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (troubleshootingExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                        )
                    }
                }
                AnimatedVisibility(visible = troubleshootingExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvScreenSimulator(
                            state = simulatorState,
                            onScreenSelected = { screen ->
                                viewModel.appendFactoryResetMessage(
                                    "Simulator: switched to the '${screen.name.lowercase().replace('_', ' ')}' screen.",
                                )
                            },
                            onFactoryResetAction = { action ->
                                if (action == "erase") {
                                    viewModel.appendFactoryResetMessage(
                                        "Simulator: a factory reset erases all data and sideloaded apps, " +
                                            "and re-downloads the carrier firmware. It cannot be undone.",
                                    )
                                } else {
                                    viewModel.clearFactoryResetMessages()
                                }
                            },
                        )
                        state.factoryResetMessages.forEach { message ->
                            StatusLine(Icons.Filled.Info, message, JioStatusColors.info)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    viewModel.appendFactoryResetMessage(
                                        "Real device check: take a backup first (TV Hub → Backups) so the " +
                                            "original package and settings state can be restored.",
                                    )
                                },
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("How to back up first")
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "JioEnhance Mobile is an independent companion app. It is not affiliated with, " +
                "endorsed by, or supported by Reliance Jio.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun StatusLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: androidx.compose.ui.graphics.Color,
) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(text = text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ActionCard(
    title: String,
    description: String,
    icon: @Composable () -> Unit,
    actionLabel: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onAction: () -> Unit,
) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            icon()
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            Button(onClick = onAction, enabled = enabled) { Text(actionLabel) }
        }
    }
}
