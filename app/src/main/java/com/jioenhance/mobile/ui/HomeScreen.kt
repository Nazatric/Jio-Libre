package com.jioenhance.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Warning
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jioenhance.mobile.data.UnlockSnapshot

@Composable
fun HomeScreen(
    state: AppUiState,
    unlock: UnlockSnapshot,
    onNavigate: (String) -> Unit,
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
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
                            unlock.adbOpen -> "ADB open"
                            unlock.running -> "Unlock running"
                            state.adbConnected -> "ADB connected"
                            else -> "Idle"
                        },
                        active = unlock.running || state.adbConnected
                    )
                    Icon(Icons.Outlined.Lock, contentDescription = null)
                }
                Text(
                    text = "Take back the Jio box",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Wireless ADB unlock and the full stb-enhance suite, running " +
                        "entirely on this phone. No root, no PC and no LAN cable.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { onNavigate("UNLOCK") }) {
                        Text("Unlock ADB")
                    }
                    OutlinedButton(onClick = { onNavigate("SETUP") }) {
                        Text("Run setup")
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
                    Text("This phone", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { viewModel.refreshNetwork() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null)
                        Spacer(Modifier.height(0.dp))
                        Text("Refresh", modifier = Modifier.padding(start = 6.dp))
                    }
                }
                InfoRow("Wi-Fi address", state.lanIp ?: "Not found")
                InfoRow("Interface", state.lanInterface.ifBlank { "—" })
                if (state.vpnActive) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Outlined.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Text(
                            text = "A VPN is active. The address above is the physical Wi-Fi " +
                                "address, which is the one the STB must reach.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = "Put acs.oss.jio.com on this address with the NextDNS rewrite in Settings.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                        label = if (state.adbConnected) "Connected" else "Offline",
                        active = state.adbConnected
                    )
                }
                if (state.adbConnected) {
                    InfoRow("Model", state.adbModel)
                }
                OutlinedTextField(
                    value = stbIp,
                    onValueChange = { stbIp = it.trim() },
                    label = { Text("STB IP address") },
                    placeholder = { Text("192.168.1.20") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    text = "The STB IP is shown under Settings, Network on the TV. " +
                        "Wireless debugging must already be enabled by the unlock.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionTile(
                icon = Icons.Outlined.PlayArrow,
                title = "Remote",
                subtitle = "D-pad, media keys and text entry over ADB",
                onClick = { onNavigate("REMOTE") },
                modifier = Modifier.weight(1f)
            )
            ActionTile(
                icon = Icons.Outlined.ShoppingCart,
                title = "Apps",
                subtitle = "Validated APK downloads and installs",
                onClick = { onNavigate("APPS") },
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionTile(
                icon = Icons.Outlined.List,
                title = "Console",
                subtitle = "Raw shell, screenshots and quick commands",
                onClick = { onNavigate("CONSOLE") },
                modifier = Modifier.weight(1f)
            )
            ActionTile(
                icon = Icons.Outlined.Info,
                title = "Guide",
                subtitle = "The four steps from Wi-Fi to setup",
                onClick = { onNavigate("WIZARD") },
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.Build,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Everything is local to this phone and your LAN.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
