package com.jioenhance.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jioenhance.mobile.data.UnlockSnapshot

@Composable
fun WizardScreen(
    state: AppUiState,
    unlock: UnlockSnapshot,
    viewModel: MainViewModel,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val networkReady = !state.lanIp.isNullOrBlank()
    val dnsReady = state.nextDnsProfile.isNotBlank() && state.nextDnsKey.isNotBlank()
    val adbReady = state.adbConnected

    ScreenContainer(modifier = modifier) {
        Text("Guided setup", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Four steps, all on this phone. The STB needs to be on the same Wi-Fi " +
                "network and must already have wireless debugging available.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        WizardStep(
            number = 1,
            title = "Same Wi-Fi network",
            detail = if (networkReady) {
                "This phone is ${state.lanIp} on ${state.lanInterface}."
            } else {
                "No Wi-Fi IPv4 address found. Connect to Wi-Fi first."
            },
            state = if (networkReady) StepState.DONE else StepState.ACTIVE
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { viewModel.refreshNetwork() }) {
                    Text("Refresh")
                }
                OutlinedButton(onClick = { onNavigate("SETTINGS") }) {
                    Text("Network settings")
                }
            }
        }

        WizardStep(
            number = 2,
            title = "DNS rewrite",
            detail = if (dnsReady) {
                "NextDNS profile saved. Apply the rewrite so acs.oss.jio.com resolves to " +
                    "${state.lanIp ?: "this phone"}."
            } else {
                "Add your NextDNS profile ID and API key, then apply the rewrite."
            },
            state = if (dnsReady) StepState.DONE else StepState.TODO
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { viewModel.applyNextDns() },
                    enabled = dnsReady && !state.busy
                ) {
                    Text("Apply rewrite")
                }
                OutlinedButton(onClick = { onNavigate("SETTINGS") }) {
                    Text("NextDNS settings")
                }
            }
        }

        WizardStep(
            number = 3,
            title = "Unlock ADB",
            detail = when {
                unlock.adbOpen -> "ADB is open on ${unlock.stbIp ?: state.stbIp}."
                unlock.running -> "Server is listening. Reconnect the STB so it contacts the ACS."
                else -> "Select your model and start the CWMP server on this phone."
            },
            state = when {
                unlock.adbOpen -> StepState.DONE
                unlock.running -> StepState.ACTIVE
                else -> StepState.TODO
            }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { viewModel.startUnlock() }, enabled = !unlock.running) {
                    Text("Start unlock")
                }
                OutlinedButton(onClick = { onNavigate("UNLOCK") }) {
                    Text("Unlock details")
                }
            }
        }

        WizardStep(
            number = 4,
            title = "Run the suite",
            detail = if (adbReady) {
                "Connected to ${state.adbModel}. Pick a preset and run it."
            } else {
                "Once port 5555 is open, connect and run the full or debloat preset."
            },
            state = if (adbReady) StepState.ACTIVE else StepState.TODO
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { viewModel.connectAdb() }, enabled = !state.busy) {
                    Text("Connect ADB")
                }
                OutlinedButton(onClick = { onNavigate("SETUP") }) {
                    Text("Open setup")
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("If the STB never contacts the server", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Reboot the STB or toggle its network connection. The CWMP client " +
                        "caches DNS, so a cold boot is the reliable way to make it resolve " +
                        "acs.oss.jio.com again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun WizardStep(
    number: Int,
    title: String,
    detail: String,
    state: StepState,
    actions: @Composable () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StepMarker(
                number = number,
                title = title,
                detail = detail,
                state = state
            )
            actions()
        }
    }
}
