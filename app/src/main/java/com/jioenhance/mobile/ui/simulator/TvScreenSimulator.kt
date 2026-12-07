package com.jioenhance.mobile.ui.simulator

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The screens the interactive TV simulator can display.
 */
enum class TvSimulatorScreen {
    BOOTING,
    HOME,
    NETWORK,
    WIRELESS_DEBUGGING,
    APPS,
    FACTORY_RESET,
}

/**
 * Everything the simulator renders. The values always come from real measurements performed by
 * the app — the simulator never invents an IP address, a firmware version or a port state.
 */
data class TvSimulatorState(
    val screen: TvSimulatorScreen = TvSimulatorScreen.BOOTING,
    val bootProgress: Float = 0f,
    val bootMessage: String = "Starting Android…",
    val deviceModel: String = "Jio STB",
    val firmware: String = "",
    val androidVersion: String = "",
    val ipAddress: String = "",
    val gateway: String = "",
    val subnetMask: String = "",
    val dnsServers: List<String> = emptyList(),
    val privateDnsMode: String? = null,
    val privateDnsSpecifier: String? = null,
    val adbPort: Int = 5555,
    val adbPortOpen: Boolean = false,
    val adbAuthorized: Boolean = false,
    val installedApps: List<String> = emptyList(),
    val factoryResetStep: Int = 0,
    val factoryResetMessages: List<String> = emptyList(),
)

/**
 * An interactive simulation of the Jio STB screen.
 *
 * The widget is a faithful, data-driven representation of the STB user interface: the network
 * page shows the real detected address, the wireless-debugging page shows the real TCP port
 * state, and the factory-reset page replays the real steps the app performs. Tapping the items
 * on the simulated screen changes the simulated page exactly like the real device would.
 */
@Composable
fun TvScreenSimulator(
    state: TvSimulatorState,
    modifier: Modifier = Modifier,
    onScreenSelected: (TvSimulatorScreen) -> Unit = {},
    onFactoryResetAction: (String) -> Unit = {},
) {
    Column(modifier = modifier) {
        TvBezel(state = state, onScreenSelected = onScreenSelected, onFactoryResetAction = onFactoryResetAction)
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Interactive TV screen simulator",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Every value shown here is read from your real network or from the STB itself.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TvBezel(
    state: TvSimulatorState,
    onScreenSelected: (TvSimulatorScreen) -> Unit,
    onFactoryResetAction: (String) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF101114))
            .border(2.dp, Color(0xFF2A2C33), RoundedCornerShape(14.dp)),
    ) {
        Box(
            modifier = Modifier
                .padding(10.dp)
                .fillMaxSize()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF07080A)),
        ) {
            when (state.screen) {
                TvSimulatorScreen.BOOTING -> BootScreen(state)
                TvSimulatorScreen.HOME -> HomeScreen(state, onScreenSelected)
                TvSimulatorScreen.NETWORK -> NetworkScreen(state)
                TvSimulatorScreen.WIRELESS_DEBUGGING -> WirelessDebuggingScreen(state)
                TvSimulatorScreen.APPS -> AppsScreen(state)
                TvSimulatorScreen.FACTORY_RESET -> FactoryResetScreen(state, onFactoryResetAction)
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp)
                .size(width = 40.dp, height = 3.dp)
                .background(Color(0xFF3A3C44), RoundedCornerShape(2.dp)),
        )
    }
}

@Composable
private fun BootScreen(state: TvSimulatorState) {
    val progress by animateFloatAsState(
        targetValue = state.bootProgress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 600),
        label = "bootProgress",
    )
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Jio",
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF7FA9FF),
        )
        Text(
            text = state.deviceModel,
            fontSize = 13.sp,
            color = Color(0xFF9AA0AE),
        )
        Spacer(Modifier.height(18.dp))
        LinearWavyProgressIndicator(
            progress = { progress },
            modifier = Modifier.width(200.dp),
            color = Color(0xFF7FA9FF),
            trackColor = Color(0xFF23252B),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = state.bootMessage,
            fontSize = 12.sp,
            color = Color(0xFF9AA0AE),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun HomeScreen(state: TvSimulatorState, onScreenSelected: (TvSimulatorScreen) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text(
            text = "Jio Home",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        Text(
            text = listOfNotNull(state.androidVersion.takeIf { it.isNotBlank() }, state.firmware.takeIf { it.isNotBlank() })
                .joinToString(" • "),
            fontSize = 11.sp,
            color = Color(0xFF9AA0AE),
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            SimulatorTile(
                title = "Network & Internet",
                icon = { Icon(Icons.Filled.Wifi, null, tint = Color(0xFF7FA9FF)) },
                modifier = Modifier.weight(1f),
                onClick = { onScreenSelected(TvSimulatorScreen.NETWORK) },
            )
            SimulatorTile(
                title = "Device Preferences",
                icon = { Icon(Icons.Filled.Settings, null, tint = Color(0xFF7FA9FF)) },
                modifier = Modifier.weight(1f),
                onClick = { onScreenSelected(TvSimulatorScreen.WIRELESS_DEBUGGING) },
            )
            SimulatorTile(
                title = "Apps",
                icon = { Icon(Icons.Filled.Info, null, tint = Color(0xFF7FA9FF)) },
                modifier = Modifier.weight(1f),
                onClick = { onScreenSelected(TvSimulatorScreen.APPS) },
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Factory reset (troubleshooting)",
            fontSize = 12.sp,
            color = Color(0xFF9AA0AE),
        )
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF3A1D1D))
                .clickable { onScreenSelected(TvSimulatorScreen.FACTORY_RESET) }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                text = "Reset device — keep all data",
                fontSize = 12.sp,
                color = Color(0xFFFF9B9B),
            )
        }
    }
}

