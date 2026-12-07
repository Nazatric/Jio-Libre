package com.jioenhance.mobile.ui

import androidx.compose.runtime.compositionLocalOf
import com.jioenhance.mobile.AppContainer

/**
 * Makes the [AppContainer] available to every composable without a DI framework.
 */
val LocalAppContainer = compositionLocalOf<AppContainer> {
    error("AppContainer was not provided. Wrap the content in CompositionLocalProvider(LocalAppContainer provides …).")
}
