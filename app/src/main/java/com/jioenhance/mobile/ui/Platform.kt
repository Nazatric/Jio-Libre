package com.jioenhance.mobile.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast

/** Opens a web page on the phone (NextDNS setup, upstream docs, ...). */
fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        Toast.makeText(context, "No browser found", Toast.LENGTH_SHORT).show()
    }
}

/** Opens a system settings page, falling back to the top-level settings app. */
fun openSystemSettings(context: Context, action: String) {
    val candidates = listOf(
        Intent(action),
        Intent(Settings.ACTION_SETTINGS)
    )
    for (intent in candidates) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: Exception) {
            // Try the next one.
        }
    }
    Toast.makeText(context, "This phone has no settings app for that page", Toast.LENGTH_SHORT)
        .show()
}

object SystemActions {
    const val TETHER_SETTINGS = "android.settings.TETHER_SETTINGS"
    const val WIFI_SETTINGS = Settings.ACTION_WIFI_SETTINGS
    const val PRIVATE_DNS_SETTINGS = "android.settings.PRIVATE_DNS_SETTINGS"
    const val DEVELOPER_SETTINGS = Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
}
