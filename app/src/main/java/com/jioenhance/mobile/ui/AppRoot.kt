package com.jioenhance.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jioenhance.mobile.data.SetupBus
import com.jioenhance.mobile.data.UnlockBus

private enum class Dest(val label: String, val title: String, val icon: ImageVector) {
    HOME("Home", "JioEnhance", Icons.Outlined.Home),
    UNLOCK("Unlock", "ADB unlock", Icons.Outlined.Lock),
    SETUP("Setup", "Setup suite", Icons.Outlined.Build),
    APPS("Apps", "Apps", Icons.Outlined.ShoppingCart),
    CONSOLE("Console", "Console", Icons.Outlined.List)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(viewModel: MainViewModel = viewModel()) {
    val state by viewModel.state.collectAsState()
    val unlock by UnlockBus.state.collectAsState()
    val setup by SetupBus.state.collectAsState()

    var route by rememberSaveable { mutableStateOf(Dest.HOME.name) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            snackbar.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    val activeDest = Dest.entries.firstOrNull { it.name == route }
    val title = when (route) {
        "WIZARD" -> "Guided setup"
        "REMOTE" -> "Remote"
        "SETTINGS" -> "Settings"
        else -> activeDest?.title ?: "JioEnhance"
    }

    BackHandler(enabled = route != Dest.HOME.name) {
        route = Dest.HOME.name
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(title) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background
                ),
                actions = {
                    IconButton(onClick = { route = "SETTINGS" }) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                Dest.entries.forEach { dest ->
                    NavigationBarItem(
                        selected = route == dest.name,
                        onClick = { route = dest.name },
                        icon = { Icon(dest.icon, contentDescription = dest.label) },
                        label = { Text(dest.label) }
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(padding)

        when (route) {
            Dest.HOME.name -> HomeScreen(
                state = state,
                unlock = unlock,
                onNavigate = { route = it },
                viewModel = viewModel,
                modifier = contentModifier
            )

            Dest.UNLOCK.name -> UnlockScreen(
                state = state,
                unlock = unlock,
                viewModel = viewModel,
                modifier = contentModifier
            )

            Dest.SETUP.name -> SetupScreen(
                state = state,
                setup = setup,
                viewModel = viewModel,
                modifier = contentModifier
            )

            Dest.APPS.name -> AppsScreen(
                state = state,
                viewModel = viewModel,
                modifier = contentModifier
            )

            Dest.CONSOLE.name -> ConsoleScreen(
                state = state,
                viewModel = viewModel,
                modifier = contentModifier
            )

            "REMOTE" -> RemoteScreen(
                viewModel = viewModel,
                modifier = contentModifier
            )

            "SETTINGS" -> SettingsScreen(
                state = state,
                viewModel = viewModel,
                modifier = contentModifier
            )

            "WIZARD" -> WizardScreen(
                state = state,
                unlock = unlock,
                viewModel = viewModel,
                onNavigate = { route = it },
                modifier = contentModifier
            )
        }
    }
}
