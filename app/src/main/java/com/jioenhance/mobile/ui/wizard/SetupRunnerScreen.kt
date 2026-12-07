package com.jioenhance.mobile.ui.wizard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import com.jioenhance.mobile.adb.AdbConnectionState
import com.jioenhance.mobile.data.models.PhaseExecutionStatus
import com.jioenhance.mobile.data.models.SetupPreset
import com.jioenhance.mobile.data.models.StbAssetId
import com.jioenhance.mobile.data.models.StbPackageCatalog
import com.jioenhance.mobile.ui.LocalAppContainer
import com.jioenhance.mobile.ui.theme.JioStatusColors

/**
 * Screen 3 — 1-Click `stb-enhance` setup runner.
 */
@Composable
fun SetupRunnerScreen(
    onOpenHub: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = LocalAppContainer.current
    val viewModel: SetupRunnerViewModel = viewModel(factory = SetupRunnerViewModel.factory(container))
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("1-Click setup runner", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Every change is verified on the device, protected system packages are never " +
                "touched, and everything that was applied can be restored from the TV hub.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // --------------------------------------------------------------- connect
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. Connect over Wireless ADB", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.host,
                        onValueChange = viewModel::updateHost,
                        label = { Text("STB IP") },
                        singleLine = true,
                        modifier = Modifier.weight(2f),
                    )
                    OutlinedTextField(
                        value = state.port,
                        onValueChange = viewModel::updatePort,
                        label = { Text("Port") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = viewModel::connect,
                        enabled = state.connectionState != AdbConnectionState.CONNECTING,
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Connect")
                    }
                    OutlinedButton(
                        onClick = viewModel::disconnect,
                        enabled = state.connectionState == AdbConnectionState.CONNECTED,
                    ) {
                        Icon(Icons.Filled.Cancel, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Disconnect")
                    }
                }
                if (state.connectionMessage.isNotBlank()) {
                    Text(
                        text = state.connectionMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (state.connectionState) {
                            AdbConnectionState.CONNECTED -> JioStatusColors.success
                            AdbConnectionState.FAILED -> JioStatusColors.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                if (state.connectionState == AdbConnectionState.CONNECTED) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = JioStatusColors.success,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            "Connected to ${state.host}:${state.port}. Your phone's ADB identity is trusted.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        // --------------------------------------------------------------- preset
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("2. Choose a preset", style = MaterialTheme.typography.titleMedium)
                SetupPreset.entries.forEach { preset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = state.preset == preset,
                                onClick = { viewModel.selectPreset(preset) },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = state.preset == preset,
                            onClick = { viewModel.selectPreset(preset) },
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(preset.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = preset.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // --------------------------------------------------------------- packages
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("3. Preinstalled apps to remove", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Protected core packages are listed for reference only and cannot be selected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                StbPackageCatalog.KNOWN_PACKAGES
                    .filter { it.tier != com.jioenhance.mobile.data.models.PackageSafetyTier.PROTECTED_SYSTEM }
                    .forEach { pkg ->
                        val protection = StbPackageCatalog.protectionReason(pkg.packageName)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = pkg.packageName in state.selectedPackages,
                                    enabled = protection == null,
                                    onClick = { viewModel.togglePackage(pkg.packageName) },
                                )
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = pkg.packageName in state.selectedPackages,
                                enabled = protection == null,
                                onCheckedChange = { viewModel.togglePackage(pkg.packageName) },
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pkg.displayName, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = pkg.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = state.optInAccessibility,
                            onClick = { viewModel.setOptInAccessibility(!state.optInAccessibility) },
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = state.optInAccessibility,
                        onCheckedChange = { viewModel.setOptInAccessibility(it) },
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Instant volume ramp (disable accessibility)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Opt-in only. Your currently enabled accessibility services are read first " +
                                "and can be restored from the TV hub at any time.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // --------------------------------------------------------------- assets
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("4. Apps to sideload", style = MaterialTheme.typography.titleMedium)
                StbAssetId.entries
                    .filter { it.selectableInPhase9 }
                    .forEach { asset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = asset in state.selectedAssets,
                                    onClick = { viewModel.toggleAsset(asset) },
                                )
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = asset in state.selectedAssets,
                                onCheckedChange = { viewModel.toggleAsset(asset) },
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(asset.displayName, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = asset.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                HorizontalDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = viewModel::downloadRequiredAssets,
                        enabled = !state.downloading,
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Download required files")
                    }
                }
                if (state.downloading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                state.downloadProgress.forEach { (name, fraction) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(name, style = MaterialTheme.typography.bodySmall)
                        Text("${(fraction * 100).toInt()} %", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    text = "Binaries are fetched from the upstream project at run time and are never " +
                        "bundled into this app, because the project does not grant redistribution rights.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // --------------------------------------------------------------- backup + run
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("5. Safety backup and run", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = state.backupLabel,
                    onValueChange = { value -> viewModel.updateBackupLabel(value) },
                    label = { Text("Backup label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = viewModel::createSafetyBackup) {
                        Icon(Icons.Filled.Save, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Create safety backup")
                    }
                    Button(
                        onClick = viewModel::startRun,
                        enabled = !state.running &&
                            state.connectionState == AdbConnectionState.CONNECTED,
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Start run")
                    }
                    OutlinedButton(
                        onClick = viewModel::cancelRun,
                        enabled = state.running,
                    ) {
                        Icon(Icons.Filled.Cancel, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Cancel")
                    }
                }
                if (!state.backupCreated) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = JioStatusColors.warning,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            "No safety backup was taken yet. It is strongly recommended: the backup stores " +
                                "the package list and the settings so everything can be restored.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (state.running) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // --------------------------------------------------------------- progress
        if (state.phaseResults.isNotEmpty() || state.running) {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Phase progress", style = MaterialTheme.typography.titleMedium)
                    state.phaseResults.forEach { result ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = when (result.status) {
                                    PhaseExecutionStatus.COMPLETED -> Icons.Filled.CheckCircle
                                    PhaseExecutionStatus.FAILED -> Icons.Filled.Error
                                    PhaseExecutionStatus.PARTIAL -> Icons.Filled.Warning
                                    PhaseExecutionStatus.SKIPPED -> Icons.Filled.Cancel
                                    else -> Icons.Filled.PlayArrow
                                },
                                contentDescription = null,
                                tint = when (result.status) {
                                    PhaseExecutionStatus.COMPLETED -> JioStatusColors.success
                                    PhaseExecutionStatus.FAILED -> JioStatusColors.error
                                    PhaseExecutionStatus.PARTIAL -> JioStatusColors.warning
                                    else -> MaterialTheme.colorScheme.outline
                                },
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Phase ${result.phaseNumber}: ${result.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = result.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // --------------------------------------------------------------- logs
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Live log", style = MaterialTheme.typography.titleMedium)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 320.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    LazyColumn(modifier = Modifier.padding(8.dp)) {
                        items(state.logs) { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            }
        }

        // --------------------------------------------------------------- summary
        state.summary?.let { summary ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JioStatusColors.successContainer),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Run finished",
                        style = MaterialTheme.typography.titleMedium,
                        color = JioStatusColors.onSuccessContainer,
                    )
                    summary.results.forEach { result ->
                        Text(
                            text = "Phase ${result.phaseNumber} — ${result.status.name}: ${result.summary}",
                            style = MaterialTheme.typography.bodySmall,
                            color = JioStatusColors.onSuccessContainer,
                        )
                    }
                    if (summary.monetHomeVerified) {
                        Text(
                            text = "Press Home on your remote — Monet Launcher is ready!",
                            style = MaterialTheme.typography.titleMedium,
                            color = JioStatusColors.onSuccessContainer,
                        )
                    }
                    if (summary.reversibleActions.isNotEmpty()) {
                        Text(
                            text = "${summary.reversibleActions.size} change(s) can be reverted from the TV hub.",
                            style = MaterialTheme.typography.bodySmall,
                            color = JioStatusColors.onSuccessContainer,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = viewModel::retryRun) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Run again")
                        }
                        Button(onClick = onOpenHub) { Text("Open the TV hub") }
                    }
                }
            }
        }

        state.error?.let { error ->
            AlertDialog(
                onDismissRequest = viewModel::dismissError,
                title = { Text("Run interrupted") },
                text = { Text(error) },
                confirmButton = {
                    TextButton(onClick = viewModel::dismissError) { Text("Dismiss") }
                },
            )
        }
    }

    if (state.showAuthSimulator) {
        AlertDialog(
            onDismissRequest = viewModel::dismissAuthSimulator,
            icon = { Icon(Icons.Filled.CheckCircle, contentDescription = null) },
            title = { Text("Allow USB debugging?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "The real prompt appears on your television. This rehearsal shows exactly what " +
                            "it says so you know what to accept.",
                    )
                    Text(
                        "The SHA-1 fingerprint of the key that wants to connect is shown on the TV. " +
                            "Only accept it when you started the connection yourself.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Your phone keeps one persistent RSA identity, so this prompt normally appears " +
                            "only once per set-top box.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::onAuthSimulatorAccepted) { Text("Accept") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::onAuthSimulatorRejected) { Text("Reject") }
            },
        )
    }
}
