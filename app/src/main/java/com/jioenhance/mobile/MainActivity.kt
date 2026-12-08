package com.jioenhance.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.jioenhance.mobile.ui.LocalAppContainer
import com.jioenhance.mobile.ui.home.HomeScreen
import com.jioenhance.mobile.ui.setup.SetupWizardScreen
import com.jioenhance.mobile.ui.hub.EverydayHubScreen
import com.jioenhance.mobile.ui.theme.JioEnhanceTheme
import com.jioenhance.mobile.ui.upgrade.UpgradeScreen

/**
 * Application entry point: hosts the Material 3 Expressive navigation shell and the four tabs.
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

/**
 * The four top-level destinations of the app.
 */
private enum class AppDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    HOME("home", "Home", Icons.Rounded.Dashboard),
    GUIDE("guide", "Guide", Icons.Rounded.School),
    UPGRADE("upgrade", "Upgrade", Icons.Rounded.PlaylistPlay),
    HUB("hub", "TV Hub", Icons.Rounded.Tv),
}

@Composable
fun JioEnhanceAppRoot() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    Scaffold(
        bottomBar = {
            NavigationBar {
                AppDestination.entries.forEach { destination ->
                    val selected = currentDestination?.hierarchy
                        ?.any { it.route == destination.route } == true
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
                        label = {
                            Text(
                                text = destination.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AppDestination.HOME.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            composable(AppDestination.HOME.route) {
                AnimatedContent(
                    targetState = AppDestination.HOME,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "tab-home",
                ) {
                    HomeScreen(
                        onStartGuide = { navController.navigate(AppDestination.GUIDE.route) },
                        onOpenUpgrade = { navController.navigate(AppDestination.UPGRADE.route) },
                        onOpenHub = { navController.navigate(AppDestination.HUB.route) },
                    )
                }
            }
            composable(AppDestination.GUIDE.route) {
                AnimatedContent(
                    targetState = AppDestination.GUIDE,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "tab-guide",
                ) {
                    SetupWizardScreen(
                        onFinished = { navController.navigate(AppDestination.UPGRADE.route) },
                        onOpenUpgrade = { navController.navigate(AppDestination.UPGRADE.route) },
                        onOpenHub = { navController.navigate(AppDestination.HUB.route) },
                    )
                }
            }
            composable(AppDestination.UPGRADE.route) {
                AnimatedContent(
                    targetState = AppDestination.UPGRADE,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "tab-upgrade",
                ) {
                    UpgradeScreen()
                }
            }
            composable(AppDestination.HUB.route) {
                AnimatedContent(
                    targetState = AppDestination.HUB,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "tab-hub",
                ) {
                    EverydayHubScreen()
                }
            }
        }
    }
}
