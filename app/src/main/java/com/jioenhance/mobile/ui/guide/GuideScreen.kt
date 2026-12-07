@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.jioenhance.mobile.ui.guide

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SmartTv
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jioenhance.mobile.network.NextDnsApiClient
import com.jioenhance.mobile.ui.LocalAppContainer
import com.jioenhance.mobile.ui.components.InstructionBlock
import com.jioenhance.mobile.ui.components.JioCard
import com.jioenhance.mobile.ui.components.VerticalGap

private const val NEXTDNS_APP_PACKAGE = "com.nextdns.NextDNS"
private const val NEXTDNS_WEB_URL = "https://my.nextdns.io"

/**
 * The guide tab: one screen per step, four steps in total.
 */
@Composable
fun GuideScreen(
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {},
) {
    val container = LocalAppContainer.current
    val viewModel: GuideViewModel = viewModel(factory = GuideViewModel.factory(container))
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.refreshPhoneAddress()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StepHeader(
            current = GuideStep.entries.indexOf(state.step),
            total = GuideStep.entries.size,
            done = state.done,
            onSelect = viewModel::goToStep,
        )

        AnimatedContent(
            targetState = state.step,
            transitionSpec = {
                (slideInHorizontally { it / 3 } + fadeIn()) togetherWith
                    (slideOutHorizontally { -it / 3 } + fadeOut())
            },
            label = "guide-step",
        ) { step ->
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (step) {
                    GuideStep.WIFI -> WifiStep(state = state, onOpenWifiSettings = {
                        openWifiSettings(context)
                    })

                    GuideStep.NEXTDNS -> NextDnsStep(
                        state = state,
                        onOpenNextDns = { openNextDns(context) },
                        onProfileIdChange = viewModel::updateProfileId,
                        onApiKeyChange = viewModel::updateApiKey,
                        onToggleApiKey = viewModel::toggleApiKeyField,
                        onApply = viewModel::applyAcsRewrite,
                        onToggleServer = {
                            if (state.localServerRunning) {
                                viewModel.stopLocalServer()
                            } else {
                                viewModel.startLocalServer()
                            }
                        },
                    )

                    GuideStep.ADDRESS -> AddressStep(
                        state = state,
                        onHostChange = viewModel::updateHost,
                        onRefresh = viewModel::refreshPhoneAddress,
                    )

                    GuideStep.RESTART -> RestartStep(
                        state = state,
                        onStartListening = viewModel::startListening,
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
            if (state.stepIndex > 0) {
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
                    viewModel.markDone(state.step)
                    if (state.isLastStep) onFinished() else viewModel.next()
                },
                modifier = Modifier.weight(1f),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    text = if (state.isLastStep) "Finish" else "Done",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = if (state.isLastStep) Icons.Rounded.Check else Icons.Rounded.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        VerticalGap(8.dp)
    }
}

@Composable
private fun StepHeader(
    current: Int,
    total: Int,
    done: Set<GuideStep>,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Step ${current + 1} of $total",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            GuideStep.entries.forEachIndexed { index, step ->
                val isCurrent = index == current
                val isDone = step in done
                Surface(
                    onClick = { onSelect(index) },
                    shape = CircleShape,
                    color = when {
                        isDone -> MaterialTheme.colorScheme.primary
                        isCurrent -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    contentColor = when {
                        isDone -> MaterialTheme.colorScheme.onPrimary
                        isCurrent -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp),
                ) {}
            }
        }
        Text(
            text = GuideStep.entries[current].oneLiner,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WifiStep(
    state: GuideUiState,
    onOpenWifiSettings: () -> Unit,
) {
    JioCard {
        Text(text = "Same Wi-Fi", style = MaterialTheme.typography.headlineSmall)
        VerticalGap(8.dp)
        Text(
            text = "The phone and the box talk to each other over your home Wi-Fi. If they are on " +
                "different networks, nothing else will work.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VerticalGap(16.dp)
        InstructionBlock(
            icon = Icons.Rounded.PhoneAndroid,
            title = "On your phone",
            lines = listOf(
                "Open Settings and tap Wi-Fi.",
                "Pick the network your set-top box is using.",
                "Turn off mobile data so the phone stays on Wi-Fi.",
            ),
        )
        VerticalGap(12.dp)
        InstructionBlock(
            icon = Icons.Rounded.SmartTv,
            title = "On the TV remote",
            lines = listOf(
                "Press the Home button.",
                "Open Settings, then Network, then Wi-Fi.",
                "Pick the same network name you chose on the phone.",
            ),
        )
        VerticalGap(16.dp)
        OutlinedButton(
            onClick = onOpenWifiSettings,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) {
            Icon(
                imageVector = Icons.Rounded.Wifi,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = "Open Wi-Fi settings", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NextDnsStep(
    state: GuideUiState,
    onOpenNextDns: () -> Unit,
    onProfileIdChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onToggleApiKey: () -> Unit,
    onApply: () -> Unit,
    onToggleServer: () -> Unit,
) {
    JioCard {
        Text(text = "Point the box home", style = MaterialTheme.typography.headlineSmall)
        VerticalGap(8.dp)
        Text(
            text = "The box asks the carrier's server for settings. NextDNS can send it to this " +
                "phone instead, so the phone can turn on the debug port for you.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VerticalGap(16.dp)
        InstructionBlock(
            icon = Icons.Rounded.PhoneAndroid,
            title = "On your phone",
            lines = listOf(
                "Open NextDNS and sign in with your email.",
                "Copy the six-character profile ID.",
                "Open Account, then API, and copy the API key.",
            ),
        )
        VerticalGap(16.dp)
        OutlinedTextField(
            value = state.nextDnsProfileId,
            onValueChange = onProfileIdChange,
            label = { Text("NextDNS profile ID") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        )
        VerticalGap(8.dp)
        TextButton(
            onClick = onToggleApiKey,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (state.showApiKeyField) "Hide the API key" else "Advanced: add the API key",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (state.showApiKeyField) {
            OutlinedTextField(
                value = state.nextDnsApiKey,
                onValueChange = onApiKeyChange,
                label = { Text("NextDNS API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            )
            VerticalGap(8.dp)
        }
        VerticalGap(8.dp)
        OutlinedButton(
            onClick = onOpenNextDns,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) {
            Icon(
                imageVector = Icons.Rounded.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = "Open NextDNS", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        VerticalGap(10.dp)
        Button(
            onClick = onApply,
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) {
            Icon(
                imageVector = Icons.Rounded.Link,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (state.busy) "Working…" else "Send the box here",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        VerticalGap(8.dp)
        Text(
            text = "This rewrites ${NextDnsApiClient.ACS_REDIRECT_HOSTNAME} so it resolves to " +
                "this phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VerticalGap(14.dp)
        OutlinedButton(
            onClick = onToggleServer,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) {
            Icon(
                imageVector = if (state.localServerRunning) {
                    Icons.Rounded.Close
                } else {
                    Icons.Rounded.PlayArrow
                },
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (state.localServerRunning) {
                    "Stop waiting for the box"
                } else {
                    "Wait for the box here"
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AddressStep(
    state: GuideUiState,
    onHostChange: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    JioCard {
        Text(text = "Give the box an address", style = MaterialTheme.typography.headlineSmall)
        VerticalGap(8.dp)
        Text(
            text = "Give the box the same address the phone uses, so it always finds the phone.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VerticalGap(16.dp)
        InstructionBlock(
            icon = Icons.Rounded.SmartTv,
            title = "On the TV remote",
            lines = listOf(
                "Press Home, then open Settings.",
                "Open Network, then choose the Wi-Fi you are on.",
                "Choose Advanced, then IP settings, then Static.",
                "Set the IP address to the one shown below.",
                "Press Save, then Back.",
            ),
        )
        VerticalGap(16.dp)
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Your phone's address",
                    style = MaterialTheme.typography.labelLarge,
                )
                VerticalGap(4.dp)
                Text(
                    text = state.phoneIpv4 ?: "Not known yet",
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        VerticalGap(12.dp)
        OutlinedButton(
            onClick = onRefresh,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(text = "Check my address", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        VerticalGap(16.dp)
        OutlinedTextField(
            value = state.host,
            onValueChange = onHostChange,
            label = { Text("Box address") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        )
    }
}

@Composable
private fun RestartStep(
    state: GuideUiState,
    onStartListening: () -> Unit,
) {
    JioCard {
        Text(text = "Restart and listen", style = MaterialTheme.typography.headlineSmall)
        VerticalGap(8.dp)
        Text(
            text = "The debug port only opens when the box boots. One power cycle is enough.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VerticalGap(16.dp)
        InstructionBlock(
            icon = Icons.Rounded.SmartTv,
            title = "On the TV remote",
            lines = listOf(
                "Unplug the box's power cable from the wall.",
                "Wait ten seconds.",
                "Plug the cable back in.",
                "Wait for the Jio home screen to come back.",
            ),
        )
        VerticalGap(16.dp)
        InstructionBlock(
            icon = Icons.Rounded.PhoneAndroid,
            title = "On your phone",
            lines = listOf(
                "Keep the phone on the same Wi-Fi.",
                "Make sure no VPN is running.",
                "Tap the button below and wait a moment.",
            ),
        )
        VerticalGap(16.dp)
        Button(
            onClick = onStartListening,
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(
                text = if (state.busy) "Connecting…" else "Connect to the box",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Opens the phone's Wi-Fi settings page. */
private fun openWifiSettings(context: Context) {
    val intent = Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

/** Opens the NextDNS app when it is installed, and the NextDNS website otherwise. */
private fun openNextDns(context: Context) {
    val launchIntent = runCatching {
        context.packageManager.getLaunchIntentForPackage(NEXTDNS_APP_PACKAGE)
    }.getOrNull()
    if (launchIntent != null) {
        runCatching { context.startActivity(launchIntent) }
        return
    }
    val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(NEXTDNS_WEB_URL))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(webIntent) }
}
