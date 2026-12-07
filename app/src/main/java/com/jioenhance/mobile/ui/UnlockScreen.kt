package com.jioenhance.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jioenhance.mobile.data.StbModel
import com.jioenhance.mobile.data.UnlockSnapshot

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UnlockScreen(
    state: AppUiState,
    unlock: UnlockSnapshot,
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    ScreenContainer(modifier = modifier) {
        Text(
            text = "TR-069 unlock",
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            text = "The phone answers acs.oss.jio.com over TLS on 8443, 9443 and 7443, then " +
                "sends USBDebugging, DebugValidityDate and FOTA.Disable as separate RPCs. " +
                "The STB opens ADB on 5555.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        SectionLabel("STB model")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StbModel.entries.forEach { model ->
                FilterChip(
                    selected = state.model == model,
                    onClick = { viewModel.setModel(model) },
                    enabled = !unlock.running,
                    label = { Text(model.display) }
                )
            }
        }
        Text(
            text = state.model.detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "TLS chain: ${unlock.chain?.label ?: state.model.chain.label}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state.model.preserveTr069ByDefault) {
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
                    text = "On JHS hardware com.jio.tr069client reopens ADB on every cold " +
                        "boot. Keep it enabled unless you have another boot-start method.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Server", style = MaterialTheme.typography.titleMedium)
                    StatusPill(
                        label = if (unlock.running) "Listening" else "Stopped",
                        active = unlock.running
                    )
                }
                StepMarker(
                    number = 1,
                    title = "TLS listeners",
                    detail = if (unlock.ports.isEmpty()) {
                        "8443, 9443 and 7443 will be bound on this phone"
                    } else {
                        "${unlock.ports.joinToString(", ")} bound on this phone"
                    },
                    state = stageState(unlock, 1)
                )
                StepMarker(
                    number = 2,
                    title = "TLS handshake",
                    detail = if (unlock.stage >= UnlockSnapshot.STAGE_TLS) {
                        "The STB accepted ${unlock.chain?.label ?: state.model.chain.label}"
                    } else {
                        "Waiting for the STB to trust " +
                            (unlock.chain?.label ?: state.model.chain.label)
                    },
                    state = stageState(unlock, 2)
                )
                StepMarker(
                    number = 3,
                    title = "Inform",
                    detail = "CWMP session opened by the STB",
                    state = stageState(unlock, 3)
                )
                StepMarker(
                    number = 4,
                    title = "Flags injected",
                    detail = "USBDebugging, DebugValidityDate, FOTA.Disable",
                    state = stageState(unlock, 4)
                )
                StepMarker(
                    number = 5,
                    title = "ADB open",
                    detail = "Port 5555 answers on the STB",
                    state = stageState(unlock, 5)
                )

                ActionRow {
                    Button(
                        onClick = { viewModel.startUnlock() },
                        enabled = !unlock.running
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                        Text("Start", modifier = Modifier.padding(start = 6.dp))
                    }
                    OutlinedButton(
                        onClick = { viewModel.restartUnlock() }
                    ) {
                        Text("Restart")
                    }
                    OutlinedButton(
                        onClick = { viewModel.stopUnlock() },
                        enabled = unlock.running
                    ) {
                        Text("Stop")
                    }
                }
                if (unlock.tlsRejections > 0 && !unlock.adbOpen) {
                    Text(
                        text = "The TV rejected this certificate chain. Restart with the other " +
                            "chain; the app also swaps automatically after two rejections.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    ActionRow {
                        OutlinedButton(
                            onClick = { viewModel.restartUnlock(state.model.alternateChain) }
                        ) {
                            Text("Use ${state.model.alternateChain.label}")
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
                Text("Session", style = MaterialTheme.typography.titleMedium)
                InfoRow("Ports", if (unlock.ports.isEmpty()) "—" else unlock.ports.joinToString(", "))
                InfoRow("STB address", unlock.stbIp ?: state.stbIp.ifBlank { "waiting" })
                InfoRow("TLS rejections", unlock.tlsRejections.toString())
                InfoRow("Chain", unlock.chain?.label ?: state.model.chain.label)
                unlock.lastError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        if (unlock.patchedFirmwareSuspected) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(Icons.Outlined.Warning, contentDescription = null)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Both chains rejected", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Firmware STB-JHSD200-11.4.5 (Nov 2026) and newer rejects the " +
                                "TR-069 chain itself (TLS alert 48). Check Settings, About on the TV.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }

        ActionRow {
            OutlinedButton(onClick = { viewModel.testAdbPort() }) {
                Text("Test ADB port")
            }
            OutlinedButton(onClick = { viewModel.connectAdb() }, enabled = !state.busy) {
                Text("Connect ADB")
            }
            OutlinedButton(onClick = { copyText(context, unlock.logs.joinToString("\n")) }) {
                Text("Copy log")
            }
        }

        SectionLabel("Live log")
        LogPane(lines = unlock.logs, maxHeight = 300.dp, emptyText = "Start the server, then reboot or reconnect the STB.")
    }
}

private fun stageState(unlock: UnlockSnapshot, threshold: Int): StepState = when {
    unlock.stage >= threshold -> StepState.DONE
    unlock.running && unlock.stage == threshold - 1 -> StepState.ACTIVE
    else -> StepState.TODO
}
