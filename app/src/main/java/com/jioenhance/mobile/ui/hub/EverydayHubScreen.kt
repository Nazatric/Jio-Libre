@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package com.jioenhance.mobile.ui.hub

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jioenhance.mobile.ui.LocalAppContainer
import com.jioenhance.mobile.ui.components.IconTile
import com.jioenhance.mobile.ui.components.InstructionBlock
import com.jioenhance.mobile.ui.components.JioCard
import com.jioenhance.mobile.ui.components.VerticalGap

/** The four areas of the TV hub. */
private enum class HubTab(val label: String) {
    REMOTE("Remote"),
    APPS("Apps"),
    VOICE("Voice"),
    TOOLS("Tools"),
}

/**
 * The TV hub tab: a remote control, app installation, the voice cheat sheet and the tools.
 */
@Composable
fun EverydayHubScreen(modifier: Modifier = Modifier) {
    val container = LocalAppContainer.current
    val viewModel: EverydayHubViewModel = viewModel(factory = EverydayHubViewModel.factory(container))
    val state by viewModel.uiState.collectAsState()
    var selectedTab by rememberSaveable { mutableStateOf(HubTab.REMOTE) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(top = 8.dp),
    ) {
        TabRow(
            selectedTabIndex = selectedTab.ordinal,
            modifier = Modifier.padding(horizontal = 12.dp),
        ) {
            HubTab.entries.forEach { tab ->
                Tab(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                    text = {
                        Text(
                            text = tab.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }

        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "hub-tab",
            modifier = Modifier.fillMaxSize(),
        ) { tab ->
            when (tab) {
                HubTab.REMOTE -> RemoteTab(state = state, viewModel = viewModel)
                HubTab.APPS -> AppsTab(state = state, viewModel = viewModel)
                HubTab.VOICE -> VoiceTab(state = state, viewModel = viewModel)
                HubTab.TOOLS -> ToolsTab(state = state, viewModel = viewModel)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Remote
// ---------------------------------------------------------------------------------------------

@Composable
private fun RemoteTab(
    state: com.jioenhance.mobile.ui.hub.HubUiState,
    viewModel: EverydayHubViewModel,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            JioCard {
                Text(text = "Direction pad", style = MaterialTheme.typography.titleMedium)
                VerticalGap(16.dp)
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RemoteKeyButton(
                            icon = Icons.Rounded.ArrowUpward,
                            label = "Up",
                            onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_UP, "Up") },
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RemoteKeyButton(
                                icon = Icons.Rounded.ChevronLeft,
                                label = "Left",
                                onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_LEFT, "Left") },
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(64.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "OK",
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                            }
                            RemoteKeyButton(
                                icon = Icons.Rounded.ChevronRight,
                                label = "Right",
                                onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_RIGHT, "Right") },
                            )
                        }
                        RemoteKeyButton(
                            icon = Icons.Rounded.ArrowDownward,
                            label = "Down",
                            onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_DOWN, "Down") },
                        )
                    }
                }
                VerticalGap(12.dp)
                Text(
                    text = "Tap OK to press the centre button.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                VerticalGap(8.dp)
                OutlinedButton(
                    onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_CENTER, "OK") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(text = "Press OK", maxLines = 1)
                }
            }
        }

        item {
            JioCard {
                Text(text = "Sound", style = MaterialTheme.typography.titleMedium)
                VerticalGap(14.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HoldKeyTile(
                        icon = Icons.Rounded.VolumeDown,
                        label = "Down",
                        keyCode = EverydayHubViewModel.KEYCODE_VOLUME_DOWN,
                        keyLabel = "Volume down",
                        viewModel = viewModel,
                        modifier = Modifier.weight(1f),
                    )
                    HoldKeyTile(
                        icon = Icons.Rounded.VolumeUp,
                        label = "Up",
                        keyCode = EverydayHubViewModel.KEYCODE_VOLUME_UP,
                        keyLabel = "Volume up",
                        viewModel = viewModel,
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = Icons.Rounded.VolumeOff,
                        label = "Mute",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_VOLUME_MUTE, "Mute") },
                        modifier = Modifier.weight(1f),
                    )
                }
                VerticalGap(10.dp)
                Text(
                    text = "Hold the volume button to raise or lower it quickly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            JioCard {
                Text(text = "Playback", style = MaterialTheme.typography.titleMedium)
                VerticalGap(14.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconTile(
                        icon = Icons.Rounded.SkipPrevious,
                        label = "Back",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_PREVIOUS, "Previous") },
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = Icons.Rounded.FastRewind,
                        label = "Rewind",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_REWIND, "Rewind") },
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = Icons.Rounded.PlayArrow,
                        label = "Play",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_PLAY, "Play") },
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = Icons.Rounded.Pause,
                        label = "Pause",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_PAUSE, "Pause") },
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = Icons.Rounded.SkipNext,
                        label = "Next",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_NEXT, "Next") },
                        modifier = Modifier.weight(1f),
                    )
                }
                VerticalGap(10.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconTile(
                        icon = Icons.Rounded.FastForward,
                        label = "Forward",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_FAST_FORWARD, "Fast forward") },
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = Icons.Rounded.Stop,
                        label = "Stop",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_STOP, "Stop") },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        item {
            JioCard {
                Text(text = "System", style = MaterialTheme.typography.titleMedium)
                VerticalGap(14.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconTile(
                        icon = Icons.Rounded.Home,
                        label = "Home",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_HOME, "Home") },
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = Icons.Rounded.ArrowBack,
                        label = "Back",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_BACK, "Back") },
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = Icons.Rounded.Settings,
                        label = "Settings",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_SETTINGS, "Settings") },
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = Icons.Rounded.Search,
                        label = "Search",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_SEARCH, "Search") },
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = Icons.Rounded.PowerSettingsNew,
                        label = "Sleep",
                        onClick = { viewModel.sendKey(EverydayHubViewModel.KEYCODE_POWER, "Power") },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        item {
            JioCard {
                Text(text = "Type on the TV", style = MaterialTheme.typography.titleMedium)
                VerticalGap(12.dp)
                OutlinedTextField(
                    value = state.textInput,
                    onValueChange = viewModel::updateTextInput,
                    label = { Text("Text to type") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                )
                VerticalGap(10.dp)
                Button(
                    onClick = viewModel::sendText,
                    enabled = state.textInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Keyboard,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Send", maxLines = 1)
                }
            }
        }

        if (state.remoteLog.isNotEmpty()) {
            item {
                JioCard {
                    Text(text = "What happened", style = MaterialTheme.typography.titleMedium)
                    VerticalGap(8.dp)
                    state.remoteLog.takeLast(6).reversed().forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteKeyButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(56.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .combinedClickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/**
 * An icon tile that repeats the key while it is held down.
 */
@Composable
private fun HoldKeyTile(
    icon: ImageVector,
    label: String,
    keyCode: Int,
    keyLabel: String,
    viewModel: EverydayHubViewModel,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.width(84.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(56.dp)
                .pointerInput(keyCode) {
                    detectTapGestures(
                        onPress = {
                            viewModel.beginKeyHold(keyCode, keyLabel)
                            tryAwaitRelease()
                            viewModel.endKeyHold()
                        },
                    )
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Apps
// ---------------------------------------------------------------------------------------------

@Composable
private fun AppsTab(
    state: com.jioenhance.mobile.ui.hub.HubUiState,
    viewModel: EverydayHubViewModel,
) {
    val context = LocalContext.current
    val apkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.sideloadApk(uri)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            JioCard {
                Text(text = "Install an app", style = MaterialTheme.typography.titleMedium)
                VerticalGap(8.dp)
                Text(
                    text = "Pick an APK file from this phone. It is checked, copied to the box and " +
                        "installed there.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                VerticalGap(14.dp)
                Button(
                    onClick = { apkPicker.launch(arrayOf("application/vnd.android.package-archive")) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Apps,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Choose an APK", maxLines = 1)
                }
                if (state.sideloadStatus.isNotBlank()) {
                    VerticalGap(12.dp)
                    Text(
                        text = state.sideloadStatus,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            JioCard {
                Text(text = "Open on the TV", style = MaterialTheme.typography.titleMedium)
                VerticalGap(6.dp)
                Text(
                    text = "Start an app that is already installed on the box.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                VerticalGap(14.dp)
                val launchable = listOf(
                    Triple("Home", "com.klevico.monet", ".HomeActivity"),
                    Triple("SmartTube", "org.smarttube.stable", null),
                    Triple("Live TV", "com.fenyx.jtv", null),
                    Triple("Castle", "com.gxnet.castle.indiatv", null),
                    Triple("Hotstar", "in.startv.hotstar", null),
                    Triple("Saavn", "com.jio.media.jiobeats", null),
                )
                launchable.chunked(3).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        row.forEach { (label, pkg, activity) ->
                            IconTile(
                                icon = Icons.Rounded.Apps,
                                label = label,
                                onClick = {
                                    viewModel.launchVoiceTarget(pkg, activity, label)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(3 - row.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                    VerticalGap(12.dp)
                }
                if (state.voiceStatus.isNotBlank()) {
                    Text(
                        text = state.voiceStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            JioCard {
                Text(text = "File manager on the TV", style = MaterialTheme.typography.titleMedium)
                VerticalGap(8.dp)
                Text(
                    text = "Open the AnExplorer file manager that the upgrade installs.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                VerticalGap(12.dp)
                OutlinedButton(
                    onClick = {
                        viewModel.launchVoiceTarget(
                            "dev.dworks.apps.anexplorer.pro",
                            null,
                            "File manager",
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(text = "Open file manager", maxLines = 1)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Voice
// ---------------------------------------------------------------------------------------------

@Composable
private fun VoiceTab(
    state: com.jioenhance.mobile.ui.hub.HubUiState,
    viewModel: EverydayHubViewModel,
) {
    val commands = viewModel.voiceCommands
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            InstructionBlock(
                icon = Icons.Rounded.Mic,
                title = "How to talk to the box",
                lines = listOf(
                    "Hold the microphone button on the remote.",
                    "Say one of the phrases below.",
                    "Let go and wait for the box to answer.",
                ),
            )
        }

        items(commands) { command ->
            JioCard {
                Text(
                    text = command.category,
                    style = MaterialTheme.typography.titleMedium,
                )
                VerticalGap(8.dp)
                command.sampleUtterances.forEach { utterance ->
                    Text(
                        text = utterance,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
                VerticalGap(8.dp)
                Text(
                    text = command.tvFeedback,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                command.launchTarget()?.let { target ->
                    VerticalGap(12.dp)
                    OutlinedButton(
                        onClick = {
                            viewModel.launchVoiceTarget(target.packageName, target.activity, command.category)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Text(
                            text = "Open it on the TV",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (state.voiceStatus.isNotBlank()) {
            item {
                Text(
                    text = state.voiceStatus,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Tools
// ---------------------------------------------------------------------------------------------

@Composable
private fun ToolsTab(
    state: com.jioenhance.mobile.ui.hub.HubUiState,
    viewModel: EverydayHubViewModel,
) {
    var showAdvanced by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            JioCard {
                Text(text = "Box tools", style = MaterialTheme.typography.titleMedium)
                VerticalGap(14.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconTile(
                        icon = Icons.Rounded.ScreenshotMonitor,
                        label = "Screenshot",
                        onClick = viewModel::captureScreenshot,
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = Icons.Rounded.Refresh,
                        label = "Restart",
                        onClick = {
                            viewModel.runQuickControl(
                                "Restart the launcher",
                                "am start -n com.klevico.monet/.HomeActivity",
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = Icons.Rounded.Settings,
                        label = "Settings",
                        onClick = {
                            viewModel.runQuickControl(
                                "Open the box settings",
                                "am start -a android.settings.SETTINGS",
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (state.screenshotMessage.isNotBlank()) {
                    VerticalGap(12.dp)
                    Text(
                        text = state.screenshotMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.controlStatus.isNotBlank()) {
                    VerticalGap(6.dp)
                    Text(
                        text = state.controlStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            JioCard {
                Text(text = "Sound and picture", style = MaterialTheme.typography.titleMedium)
                VerticalGap(12.dp)
                OutlinedButton(
                    onClick = {
                        viewModel.runQuickControl(
                            "Clear the box's cache",
                            "pm trim-caches 512M",
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(text = "Free up space", maxLines = 1)
                }
                VerticalGap(10.dp)
                OutlinedButton(
                    onClick = {
                        viewModel.runQuickControl(
                            "Restart the box's launcher",
                            "am force-stop com.iwedia.ui.rjio.launcher.reliance",
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(text = "Restart the stock launcher", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        item {
            JioCard {
                Text(text = "Advanced", style = MaterialTheme.typography.titleMedium)
                VerticalGap(6.dp)
                Text(
                    text = "These tools are only needed if something goes wrong.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                VerticalGap(10.dp)
                TextButton(
                    onClick = { showAdvanced = !showAdvanced },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (showAdvanced) "Hide the command line" else "Show the command line",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (showAdvanced) {
                    VerticalGap(8.dp)
                    OutlinedTextField(
                        value = state.shellInput,
                        onValueChange = viewModel::updateShellInput,
                        label = { Text("Command") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                    )
                    VerticalGap(10.dp)
                    Button(
                        onClick = viewModel::runShellCommand,
                        enabled = state.shellInput.isNotBlank() && !state.shellBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = "Run", maxLines = 1)
                    }
                    if (state.shellOutput.isNotEmpty()) {
                        VerticalGap(12.dp)
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp),
                        ) {
                            LazyColumn(
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                items(state.shellOutput) { line ->
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        VerticalGap(8.dp)
                        TextButton(
                            onClick = viewModel::clearShellOutput,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = "Clear the output", maxLines = 1)
                        }
                    }
                }
            }
        }

        item {
            JioCard {
                Text(text = "Safety backup", style = MaterialTheme.typography.titleMedium)
                VerticalGap(8.dp)
                Text(
                    text = "The upgrade takes a backup before it changes anything. These are the " +
                        "older ones.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                VerticalGap(12.dp)
                OutlinedButton(
                    onClick = viewModel::refreshBackups,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(text = "Refresh the list", maxLines = 1)
                }
                state.backups.forEach { backup ->
                    VerticalGap(8.dp)
                    OutlinedButton(
                        onClick = { viewModel.restoreBackup(backup.substringBefore(" — ")) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Text(
                            text = backup,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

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
