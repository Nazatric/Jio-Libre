package com.jioenhance.mobile.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.SignalWifi4Bar
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jioenhance.mobile.adb.AdbConnectionState
import com.jioenhance.mobile.ui.LocalAppContainer
import com.jioenhance.mobile.ui.components.InfoRow
import com.jioenhance.mobile.ui.components.JioCard
import com.jioenhance.mobile.ui.components.StatusPill
import com.jioenhance.mobile.ui.components.VerticalGap
import com.jioenhance.mobile.ui.theme.JioStatusColors

/**
 * The home tab: a short status overview and one obvious next step.
 */
@Composable
fun HomeScreen(
    onStartGuide: () -> Unit,
    onOpenUpgrade: () -> Unit,
    onOpenHub: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = LocalAppContainer.current
    val viewModel: HomeViewModel = viewModel(factory = HomeViewModel.factory(container))
    val state by viewModel.uiState.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = state.headline,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = state.subHeadline,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            ConnectionCard(
                state = state,
                onRefresh = viewModel::refresh,
            )
        }

        if (state.vpnActive || state.cellularActive || state.warnings.isNotEmpty()) {
            item {
                NetworkWarningCard(state = state)
            }
        }

        item {
            if (state.setupCompleted) {
                UnlockedCard(onOpenHub = onOpenHub, onOpenUpgrade = onOpenUpgrade)
            } else {
                FirstRunCard(onStartGuide = onStartGuide)
            }
        }

        if (state.warnings.isNotEmpty()) {
            item {
                JioCard {
                    Text(
                        text = "Worth knowing",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    VerticalGap(8.dp)
                    state.warnings.forEach { warning ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = warning,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    state: HomeUiState,
    onRefresh: () -> Unit,
) {
    JioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tv,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = "Your set-top box",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            StatusPill(
                text = connectionLabel(state.connectionState),
                containerColor = connectionContainer(state.connectionState),
                contentColor = connectionContent(state.connectionState),
            )
        }

        VerticalGap(14.dp)

        InfoRow(label = "Model", value = state.detectedModel ?: state.model.code)
        if (state.firmware.isNotBlank()) {
            InfoRow(label = "Firmware", value = state.firmware)
        }
        InfoRow(
            label = "Connection",
            value = if (state.host.isBlank()) {
                "Not connected yet"
            } else {
                "${state.host}:${state.port}"
            },
        )
        state.phoneIpv4?.let { address ->
            InfoRow(label = "Phone address", value = address)
        }

        VerticalGap(12.dp)

        OutlinedButton(
            onClick = onRefresh,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Check again",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun NetworkWarningCard(state: HomeUiState) {
    JioCard {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (state.vpnActive) Icons.Rounded.VpnKey else Icons.Rounded.SignalWifi4Bar,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "Your phone's network",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        VerticalGap(10.dp)

        if (state.vpnActive) {
            Text(
                text = "A VPN is on. Turn it off, or your phone will not reach the box.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VerticalGap(8.dp)
        }
        if (state.cellularActive) {
            Text(
                text = "Mobile data is active. Keep the phone on Wi-Fi.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VerticalGap(8.dp)
        }
        if (!state.vpnActive && !state.cellularActive) {
            Text(
                text = "The phone is on Wi-Fi and no VPN is running. You are ready to connect.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FirstRunCard(onStartGuide: () -> Unit) {
    JioCard {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Router,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "First time here?",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        VerticalGap(10.dp)
        Text(
            text = "The setup walks you through six pages: the hotspot, the box joining it, " +
                "the box finding this phone, one restart, one tick on the television, and you " +
                "are done. Then the upgrade does the rest. A phone hotspot is enough.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VerticalGap(16.dp)
        Button(
            onClick = onStartGuide,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(),
        ) {
            Text(
                text = "Start the setup",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun UnlockedCard(
    onOpenHub: () -> Unit,
    onOpenUpgrade: () -> Unit,
) {
    JioCard {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = JioStatusColors.success,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "Already unlocked",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        VerticalGap(10.dp)
        Text(
            text = "The upgrade has already run on this phone. Use the TV Hub to control the box, " +
                "or run the upgrade again if something changed.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VerticalGap(16.dp)
        Button(
            onClick = onOpenHub,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(
                text = "Open TV Hub",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
        VerticalGap(10.dp)
        OutlinedButton(
            onClick = onOpenUpgrade,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(
                text = "Run upgrade again",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun connectionLabel(state: AdbConnectionState): String = when (state) {
    AdbConnectionState.DISCONNECTED -> "Offline"
    AdbConnectionState.CONNECTING -> "Linking"
    AdbConnectionState.AUTH_REQUIRED -> "Confirm"
    AdbConnectionState.CONNECTED -> "Online"
    AdbConnectionState.FAILED -> "Failed"
}

@Composable
private fun connectionContainer(state: AdbConnectionState) = when (state) {
    AdbConnectionState.CONNECTED -> JioStatusColors.successContainer
    AdbConnectionState.FAILED -> JioStatusColors.errorContainer
    else -> MaterialTheme.colorScheme.surfaceContainerHighest
}

@Composable
private fun connectionContent(state: AdbConnectionState) = when (state) {
    AdbConnectionState.CONNECTED -> JioStatusColors.onSuccessContainer
    AdbConnectionState.FAILED -> JioStatusColors.onErrorContainer
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
