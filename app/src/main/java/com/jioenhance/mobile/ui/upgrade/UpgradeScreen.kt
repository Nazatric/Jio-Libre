@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.jioenhance.mobile.ui.upgrade

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jioenhance.mobile.adb.AdbConnectionState
import com.jioenhance.mobile.data.models.PhaseExecutionStatus
import com.jioenhance.mobile.data.models.SetupPreset
import com.jioenhance.mobile.data.models.StbAssetId
import com.jioenhance.mobile.ui.LocalAppContainer
import com.jioenhance.mobile.ui.components.InfoRow
import com.jioenhance.mobile.ui.components.JioCard
import com.jioenhance.mobile.ui.components.StatusPill
import com.jioenhance.mobile.ui.components.VerticalGap
import com.jioenhance.mobile.ui.components.WavyProgressBar
import com.jioenhance.mobile.ui.theme.JioStatusColors

/**
 * The upgrade tab: pick what you want, then press one button.
 */
@Composable
fun UpgradeScreen(
    modifier: Modifier = Modifier,
) {
    val container = LocalAppContainer.current
    val viewModel: UpgradeViewModel = viewModel(factory = UpgradeViewModel.factory(container))
    val state by viewModel.uiState.collectAsState()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            ConnectionCard(state = state, onHostChange = viewModel::updateHost, onConnect = viewModel::connect)
        }

        item {
            PresetCard(state = state, onSelect = viewModel::selectPreset)
        }

        item {
            OutlinedButton(
                onClick = viewModel::showCustomizeSheet,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Customise the apps",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (state.running || state.phaseResults.isNotEmpty()) {
            item {
                ProgressCard(state = state)
            }
        }

        if (state.error != null) {
            item {
                ErrorCard(message = state.error.orEmpty(), onDismiss = viewModel::dismissError)
            }
        }

        item {
            ActionCard(state = state, onRun = viewModel::backupAndUpgrade, onCancel = viewModel::cancel)
        }

        if (state.logs.isNotEmpty()) {
            item {
                LogCard(logs = state.logs)
            }
        }
    }

    if (state.showCustomizeSheet) {
        CustomiseSheet(state = state, onDismiss = viewModel::hideCustomizeSheet, onToggleAsset = viewModel::toggleAsset)
    }
}

@Composable
private fun ConnectionCard(
    state: UpgradeUiState,
    onHostChange: (String) -> Unit,
    onConnect: () -> Unit,
) {
    JioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "Connection", style = MaterialTheme.typography.titleMedium)
            StatusPill(
                text = when (state.connectionState) {
                    AdbConnectionState.CONNECTED -> "Online"
                    AdbConnectionState.CONNECTING -> "Linking"
                    AdbConnectionState.AUTH_REQUIRED -> "Confirm"
                    AdbConnectionState.FAILED -> "Failed"
                    AdbConnectionState.DISCONNECTED -> "Offline"
                },
                containerColor = if (state.isConnected) {
                    JioStatusColors.successContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                contentColor = if (state.isConnected) {
                    JioStatusColors.onSuccessContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        VerticalGap(10.dp)
        InfoRow(label = "Box", value = if (state.host.isBlank()) "Not set" else "${state.host}:${state.port}")
        if (state.connectionMessage.isNotBlank()) {
            InfoRow(label = "Status", value = state.connectionMessage)
        }
        if (!state.isConnected) {
            VerticalGap(12.dp)
            OutlinedTextField(
                value = state.host,
                onValueChange = onHostChange,
                label = { Text("Box address") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            )
            VerticalGap(10.dp)
            OutlinedButton(
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(text = "Connect", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun PresetCard(state: UpgradeUiState, onSelect: (SetupPreset) -> Unit) {
    JioCard {
        Text(text = "What should the upgrade do?", style = MaterialTheme.typography.titleMedium)
        VerticalGap(10.dp)
        SetupPreset.entries.forEach { preset ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .selectable(
                        selected = state.preset == preset,
                        onClick = { onSelect(preset) },
                    )
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = state.preset == preset,
                    onClick = { onSelect(preset) },
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = preset.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = preset.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgressCard(state: UpgradeUiState) {
    JioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (state.currentPhaseTitle.isBlank()) "Preparing" else state.currentPhaseTitle,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "${(state.progress * 100).toInt()}%",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        VerticalGap(12.dp)
        WavyProgressBar(progress = state.progress)
        if (state.backupSummary.isNotBlank()) {
            VerticalGap(10.dp)
            Text(
                text = state.backupSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.phaseResults.isNotEmpty()) {
            VerticalGap(14.dp)
            state.phaseResults.forEach { result ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = when (result.status) {
                            PhaseExecutionStatus.COMPLETED -> Icons.Rounded.CheckCircle
                            PhaseExecutionStatus.FAILED -> Icons.Rounded.ErrorOutline
                            else -> Icons.Rounded.PlayArrow
                        },
                        contentDescription = null,
                        tint = when (result.status) {
                            PhaseExecutionStatus.COMPLETED -> JioStatusColors.success
                            PhaseExecutionStatus.FAILED -> JioStatusColors.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${result.phaseNumber}. ${result.title}",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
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

@Composable
private fun ErrorCard(message: String, onDismiss: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = JioStatusColors.errorContainer,
        contentColor = JioStatusColors.onErrorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = message, style = MaterialTheme.typography.bodyMedium)
            VerticalGap(8.dp)
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(text = "Close", maxLines = 1)
            }
        }
    }
}

@Composable
private fun ActionCard(
    state: UpgradeUiState,
    onRun: () -> Unit,
    onCancel: () -> Unit,
) {
    JioCard {
        if (state.running) {
            Text(
                text = "Working…",
                style = MaterialTheme.typography.titleMedium,
            )
            VerticalGap(6.dp)
            Text(
                text = "A backup is taken first. Then every step is applied and checked.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VerticalGap(14.dp)
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(text = "Stop", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Button(
                onClick = onRun,
                enabled = state.isConnected,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (state.isConnected) "Back up and upgrade" else "Connect the box first",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            VerticalGap(8.dp)
            Text(
                text = "This takes a safety backup first, then runs ${state.preset.title}. " +
                    "You can undo the changes from the TV Hub.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LogCard(logs: List<String>) {
    JioCard {
        Text(text = "Details", style = MaterialTheme.typography.titleMedium)
        VerticalGap(8.dp)
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp),
        ) {
            LazyColumn(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(logs) { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomiseSheet(
    state: UpgradeUiState,
    onDismiss: () -> Unit,
    onToggleAsset: (StbAssetId) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text = "Apps to install", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "Everything else in the upgrade stays the same.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VerticalGap(6.dp)
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.heightIn(max = 380.dp),
            ) {
                items(
                    StbAssetId.entries.filter { it.selectableInPhase9 },
                    key = { it.name },
                ) { asset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .selectable(
                                selected = asset in state.selectedAssets,
                                onClick = { onToggleAsset(asset) },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = asset in state.selectedAssets,
                            onCheckedChange = { onToggleAsset(asset) },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = asset.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = asset.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            VerticalGap(8.dp)
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(text = "Done", maxLines = 1)
            }
        }
    }
}

/** A small dot used by the step header of the guide. */
@Composable
internal fun StepDot(active: Boolean, modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
        color = if (active) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        modifier = modifier.size(10.dp),
    ) {}
}
