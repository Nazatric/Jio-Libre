package com.jioenhance.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.jioenhance.mobile.ui.LocalAppContainer
import com.jioenhance.mobile.ui.hub.EverydayHubScreen
import com.jioenhance.mobile.ui.theme.JioEnhanceTheme
import com.jioenhance.mobile.ui.wizard.SetupRunnerScreen
import com.jioenhance.mobile.ui.wizard.SetupWizardScreen
import com.jioenhance.mobile.ui.wizard.WelcomeScreen

/**
 * Application entry point: hosts the Material 3 Expressive navigation shell and the four main flows.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as JioEnhanceApp).container
        setContent {
            JioEnhanceTheme {
                CompositionLocalProvider(LocalAppContainer provides container) {
                    JioEnhanceAppRoot()
                }
            }
        }
    }
}

private enum class AppDestination(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
) {
    WELCOME("welcome", "Welcome", Icons.Filled.Tv),
    WIZARD("wizard", "Setup", Icons.Filled.Settings),
    RUNNER("runner", "Runner", Icons.Filled.PlayCircle),
    HUB("hub", "TV Hub", Icons.Filled.Dashboard),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JioEnhanceAppRoot() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = AppDestination.entries
                            .firstOrNull { destination ->
                                currentDestination?.hierarchy?.any { it.route == destination.route } == true
                            }
                            ?.label ?: "JioEnhance",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    if (currentDestination?.route != AppDestination.WELCOME.route) {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                AppDestination.entries.forEach { destination ->
                    val selected = currentDestination?.hierarchy?.any { it.route == destination.route } == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(destination.route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(destination.icon, contentDescription = destination.label) },
                        label = { Text(destination.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AppDestination.WELCOME.route,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            composable(AppDestination.WELCOME.route) {
                WelcomeScreen(
                    onOpenSetup = { model ->
                        navController.navigate(AppDestination.WIZARD.route) {
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable(AppDestination.WIZARD.route) {
                SetupWizardScreen(
                    onContinueToRunner = { navController.navigate(AppDestination.RUNNER.route) },
                )
            }
            composable(AppDestination.RUNNER.route) {
                SetupRunnerScreen(
                    onOpenHub = { navController.navigate(AppDestination.HUB.route) },
                )
            }
            composable(AppDestination.HUB.route) {
                EverydayHubScreen()
            }
        }
    }
}
