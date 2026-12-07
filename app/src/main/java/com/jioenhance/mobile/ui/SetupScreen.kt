package com.jioenhance.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jioenhance.mobile.data.EnhanceOptionsCatalog
import com.jioenhance.mobile.data.EnhancePlan
import com.jioenhance.mobile.data.RunPreset
import com.jioenhance.mobile.data.SetupSnapshot
import com.jioenhance.mobile.data.StbCatalog

@Composable
fun SetupScreen(
    state: AppUiState,
    setup: SetupSnapshot,
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val options = viewModel.currentOptions()
    val plan = EnhancePlan.build(state.preset, options)
    val totalSteps = plan.sumOf { it.tasks.size }
    val visibleOptions = EnhanceOptionsCatalog.all.filter { it.isAvailableFor(state.preset) }

    ScreenContainer(modifier = modifier) {
        Text("Run the suite", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "The exact command sequence from stb-enhance, executed over wireless ADB. " +
                "Every switch below removes a real group of commands from the run.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        SectionLabel("Preset")
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            RunPreset.entries.forEachIndexed { index, preset ->
                SegmentedButton(
                    selected = state.preset == preset,
                    onClick = { viewModel.setPreset(preset) },
                    shape = SegmentedButtonDefaults.itemShape(index, RunPreset.entries.size),
                    enabled = !setup.running,
                    label = {
                        Text(
                            when (preset) {
                                RunPreset.FULL -> "Full"
                                RunPreset.VOICE_ONLY -> "Voice"
                                RunPreset.DEBLOAT_ONLY -> "Debloat"
                            }
                        )
                    }
                )
            }
        }
        Text(
            text = state.preset.subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "${plan.size} phases, $totalSteps steps with the switches below.",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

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
                    Text("Target", style = MaterialTheme.typography.titleMedium)
                    StatusPill(
                        label = if (state.adbConnected) state.adbModel else "Not connected",
                        active = state.adbConnected
                    )
                }
                InfoRow("STB address", state.stbIp.ifBlank { "not set" })
                InfoRow(
                    "Optional apps",
                    state.selectedApps.count { StbCatalog.optionalKeys.contains(it) }.toString()
                )
                ActionRow {
                    Button(
                        onClick = { viewModel.runSetup() },
                        enabled = !setup.running && plan.isNotEmpty()
                    ) {
                        Text("Run")
                    }
                    OutlinedButton(
                        onClick = { viewModel.cancelSetup() },
                        enabled = setup.running
                    ) {
                        Text("Cancel")
                    }
                    OutlinedButton(
                        onClick = { viewModel.resetSetupLog() },
                        enabled = !setup.running
                    ) {
                        Text("Reset log")
                    }
                    if (!state.adbConnected) {
                        OutlinedButton(onClick = { viewModel.connectAdb() }, enabled = !state.busy) {
                            Text("Connect")
                        }
                    }
                }
                Text(
                    text = if (state.adbConnected) {
                        "Press Run to start. Accept the debugging prompt on the TV if it appears."
                    } else {
                        "Run connects automatically using the STB IP. The address is learned " +
                            "when the STB contacts the unlock server."
                    },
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
                Text("What runs", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "These are the upstream choices for ${state.preset.title}. " +
                        "Nothing is hidden: turn a switch off and its phase disappears from the plan.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                visibleOptions.forEachIndexed { index, option ->
                    OptionSwitch(
                        title = option.title,
                        summary = option.summary,
                        checked = EnhanceOptionsCatalog.valueOf(options, option.key),
                        enabled = !setup.running,
                        onCheckedChange = {
                            viewModel.setEnhanceOption(option.key, it)
                        }
                    )
                    if (index != visibleOptions.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
                if (state.preset == RunPreset.FULL) {
                    Text(
                        text = "Optional apps are chosen on the Apps screen. Required apps are " +
                            "always part of the full and voice presets.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (setup.running || setup.finished) {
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
                        Text(
                            text = if (setup.running) "Running" else "Finished",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "${setup.completedTasks} / ${setup.totalTasks}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LinearProgressIndicator(
                        progress = { setup.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (setup.running && setup.taskLabel.isNotBlank()) {
                        Text(
                            text = setup.taskLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    setup.error?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    setup.phaseTitles.forEachIndexed { index, title ->
                        val active = setup.running && index == setup.phaseIndex
                        val done = index < setup.phaseIndex ||
                            (setup.finished && index <= setup.phaseIndex)
                        StepMarker(
                            number = index + 1,
                            title = title,
                            detail = when {
                                active -> setup.taskLabel.ifBlank { "In progress" }
                                done -> "Done"
                                else -> "Waiting"
                            },
                            state = when {
                                active -> StepState.ACTIVE
                                done -> StepState.DONE
                                else -> StepState.TODO
                            }
                        )
                    }
                }
            }
        }

        if (setup.failures.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Steps that reported an error", style = MaterialTheme.typography.titleMedium)
                    setup.failures.take(12).forEach { failure ->
                        Text(text = "• $failure", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        text = "Most failures are a package that is already removed or a " +
                            "permission the firmware does not expose. The run continues.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        SectionLabel("Run log")
        LogPane(
            lines = setup.log,
            maxHeight = 340.dp,
            emptyText = "The phase log appears here once a run starts."
        )
    }
}
