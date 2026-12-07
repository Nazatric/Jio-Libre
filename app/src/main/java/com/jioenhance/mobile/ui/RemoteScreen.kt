package com.jioenhance.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    var text by remember { mutableStateOf("") }

    ScreenContainer(modifier = modifier) {
        Text("Remote", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Sends key events and text to the focused STB app through ADB input.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Spacer(Modifier.size(56.dp))
                    DpadButton(Icons.Outlined.KeyboardArrowUp, "Up") { viewModel.sendKey(19) }
                    Spacer(Modifier.size(56.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DpadButton(Icons.Outlined.KeyboardArrowLeft, "Left") { viewModel.sendKey(21) }
                    FilledIconButton(
                        onClick = { viewModel.sendKey(23) },
                        modifier = Modifier.size(56.dp)
                    ) {
                        Text("OK", style = MaterialTheme.typography.labelMedium)
                    }
                    DpadButton(Icons.Outlined.KeyboardArrowRight, "Right") { viewModel.sendKey(22) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Spacer(Modifier.size(56.dp))
                    DpadButton(Icons.Outlined.KeyboardArrowDown, "Down") { viewModel.sendKey(20) }
                    Spacer(Modifier.size(56.dp))
                }
            }
        }

        SectionLabel("Navigation")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AssistChip(onClick = { viewModel.sendKey(4) }, label = { Text("Back") })
            AssistChip(onClick = { viewModel.sendKey(3) }, label = { Text("Home") })
            AssistChip(onClick = { viewModel.sendKey(82) }, label = { Text("Menu") })
            AssistChip(onClick = { viewModel.sendKey(26) }, label = { Text("Power") })
            AssistChip(onClick = { viewModel.sendKey(176) }, label = { Text("Settings") })
            AssistChip(onClick = { viewModel.sendKey(165) }, label = { Text("Info") })
        }

        SectionLabel("Volume and playback")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AssistChip(onClick = { viewModel.sendKey(24) }, label = { Text("Vol +") })
            AssistChip(onClick = { viewModel.sendKey(25) }, label = { Text("Vol -") })
            AssistChip(onClick = { viewModel.sendKey(164) }, label = { Text("Mute") })
            AssistChip(onClick = { viewModel.sendKey(88) }, label = { Text("Previous") })
            AssistChip(onClick = { viewModel.sendKey(85) }, label = { Text("Play / pause") })
            AssistChip(onClick = { viewModel.sendKey(87) }, label = { Text("Next") })
            AssistChip(onClick = { viewModel.sendKey(89) }, label = { Text("Rewind") })
            AssistChip(onClick = { viewModel.sendKey(90) }, label = { Text("Fast forward") })
        }

        SectionLabel("Text entry")
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Text to type") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            viewModel.sendText(text)
                            text = ""
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        viewModel.sendText(text)
                        text = ""
                    },
                    enabled = text.isNotBlank()
                ) {
                    Text("Send text")
                }
            }
        }

        SectionLabel("Open app")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AssistChip(
                onClick = { viewModel.launchPackage("com.klevico.monet") },
                label = { Text("Monet") }
            )
            AssistChip(
                onClick = { viewModel.launchPackage("org.smarttube.stable") },
                label = { Text("SmartTube") }
            )
            AssistChip(
                onClick = { viewModel.launchPackage("com.jtv.tv") },
                label = { Text("JTV") }
            )
            AssistChip(
                onClick = { viewModel.launchPackage("com.jio.myjio") },
                label = { Text("MyJio") }
            )
        }
    }
}

@Composable
private fun DpadButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(56.dp)
    ) {
        Icon(icon, contentDescription = description)
    }
}
