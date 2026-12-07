package com.jioenhance.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsoleScreen(
    state: AppUiState,
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    var command by remember { mutableStateOf("") }
    val context = LocalContext.current

    fun submit() {
        if (command.isNotBlank()) {
            viewModel.runConsole(command)
            command = ""
        }
    }

    ScreenContainer(modifier = modifier) {
        Text("Console", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Raw shell on the STB. Commands run exactly as typed.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    label = { Text("Command") },
                    placeholder = { Text("getprop ro.product.model") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() }),
                    modifier = Modifier.fillMaxWidth()
                )
                ActionRow {
                    Button(onClick = { submit() }, enabled = state.adbConnected) {
                        Text("Run")
                    }
                    OutlinedButton(
                        onClick = { viewModel.captureScreenshot() },
                        enabled = state.adbConnected
                    ) {
                        Text("Screenshot")
                    }
                    OutlinedButton(
                        onClick = { viewModel.clearConsole() },
                        enabled = state.console.isNotBlank()
                    ) {
                        Text("Clear")
                    }
                    OutlinedButton(
                        onClick = { copyText(context, state.console) },
                        enabled = state.console.isNotBlank()
                    ) {
                        Text("Copy output")
                    }
                }
                if (!state.adbConnected) {
                    Text(
                        text = "Connect to the STB from Home or run the unlock first.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                state.screenshotPath?.let { path ->
                    Text(
                        text = "Saved: $path",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        SectionLabel("Quick commands")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "Model" to "getprop ro.product.model",
                "Android" to "getprop ro.build.version.release",
                "Jio packages" to "pm list packages | grep jio",
                "Monet info" to "dumpsys package com.klevico.monet | head -n 20",
                "Listeners" to "settings get secure enabled_notification_listeners",
                "Storage" to "df -h /data"
            ).forEach { (label, quick) ->
                AssistChip(
                    onClick = { viewModel.runConsole(quick) },
                    enabled = state.adbConnected,
                    label = { Text(label) }
                )
            }
        }

        SectionLabel("Output")
        LogPane(
            lines = state.console.lines().filter { it.isNotBlank() },
            maxHeight = 400.dp,
            emptyText = "Run a command to see its output."
        )
    }
}
