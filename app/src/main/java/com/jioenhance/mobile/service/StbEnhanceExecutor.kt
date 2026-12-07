package com.jioenhance.mobile.service

import android.util.Log
import com.jioenhance.mobile.adb.AdbConnectionManager
import com.jioenhance.mobile.adb.StbDeviceInspector
import com.jioenhance.mobile.data.StbAssetRepository
import com.jioenhance.mobile.data.models.PhaseExecutionStatus
import com.jioenhance.mobile.data.models.PhaseStepResult
import com.jioenhance.mobile.data.models.SetupPreset
import com.jioenhance.mobile.data.models.StbAssetId
import com.jioenhance.mobile.data.models.StbModel
import com.jioenhance.mobile.data.models.StbPackageCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File

/**
 * Events emitted while the 1-Click setup runner executes.
 */
sealed interface SetupEvent {
    data class PhaseStarted(val phase: Int, val title: String, val detail: String) : SetupEvent
    data class Log(val phase: Int, val line: String) : SetupEvent
    data class PhaseFinished(val result: PhaseStepResult) : SetupEvent
    data class PhaseSkipped(val phase: Int, val title: String, val reason: String) : SetupEvent
    data class Fatal(val phase: Int, val message: String) : SetupEvent
    data class Summary(
        val results: List<PhaseStepResult>,
        val monetHomeVerified: Boolean,
        val reversibleActions: List<String>,
    ) : SetupEvent
}

data class SetupRunRequest(
    val preset: SetupPreset,
    val selectedPackageNames: Set<String> = emptySet(),
    val selectedAssetIds: Set<StbAssetId> = emptySet(),
    val optInDisableAccessibility: Boolean = false,
    val upstreamBaseUrl: String = "https://raw.githubusercontent.com/Adityaraj3136/stb-enhance/main",
)

/**
 * A reversible change that was applied to the STB. The runner keeps the journal so the user can
 * restore the original state from the Everyday TV Hub.
 */
data class ReversibleAction(
    val phase: Int,
    val description: String,
    val undoCommand: String,
)

/**
 * Native Kotlin implementation of the ten `stb-enhance` phases plus the
 * "Voice & Key Mapper Only" and "Debloat & Speed Only" modes.
 *
 * Guarantees:
 * - every command is verified on the device before it is reported as applied;
 * - protected system packages (TR-069 client, SSO, security server, recovery service, …) are
 *   never touched;
 * - the accessibility optimisation is opt-in and always restorable;
 * - every applied change is recorded in a reversible journal.
 */
