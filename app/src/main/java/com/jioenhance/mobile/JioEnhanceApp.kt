package com.jioenhance.mobile

import android.app.Application
import com.jioenhance.mobile.adb.AdbConnectionManager
import com.jioenhance.mobile.data.PackageBackupRepository
import com.jioenhance.mobile.data.StbAssetRepository
import com.jioenhance.mobile.data.database.JioEnhanceDatabase
import com.jioenhance.mobile.data.preferences.AppPreferencesRepository
import com.jioenhance.mobile.network.NetworkDiagnostics

/**
 * Application entry point and manual dependency container.
 *
 * The container is intentionally simple: a single instance owned by the [Application] object,
 * exposed to the Compose tree through the AndroidViewModel/`LocalAppContainer` mechanism.
 */
class JioEnhanceApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/**
 * Holds the long-lived application services.
 */
class AppContainer(application: Application) {

    val preferencesRepository: AppPreferencesRepository = AppPreferencesRepository(application)

    val database: JioEnhanceDatabase = JioEnhanceDatabase.getInstance(application)

    val assetRepository: StbAssetRepository = StbAssetRepository(application)

    val adbConnectionManager: AdbConnectionManager = AdbConnectionManager(application)

    val networkDiagnostics: NetworkDiagnostics = NetworkDiagnostics()

    val packageBackupRepository: PackageBackupRepository =
        PackageBackupRepository(application, adbConnectionManager)
}