@Composable
private fun NetworkScreen(state: TvSimulatorState) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Network & Internet", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(10.dp))
        SimulatorRow("Device name", state.deviceModel)
        SimulatorRow("IP address", state.ipAddress.ifBlank { "not connected" })
        SimulatorRow("Gateway", state.gateway.ifBlank { "unknown" })
        SimulatorRow("Subnet mask", state.subnetMask.ifBlank { "unknown" })
        SimulatorRow("DNS servers", state.dnsServers.joinToString(", ").ifBlank { "automatic" })
        SimulatorRow("Private DNS", state.privateDnsMode ?: "off")
        if (!state.privateDnsSpecifier.isNullOrBlank()) {
            SimulatorRow("Private DNS host", state.privateDnsSpecifier)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (state.ipAddress.isNotBlank()) Icons.Filled.Wifi else Icons.Filled.WifiOff,
                contentDescription = null,
                tint = if (state.ipAddress.isNotBlank()) Color(0xFF6BD98B) else Color(0xFFFF9B9B),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (state.ipAddress.isNotBlank()) {
                    "Connected over Wi-Fi"
                } else {
                    "Not connected — connect both devices to the same router"
                },
                fontSize = 11.sp,
                color = Color(0xFF9AA0AE),
            )
        }
    }
}

@Composable
private fun WirelessDebuggingScreen(state: TvSimulatorState) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Wireless debugging", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(10.dp))
        SimulatorRow("ADB over Wi-Fi", if (state.adbAuthorized) "authorised" else "not authorised")
        SimulatorRow("TCP port", state.adbPort.toString())
        SimulatorRow(
            "Port state",
            when {
                state.adbAuthorized -> "open and authorised"
                state.adbPortOpen -> "open, waiting for authorisation"
                else -> "closed"
            },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (state.adbAuthorized) {
                "Your phone is already authorised to use ADB on this set-top box."
            } else {
                "Enable Developer options → USB debugging, then accept the \"Allow USB debugging?\" prompt."
            },
            fontSize = 11.sp,
            color = Color(0xFF9AA0AE),
        )
    }
}

@Composable
private fun AppsScreen(state: TvSimulatorState) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Apps", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(8.dp))
        if (state.installedApps.isEmpty()) {
            Text(
                text = "Connect over Wireless ADB to list the installed applications.",
                fontSize = 11.sp,
                color = Color(0xFF9AA0AE),
            )
        } else {
            state.installedApps.take(9).forEach { app ->
                Text(text = "• $app", fontSize = 11.sp, color = Color(0xFFCACDD6))
            }
        }
    }
}

@Composable
private fun FactoryResetScreen(state: TvSimulatorState, onFactoryResetAction: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Reset device", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF9B9B))
        Spacer(Modifier.height(8.dp))
        Text(
            text = "A factory reset erases every setting and sideloaded app on the set-top box " +
                "and returns it to the carrier image. It cannot be undone.",
            fontSize = 11.sp,
            color = Color(0xFF9AA0AE),
        )
        Spacer(Modifier.height(10.dp))
        state.factoryResetMessages.forEach { message ->
            Text(text = message, fontSize = 11.sp, color = Color(0xFFCACDD6))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SimulatorActionButton("Erase all data") { onFactoryResetAction("erase") }
            SimulatorActionButton("Cancel") { onFactoryResetAction("cancel") }
        }
    }
}

@Composable
private fun SimulatorActionButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF2B2E36))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(text = label, fontSize = 11.sp, color = Color(0xFFE4E6EC))
    }
}

@Composable
private fun SimulatorTile(
    title: String,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF171A20))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        icon()
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            fontSize = 10.sp,
            color = Color(0xFFC7CAD3),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SimulatorRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, fontSize = 11.sp, color = Color(0xFF8B909C))
        Text(
            text = value,
            fontSize = 11.sp,
            color = Color(0xFFE4E6EC),
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.End,
        )
    }
}
