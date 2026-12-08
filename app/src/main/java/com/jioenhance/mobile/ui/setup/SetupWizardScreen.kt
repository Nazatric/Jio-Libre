package com.jioenhance.mobile.ui.setup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jioenhance.mobile.ui.LocalAppContainer
import com.jioenhance.mobile.ui.components.JioCard
import com.jioenhance.mobile.ui.components.StatusPill
import com.jioenhance.mobile.ui.components.VerticalGap

/**
 * The guided setup: one page per step, in the order the steps have to happen.
 */
@Composable
fun SetupWizardScreen(
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {},
    onOpenUpgrade: () -> Unit = {},
    onOpenHub: () -> Unit = {},
) {
    val container = LocalAppContainer.current
    val viewModel: SetupWizardViewModel = viewModel(factory = SetupWizardViewModel.factory(container))
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.refreshHotspot()
    }

    // The box has to call while it starts, so the listener is ready before the page is read.
    LaunchedEffect(state.page) {
        if (state.page == SetupPage.RESTART && !state.serverRunning) {
            viewModel.startServer()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SetupHeader(
            current = state.pageIndex,
            total = SetupPage.entries.size,
            done = state.donePages,
            onSelect = { index -> viewModel.goToPage(index) },
        )

        AnimatedContent(
            targetState = state.page,
            transitionSpec = {
                (slideInHorizontally { it / 4 } + fadeIn()) togetherWith
                    (slideOutHorizontally { -it / 4 } + fadeOut())
            },
            label = "setup-page",
        ) { page ->
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (page) {
                    SetupPage.HOTSPOT -> HotspotPage(
                        state = state,
                        onOpenPhoneSettings = { openPhoneSettings(context) },
                        onCheckAgain = viewModel::refreshHotspot,
                    )

                    SetupPage.CONNECT_TV -> ConnectTvPage(state = state)

                    SetupPage.REACH_PHONE -> ReachPhonePage(
                        context = context,
                        state = state,
                        onTryLocalDns = viewModel::startLocalDns,
                        onStopLocalDns = viewModel::stopLocalDns,
                        onProfileChange = viewModel::updateProfileId,
                        onApiKeyChange = viewModel::updateApiKey,
                        onToggleApiKey = viewModel::toggleApiKey,
                        onApplyRewrite = viewModel::applyRewrite,
                        onVerify = viewModel::verifyRewrite,
                    )

                    SetupPage.RESTART -> RestartPage(
                        state = state,
                        onStartServer = viewModel::startServer,
                        onStopServer = viewModel::stopServer,
                        onScan = viewModel::scanForBox,
                    )

                    SetupPage.ALLOW -> AllowPage(
                        state = state,
                        onConnect = viewModel::connectToBox,
                        onScan = viewModel::scanForBox,
                    )

                    SetupPage.DONE -> DonePage(
                        onOpenUpgrade = onOpenUpgrade,
                        onOpenHub = onOpenHub,
                        onFinished = onFinished,
                    )
                }
            }
        }

        if (state.message.isNotBlank()) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.pageIndex > 0) {
                OutlinedButton(
                    onClick = viewModel::back,
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowBack,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Back", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Button(
                onClick = {
                    viewModel.markDone(state.page)
                    if (state.isLastPage) onFinished() else viewModel.next()
                },
                modifier = Modifier.weight(1f),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    text = if (state.isLastPage) "Finish" else "Next",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = if (state.isLastPage) {
                        Icons.Rounded.Check
                    } else {
                        Icons.Rounded.ArrowForward
                    },
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The header
// ---------------------------------------------------------------------------------------------

@Composable
private fun SetupHeader(
    current: Int,
    total: Int,
    done: Set<SetupPage>,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Step ${current + 1} of $total",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = SetupPage.entries[current].title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LinearProgressIndicator(
            progress = { (current + 1f) / total },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SetupPage.entries.forEachIndexed { index, page ->
                val isDone = page in done
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp),
                    shape = MaterialTheme.shapes.extraSmall,
                    color = when {
                        isDone -> MaterialTheme.colorScheme.tertiary
                        index == current -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    onClick = { onSelect(index) },
                ) {}
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Page 1 — the hotspot
// ---------------------------------------------------------------------------------------------

@Composable
private fun HotspotPage(
    state: SetupUiState,
    onOpenPhoneSettings: () -> Unit,
    onCheckAgain: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = SetupPage.HOTSPOT.subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HotspotScene(active = state.hotspot.isHotspot)
        JioCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Wifi,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "On your phone",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "Settings → Network & internet → Hotspot → switch it on.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            VerticalGap(12.dp)
            OutlinedButton(
                onClick = onOpenPhoneSettings,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open the phone settings")
            }
            VerticalGap(8.dp)
            OutlinedButton(
                onClick = onCheckAgain,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Check again")
            }
        }
        StatusCard(state = state)
    }
}

@Composable
private fun StatusCard(state: SetupUiState) {
    JioCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (state.hotspot.isHotspot) {
                        "The hotspot is on."
                    } else {
                        "The hotspot is not on yet."
                    },
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = state.hotspot.ipv4?.let { address ->
                        "This phone is $address on the hotspot network."
                    } ?: "Turn the hotspot on and the phone will show its address here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ReadyPill(ready = state.hotspot.isHotspot)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Page 2 — joining the hotspot on the television
// ---------------------------------------------------------------------------------------------

@Composable
private fun ConnectTvPage(state: SetupUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = SetupPage.CONNECT_TV.subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TvMock(modifier = Modifier.fillMaxWidth()) {
            TvScreenMock(
                title = "Settings",
                rows = listOf("Network & internet", "Wi-Fi", state.hotspot.ipv4 ?: "your hotspot", "Password"),
                highlighted = 1,
            )
        }
        val settingsRoute = "Open Settings. If the Settings icon does nothing, the Jio login " +
            "is in the way. Try, in this order: hold the Settings icon down and choose " +
            "Native settings; or open Settings → General → About → Details and press OK ten " +
            "times until Android Settings appears. The last way in is MyMusic → Settings → " +
            "Eject USB → Internal storage → Apps → Settings, and that one needs an empty USB " +
            "stick plugged into the box."
        val connectSteps = listOf(
            TvStep("Press HOME on the remote."),
            TvStep(settingsRoute),
            TvStep("Tap Network & internet, then Wi-Fi."),
            TvStep("Choose your phone's hotspot and type the hotspot password."),
        )
        val connectNote = "You do not need the voice button and you do not need a Jio account: " +
            "the voice only works with an account, and the setup does not use it. You also do " +
            "not need the developer options of the box — the setup opens the debugging port " +
            "from the network side. Nothing has to be plugged into the box at all: no USB " +
            "stick and no USB cable."
        TvInstructionCard(
            steps = connectSteps,
            note = connectNote,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Page 3 — making the box find this phone
// ---------------------------------------------------------------------------------------------

@Composable
private fun ReachPhonePage(
    context: Context,
    state: SetupUiState,
    onTryLocalDns: () -> Unit,
    onStopLocalDns: () -> Unit,
    onProfileChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onToggleApiKey: () -> Unit,
    onApplyRewrite: () -> Unit,
    onVerify: () -> Unit,
) {
    var showNextDnsSteps by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = SetupPage.REACH_PHONE.subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        JioCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Let the phone answer", style = MaterialTheme.typography.titleSmall)
                    val explanation = "The phone is the hotspot, so it is also the name server " +
                        "for the box. If Android lets the app answer DNS, nothing else is " +
                        "needed: leave the box on Automatic and there is nothing to type on " +
                        "the television."
                    Text(
                        text = explanation,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            VerticalGap(12.dp)
            if (state.localDns == LocalDnsState.RUNNING) {
                OutlinedButton(
                    onClick = onStopLocalDns,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text("Stop answering DNS")
                }
            } else {
                OutlinedButton(
                    onClick = onTryLocalDns,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Let this phone answer DNS")
                }
            }
            if (state.localDnsNote.isNotBlank()) {
                VerticalGap(10.dp)
                Text(
                    text = state.localDnsNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (state.localDns != LocalDnsState.RUNNING) {
            JioCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Wifi,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Or use a rewrite service",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        val serviceText = "NextDNS is free. With one rule the name of the Jio " +
                            "server is answered with the address of this phone, and the box has " +
                            "to be told to use that name server."
                        Text(
                            text = serviceText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                VerticalGap(12.dp)
                OutlinedTextField(
                    value = state.profileId,
                    onValueChange = onProfileChange,
                    label = { Text("NextDNS profile ID") },
                    placeholder = { Text("abc123") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                VerticalGap(8.dp)
                OutlinedTextField(
                    value = state.apiKey,
                    onValueChange = onApiKeyChange,
                    label = { Text("NextDNS API key") },
                    singleLine = true,
                    visualTransformation = if (state.showApiKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        TextButton(onClick = onToggleApiKey) {
                            Text(if (state.showApiKey) "Hide" else "Show")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                VerticalGap(12.dp)
                OutlinedButton(
                    onClick = { openNextDnsAccount(context) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Get a free NextDNS profile")
                }
                VerticalGap(6.dp)
                val accountHint = "The profile ID is the six letters under Account in the " +
                    "NextDNS app. The API key is under Account → API on my.nextdns.io."
                Text(
                    text = accountHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                VerticalGap(6.dp)
                TextButton(onClick = { showNextDnsSteps = !showNextDnsSteps }) {
                    Text(if (showNextDnsSteps) "Hide the steps" else "Show me every step")
                }
                if (showNextDnsSteps) {
                    listOf(
                        "Open my.nextdns.io and make a free account.",
                        "Make a profile. Six letters are shown under Account.",
                        "Copy the six letters into the first box.",
                        "Under Account → API make a key and copy it into the second box.",
                        "Come back and press the button below.",
                    ).forEachIndexed { index, line ->
                        Text(
                            text = "${index + 1}. $line",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                }
                VerticalGap(12.dp)
                Button(
                    onClick = onApplyRewrite,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    enabled = !state.busy,
                ) {
                    Text("Send the box to this phone")
                }
                if (state.resolverPrimary.isNotBlank()) {
                    VerticalGap(12.dp)
                    Text(
                        text = "Name servers to type on the television",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = "DNS 1: ${state.resolverPrimary}    DNS 2: ${state.resolverSecondary}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.verificationNote.isNotBlank()) {
                    VerticalGap(10.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (state.rewriteVerified) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.ErrorOutline
                            },
                            contentDescription = null,
                            tint = if (state.rewriteVerified) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = state.verificationNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!state.rewriteVerified) {
                        TextButton(onClick = onVerify) { Text("Check again") }
                    }
                }
            }
        }

        if (state.localDns == LocalDnsState.RUNNING) {
            val phoneSteps = listOf(
                TvStep("Nothing to do on the television. The box will find this phone by itself."),
            )
            val phoneNote = "The phone answers the name lookup with its own address."
            TvInstructionCard(
                steps = phoneSteps,
                note = phoneNote,
            )
        } else if (state.resolverPrimary.isNotBlank()) {
            val staticSteps = listOf(
                TvStep("Settings → Network & internet → Wi-Fi → your hotspot → IP settings."),
                TvStep("Change IP settings from Automatic to Static."),
                TvStep("Type the numbers below, then save."),
                TvStep("The box reconnects on its own."),
            )
            val staticNote = "Some Jio boxes hide the IP settings. The app tells you what to " +
                "press in the troubleshooting notes at the end of the setup. You only have to " +
                "type these numbers when the phone cannot answer the name lookup itself; if it " +
                "can, leave the box on Automatic and nothing has to be typed at all."
            TvInstructionCard(
                steps = staticSteps,
                note = staticNote,
            )
            TvNumberCard(state = state)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Page 4 — restarting the box
// ---------------------------------------------------------------------------------------------

@Composable
private fun RestartPage(
    state: SetupUiState,
    onStartServer: () -> Unit,
    onStopServer: () -> Unit,
    onScan: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = SetupPage.RESTART.subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PowerCycleScene()
        val restartSteps = listOf(
            TvStep("Unplug the power from the back of the box."),
            TvStep("Wait five seconds, then plug it back in."),
            TvStep("Wait until the picture is back. The box calls the phone while it starts."),
        )
        val restartNote = "The box only calls out when it starts, so the unplug is what makes " +
            "this work. The phone needs internet once, to fetch the certificate the box " +
            "expects; after that it keeps working without it."
        TvInstructionCard(
            steps = restartSteps,
            note = restartNote,
        )
        JioCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Wifi,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "The phone is listening", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (state.serverRunning) {
                            "The phone is waiting for the box on ports 8443 and 9443."
                        } else if (state.serverNote.isNotBlank()) {
                            state.serverNote
                        } else {
                            "Start the listener before you switch the box on."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ReadyPill(ready = state.serverRunning)
            }
            VerticalGap(12.dp)
            if (state.serverRunning) {
                OutlinedButton(
                    onClick = onStopServer,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text("Stop listening")
                }
            } else {
                Button(
                    onClick = onStartServer,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Start listening")
                }
            }
        }
        if (state.log.isNotEmpty()) {
            JioCard {
                Text(text = "What the box is doing", style = MaterialTheme.typography.titleSmall)
                VerticalGap(8.dp)
                state.log.takeLast(6).forEach { line ->
                    Text(
                        text = "• $line",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        OutlinedButton(
            onClick = onScan,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            enabled = !state.busy,
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Look for the box on the network")
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Page 5 — saying yes on the television
// ---------------------------------------------------------------------------------------------

@Composable
private fun AllowPage(
    state: SetupUiState,
    onConnect: () -> Unit,
    onScan: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = SetupPage.ALLOW.subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AllowDialogScene()
        val noPrompt = "If nothing appears, unplug the box from the wall, wait five seconds " +
            "and plug it back in. The port opens when the box starts with the new setting."
        val allowSteps = listOf(
            TvStep("The box asks: Allow USB debugging?"),
            TvStep("Tick Always allow from this computer."),
            TvStep("Press OK with the middle of the remote."),
            TvStep(noPrompt),
        )
        val allowNote = "The debugging port is switched on from the network side, so the " +
            "developer options of the box stay hidden. 'USB debugging' is the name Android " +
            "gives the debugging service; on this box it runs over Wi-Fi, so no cable and no " +
            "USB stick are involved."
        TvInstructionCard(
            steps = allowSteps,
            note = allowNote,
        )
        JioCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tv,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "The box", style = MaterialTheme.typography.titleSmall)
                    val boxName = state.stbModel.ifBlank { "The box" }
                    val boxText = when {
                        state.adbPortOpen && state.stbIp.isNotBlank() ->
                            "$boxName at ${state.stbIp} has opened its debugging port."
                        state.stbIp.isNotBlank() ->
                            "$boxName at ${state.stbIp} called the phone."
                        state.scanResults.isNotEmpty() ->
                            "${state.scanResults.size} device(s) answered on the network."
                        else ->
                            "The address is not known yet. Wait for the box to call, or look for " +
                                "it on the network."
                    }
                    Text(
                        text = boxText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            VerticalGap(12.dp)
            Button(
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                enabled = !state.busy && state.stbIp.isNotBlank(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Connect to the box")
            }
            VerticalGap(8.dp)
            OutlinedButton(
                onClick = onScan,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                enabled = !state.busy,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Look for the box on the network")
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Page 6 — finished
// ---------------------------------------------------------------------------------------------

@Composable
private fun DonePage(
    onOpenUpgrade: () -> Unit,
    onOpenHub: () -> Unit,
    onFinished: () -> Unit,
) {
    var showHelp by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = SetupPage.DONE.subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DoneScene()
        JioCard {
            Text(text = "What you can do now", style = MaterialTheme.typography.titleSmall)
            VerticalGap(8.dp)
            val abilities = "• Remove the advertising and the Jio apps that cannot be closed.\n" +
                "• Install the apps you want from the phone.\n" +
                "• Switch off the forced updates so the box stays as it is.\n" +
                "• Use the remote, the app list and the tools from the TV Hub."
            Text(
                text = abilities,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(
            onClick = onOpenUpgrade,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text("Clean up the box now")
        }
        OutlinedButton(
            onClick = onOpenHub,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text("Open the TV Hub")
        }
        TextButton(
            onClick = onFinished,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Finish the setup")
        }

        TextButton(
            onClick = { showHelp = !showHelp },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (showHelp) "Hide the notes" else "Something went wrong?")
        }

        if (showHelp) {
            TroubleshootingCard()
        }
    }
}

/**
 * The notes for the things that are known to go wrong, and what to do about them.
 */
@Composable
private fun TroubleshootingCard() {
    JioCard {
        Text(text = "If something does not work", style = MaterialTheme.typography.titleSmall)
        VerticalGap(10.dp)
        val noCall = "The phone has to be the hotspot the box is on, the name lookup has to " +
            "point at the phone, and the box has to start again: unplug it from the wall, wait " +
            "five seconds, plug it back in."
        val closedPort = "The port opens when the box starts again with the new setting. Give " +
            "it a second power cycle."
        val noSettings = "The Jio login sits in front of it. First try holding the Settings " +
            "icon down and choosing Native settings. If that is not there, open Settings → " +
            "General → About → Details and press OK ten times until Android Settings appears. " +
            "The last way in is MyMusic → Settings → Eject USB → Internal storage → Apps → " +
            "Settings, and that one needs an empty USB stick in the box."
        val voiceLogin = "That is the Jio assistant and it wants an account. The setup does not " +
            "use it."
        val cable = "Pull the cable out for the setup so the box cannot reach the real server " +
            "behind it."
        val noService = "The hotspot needs internet for the name server. Let the phone answer " +
            "the lookup itself when it can."

        val notes = listOf(
            Pair("The box never calls", noCall),
            Pair("The box calls, but the port stays closed", closedPort),
            Pair("The Settings button does nothing on the television", noSettings),
            Pair("The voice button asks for a phone number", voiceLogin),
            Pair("The box uses a cable as well as Wi-Fi", cable),
            Pair("The rewrite service cannot be reached", noService),
        )
        notes.forEach { (title, body) ->
            Column(modifier = Modifier.padding(bottom = 10.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Shared pieces
// ---------------------------------------------------------------------------------------------

/**
 * A small label that says whether the phone is ready for the next step.
 */
@Composable
private fun ReadyPill(ready: Boolean) {
    StatusPill(
        text = if (ready) "Ready" else "Waiting",
        containerColor = if (ready) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        contentColor = if (ready) {
            MaterialTheme.colorScheme.onTertiaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}

/** One line of the "on the television" card. */
data class TvStep(val text: String, val press: String? = null)

/**
 * The numbers the television needs when the IP settings are set to static.
 */
@Composable
private fun TvNumberCard(state: SetupUiState) {
    val gateway = state.hotspot.gatewayIpv4 ?: state.hotspot.ipv4.orEmpty()
    val address = state.hotspot.suggestedBoxAddress
    val prefix = state.hotspot.prefixLength ?: 24
    val rows = listOf(
        "IP address" to address,
        "Gateway" to gateway,
        "Network prefix length" to prefix.toString(),
        "DNS 1" to state.resolverPrimary,
        "DNS 2" to state.resolverSecondary.ifBlank { "8.8.8.8" },
    )
    JioCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(22.dp),
            )
            Text(text = "Type these on the television", style = MaterialTheme.typography.titleSmall)
        }
        VerticalGap(10.dp)
        rows.forEach { (label, value) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/**
 * The card that tells the user exactly what to do on the television.
 */
@Composable
private fun TvInstructionCard(
    steps: List<TvStep>,
    note: String? = null,
) {
    JioCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Tv,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(22.dp),
            )
            Text(text = "On the television", style = MaterialTheme.typography.titleSmall)
        }
        VerticalGap(10.dp)
        steps.forEachIndexed { index, step ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Text(
                        text = "${index + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Text(
                    text = step.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (!note.isNullOrBlank()) {
            VerticalGap(4.dp)
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Opens the NextDNS account page, where a free profile is made.
 */
private fun openNextDnsAccount(context: Context) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://my.nextdns.io")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

/**
 * Opens the network settings of the phone, where the hotspot lives.
 */
private fun openPhoneSettings(context: Context) {
    val intent = Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure {
            runCatching {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
}
