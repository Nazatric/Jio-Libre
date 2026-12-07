package com.jioenhance.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jioenhance.mobile.data.NextDnsGuide
import com.jioenhance.mobile.data.UnlockSnapshot

@Composable
fun WizardScreen(
    state: AppUiState,
    unlock: UnlockSnapshot,
    viewModel: MainViewModel,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { viewModel.refreshNetwork() }
    val phoneReady = !state.lanIp.isNullOrBlank()
    val hotspot = state.lanInterface.startsWith("ap")
    val credsReady = state.nextDnsProfile.isNotBlank() && state.nextDnsKey.isNotBlank()
    val dnsReady = state.nextDnsVerified
    val adbOpen = unlock.adbOpen || state.stbPortOpen == true
    val adbReady = state.adbConnected
    val privateDns = NextDnsGuide.privateDnsHost(state.nextDnsProfile)

    ScreenContainer(modifier = modifier) {
        Text("Guided setup", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Start from where your TV is now. The reset, the skipped Jio login, the " +
                "hidden Android Settings and the hotspot connection are already done, so this " +
                "guide does not ask for them again.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // 1 -------------------------------------------------------------------------------
        WizardCard(
            number = 1,
            title = "Phone hotspot address",
            detail = when {
                phoneReady && hotspot ->
                    "This phone is ${state.lanIp} on ${state.lanInterface}. That is the " +
                        "address the TV must reach."
                phoneReady ->
                    "This phone is ${state.lanIp} on ${state.lanInterface}. If the TV is on " +
                        "your phone hotspot, turn the hotspot on so the ap0 address appears."
                else ->
                    "No hotspot or Wi-Fi IPv4 address yet. Turn on the hotspot the STB is " +
                        "connected to, then tap Refresh."
            },
            state = if (phoneReady) StepState.DONE else StepState.ACTIVE
        ) {
            if (phoneReady) {
                CopyableValue(
                    label = if (hotspot) "Hotspot address" else "LAN address",
                    value = state.lanIp.orEmpty()
                )
            }
            ActionRow {
                OutlinedButton(onClick = { viewModel.refreshNetwork() }) {
                    Text("Refresh")
                }
                OutlinedButton(
                    onClick = { openSystemSettings(context, SystemActions.TETHER_SETTINGS) }
                ) {
                    Text("Hotspot settings")
                }
            }
        }

        // 2 -------------------------------------------------------------------------------
        WizardCard(
            number = 2,
            title = "Send acs.oss.jio.com to this phone",
            detail = when {
                dnsReady ->
                    "Verified in NextDNS: ${NextDnsGuide.REWRITE_HOST} points at ${state.lanIp}."
                credsReady && phoneReady ->
                    "Profile ${state.nextDnsProfile} is saved. Apply the rewrite, then verify it."
                phoneReady ->
                    "Add your NextDNS profile ID and API key in Settings, then come back."
                else ->
                    "Get the phone address in step 1 first."
            },
            state = when {
                dnsReady -> StepState.DONE
                credsReady && phoneReady -> StepState.ACTIVE
                else -> StepState.TODO
            }
        ) {
            if (privateDns.isNotBlank()) {
                CopyableValue(label = "TV Private DNS hostname", value = privateDns)
            }
            if (state.nextDnsTarget != null && !dnsReady) {
                Text(
                    text = "The rewrite currently points at ${state.nextDnsTarget}, not " +
                        "${state.lanIp ?: "this phone"}. Apply it again after the hotspot " +
                        "address changes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
            ActionRow {
                Button(
                    onClick = { viewModel.applyNextDns() },
                    enabled = credsReady && phoneReady && !state.busy
                ) {
                    Text("Apply rewrite")
                }
                OutlinedButton(
                    onClick = { viewModel.verifyNextDns() },
                    enabled = credsReady && phoneReady && !state.busy
                ) {
                    Text("Verify")
                }
                OutlinedButton(onClick = { onNavigate("SETTINGS") }) {
                    Text("NextDNS settings")
                }
                OutlinedButton(
                    onClick = {
                        openUrl(
                            context,
                            NextDnsGuide.setupUrl(state.nextDnsProfile)
                        )
                    }
                ) {
                    Text("Open NextDNS")
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Info, contentDescription = null)
                    Text("On the TV", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = "Open the hidden Android Settings on the TV with the remote:\n" +
                        "1. My Music → Settings → Eject USB.\n" +
                        "2. Internal Storage → Apps → Settings (the gear icon) → Open.\n" +
                        "3. If Open is missing, scroll to the bottom of All apps and " +
                        "enable Show system apps, then open Settings there.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "In Android Settings:\n" +
                        "4. Network & Internet → Wi-Fi → the phone hotspot. Open IP settings " +
                        "and choose DHCP. Do not enter the phone address as DNS; an " +
                        "unrooted app cannot answer on port 53.\n" +
                        "5. Back in Network & Internet, open Private DNS → Private DNS " +
                        "provider hostname and paste the hostname above exactly.\n" +
                        "6. Press Save. If the TV has no Private DNS menu, open the Wi-Fi " +
                        "network → IP settings → Static and enter the two DNS servers from " +
                        "the Linked IP box on the NextDNS page. Keep the TV's own IP and " +
                        "gateway unchanged.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "7. Cold boot the STB: unplug the 12 V power barrel, wait five full " +
                        "seconds, plug it back in. Sleep and the remote's Restart keep the " +
                        "cached ACS address, so they are not enough.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                    Text(
                        text = "The TV must show an internet connection on this hotspot. " +
                            "If it says No Internet, switch IP settings back to DHCP, check " +
                            "that mobile data is on, then reconnect the TV to the hotspot.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        Icons.Outlined.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                    Text(
                        text = "If the TV says No Internet, set IP settings back to DHCP " +
                            "first. A leftover static DNS from another tool is the usual cause.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 3 -------------------------------------------------------------------------------
        WizardCard(
            number = 3,
            title = "Start the unlock server",
            detail = when {
                unlock.stage >= UnlockSnapshot.STAGE_ADB_OPEN ->
                    "ADB is open on ${unlock.stbIp ?: state.stbIp}."
                unlock.running ->
                    "Listening on ${unlock.ports.joinToString(", ").ifBlank { "8443, 9443, 7443" }}. " +
                        "Stage ${unlock.stage} of 5. Cold boot the TV now."
                else ->
                    "Start the server before you power-cycle the TV. The TV must contact " +
                        "this phone within the first minute after boot."
            },
            state = when {
                unlock.stage >= UnlockSnapshot.STAGE_ADB_OPEN -> StepState.DONE
                unlock.running -> StepState.ACTIVE
                dnsReady -> StepState.ACTIVE
                else -> StepState.TODO
            }
        ) {
            if (unlock.running) {
                StageList(unlock)
            }
            ActionRow {
                Button(
                    onClick = { viewModel.startUnlock() },
                    enabled = !unlock.running && dnsReady
                ) {
                    Text(if (unlock.running) "Server running" else "Start server")
                }
                OutlinedButton(
                    onClick = { viewModel.stopUnlock() },
                    enabled = unlock.running
                ) {
                    Text("Stop")
                }
                OutlinedButton(onClick = { onNavigate("UNLOCK") }) {
                    Text("Live log")
                }
            }
            if (unlock.tlsRejections > 0 && !unlock.adbOpen) {
                Text(
                    text = "The TV rejected the ${unlock.chain?.label ?: state.model.chain.label} " +
                        "certificate ${unlock.tlsRejections} time(s). Try the other chain.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
                ActionRow {
                    OutlinedButton(
                        onClick = { viewModel.restartUnlock(state.model.alternateChain) }
                    ) {
                        Text("Try ${state.model.alternateChain.label}")
                    }
                }
            }
            unlock.lastError?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        // 4 -------------------------------------------------------------------------------
        WizardCard(
            number = 4,
            title = "Connect ADB and run the suite",
            detail = when {
                adbReady -> "Connected to ${state.adbModel.ifBlank { "the STB" }}. Ready to run."
                adbOpen -> "Port 5555 is open. Put the TV remote next to you and tap Connect."
                else -> "This unlocks after the TV reaches the server and opens port 5555."
            },
            state = when {
                adbReady -> StepState.DONE
                adbOpen -> StepState.ACTIVE
                else -> StepState.TODO
            }
        ) {
            if (adbOpen && !adbReady) {
                Text(
                    text = "On the TV, tick “Always allow from this computer” and press Allow " +
                        "on the USB debugging prompt. If no prompt appears, unplug and replug " +
                        "the TV power once.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            ActionRow {
                Button(
                    onClick = {
                        viewModel.setStbIp(unlock.stbIp ?: state.stbIp)
                        viewModel.connectAdb()
                    },
                    enabled = !state.busy && (adbOpen || state.stbIp.isNotBlank())
                ) {
                    Text(if (adbReady) "Reconnect" else "Connect ADB")
                }
                OutlinedButton(onClick = { viewModel.testAdbPort() }) {
                    Text("Test port 5555")
                }
                OutlinedButton(onClick = { onNavigate("SETUP") }) {
                    Text("Open the suite")
                }
            }
            if (adbReady) {
                Text(
                    text = "The suite opens with your saved preset and switches. The first " +
                        "run downloads the upstream APKs, so keep the hotspot online.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            )
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "If the TV never contacts the server",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "• The hotspot must have real internet. Open a web page on this " +
                        "phone while the hotspot is on.\n" +
                        "• The TV must be on this hotspot, not the old no-internet Wi-Fi.\n" +
                        "• Private DNS must be the hostname above, or the two Linked IP DNS " +
                        "servers. A static DNS of the phone address cannot answer.\n" +
                        "• The rewrite target must match the current hotspot address. Tap " +
                        "Verify after every hotspot restart.\n" +
                        "• Cold boot the TV. Sleep and the remote's restart keep the cached ACS IP.\n" +
                        "• If the TV shows No Internet, set its IP settings back to DHCP and " +
                        "check that mobile data is on.",
                    style = MaterialTheme.typography.bodyMedium
                )
                ActionRow {
                    OutlinedButton(onClick = { viewModel.verifyNextDns() }) {
                        Text("Verify rewrite")
                    }
                    OutlinedButton(
                        onClick = {
                            openUrl(context, NextDnsGuide.setupUrl(state.nextDnsProfile))
                        }
                    ) {
                        Text("NextDNS page")
                    }
                    OutlinedButton(onClick = { onNavigate("CONSOLE") }) {
                        Text("Console")
                    }
                }
            }
        }
    }
}

@Composable
private fun WizardCard(
    number: Int,
    title: String,
    detail: String,
    state: StepState,
    actions: @Composable () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StepMarker(
                number = number,
                title = title,
                detail = detail,
                state = state
            )
            actions()
        }
    }
}

@Composable
private fun StageList(unlock: UnlockSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StageRow(1, "TLS listeners", "8443, 9443 and 7443 bound on this phone", unlock)
        StageRow(2, "Certificate accepted", "The TV completed the TLS handshake", unlock)
        StageRow(3, "Inform", "The TV opened a CWMP session", unlock)
        StageRow(4, "Flags injected", "USBDebugging, DebugValidityDate, FOTA.Disable", unlock)
        StageRow(5, "ADB open", "Port 5555 answers on the TV", unlock)
    }
}

@Composable
private fun StageRow(
    stage: Int,
    title: String,
    detail: String,
    unlock: UnlockSnapshot
) {
    val state = when {
        unlock.stage >= stage -> StepState.DONE
        unlock.running && unlock.stage == stage - 1 -> StepState.ACTIVE
        unlock.stage < stage -> StepState.TODO
        else -> StepState.TODO
    }
    StepMarker(number = stage, title = title, detail = detail, state = state)
}
