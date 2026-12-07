package com.jioenhance.mobile.ui.hub

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jioenhance.mobile.ui.LocalAppContainer
import com.jioenhance.mobile.ui.theme.JioStatusColors

/**
 * Screen 4 — the everyday TV hub.
 */
@Composable
fun EverydayHubScreen(modifier: Modifier = Modifier) {
    val container = LocalAppContainer.current
    val viewModel: EverydayHubViewModel = viewModel(factory = EverydayHubViewModel.factory(container))
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.sideloadApk(uri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshBackups()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Everyday TV hub", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Control the set-top box from your phone, sideload an APK, look up the documented " +
                "voice commands and recover a misconfigured device.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // --------------------------------------------------------------- virtual remote
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Virtual TV remote", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    RemoteButton(
                        icon = Icons.Filled.Home,
                        description = "Home",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_HOME, "Home") },
                    )
                    RemoteButton(
                        icon = Icons.Filled.ArrowBack,
                        description = "Back",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_BACK, "Back") },
                    )
                    RemoteButton(
                        icon = Icons.Filled.Apps,
                        description = "Recents",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_APP_SWITCH, "Recents") },
                    )
                    RemoteButton(
                        icon = Icons.Filled.Settings,
                        description = "Settings",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_SETTINGS, "Settings") },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RemoteButton(
                        icon = Icons.Filled.KeyboardArrowUp,
                        description = "Up",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_UP, "Up") },
                    )
                    RemoteButton(
                        icon = Icons.Filled.KeyboardArrowLeft,
                        description = "Left",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_LEFT, "Left") },
                    )
                    RemoteButton(
                        icon = Icons.Filled.KeyboardArrowRight,
                        description = "Right",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_RIGHT, "Right") },
                    )
                    RemoteButton(
                        icon = Icons.Filled.KeyboardArrowDown,
                        description = "Down",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_DOWN, "Down") },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_PLAY, "Play") },
                        modifier = Modifier.weight(1f),
                    ) { Text("Play") }
                    OutlinedButton(
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_PAUSE, "Pause") },
                        modifier = Modifier.weight(1f),
                    ) { Text("Pause") }
                    OutlinedButton(
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_REWIND, "Rewind") },
                        modifier = Modifier.weight(1f),
                    ) { Text("Rewind") }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_PREVIOUS, "Previous") },
                        modifier = Modifier.weight(1f),
                    ) { Text("Previous") }
                    OutlinedButton(
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_FAST_FORWARD, "Fast forward") },
                        modifier = Modifier.weight(1f),
                    ) { Text("Forward") }
                    OutlinedButton(
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_STOP, "Stop") },
                        modifier = Modifier.weight(1f),
                    ) { Text("Stop") }
                }
                HorizontalDivider()
                Text("Volume — press and hold to ramp", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_VOLUME_MUTE, "Mute") },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeOff, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Mute")
                    }
                    FilledTonalButton(
                        onClick = {},
                        modifier = Modifier
                            .weight(1f)
                            .pointerInput(EverydayHubViewModel.KEYCODE_VOLUME_DOWN) {
                                detectTapGestures(
                                    onPress = {
                                        viewModel.beginKeyHold(
                                            EverydayHubViewModel.KEYCODE_VOLUME_DOWN,
                                            "Volume down",
                                        )
                                        tryAwaitRelease()
                                        viewModel.endKeyHold()
                                    },
                                )
                            },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeDown, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Down")
                    }
                    FilledTonalButton(
                        onClick = {},
                        modifier = Modifier
                            .weight(1f)
                            .pointerInput(EverydayHubViewModel.KEYCODE_VOLUME_UP) {
                                detectTapGestures(
                                    onPress = {
                                        viewModel.beginKeyHold(
                                            EverydayHubViewModel.KEYCODE_VOLUME_UP,
                                            "Volume up",
                                        )
                                        tryAwaitRelease()
                                        viewModel.endKeyHold()
                                    },
                                )
                            },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Up")
                    }
                }
                HorizontalDivider()
                Text("Text input", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = state.textInput,
                        onValueChange = viewModel::updateTextInput,
                        label = { Text("Text to type on the TV") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = viewModel::sendText) { Text("Send") }
                }
                state.remoteLog.takeLast(6).forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }

        // --------------------------------------------------------------- sideloader
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Wireless APK sideloader", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Pick an APK from this phone. It is validated (ZIP structure, APK manifest, " +
                        "SHA-256 and signing certificate), pushed to the set-top box over Wireless ADB " +
                        "and installed there.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")) },
                    enabled = !state.sideloadBusy,
                ) {
                    Icon(Icons.Filled.Upload, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Choose an APK")
                }
                if (state.sideloadStatus.isNotBlank()) {
                    Text(state.sideloadStatus, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // --------------------------------------------------------------- voice cheat sheet
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Voice command cheat sheet", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "The commands documented by the upstream project. Each entry shows what the " +
                        "television actually executes, so you know what to say.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                viewModel.voiceCommands.forEach { command ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(command.category, style = MaterialTheme.typography.titleSmall)
                            command.sampleUtterances.forEach { utterance ->
                                Text(
                                    text = utterance,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            Text(
                                text = command.executedAction,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "On screen: ${command.tvFeedback}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            command.launchTarget()?.let { target ->
                                TextButton(
                                    onClick = {
                                        viewModel.launchVoiceTarget(target.packageName, target.activity, command.category)
                                    },
                                ) {
                                    Icon(Icons.Filled.Mic, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Run on the TV")
                                }
                            }
                        }
                    }
                }
                if (state.voiceStatus.isNotBlank()) {
                    Text(state.voiceStatus, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    text = "The remote key mapper itself lives on the television: open \"Remote Key Mapper\" " +
                        "from the TV app drawer to customise which physical button does what.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // --------------------------------------------------------------- quick controls
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Quick system controls", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            viewModel.runQuickControl(
                                "0.5x animation scale",
                                "settings put global window_animation_scale 0.5; " +
                                    "settings put global transition_animation_scale 0.5; " +
                                    "settings put global animator_duration_scale 0.5",
                            )
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Snappy UI") }
                    OutlinedButton(
                        onClick = {
                            viewModel.runQuickControl(
                                "1x animation scale",
                                "settings put global window_animation_scale 1; " +
                                    "settings put global transition_animation_scale 1; " +
                                    "settings put global animator_duration_scale 1",
                            )
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Normal UI") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            viewModel.runQuickControl(
                                "Disable the promotional screensaver",
                                "settings put secure screensaver_enabled 0; " +
                                    "settings put global stb_dream_service 0",
                            )
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("No screensaver") }
                    OutlinedButton(
                        onClick = {
                            viewModel.runQuickControl(
                                "Restart the launcher",
                                "am force-stop com.klevico.monet; " +
                                    "am start -n com.klevico.monet/.HomeActivity",
                            )
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Restart launcher") }
                }
                if (state.controlStatus.isNotBlank()) {
                    Text(state.controlStatus, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // --------------------------------------------------------------- recovery
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Recovery & screenshots", style = MaterialTheme.typography.titleMedium)
                Button(onClick = viewModel::captureScreenshot) {
                    Icon(Icons.Filled.Refresh, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Capture the TV screen")
                }
                if (state.screenshotMessage.isNotBlank()) {
                    Text(state.screenshotMessage, style = MaterialTheme.typography.bodySmall)
                }
                val screenshotPath = state.screenshotPath
                if (screenshotPath != null) {
                    val bitmap = remember(screenshotPath) {
                        BitmapFactory.decodeFile(screenshotPath)?.let {
                            android.graphics.Bitmap.createScaledBitmap(it, 960, 540, true)
                        }
                    }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "Screenshot of the television",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black),
                        )
                    } else {
                        Text(
                            text = "The captured screenshot could not be decoded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = JioStatusColors.error,
                        )
                    }
                }
                HorizontalDivider()
                Text("Interactive ADB shell", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = state.shellInput,
                        onValueChange = viewModel::updateShellInput,
                        label = { Text("Command") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = viewModel::runShellCommand, enabled = !state.shellBusy) {
                        Icon(Icons.Filled.Terminal, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Run")
                    }
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 100.dp, max = 260.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    LazyColumn(modifier = Modifier.padding(8.dp)) {
                        items(state.shellOutput) { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
                TextButton(onClick = viewModel::clearShellOutput) { Text("Clear output") }
            }
        }

        // --------------------------------------------------------------- backups
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Safety backups", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Every backup stores the package list and the settings of the set-top box " +
                        "so they can be restored later.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = viewModel::refreshBackups) { Text("Refresh") }
                }
                if (state.backups.isEmpty()) {
                    Text(
                        text = "No backup has been created yet. Take one in the setup runner before you " +
                            "change anything.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                state.backups.forEach { backup ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(backup, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { viewModel.restoreBackup(backup.substringBefore(" — ")) }) {
                            Text("Restore")
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun RemoteButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .then(
                if (onLongPress != null) {
                    Modifier.combinedClickableCompat(onClick = onClick, onLongClick = onLongPress)
                } else {
                    Modifier.clickableCompat(onClick = onClick)
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun Modifier.clickableCompat(onClick: () -> Unit): Modifier =
    this.clickable(onClick = onClick)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: () -> Unit): Modifier =
    this.combinedClickable(
        onClick = onClick,
        onLongClick = onLongClick,
    )

/**
 * Maps a documented voice command to the application it launches on the television.
 */
private fun com.jioenhance.mobile.data.models.DocumentedVoiceCommand.launchTarget(): VoiceLaunchTarget? {
    return when (category) {
        "Open SmartTube" -> VoiceLaunchTarget("org.smarttube.stable", null)
        "Open Hotstar" -> VoiceLaunchTarget("in.startv.hotstar", null)
        "Open Castle" -> VoiceLaunchTarget("com.gxnet.castle.indiatv", null)
        "Open Live TV" -> VoiceLaunchTarget("com.fenyx.jtv", null)
        "Application Navigation" -> VoiceLaunchTarget("com.klevico.monet", ".HomeActivity")
        else -> null
    }
}

data class VoiceLaunchTarget(val packageName: String, val activity: String?)
