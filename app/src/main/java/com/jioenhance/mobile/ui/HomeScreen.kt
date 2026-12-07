package com.jioenhance.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jioenhance.mobile.data.UnlockSnapshot

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    state: AppUiState,
    unlock: UnlockSnapshot,
    onNavigate: (String) -> Unit,
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { viewModel.refreshNetwork() }
    val phoneReady = !state.lanIp.isNullOrBlank()
    val dnsReady = state.nextDnsVerified
    val serverReady = unlock.running
    val adbReady = state.adbConnected
    val hotspot = state.lanInterface.startsWith("ap")

    val headline = when {
        adbReady -> "Your STB is connected"
        unlock.adbOpen -> "ADB is open on the TV"
        serverReady -> "Waiting for the TV to check in"
        dnsReady -> "Start the unlock server"
        phoneReady -> "Point the TV at this phone"
        else -> "Turn on the phone hotspot"
    }
    val detail = when {
        adbReady -> "Pick a preset and run the full stb-enhance suite over wireless ADB."
        unlock.adbOpen -> "Accept the debugging prompt on the TV, then connect from this phone."
        serverReady -> "Cold boot the STB (unplug its power for five seconds). The live stage is below."
        dnsReady -> "The rewrite is live. Start the server, then cold boot the STB."
        phoneReady -> "Open the guide and set the TV's Private DNS to your NextDNS profile."
        else -> "Android shares the hotspot address only while tethering is on."
    }

    ScreenContainer(modifier = modifier) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        label = when {
                            adbReady -> "ADB connected"
                            unlock.adbOpen -> "ADB open"
                            serverReady -> "Server listening"
                            else -> "Not started"
                        },
                        active = adbReady || unlock.adbOpen || serverReady
                    )
                    Text("Jio Libre", style = MaterialTheme.typography.labelLarge)
                }
                Text(headline, style = MaterialTheme.typography.headlineMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium)

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    JourneyChip("Phone", phoneReady)
                    JourneyChip("DNS", dnsReady)
                    JourneyChip("Server", serverReady)
                    JourneyChip("ADB", adbReady)
                }

                ActionRow {
                    Button(
                        onClick = {
                            when {
                                adbReady -> onNavigate("SETUP")
                                unlock.adbOpen -> {
                                    viewModel.setStbIp(unlock.stbIp ?: state.stbIp)
                                    viewModel.connectAdb()
                                }
                                serverReady -> onNavigate("UNLOCK")
                                dnsReady -> {
                                    viewModel.startUnlock()
                                    onNavigate("UNLOCK")
                                }
                                phoneReady -> onNavigate("WIZARD")
                                else -> openSystemSettings(
                                    context,
                                    SystemActions.TETHER_SETTINGS
                                )
                            }
                        }
                    ) {
                        Text(
                            when {
                                adbReady -> "Run the suite"
                                unlock.adbOpen -> "Connect ADB"
                                serverReady -> "Open live status"
                                dnsReady -> "Start unlock"
                                phoneReady -> "Open the guide"
                                else -> "Hotspot settings"
                            }
                        )
                    }
                    OutlinedButton(onClick = { onNavigate("WIZARD") }) {
                        Text("Guided setup")
                    }
                }
            }
        }

        if (serverReady) {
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
                        Text("Live unlock stage", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Stage ${unlock.stage} of 5",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LinearStage(unlock)
                    if (unlock.logs.isNotEmpty()) {
                        Text(
                            text = unlock.logs.last(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3
                        )
                    }
                    ActionRow {
                        OutlinedButton(onClick = { onNavigate("UNLOCK") }) {
                            Text("Details and log")
                        }
                        OutlinedButton(onClick = { viewModel.stopUnlock() }) {
                            Text("Stop server")
                        }
                    }
                }
            }
        }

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
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null)
                        Text(
                            if (hotspot) "Phone hotspot" else "Phone network",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    TextButton(onClick = { viewModel.refreshNetwork() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null)
                        Text("Refresh", modifier = Modifier.padding(start = 6.dp))
                    }
                }
                if (phoneReady) {
                    CopyableValue(
                        label = if (hotspot) "Hotspot address" else "Wi-Fi address",
                        value = state.lanIp.orEmpty()
                    )
                    InfoRow("Interface", state.lanInterface.ifBlank { "—" })
                    Text(
                        text = if (hotspot) {
                            "The STB must be connected to this hotspot. NextDNS sends " +
                                "acs.oss.jio.com to this address."
                        } else {
                            "The STB must be on the same network. If you use the phone " +
                                "hotspot, turn it on so the app can see the ap0 address."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = "No hotspot or Wi-Fi IPv4 address yet. Turn on the hotspot " +
                            "that the STB is connected to, then tap Refresh.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (state.vpnActive) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Text(
                            text = "A VPN is active. The address above is the physical " +
                                "interface, which is the one the STB must reach.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                ActionRow {
                    OutlinedButton(
                        onClick = {
                            openSystemSettings(context, SystemActions.TETHER_SETTINGS)
                        }
                    ) {
                        Text("Hotspot settings")
                    }
                    OutlinedButton(onClick = { onNavigate("SETTINGS") }) {
                        Icon(Icons.Outlined.Settings, contentDescription = null)
                        Text("NextDNS", modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        }

        var stbIp by remember(state.stbIp) { mutableStateOf(state.stbIp) }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Your STB", style = MaterialTheme.typography.titleMedium)
                    StatusPill(
                        label = when {
                            state.adbConnected -> "Connected"
                            state.stbPortOpen == true -> "Port 5555 open"
                            state.stbPortOpen == false -> "Port closed"
                            else -> "Not checked"
                        },
                        active = state.adbConnected || state.stbPortOpen == true
                    )
                }
                if (state.adbConnected) {
                    InfoRow("Model", state.adbModel)
                }
                OutlinedTextField(
                    value = stbIp,
                    onValueChange = { stbIp = it.trim() },
                    label = { Text("STB IP address") },
                    placeholder = { Text("10.84.190.108") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                ActionRow {
                    Button(
                        onClick = {
                            viewModel.setStbIp(stbIp)
                            viewModel.connectAdb()
                        },
                        enabled = !state.busy
                    ) {
                        Text(if (state.adbConnected) "Reconnect" else "Connect")
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.setStbIp(stbIp)
                            viewModel.testAdbPort()
                        }
                    ) {
                        Text("Test port 5555")
                    }
                    if (state.adbConnected) {
                        TextButton(onClick = { viewModel.disconnectAdb() }) {
                            Text("Disconnect")
                        }
                    }
                }
                Text(
                    text = "The app learns the STB address automatically when the TV contacts " +
                        "the unlock server. You can also type the address shown on the TV under " +
                        "Settings, Network.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ActionTile(
                icon = Icons.Outlined.PlayArrow,
                title = "Remote",
                subtitle = "D-pad, media keys and text over ADB",
                onClick = { onNavigate("REMOTE") },
                modifier = Modifier.fillMaxWidth(0.48f)
            )
            ActionTile(
                icon = Icons.Outlined.ShoppingCart,
                title = "Apps",
                subtitle = "Download and install validated APKs",
                onClick = { onNavigate("APPS") },
                modifier = Modifier.fillMaxWidth(0.48f)
            )
            ActionTile(
                icon = Icons.Outlined.List,
                title = "Console",
                subtitle = "Raw shell and screenshots",
                onClick = { onNavigate("CONSOLE") },
                modifier = Modifier.fillMaxWidth(0.48f)
            )
            ActionTile(
                icon = Icons.Outlined.Build,
                title = "Suite",
                subtitle = "Every upstream phase, with switches",
                onClick = { onNavigate("SETUP") },
                modifier = Modifier.fillMaxWidth(0.48f)
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "No root, no PC and no bootloader changes. Everything stays on " +
                    "this phone and your hotspot.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun JourneyChip(label: String, done: Boolean) {
    StatusPill(label = label, active = done)
}

@Composable
private fun LinearStage(unlock: UnlockSnapshot) {
    val labels = listOf("Server", "TLS", "Inform", "Flags", "ADB")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        labels.forEachIndexed { index, label ->
            val stage = index + 1
            val active = unlock.stage >= stage
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { if (active) 1f else 0f },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