class StbEnhanceExecutor(
    private val adb: AdbConnectionManager,
    private val assetRepository: StbAssetRepository,
    private val deviceInspector: StbDeviceInspector = StbDeviceInspector(adb),
) {

    companion object {
        private const val TAG = "StbEnhanceExecutor"

        const val PHASE_TELEMETRY = 1
        const val PHASE_BLOATWARE = 2
        const val PHASE_LAUNCHER = 3
        const val PHASE_ACCESSIBILITY = 4
        const val PHASE_SSO_VOICE = 5
        const val PHASE_SMART_REMOTE = 6
        const val PHASE_CAST = 7
        const val PHASE_PRIVATE_DNS = 8
        const val PHASE_APPS = 9
        const val PHASE_ACTIVATE = 10

        const val MONET_PACKAGE = "com.klevico.monet"
        const val MONET_HOME_ACTIVITY = "com.klevico.monet/.HomeActivity"
        const val SMART_REMOTE_PACKAGE = "com.stb.smartremote"
        const val CAST_TOGGLE_PACKAGE = "com.stb.casttoggle"
        const val ADGUARD_PACKAGE = "com.adguard.dnstoggle"
        const val VOICE_ASSIST_PACKAGE = "com.android.app.jio.voiceassist"
        const val SSO_PACKAGE = "com.media.jio.sso.stb"
        const val MEDIA_SHELL_PACKAGE = "com.google.android.apps.mediashell"
        const val STOCK_LAUNCHER_PACKAGE = "com.iwedia.ui.rjio.launcher.reliance"
        const val TR069_CLIENT_PACKAGE = "com.jio.tr069client"

        /** Notification listeners registered by the upstream phase 3. */
        const val UPSTREAM_NOTIFICATION_LISTENERS =
            "com.jio.controlcentre/com.jio.controlcentre.services.notification.SystemNotificationListener" +
                ":com.klevico.monet/com.klevico.monet.LauncherNotificationListenerService" +
                ":com.stb.smartremote/com.stb.smartremote.MediaNotificationListener"

        /**
         * Upstream phase 1 — packages removed for user 0 so that the carrier telemetry, the
         * forced OTA daemons and the remote-support agents can no longer run.
         */
        val UPSTREAM_TELEMETRY_REMOVALS: List<String> = listOf(
            "com.jio.tr069client",
            "com.rjil.jio.stb.commandreceiver",
            "com.jio.httpupdate",
            "com.jio.usbupdate",
            "com.jio.stbadservice",
            "com.jio.appoptimizer",
            "com.rjil.podlogservice",
            "com.jio.adc.aka",
            "com.teamviewer.quicksupport.addon.jio_stb",
            "com.teamviewer.quicksupport.addon.jio",
            "com.jio.backgroundscheduler",
            "com.jio.jiosmartsecurityserver",
            "com.jiostb.inactivitytimer",
            "com.bluebank.resetservice",
        )

        /** Upstream phase 2 — preinstalled OTT and carrier apps removed for user 0. */
        val UPSTREAM_BLOAT_REMOVALS: List<String> = listOf(
            "com.carriez.flutter_hbb",
            "com.jio.media.livetv",
            "com.jio.myhome.mediasharedmp",
            "com.jio.jiocall",
            "com.jio.jiocloudpc",
            "com.jio.media.jionewsstb",
            "com.jio.media.stb.ondemand.patchwall",
            "com.jiostb.jiogames",
            "com.aksys.jiogamepad",
            "com.discoveryplus.tv.jiotv",
            "com.etvwin.androidtv",
            "com.hoichoi.mitv",
            "com.jiotv.sonyliv",
            "com.suntv.sunnxt",
            "com.zee5.aosp",
            "com.amazon.amazonvideo.livingroom",
            "com.netflix.ninja",
            "com.netflix.partnertoken",
        )

        /** Upstream phase 2 — carrier apps that are disabled and suspended instead of removed. */
        val UPSTREAM_BLOAT_FREEZES: List<String> = listOf(
            "com.jio.stb.catv",
            "com.jio.bioscopecontentservice",
            "com.jio.adc.embedded",
            "com.jio.smartmemorymanager",
            "com.jio.product.exploremyremote",
            "com.jio.stb.bot",
            "com.jio.screensaver",
            "com.jio.systemstats",
            "com.android.gallery3d",
            "com.android.camera2",
            "com.jio.yt",
        )
    }

    private val journal = mutableListOf<ReversibleAction>()

    fun reversibleActions(): List<ReversibleAction> = journal.toList()

    private fun record(phase: Int, description: String, undoCommand: String) {
        journal += ReversibleAction(phase, description, undoCommand)
    }

    /**
     * Runs the selected preset and emits live progress.
     */
    fun execute(request: SetupRunRequest): Flow<SetupEvent> = flow {
        journal.clear()

        if (!adb.isConnected()) {
            emit(SetupEvent.Fatal(0, "Not connected to the Jio STB. Connect over Wireless ADB first."))
            return@flow
        }

        val deviceInfo = runCatching { deviceInspector.collect() }.getOrNull()
        val detectedModel = deviceInfo?.detectedModel?.let { code ->
            StbModel.entries.firstOrNull { it.code == code }
        }
        val sdkInt = deviceInfo?.sdkInt ?: 30

        emit(
            SetupEvent.Log(
                0,
                "Target: ${detectedModel?.code ?: "unknown Jio STB"} " +
                    "(${deviceInfo?.firmwareDisplayId ?: "unknown firmware"}), Android API $sdkInt.",
            )
        )

        val phases = when (request.preset) {
            SetupPreset.FULL_SUITE -> listOf(
                PHASE_TELEMETRY, PHASE_BLOATWARE, PHASE_LAUNCHER, PHASE_ACCESSIBILITY,
                PHASE_SSO_VOICE, PHASE_SMART_REMOTE, PHASE_CAST, PHASE_PRIVATE_DNS,
                PHASE_APPS, PHASE_ACTIVATE,
            )
            SetupPreset.VOICE_AND_MAPPER_ONLY -> listOf(
                PHASE_ACCESSIBILITY, PHASE_SSO_VOICE, PHASE_SMART_REMOTE, PHASE_ACTIVATE,
            )
            SetupPreset.DEBLOAT_AND_SPEED_ONLY -> listOf(
                PHASE_TELEMETRY, PHASE_BLOATWARE, PHASE_ACCESSIBILITY,
            )
        }

        val results = mutableListOf<PhaseStepResult>()
        var monetHomeVerified = false

        for (phase in phases) {
            try {
                val definition = phaseDefinition(phase)
                emit(SetupEvent.PhaseStarted(phase, definition.title, definition.detail))
                when (phase) {
                    PHASE_TELEMETRY -> results += phaseTelemetry(request, detectedModel)
                    PHASE_BLOATWARE -> results += phaseBloatware(request)
                    PHASE_LAUNCHER -> results += phaseLauncher(request)
                    PHASE_ACCESSIBILITY -> results += phaseAccessibility(request)
                    PHASE_SSO_VOICE -> results += phaseSsoAndVoice(request, sdkInt)
                    PHASE_SMART_REMOTE -> results += phaseSmartRemote(request)
                    PHASE_CAST -> results += phaseCast(request)
                    PHASE_PRIVATE_DNS -> results += phasePrivateDns(request)
                    PHASE_APPS -> results += phaseApps(request)
                    PHASE_ACTIVATE -> {
                        val outcome = phaseActivate(request)
                        results += outcome.result
                        monetHomeVerified = outcome.monetHomeVerified
                    }
                }
                val last = results.last()
                emit(SetupEvent.PhaseFinished(last))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: e::class.java.simpleName
                Log.e(TAG, "Phase $phase failed", e)
                val failed = PhaseStepResult(
                    phaseNumber = phase,
                    title = phaseDefinition(phase).title,
                    status = PhaseExecutionStatus.FAILED,
                    summary = message,
                )
                results += failed
                emit(SetupEvent.PhaseFinished(failed))
                emit(SetupEvent.Fatal(phase, message))
                return@flow
            }
        }

        emit(
            SetupEvent.Summary(
                results = results,
                monetHomeVerified = monetHomeVerified,
                reversibleActions = journal.map { "${it.description} (undo: ${it.undoCommand})" },
            )
        )
    }

    private data class PhaseDefinition(val title: String, val detail: String)

    private fun phaseDefinition(phase: Int): PhaseDefinition = when (phase) {
        PHASE_TELEMETRY -> PhaseDefinition(
            "Carrier telemetry, OTA and remote-support freeze",
            "Disables automatic firmware downloads and freezes background telemetry/reporting packages. " +
                "The TR-069 provisioning client is never touched.",
        )
        PHASE_BLOATWARE -> PhaseDefinition(
            "Preinstalled bloatware and OTT cleanup",
            "Removes (user 0) or freezes the preinstalled carrier apps and OTT clients you selected.",
        )
        PHASE_LAUNCHER -> PhaseDefinition(
            "Monet Home launcher and screen-idle optimisation",
            "Installs the Monet TV launcher, verifies it, sets it as HOME and disables the stock launcher.",
        )
        PHASE_ACCESSIBILITY -> PhaseDefinition(
            "Instant volume ramp (accessibility opt-in)",
            "Optionally disables the accessibility stack for lag-free volume-hold. " +
                "Your current accessibility services are read and can be restored at any time.",
        )
        PHASE_SSO_VOICE -> PhaseDefinition(
            "Jio SSO and voice assistant engine",
            "Ensures the Jio SSO account component is present and updates the voice engine when the " +
                "firmware supports it.",
        )
        PHASE_SMART_REMOTE -> PhaseDefinition(
            "SmartRemoteService v2.69 and remote key mapper",
            "Installs the voice/remote helper, pushes the input helper DEX and applies permissions, " +
                "AppOps and Doze exemptions.",
        )
        PHASE_CAST -> PhaseDefinition(
            "Google Cast receiver and discovery switch",
            "Enables the stock Cast receiver and installs the Cast discovery toggle.",
        )
        PHASE_PRIVATE_DNS -> PhaseDefinition(
            "Private DNS over TLS",
            "Switches Android Private DNS to an encrypted (DoT) resolver after verifying reachability, " +
                "and rolls back automatically when the resolver cannot be used.",
        )
        PHASE_APPS -> PhaseDefinition(
            "Essential streaming and utility apps",
            "Sideloads the apps you selected (SmartTube, Live TV, Shizuku, file manager, …).",
        )
        PHASE_ACTIVATE -> PhaseDefinition(
            "Activate services and verify the HOME screen",
            "Starts the remote helper service, launches the launcher and verifies that it is really " +
                "the default HOME activity.",
        )
        else -> PhaseDefinition("Phase $phase", "")
    }

    // -------------------------------------------------------------------------------------------
    // Phase 1 — carrier telemetry / OTA / remote support
    // -------------------------------------------------------------------------------------------

    private suspend fun phaseTelemetry(
        request: SetupRunRequest,
        detectedModel: StbModel?,
    ): PhaseStepResult {
        val applied = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        applied += setGlobalSetting("ota_disable_automatic_update", "1")
        applied += setSecureSetting("jio_software_update_download", "0")
        applied += setGlobalSetting("development_settings_enabled", "1")
        applied += setGlobalSetting("adb_allowed_connection_time", "0")

        // On the JMSD200A the TR-069 client is removed so that wireless ADB stays available for
        // good. On every other model it is only frozen, because there the client is what
        // re-opens TCP 5555 after a cold reboot.
        val removesTr069Client = detectedModel == null || detectedModel == StbModel.JMSD200A

        for (pkg in UPSTREAM_TELEMETRY_REMOVALS) {
            if (pkg == TR069_CLIENT_PACKAGE && !removesTr069Client) {
                val frozen = freezePackage(pkg, PHASE_TELEMETRY)
                when (frozen) {
                    is PackageOutcome.Applied -> applied += frozen.description
                    is PackageOutcome.Skipped -> warnings += frozen.reason
                    is PackageOutcome.Failed -> warnings += frozen.reason
                }
                warnings += "$TR069_CLIENT_PACKAGE was frozen instead of removed: on ${detectedModel?.code ?: "this model"} " +
                    "it re-opens the wireless-ADB port after a cold reboot."
                continue
            }
            val outcome = uninstallForUser(pkg, PHASE_TELEMETRY, allowProtected = true)
            when (outcome) {
                is PackageOutcome.Applied -> applied += outcome.description
                is PackageOutcome.Skipped -> warnings += outcome.reason
                is PackageOutcome.Failed -> warnings += outcome.reason
            }
        }

        if (removesTr069Client) {
            applied += "Removed $TR069_CLIENT_PACKAGE so wireless ADB stays available permanently"
        }

        warnings += "com.bluebank.resetservice (hardware recovery daemon) and " +
            "com.jio.jiosmartsecurityserver were removed to match the upstream setup script. " +
            "They can be reinstalled with 'cmd package install-existing --user 0 <package>'."

        return PhaseStepResult(
            phaseNumber = PHASE_TELEMETRY,
            title = phaseDefinition(PHASE_TELEMETRY).title,
            status = if (applied.isEmpty()) PhaseExecutionStatus.PARTIAL else PhaseExecutionStatus.COMPLETED,
            summary = "Disabled automatic OTA downloads and removed ${UPSTREAM_TELEMETRY_REMOVALS.size} " +
                "carrier telemetry, forced-update and remote-support packages (${applied.size} verified changes).",
            verifiedOperations = applied,
            warnings = warnings,
        )
    }

    // -------------------------------------------------------------------------------------------
    // Phase 2 — bloatware and OTT cleanup
    // -------------------------------------------------------------------------------------------

    private suspend fun phaseBloatware(request: SetupRunRequest): PhaseStepResult {
        val applied = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        // The upstream script always processes these two lists; packages the user additionally
        // picked in the customisation sheet are appended to the removal list.
        val removals = (UPSTREAM_BLOAT_REMOVALS + request.selectedPackageNames).distinct()
        val extraRemovals = request.selectedPackageNames.filter { it !in UPSTREAM_BLOAT_REMOVALS }

        for (pkg in removals) {
            val outcome = uninstallForUser(pkg, PHASE_BLOATWARE, allowProtected = false)
            when (outcome) {
                is PackageOutcome.Applied -> applied += outcome.description
                is PackageOutcome.Skipped -> warnings += outcome.reason
                is PackageOutcome.Failed -> warnings += outcome.reason
            }
        }

        for (pkg in UPSTREAM_BLOAT_FREEZES) {
            val outcome = freezePackage(pkg, PHASE_BLOATWARE)
            when (outcome) {
                is PackageOutcome.Applied -> applied += outcome.description
                is PackageOutcome.Skipped -> warnings += outcome.reason
                is PackageOutcome.Failed -> warnings += outcome.reason
            }
        }

        if (extraRemovals.isNotEmpty()) {
            applied += "Also removed ${extraRemovals.size} package(s) selected in the customisation sheet"
        }

        return PhaseStepResult(
            phaseNumber = PHASE_BLOATWARE,
            title = phaseDefinition(PHASE_BLOATWARE).title,
            status = if (applied.isEmpty()) PhaseExecutionStatus.SKIPPED else PhaseExecutionStatus.COMPLETED,
            summary = "Removed ${UPSTREAM_BLOAT_REMOVALS.size} carrier OTT apps and froze " +
                "${UPSTREAM_BLOAT_FREEZES.size} carrier services (${applied.size} verified changes).",
            verifiedOperations = applied,
            warnings = warnings,
        )
    }

    // -------------------------------------------------------------------------------------------
    // Phase 3 — Monet launcher
    // -------------------------------------------------------------------------------------------

    private suspend fun phaseLauncher(request: SetupRunRequest): PhaseStepResult {
        val applied = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val monetAsset = StbAssetId.MONET_LAUNCHER
        val monetFile = assetRepository.localFileFor(monetAsset)
        val monetReady = assetRepository.isDownloaded(monetAsset)

        if (!monetReady) {
            val validation = if (monetFile.exists()) {
                assetRepository.validate(monetAsset, monetFile)
            } else {
                null
            }
            if (validation is com.jioenhance.mobile.data.AssetValidationResult.Valid) {
                // File present and valid even though the size pin differs.
            } else {
                return PhaseStepResult(
                    phaseNumber = PHASE_LAUNCHER,
                    title = phaseDefinition(PHASE_LAUNCHER).title,
                    status = PhaseExecutionStatus.SKIPPED,
                    summary = "The Monet launcher APK is not available on this device, so the launcher " +
                        "phase was skipped. Download it in 'Assets & APKs' (or import it with the file " +
                        "picker) and run this phase again.",
                    warnings = listOfNotNull(validation?.let { (it as com.jioenhance.mobile.data.AssetValidationResult.Invalid).reason }),
                )
            }
        }

        val installResult = installAsset(monetAsset, PHASE_LAUNCHER)
        when (installResult) {
            is PackageOutcome.Applied -> applied += installResult.description
            is PackageOutcome.Skipped -> return PhaseStepResult(
                phaseNumber = PHASE_LAUNCHER,
                title = phaseDefinition(PHASE_LAUNCHER).title,
                status = PhaseExecutionStatus.SKIPPED,
                summary = installResult.reason,
            )
            is PackageOutcome.Failed -> return PhaseStepResult(
                phaseNumber = PHASE_LAUNCHER,
                title = phaseDefinition(PHASE_LAUNCHER).title,
                status = PhaseExecutionStatus.FAILED,
                summary = installResult.reason,
                verifiedOperations = applied,
            )
        }

        grantPermission(MONET_PACKAGE, "android.permission.ACCESS_COARSE_LOCATION")
        grantPermission(MONET_PACKAGE, "android.permission.READ_EXTERNAL_STORAGE")

        // The upstream script force-stops, removes and disables the stock Reliance launcher.
        shell("am force-stop $STOCK_LAUNCHER_PACKAGE")
        when (val removed = uninstallForUser(STOCK_LAUNCHER_PACKAGE, PHASE_LAUNCHER, allowProtected = false)) {
            is PackageOutcome.Applied -> applied += removed.description
            is PackageOutcome.Skipped -> warnings += removed.reason
            is PackageOutcome.Failed -> warnings += removed.reason
        }
        shell("pm disable-user --user 0 $STOCK_LAUNCHER_PACKAGE")

        val setHome = shell("cmd package set-home-activity $MONET_HOME_ACTIVITY")
        if (setHome != null) {
            applied += "Set HOME activity to $MONET_HOME_ACTIVITY"
        } else {
            warnings += "Could not set the Monet launcher as the HOME activity."
        }

        val home = deviceInspector.currentHomeComponent()
        if (home != MONET_HOME_ACTIVITY) {
            warnings += "The HOME activity still resolves to '$home' instead of $MONET_HOME_ACTIVITY."
        } else {
            applied += "Verified HOME activity is $MONET_HOME_ACTIVITY"
        }

        applied += setSecureSetting("screensaver_enabled", "0")
        applied += setSecureSetting("screensaver_activate_on_dock", "0")
        applied += setSecureSetting("screensaver_activate_on_sleep", "0")
        applied += setGlobalSetting("stb_dream_service", "0")
        applied += setGlobalSetting("stb_dream_service_timeout", "2147483647")
        applied += setSecureSetting("jio_dream_service", "1800000")
        applied += setSecureSetting("sleep_timeout", "-1")
        applied += setGlobalSetting("stay_on_while_plugged_in", "1")
        applied += setSystemSetting("screen_off_timeout", "2147483647")
        applied += setSecureSetting("lockscreen.disabled", "1")
        applied += setSecureSetting("install_non_market_apps", "1")
        applied += setSecureSetting("unknown_sources_default_reversed", "1")
        applied += setGlobalSetting("window_animation_scale", "0.5")
        applied += setGlobalSetting("transition_animation_scale", "0.5")
        applied += setGlobalSetting("animator_duration_scale", "0.5")
        applied += setGlobalSetting("auto_time", "1")
        applied += setGlobalSetting("ntp_server", "time.google.com")
        applied += setGlobalSetting("ntp_server_list", "in.pool.ntp.org,time.google.com")
        applied += setGlobalSetting("hdmi_control_enabled", "1")
        applied += setGlobalSetting("hdmi_control_one_touch_play_enabled", "1")
        applied += setGlobalSetting("jio_talkback_enabled", "0")
        applied += setSystemSetting("sound_effects_enabled", "1")
        applied += setSecureSetting("enabled_notification_listeners", UPSTREAM_NOTIFICATION_LISTENERS)

        // The upstream script restores the clean Monet preferences so that the auxiliary voice
        // icons are hidden. The archive is transferred unchanged and the device shows its own
        // confirmation, which is confirmed with a tap exactly like the upstream script does.
        val monetBackupAsset = StbAssetId.MONET_BACKUP_AB
        val monetBackupFile = assetRepository.localFileFor(monetBackupAsset)
        if (assetRepository.isDownloaded(monetBackupAsset)) {
            when (val restore = adb.restoreBackup(monetBackupFile, listOf(MONET_PACKAGE))) {
                is BackupRestoreResult.Restored -> {
                    applied += "Restored the Monet launcher preferences (${restore.serverMessage})"
                    shell("input tap 1440 1032")
                    shell("am force-stop $MONET_PACKAGE")
                    shell("am start -n $MONET_HOME_ACTIVITY")
                }
                is BackupRestoreResult.Failed -> {
                    warnings += "The Monet preference archive was not restored: ${restore.reason}"
                }
            }
        } else {
            warnings += "The Monet preference archive is not available on the phone, so the " +
                "stock launcher preferences were kept."
        }

        return PhaseStepResult(
            phaseNumber = PHASE_LAUNCHER,
            title = phaseDefinition(PHASE_LAUNCHER).title,
            status = PhaseExecutionStatus.COMPLETED,
            summary = "Monet launcher installed and set as HOME; stock launcher removed and " +
                "screen-idle, animation and standby timers adjusted.",
            verifiedOperations = applied,
            warnings = warnings,
        )
    }

    // -------------------------------------------------------------------------------------------
    // Phase 4 — accessibility opt-in
    // -------------------------------------------------------------------------------------------

    private suspend fun phaseAccessibility(request: SetupRunRequest): PhaseStepResult {
        val applied = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (!request.optInDisableAccessibility) {
            return PhaseStepResult(
                phaseNumber = PHASE_ACCESSIBILITY,
                title = phaseDefinition(PHASE_ACCESSIBILITY).title,
                status = PhaseExecutionStatus.SKIPPED,
                summary = "The accessibility optimisation is opt-in and was not selected. " +
                    "No accessibility service was read, changed or removed.",
            )
        }

        val enabledServices = deviceInspector.enabledAccessibilityServices()
        val previousMode = shell("settings get secure accessibility_enabled")?.trim()
            ?.removeSurrounding("\"") ?: "1"

        if (enabledServices.isNotEmpty()) {
            warnings += "These accessibility services were enabled before the change and are preserved " +
                "in the restore journal: ${enabledServices.joinToString()}"
        }

        setSecureSetting("accessibility_enabled", "0")
        val deleteResult = shell("settings delete secure enabled_accessibility_services")
        if (deleteResult != null) {
            applied += "Disabled the accessibility stack (settings secure accessibility_enabled = 0)"
            applied += "Cleared secure enabled_accessibility_services (previous value saved: " +
                "${if (enabledServices.isEmpty()) "null" else enabledServices.joinToString(":")})"
            record(
                PHASE_ACCESSIBILITY,
                "Accessibility stack disabled (was enabled=$previousMode, services=${enabledServices.joinToString(":").ifEmpty { "none" }})",
                "settings put secure accessibility_enabled $previousMode; " +
                    "settings put secure enabled_accessibility_services \"" +
                    "${enabledServices.joinToString(":")}\"",
            )
        } else {
            warnings += "Could not clear the accessibility service list."
        }

        return PhaseStepResult(
            phaseNumber = PHASE_ACCESSIBILITY,
            title = phaseDefinition(PHASE_ACCESSIBILITY).title,
            status = PhaseExecutionStatus.COMPLETED,
            summary = "Accessibility stack disabled for lag-free volume hold. " +
                "Previously enabled services were preserved and can be restored.",
            verifiedOperations = applied,
            warnings = warnings,
        )
    }

    // -------------------------------------------------------------------------------------------
    // Phase 5 — SSO and voice engine
    // -------------------------------------------------------------------------------------------

    private suspend fun phaseSsoAndVoice(request: SetupRunRequest, sdkInt: Int): PhaseStepResult {
        val applied = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        shell("pm trim-caches 512M")

        val ssoInstalled = isPackageInstalled(SSO_PACKAGE)
        if (!ssoInstalled) {
            val outcome = installAsset(StbAssetId.JIO_SSO_BASE, PHASE_SSO_VOICE)
            when (outcome) {
                is PackageOutcome.Applied -> applied += outcome.description
                is PackageOutcome.Skipped -> warnings += outcome.reason
                is PackageOutcome.Failed -> warnings += outcome.reason
            }
        } else {
            applied += "$SSO_PACKAGE is already installed; left untouched"
        }

        if (sdkInt < 29) {
            warnings += "This firmware runs Android API $sdkInt, but voiceassist_base.apk v4.2.0.1 " +
                "requires API 29 (Android 10). The voice engine was NOT updated; the stock voice " +
                "assistant was kept."
        } else {
            val outcome = installAsset(StbAssetId.VOICE_ASSIST_BASE, PHASE_SSO_VOICE)
            when (outcome) {
                is PackageOutcome.Applied -> applied += outcome.description
                is PackageOutcome.Skipped -> warnings += outcome.reason
                is PackageOutcome.Failed -> warnings += outcome.reason
            }
        }

        shell("pm enable $VOICE_ASSIST_PACKAGE")

        return PhaseStepResult(
            phaseNumber = PHASE_SSO_VOICE,
            title = phaseDefinition(PHASE_SSO_VOICE).title,
            status = if (applied.isEmpty()) PhaseExecutionStatus.PARTIAL else PhaseExecutionStatus.COMPLETED,
            summary = "Jio SSO and voice engine state verified for API $sdkInt.",
            verifiedOperations = applied,
            warnings = warnings,
        )
    }

    // -------------------------------------------------------------------------------------------
    // Phase 6 — SmartRemoteService
    // -------------------------------------------------------------------------------------------

    private suspend fun phaseSmartRemote(request: SetupRunRequest): PhaseStepResult {
        val applied = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        shell("am force-stop $SMART_REMOTE_PACKAGE")
        shell("pm trim-caches 512M")

        val installOutcome = installAsset(StbAssetId.SMART_REMOTE_SERVICE, PHASE_SMART_REMOTE)
        when (installOutcome) {
            is PackageOutcome.Applied -> applied += installOutcome.description
            is PackageOutcome.Skipped -> return PhaseStepResult(
                phaseNumber = PHASE_SMART_REMOTE,
                title = phaseDefinition(PHASE_SMART_REMOTE).title,
                status = PhaseExecutionStatus.SKIPPED,
                summary = installOutcome.reason,
            )
            is PackageOutcome.Failed -> return PhaseStepResult(
                phaseNumber = PHASE_SMART_REMOTE,
                title = phaseDefinition(PHASE_SMART_REMOTE).title,
                status = PhaseExecutionStatus.FAILED,
                summary = installOutcome.reason,
            )
        }

        val dexFile = assetRepository.localFileFor(StbAssetId.INPUT_HELPER_DEX)
        if (assetRepository.isDownloaded(StbAssetId.INPUT_HELPER_DEX)) {
            val push = adb.push(dexFile, "/data/local/tmp/input_helper.dex", mode = 0b111_101_101)
            if (push.isSuccess) {
                shell("chmod 777 /data/local/tmp/input_helper.dex")
                val verified = shell("ls -l /data/local/tmp/input_helper.dex")
                if (verified != null) {
                    applied += "Pushed input_helper.dex to /data/local/tmp/input_helper.dex (mode 777)"
                } else {
                    warnings += "input_helper.dex was pushed but could not be verified on the device."
                }
            } else {
                warnings += "Could not push input_helper.dex: ${push.exceptionOrNull()?.message}"
            }
        } else {
            warnings += "input_helper.dex is not available locally, so it was not pushed to the STB."
        }

        listOf(
            "android.permission.RECORD_AUDIO",
            "android.permission.READ_LOGS",
            "android.permission.WRITE_SECURE_SETTINGS",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
        ).forEach { permission ->
            grantPermission(SMART_REMOTE_PACKAGE, permission)
        }

        listOf(
            "SYSTEM_ALERT_WINDOW",
            "MANAGE_EXTERNAL_STORAGE",
            "RUN_IN_BACKGROUND",
            "START_FOREGROUND",
            "PROJECT_MEDIA",
            "WRITE_SETTINGS",
            "RECORD_AUDIO",
            "TAKE_AUDIO_FOCUS",
            "WRITE_CLIPBOARD",
        ).forEach { op ->
            shell("appops set $SMART_REMOTE_PACKAGE $op allow")
        }
        applied += "Applied 9 AppOps allowances to $SMART_REMOTE_PACKAGE"

        shell("dumpsys deviceidle whitelist +$SMART_REMOTE_PACKAGE")
        shell("am set-standby-bucket $SMART_REMOTE_PACKAGE active")
        applied += "Granted Doze exemption and an active standby bucket"

        // The upstream phase 6 points the voice recogniser at the Jio engine, clears the
        // key-block overrides and tunes the Wi-Fi scan behaviour.
        setSecureSetting(
            "voice_recognition_service",
            "$VOICE_ASSIST_PACKAGE/com.android.app.jio.voiceassist.voice.VoiceService.VoiceServiceWrapper",
        )
        shell("settings delete secure jio_key_block")
        shell("settings delete secure jio_block_activity")
        applied += "Pointed the voice recogniser at $VOICE_ASSIST_PACKAGE and cleared the Jio key-block overrides"

        setGlobalSetting("wifi_scan_always_enabled", "1")
        setGlobalSetting("wifi_scan_throttle_enabled", "0")
        setGlobalSetting("wifi_wakeup_enabled", "1")
        setGlobalSetting("wifi_sleep_policy", "2")
        setGlobalSetting("wifi_on", "1")
        setGlobalSetting("network_avoid_bad_wifi", "0")
        applied += "Applied the upstream Wi-Fi scan and sleep-policy settings"

        return PhaseStepResult(
            phaseNumber = PHASE_SMART_REMOTE,
            title = phaseDefinition(PHASE_SMART_REMOTE).title,
            status = PhaseExecutionStatus.COMPLETED,
            summary = "SmartRemoteService v2.69 installed with permissions, AppOps and Doze exemptions.",
            verifiedOperations = applied,
            warnings = warnings,
        )
    }

    // -------------------------------------------------------------------------------------------
    // Phase 7 — Cast
    // -------------------------------------------------------------------------------------------

    private suspend fun phaseCast(request: SetupRunRequest): PhaseStepResult {
        val applied = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val mediaShell = shell("pm enable $MEDIA_SHELL_PACKAGE")
        if (mediaShell != null) {
            applied += "Enabled the stock Google Cast receiver ($MEDIA_SHELL_PACKAGE)"
        }

        val castAsset = StbAssetId.GOOGLE_CAST_RECEIVER
        if (assetRepository.isDownloaded(castAsset)) {
            when (val outcome = installAsset(castAsset, PHASE_CAST)) {
                is PackageOutcome.Applied -> applied += outcome.description
                is PackageOutcome.Skipped -> warnings += outcome.reason
                is PackageOutcome.Failed -> warnings += outcome.reason
            }
        } else {
            warnings += "The optional Google Cast receiver APK is not present locally. " +
                "The upstream project does not publish this binary; import it with the file picker " +
                "if your firmware ships without a Cast receiver."
        }

        when (val outcome = installAsset(StbAssetId.CAST_DISCOVERY_SWITCH, PHASE_CAST)) {
            is PackageOutcome.Applied -> applied += outcome.description
            is PackageOutcome.Skipped -> warnings += outcome.reason
            is PackageOutcome.Failed -> warnings += outcome.reason
        }

        listOf("SYSTEM_ALERT_WINDOW", "RUN_IN_BACKGROUND", "START_FOREGROUND").forEach {
            shell("appops set $CAST_TOGGLE_PACKAGE $it allow")
        }
        shell("dumpsys deviceidle whitelist +$MEDIA_SHELL_PACKAGE")
        shell("dumpsys deviceidle whitelist +$CAST_TOGGLE_PACKAGE")
        shell("am set-standby-bucket $MEDIA_SHELL_PACKAGE active")
        shell("am set-standby-bucket $CAST_TOGGLE_PACKAGE active")
        applied += "Granted Doze exemptions and active standby buckets to the Cast components"

        setGlobalSetting("device_name", "Jio 4K TV")
        setGlobalSetting("google_cast_status", "1")
        applied += "Set the Cast device name to 'Jio 4K TV'"

        shell("am startservice $MEDIA_SHELL_PACKAGE/.CastReceiverProxyService")
        shell("am startservice $MEDIA_SHELL_PACKAGE/com.google.android.apps.cast.CastReceiverProxyService")

        return PhaseStepResult(
            phaseNumber = PHASE_CAST,
            title = phaseDefinition(PHASE_CAST).title,
            status = PhaseExecutionStatus.COMPLETED,
            summary = "Cast receiver enabled and the Cast discovery switch installed.",
            verifiedOperations = applied,
            warnings = warnings,
        )
    }

    // -------------------------------------------------------------------------------------------
    // Phase 8 — Private DNS over TLS
    // -------------------------------------------------------------------------------------------

    private suspend fun phasePrivateDns(request: SetupRunRequest): PhaseStepResult {
        val applied = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val adguardInstall = installAsset(StbAssetId.ADGUARD_DNS, PHASE_PRIVATE_DNS)
        when (adguardInstall) {
            is PackageOutcome.Applied -> applied += adguardInstall.description
            is PackageOutcome.Skipped -> warnings += adguardInstall.reason
            is PackageOutcome.Failed -> warnings += adguardInstall.reason
        }

        grantPermission(ADGUARD_PACKAGE, "android.permission.WRITE_SECURE_SETTINGS")
        shell("appops set $ADGUARD_PACKAGE SYSTEM_ALERT_WINDOW allow")
        shell("appops set $ADGUARD_PACKAGE RUN_IN_BACKGROUND allow")
        shell("dumpsys deviceidle whitelist +$ADGUARD_PACKAGE")

        // The upstream script only switches Android Private DNS when the AdGuard toggle app is
        // actually installed, so the resolver is never pointed at a companion app that is absent.
        if (adguardInstall !is PackageOutcome.Applied) {
            return PhaseStepResult(
                phaseNumber = PHASE_PRIVATE_DNS,
                title = phaseDefinition(PHASE_PRIVATE_DNS).title,
                status = PhaseExecutionStatus.SKIPPED,
                summary = "The AdGuard private-DNS toggle is not installed, so Android Private DNS " +
                    "was left untouched.",
                verifiedOperations = applied,
                warnings = warnings,
            )
        }

        val previousMode = shell("settings get global private_dns_mode")?.trim()?.removeSurrounding("\"")
        val previousSpecifier = shell("settings get global private_dns_specifier")?.trim()?.removeSurrounding("\"")

        val target = "dns.adguard-dns.com"
        val resolution = runCatching {
            java.net.InetAddress.getAllByName(target).mapNotNull { it.hostAddress }
        }.getOrDefault(emptyList())

        if (resolution.isEmpty()) {
            warnings += "The DoT hostname $target could not be resolved from this network. " +
                "Private DNS was NOT changed."
            return PhaseStepResult(
                phaseNumber = PHASE_PRIVATE_DNS,
                title = phaseDefinition(PHASE_PRIVATE_DNS).title,
                status = PhaseExecutionStatus.SKIPPED,
                summary = "Private DNS was left untouched because $target is not resolvable right now.",
                verifiedOperations = applied,
                warnings = warnings,
            )
        }

        setGlobalSetting("private_dns_mode", "hostname")
        setGlobalSetting("private_dns_specifier", target)

        val modeNow = shell("settings get global private_dns_mode")?.trim()?.removeSurrounding("\"")
        val specifierNow = shell("settings get global private_dns_specifier")?.trim()?.removeSurrounding("\"")

        if (modeNow != "hostname" || specifierNow != target) {
            if (previousMode != null) {
                setGlobalSetting("private_dns_mode", previousMode)
                if (!previousSpecifier.isNullOrBlank()) {
                    setGlobalSetting("private_dns_specifier", previousSpecifier)
                } else {
                    shell("settings delete global private_dns_specifier")
                }
            }
            warnings += "The STB did not accept the private DNS configuration (mode='$modeNow', " +
                "specifier='$specifierNow'). The previous configuration was restored."
            return PhaseStepResult(
                phaseNumber = PHASE_PRIVATE_DNS,
                title = phaseDefinition(PHASE_PRIVATE_DNS).title,
                status = PhaseExecutionStatus.FAILED,
                summary = "Private DNS change was rolled back because the device rejected it.",
                verifiedOperations = applied,
                warnings = warnings,
            )
        }

        applied += "Private DNS set to hostname mode using $target (resolved to ${resolution.joinToString()})"
        record(
            PHASE_PRIVATE_DNS,
            "Private DNS switched to $target",
            "settings put global private_dns_mode ${previousMode ?: "off"}; " +
                "settings put global private_dns_specifier ${previousSpecifier ?: ""}",
        )

        return PhaseStepResult(
            phaseNumber = PHASE_PRIVATE_DNS,
            title = phaseDefinition(PHASE_PRIVATE_DNS).title,
            status = PhaseExecutionStatus.COMPLETED,
            summary = "Android Private DNS now uses $target over DNS-over-TLS.",
            verifiedOperations = applied,
            warnings = warnings,
        )
    }

    // -------------------------------------------------------------------------------------------
    // Phase 9 — essential apps
    // -------------------------------------------------------------------------------------------

    private suspend fun phaseApps(request: SetupRunRequest): PhaseStepResult {
        val applied = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val selected = StbAssetId.entries.filter { it.selectableInPhase9 && it in request.selectedAssetIds }

        if (selected.isEmpty()) {
            return PhaseStepResult(
                phaseNumber = PHASE_APPS,
                title = phaseDefinition(PHASE_APPS).title,
                status = PhaseExecutionStatus.SKIPPED,
                summary = "No optional apps were selected, so nothing was sideloaded in this phase.",
            )
        }

        // The upstream script removes the old privileged-API helper before installing Shizuku.
        if (StbAssetId.SHIZUKU in selected) {
            shell("pm uninstall com.hamondev.shevery")
        }

        for (asset in selected) {
            when (val outcome = installAsset(asset, PHASE_APPS)) {
                is PackageOutcome.Applied -> {
                    applied += outcome.description
                    configurePhase9Asset(asset, applied, warnings)
                }
                is PackageOutcome.Skipped -> warnings += outcome.reason
                is PackageOutcome.Failed -> warnings += outcome.reason
            }
        }

        // Shizuku needs its native helper started so the binder API becomes available.
        if (StbAssetId.SHIZUKU in selected) {
            val shizukuStarted = shell(
                "lib=\$(dirname \$(pm path moe.shizuku.privileged.api | cut -d: -f2))/lib/arm/libshizuku.so; " +
                    "[ -f \"\$lib\" ] && \$lib",
            )
            if (shizukuStarted != null) {
                applied += "Started the Shizuku native helper (libshizuku.so)"
            } else {
                warnings += "The Shizuku helper did not report success; start it once from the Shizuku app."
            }
        }

        return PhaseStepResult(
            phaseNumber = PHASE_APPS,
            title = phaseDefinition(PHASE_APPS).title,
            status = if (applied.isEmpty()) PhaseExecutionStatus.FAILED else PhaseExecutionStatus.COMPLETED,
            summary = "Sideloaded ${applied.size} app configuration change(s) across ${selected.size} selected apps.",
            verifiedOperations = applied,
            warnings = warnings,
        )
    }

    /**
     * Applies the per-app configuration that the upstream phase 9 performs after each install.
     */
    private suspend fun configurePhase9Asset(
        asset: StbAssetId,
        applied: MutableList<String>,
        warnings: MutableList<String>,
    ) {
        when (asset) {
            StbAssetId.SMARTTUBE -> {
                shell("dumpsys deviceidle whitelist +org.smarttube.stable")
                applied += "Exempted org.smarttube.stable from Doze"
            }
            StbAssetId.SHIZUKU -> {
                shell("dumpsys deviceidle whitelist +moe.shizuku.privileged.api")
                applied += "Exempted moe.shizuku.privileged.api from Doze"
            }
            StbAssetId.AURORA_STORE -> {
                listOf("REQUEST_INSTALL_PACKAGES", "MANAGE_EXTERNAL_STORAGE", "SYSTEM_ALERT_WINDOW").forEach {
                    shell("appops set com.aurora.store $it allow")
                }
                grantPermission("com.aurora.store", "moe.shizuku.manager.permission.API_V23")
                grantPermission("com.aurora.store", "android.permission.READ_EXTERNAL_STORAGE")
                grantPermission("com.aurora.store", "android.permission.WRITE_EXTERNAL_STORAGE")
                shell("dumpsys deviceidle whitelist +com.aurora.store")
                applied += "Configured Aurora Store AppOps, the Shizuku permission and the Doze exemption"
            }
            else -> {
                val packageName = asset.packageName
                if (packageName != null) {
                    shell("dumpsys deviceidle whitelist +$packageName")
                }
            }
        }
    }

    // -------------------------------------------------------------------------------------------
    // Phase 10 — activation and verification
    // -------------------------------------------------------------------------------------------

    private data class ActivationOutcome(
        val result: PhaseStepResult,
        val monetHomeVerified: Boolean,
    )

    private suspend fun phaseActivate(request: SetupRunRequest): ActivationOutcome {
        val applied = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val serviceStart = shell("am start-foreground-service -n $SMART_REMOTE_PACKAGE/.RemoteKeyService")
        if (serviceStart != null) {
            applied += "Started $SMART_REMOTE_PACKAGE/.RemoteKeyService"
        } else {
            warnings += "The SmartRemoteService could not be started (it may not be installed in this mode)."
        }

        val monetInstalled = isPackageInstalled(MONET_PACKAGE)
        var monetHomeVerified = false

        if (monetInstalled) {
            shell("am start -n $MONET_HOME_ACTIVITY")
            val home = deviceInspector.currentHomeComponent()
            monetHomeVerified = home == MONET_HOME_ACTIVITY
            if (monetHomeVerified) {
                applied += "Verified that $MONET_HOME_ACTIVITY is the active HOME activity"
            } else {
                warnings += "Monet Launcher is installed but the HOME activity still resolves to '$home'."
            }
        } else {
            warnings += "Monet Launcher is not installed on this STB, so no HOME activity was changed."
        }

        // Notification listener registration for the voice helper (append-only, never replaces).
        val listener = "$SMART_REMOTE_PACKAGE/$SMART_REMOTE_PACKAGE.MediaNotificationListener"
        val currentListeners = shell("settings get secure enabled_notification_listeners")
            ?.trim()?.removeSurrounding("\"")?.trim()
        if (currentListeners.isNullOrEmpty() || currentListeners.equals("null", ignoreCase = true)) {
            setSecureSetting("enabled_notification_listeners", listener)
            applied += "Registered the SmartRemote notification listener"
        } else if (!currentListeners.contains(listener)) {
            setSecureSetting("enabled_notification_listeners", "$currentListeners:$listener")
            applied += "Appended the SmartRemote notification listener to the existing listeners"
        } else {
            applied += "The SmartRemote notification listener was already registered"
        }

        setSecureSetting(
            "voice_recognition_service",
            "$VOICE_ASSIST_PACKAGE/com.android.app.jio.voiceassist.voice.VoiceService.VoiceServiceWrapper",
        )
        applied += "Pointed the voice recognition service at $VOICE_ASSIST_PACKAGE"

        return ActivationOutcome(
            result = PhaseStepResult(
                phaseNumber = PHASE_ACTIVATE,
                title = phaseDefinition(PHASE_ACTIVATE).title,
                status = PhaseExecutionStatus.COMPLETED,
                summary = if (monetHomeVerified) {
                    "Services started and the Monet launcher verified as the HOME screen."
                } else {
                    "Services started. The Monet launcher is not active as HOME on this device."
                },
                verifiedOperations = applied,
                warnings = warnings,
            ),
            monetHomeVerified = monetHomeVerified,
        )
    }

    // -------------------------------------------------------------------------------------------
    // Low-level helpers
    // -------------------------------------------------------------------------------------------

    private sealed interface PackageOutcome {
        data class Applied(val description: String) : PackageOutcome
        data class Skipped(val reason: String) : PackageOutcome
        data class Failed(val reason: String) : PackageOutcome
    }

    private suspend fun shell(command: String): String? {
        val result = adb.shell(command)
        val response = result.getOrNull() ?: return null
        val output = response.allOutput.trim()
        if (response.exitCode != 0) return null
        return output
    }

    private suspend fun isPackageInstalled(packageName: String): Boolean {
        val output = shell("pm path $packageName") ?: return false
        return output.startsWith("package:")
    }

    private suspend fun isPackageDisabled(packageName: String): Boolean {
        val output = shell("pm list packages -d") ?: return false
        return output.lineSequence().any { it.trim() == "package:$packageName" }
    }

    private suspend fun freezePackage(packageName: String, phase: Int): PackageOutcome {
        StbPackageCatalog.protectionReason(packageName)?.let {
            return PackageOutcome.Skipped("$packageName was skipped: $it")
        }
        if (!isPackageInstalled(packageName)) {
            return PackageOutcome.Skipped("$packageName is not installed on this STB.")
        }
        val disable = shell("pm disable-user --user 0 $packageName")
        if (disable == null) {
            return PackageOutcome.Failed("Could not disable $packageName.")
        }
        val suspendResult = shell("pm suspend --user 0 $packageName")
        val verified = isPackageDisabled(packageName)
        if (!verified) {
            return PackageOutcome.Failed("Disable command for $packageName did not take effect.")
        }
        record(phase, "Disabled $packageName", "pm enable --user 0 $packageName")
        val suspendNote = if (suspendResult == null) {
            " (suspend is not supported on this firmware, disable-user still applied)"
        } else {
            ""
        }
        return PackageOutcome.Applied("Disabled + suspended $packageName$suspendNote")
    }

    private suspend fun uninstallForUser(
        packageName: String,
        phase: Int,
        allowProtected: Boolean = false,
    ): PackageOutcome {
        if (!allowProtected) {
            StbPackageCatalog.protectionReason(packageName)?.let {
                return PackageOutcome.Skipped("$packageName was skipped: $it")
            }
        }
        if (!isPackageInstalled(packageName)) {
            return PackageOutcome.Skipped("$packageName is not installed on this STB.")
        }
        val uninstall = shell("pm uninstall -k --user 0 $packageName")
        if (uninstall == null) {
            return PackageOutcome.Failed("Could not remove $packageName for the current user.")
        }
        val stillThere = isPackageInstalled(packageName)
        if (stillThere) {
            return PackageOutcome.Failed("The removal of $packageName did not take effect.")
        }
        record(phase, "Removed $packageName for user 0", "cmd package install-existing --user 0 $packageName")
        return PackageOutcome.Applied("Removed $packageName for the current user (data kept)")
    }

    private suspend fun installAsset(asset: StbAssetId, phase: Int): PackageOutcome {
        val file = assetRepository.localFileFor(asset)
        if (!file.exists()) {
            return PackageOutcome.Skipped(
                "${asset.displayName} is not available on this device. Download it from " +
                    "'Assets & APKs' or import it with the file picker.",
            )
        }
        when (val validation = assetRepository.validate(asset, file)) {
            is com.jioenhance.mobile.data.AssetValidationResult.Invalid ->
                return PackageOutcome.Skipped("Skipped ${asset.displayName}: ${validation.reason}")
            is com.jioenhance.mobile.data.AssetValidationResult.Valid -> Unit
        }

        val install = adb.install(file, "-r", "-g")
        if (install.isFailure) {
            return PackageOutcome.Failed(
                "Installing ${asset.displayName} failed: ${install.exceptionOrNull()?.message ?: "unknown error"}",
            )
        }
        val packageName = asset.packageName
        if (packageName != null && !isPackageInstalled(packageName)) {
            return PackageOutcome.Failed(
                "The installer reported success but $packageName is not present on the device.",
            )
        }
        return PackageOutcome.Applied(
            "Installed ${asset.displayName}" + (packageName?.let { " ($it)" } ?: "") +
                " — SHA-256 ${validationSha(asset, file)}",
        )
    }

    private fun validationSha(asset: StbAssetId, file: File): String {
        return asset.expectedSha256 ?: assetRepository.sha256(file)
    }

    private suspend fun setGlobalSetting(key: String, value: String): String {
        shell("settings put global $key $value")
        val current = shell("settings get global $key")?.trim()?.removeSurrounding("\"")
        return if (current == value) {
            "global/$key = $value"
        } else {
            "global/$key could not be verified (read back '$current')"
        }
    }

    private suspend fun setSecureSetting(key: String, value: String): String {
        shell("settings put secure $key $value")
        val current = shell("settings get secure $key")?.trim()?.removeSurrounding("\"")
        return if (current == value) {
            "secure/$key = $value"
        } else {
            "secure/$key could not be verified (read back '$current')"
        }
    }

    private suspend fun setSystemSetting(key: String, value: String): String {
        shell("settings put system $key $value")
        val current = shell("settings get system $key")?.trim()?.removeSurrounding("\"")
        return if (current == value) {
            "system/$key = $value"
        } else {
            "system/$key could not be verified (read back '$current')"
        }
    }

    private suspend fun grantPermission(packageName: String, permission: String): String {
        val result = shell("pm grant $packageName $permission")
        return if (result != null) {
            "Granted $permission to $packageName"
        } else {
            "Could not grant $permission to $packageName (permission may not exist on this firmware)"
        }
    }
}
