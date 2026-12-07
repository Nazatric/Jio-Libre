package com.jioenhance.mobile.data

/**
 * Every upstream `adb` command translated into a typed task.
 *
 * The plans below are a direct transcription of:
 *  - 1_CLICK_FULL_SETUP.sh (10 phases)
 *  - INSTALL_VOICE_AND_REMOTE_MAPPER.sh (4 steps)
 *  - APPLY_DEBLOAT_AND_OPTIMIZATIONS.sh (5 steps)
 */
sealed interface EnhanceTask {
    val label: String

    data class Shell(
        override val label: String,
        val command: String,
        val ignoreFailure: Boolean = true
    ) : EnhanceTask

    data class Install(
        override val label: String,
        val apkKey: String,
        val ignoreFailure: Boolean = false
    ) : EnhanceTask

    /** `pm path` first, install only when the package is absent (upstream SSO guard). */
    data class InstallIfMissing(
        override val label: String,
        val apkKey: String,
        val packageName: String
    ) : EnhanceTask

    /** Installs an APK the user dropped into the app cache (GoogleCast). */
    data class InstallCached(
        override val label: String,
        val fileName: String
    ) : EnhanceTask

    data class Push(
        override val label: String,
        val fileName: String,
        val remotePath: String,
        val mode: String? = null
    ) : EnhanceTask

    data class Restore(
        override val label: String,
        val fileName: String,
        val tapX: Int,
        val tapY: Int
    ) : EnhanceTask
}

data class EnhancePhase(
    val number: Int,
    val title: String,
    val detail: String,
    val tasks: List<EnhanceTask>
)

object EnhancePlan {

    fun build(
        preset: RunPreset,
        selectedApps: Set<String>,
        preserveTr069: Boolean = false
    ): List<EnhancePhase> = when (preset) {
        RunPreset.FULL -> full(selectedApps, preserveTr069)
        RunPreset.VOICE_ONLY -> voiceOnly()
        RunPreset.DEBLOAT_ONLY -> debloatOnly(preserveTr069)
    }

    /**
     * `1_CLICK_FULL_SETUP.sh` uninstalls every telemetry package. The app exposes a
     * "keep TR-069" switch for JHS units where `com.jio.tr069client` is what reopens ADB on a
     * cold boot, so that one package can be left in place.
     */
    private fun addTelemetry(target: MutableList<EnhanceTask>, preserveTr069: Boolean) {
        StbPackages.telemetry
            .filterNot { preserveTr069 && it == StbPackages.TR069 }
            .forEach { target += uninstall(it) }
    }

    private fun shell(label: String, command: String, ignore: Boolean = true) =
        EnhanceTask.Shell(label, command, ignore)

    private fun disableAndSuspend(pkg: String) = shell(
        "Freeze $pkg",
        "pm disable-user --user 0 $pkg; pm suspend --user 0 $pkg"
    )

    private fun uninstall(pkg: String) = shell(
        "Uninstall $pkg for user 0",
        "pm uninstall -k --user 0 $pkg"
    )

    private fun whitelist(pkg: String) = shell(
        "Doze whitelist $pkg",
        "dumpsys deviceidle whitelist +$pkg"
    )

    private fun standby(pkg: String) = shell(
        "Standby bucket $pkg active",
        "am set-standby-bucket $pkg active"
    )

    private fun settingsPut(namespace: String, key: String, value: String) = shell(
        "settings put $namespace $key $value",
        "settings put $namespace $key $value"
    )

    private fun settingsDelete(namespace: String, key: String) = shell(
        "settings delete $namespace $key",
        "settings delete $namespace $key"
    )

    private fun notificationListenerAppend(listener: String) = shell(
        "Register notification listener",
        "cur=\$(settings get secure enabled_notification_listeners); " +
            "case \"\$cur\" in *$listener*) ;; \"null\"|'') " +
            "settings put secure enabled_notification_listeners $listener ;; " +
            "*) settings put secure enabled_notification_listeners \"\$cur:$listener\" ;; esac"
    )

    private fun full(selectedApps: Set<String>, preserveTr069: Boolean): List<EnhancePhase> {
        val phases = mutableListOf<EnhancePhase>()

        // -------------------------------------------------------------------------------- Phase 1
        val phase1 = mutableListOf<EnhanceTask>()
        phase1 += settingsPut("global", "ota_disable_automatic_update", "1")
        phase1 += settingsPut("secure", "jio_software_update_download", "0")
        phase1 += settingsPut("global", "development_settings_enabled", "1")
        phase1 += settingsPut("global", "adb_allowed_connection_time", "0")
        addTelemetry(phase1, preserveTr069)
        phases += EnhancePhase(
            1,
            "Telemetry, OTA and remote exploits",
            "Disables carrier updates, TeamViewer add-ons and TR-069 for user 0",
            phase1
        )

        // ---------------------------------------------------------------- Phase 2
        val phase2 = mutableListOf<EnhanceTask>()
        StbPackages.bloatUninstall.forEach { phase2 += uninstall(it) }
        StbPackages.bloatDisable.forEach { phase2 += disableAndSuspend(it) }
        phases += EnhancePhase(
            2,
            "Carrier bloatware and preinstalled OTT",
            "Removes OTT apps and freezes carrier services",
            phase2
        )

        // ---------------------------------------------------------------- Phase 3
        val phase3 = mutableListOf<EnhanceTask>()
        phase3 += EnhanceTask.Install("Install Monet launcher", "monet")
        phase3 += shell(
            "Grant Monet location",
            "pm grant ${StbPackages.MONET} android.permission.ACCESS_COARSE_LOCATION"
        )
        phase3 += shell(
            "Grant Monet storage",
            "pm grant ${StbPackages.MONET} android.permission.READ_EXTERNAL_STORAGE"
        )
        phase3 += shell(
            "Stop Jio launcher",
            "am force-stop ${StbPackages.JIO_LAUNCHER}"
        )
        phase3 += shell(
            "Remove Jio launcher for user 0",
            "pm uninstall -k --user 0 ${StbPackages.JIO_LAUNCHER}"
        )
        phase3 += shell(
            "Disable Jio launcher",
            "pm disable-user --user 0 ${StbPackages.JIO_LAUNCHER}"
        )
        phase3 += shell(
            "Set Monet as home",
            "cmd package set-home-activity ${StbPackages.MONET_HOME}",
            ignore = false
        )
        phase3 += EnhanceTask.Restore(
            "Restore Monet preferences (hide Jio Voice)",
            StbCatalog.MONET_BACKUP,
            1440,
            1032
        )
        phase3 += shell(
            "Restart Monet",
            "am force-stop ${StbPackages.MONET}; am start -n ${StbPackages.MONET_HOME}"
        )
        phase3 += settingsPut("secure", "screensaver_enabled", "0")
        phase3 += settingsPut("secure", "screensaver_activate_on_dock", "0")
        phase3 += settingsPut("secure", "screensaver_activate_on_sleep", "0")
        phase3 += settingsPut("global", "stb_dream_service", "0")
        phase3 += settingsPut("global", "stb_dream_service_timeout", "2147483647")
        phase3 += settingsPut("secure", "jio_dream_service", "1800000")
        phase3 += settingsPut("secure", "sleep_timeout", "-1")
        phase3 += settingsPut("global", "stay_on_while_plugged_in", "1")
        phase3 += settingsPut("system", "screen_off_timeout", "2147483647")
        phase3 += settingsPut("secure", "lockscreen.disabled", "1")
        phase3 += settingsPut("secure", "install_non_market_apps", "1")
        phase3 += settingsPut("secure", "unknown_sources_default_reversed", "1")
        phase3 += settingsPut("global", "window_animation_scale", "0.5")
        phase3 += settingsPut("global", "transition_animation_scale", "0.5")
        phase3 += settingsPut("global", "animator_duration_scale", "0.5")
        phase3 += settingsPut("global", "auto_time", "1")
        phase3 += settingsPut("global", "ntp_server", "time.google.com")
        phase3 += settingsPut("global", "ntp_server_list", "in.pool.ntp.org,time.google.com")
        phase3 += settingsPut("global", "hdmi_control_enabled", "1")
        phase3 += settingsPut("global", "hdmi_control_one_touch_play_enabled", "1")
        phase3 += settingsPut("global", "jio_talkback_enabled", "0")
        phase3 += settingsPut("system", "sound_effects_enabled", "1")
        phase3 += settingsPut(
            "secure",
            "enabled_notification_listeners",
            "\"${StbPackages.FULL_LISTENERS}\""
        )
        phases += EnhancePhase(
            3,
            "Monet launcher and UI speed",
            "Installs Monet, hides the Jio launcher and halves animation scales",
            phase3
        )

        // ---------------------------------------------------------------- Phase 4
        phases += EnhancePhase(
            4,
            "Zero accessibility",
            "Instant volume ramping with accessibility services off",
            listOf(
                settingsPut("secure", "accessibility_enabled", "0"),
                settingsDelete("secure", "enabled_accessibility_services")
            )
        )

        // ---------------------------------------------------------------- Phase 5
        val phase5 = mutableListOf<EnhanceTask>()
        phase5 += shell("Trim caches", "pm trim-caches 512M")
        phase5 += EnhanceTask.InstallIfMissing(
            "Install Jio SSO",
            "sso",
            StbPackages.SSO
        )
        phase5 += EnhanceTask.Install(
            "Install Jio Voice Assistant",
            "voice",
            ignoreFailure = true
        )
        phases += EnhancePhase(
            5,
            "Jio SSO and voice services",
            "Adds the login component and voice engine; the removed sso_backup.ab is skipped",
            phase5
        )

        // ---------------------------------------------------------------- Phase 6
        val phase6 = mutableListOf<EnhanceTask>()
        phase6 += shell("Stop SmartRemote", "am force-stop ${StbPackages.SMART_REMOTE}")
        phase6 += shell("Trim caches", "pm trim-caches 512M")
        phase6 += EnhanceTask.Install("Install SmartRemoteService", "smartremote")
        phase6 += EnhanceTask.Push(
            "Push input_helper.dex",
            StbCatalog.INPUT_HELPER,
            "/data/local/tmp/${StbCatalog.INPUT_HELPER}"
        )
        phase6 += shell(
            "chmod input_helper.dex",
            "chmod 777 /data/local/tmp/${StbCatalog.INPUT_HELPER}"
        )
        StbPackages.smartRemotePermissions.forEach { permission ->
            phase6 += shell(
                "Grant $permission",
                "pm grant ${StbPackages.SMART_REMOTE} $permission"
            )
        }
        StbPackages.smartRemoteAppOps.forEach { op ->
            phase6 += shell(
                "AppOp $op",
                "appops set ${StbPackages.SMART_REMOTE} $op allow"
            )
        }
        phase6 += whitelist(StbPackages.SMART_REMOTE)
        phase6 += standby(StbPackages.SMART_REMOTE)
        phase6 += settingsPut(
            "secure",
            "voice_recognition_service",
            StbPackages.VOICE_SERVICE
        )
        phase6 += settingsDelete("secure", "jio_key_block")
        phase6 += settingsDelete("secure", "jio_block_activity")
        StbPackages.wifiSettings.forEach { (key, value) ->
            phase6 += settingsPut("global", key, value)
        }
        phases += EnhancePhase(
            6,
            "SmartRemote and key mapper",
            "Installs the hidden voice helper, input_helper.dex and AppOps",
            phase6
        )

        // ---------------------------------------------------------------- Phase 7
        val phase7 = mutableListOf<EnhanceTask>()
        phase7 += shell(
            "Enable mediashell receiver",
            "pm enable ${StbPackages.MEDIASHELL}"
        )
        phase7 += EnhanceTask.InstallCached(
            "Install GoogleCast from cache",
            StbCatalog.GOOGLE_CAST_FILE
        )
        phase7 += EnhanceTask.Install("Install Cast Discovery Switch", "castswitch")
        phase7 += shell(
            "Cast overlay AppOp",
            "appops set ${StbPackages.CAST_TOGGLE} SYSTEM_ALERT_WINDOW allow"
        )
        phase7 += shell(
            "Cast background AppOp",
            "appops set ${StbPackages.CAST_TOGGLE} RUN_IN_BACKGROUND allow"
        )
        phase7 += shell(
            "Cast foreground AppOp",
            "appops set ${StbPackages.CAST_TOGGLE} START_FOREGROUND allow"
        )
        phase7 += whitelist(StbPackages.MEDIASHELL)
        phase7 += whitelist(StbPackages.CAST_TOGGLE)
        phase7 += standby(StbPackages.MEDIASHELL)
        phase7 += standby(StbPackages.CAST_TOGGLE)
        phase7 += settingsPut("global", "device_name", "\"Jio 4K TV\"")
        phase7 += settingsPut("global", "google_cast_status", "1")
        phase7 += shell(
            "Start Cast receiver",
            "am startservice ${StbPackages.MEDIASHELL}/.CastReceiverProxyService || " +
                "am startservice ${StbPackages.MEDIASHELL}/com.google.android.apps.cast.CastReceiverProxyService"
        )
        phases += EnhancePhase(
            7,
            "Google Cast receiver",
            "Enables mediashell and advertises the box as Jio 4K TV",
            phase7
        )

        // ---------------------------------------------------------------- Phase 8
        val phase8 = mutableListOf<EnhanceTask>()
        phase8 += EnhanceTask.Install("Install AdGuard DNS toggle", "adguard")
        phase8 += shell(
            "Grant AdGuard WRITE_SECURE_SETTINGS",
            "pm grant ${StbPackages.ADGUARD} android.permission.WRITE_SECURE_SETTINGS"
        )
        phase8 += shell(
            "AdGuard overlay AppOp",
            "appops set ${StbPackages.ADGUARD} SYSTEM_ALERT_WINDOW allow"
        )
        phase8 += shell(
            "AdGuard background AppOp",
            "appops set ${StbPackages.ADGUARD} RUN_IN_BACKGROUND allow"
        )
        phase8 += whitelist(StbPackages.ADGUARD)
        phase8 += settingsPut("global", "private_dns_mode", "hostname")
        phase8 += settingsPut("global", "private_dns_specifier", "dns.adguard-dns.com")
        phases += EnhancePhase(
            8,
            "AdGuard encrypted DNS",
            "Private DNS over TLS through dns.adguard-dns.com",
            phase8
        )

        // ---------------------------------------------------------------- Phase 9
        val phase9 = mutableListOf<EnhanceTask>()
        phase9 += EnhanceTask.Install("Install SmartTube", "smarttube")
        phase9 += whitelist(StbPackages.SMARTTUBE)
        phase9 += EnhanceTask.Install("Install JTV", "jtv")
        phase9 += EnhanceTask.Install("Install Castle", "castle")
        phase9 += shell(
            "Remove Shevery",
            "pm uninstall com.hamondev.shevery"
        )
        phase9 += EnhanceTask.Install("Install Shizuku", "shizuku")
        phase9 += whitelist(StbPackages.SHIZUKU)
        phase9 += shell(
            "Start Shizuku provider",
            "lib=\$(dirname \$(pm path ${StbPackages.SHIZUKU} | cut -d: -f2))/lib/arm/libshizuku.so; " +
                "[ -f \"\$lib\" ] && \$lib"
        )
        phase9 += EnhanceTask.Install("Install Aurora Store", "aurora")
        StbPackages.auroraAppOps.forEach { op ->
            phase9 += shell(
                "Aurora AppOp $op",
                "appops set ${StbPackages.AURORA} $op allow"
            )
        }
        phase9 += shell(
            "Grant Aurora Shizuku API",
            "pm grant ${StbPackages.AURORA} moe.shizuku.manager.permission.API_V23"
        )
        phase9 += shell(
            "Grant Aurora storage",
            "pm grant ${StbPackages.AURORA} android.permission.READ_EXTERNAL_STORAGE"
        )
        phase9 += shell(
            "Grant Aurora write storage",
            "pm grant ${StbPackages.AURORA} android.permission.WRITE_EXTERNAL_STORAGE"
        )
        phase9 += whitelist(StbPackages.AURORA)
        phase9 += EnhanceTask.Install("Install AnExplorer", "anexplorer")

        val optional = listOf("myjio", "jiotvplus", "hotstar", "saavn")
        for (key in optional) {
            if (selectedApps.contains(key)) {
                val apk = StbCatalog.byKey[key] ?: continue
                phase9 += EnhanceTask.Install("Install ${apk.label}", key, ignoreFailure = true)
            }
        }
        phases += EnhancePhase(
            9,
            "Essential apps",
            "SmartTube, JTV, Castle, Shizuku, Aurora and your optional picks",
            phase9
        )

        // ---------------------------------------------------------------- Phase 10
        phases += EnhancePhase(
            10,
            "Start services",
            "Launches SmartRemote key mapper and Monet home",
            listOf(
                shell(
                    "Start RemoteKeyService",
                    "am start-foreground-service -n ${StbPackages.SMART_REMOTE_SERVICE}"
                ),
                shell(
                    "Open Monet home",
                    "am start -n ${StbPackages.MONET_HOME}"
                )
            )
        )

        return phases
    }

    private fun voiceOnly(): List<EnhancePhase> {
        val step1 = mutableListOf<EnhanceTask>()
        step1 += settingsPut("secure", "accessibility_enabled", "0")
        step1 += settingsDelete("secure", "enabled_accessibility_services")
        step1 += EnhanceTask.InstallIfMissing("Install Jio SSO", "sso", StbPackages.SSO)
        step1 += shell("Enable voice engine", "pm enable ${StbPackages.VOICE}")
        step1 += EnhanceTask.Install(
            "Install Jio Voice Assistant",
            "voice",
            ignoreFailure = true
        )

        val step2 = mutableListOf<EnhanceTask>()
        step2 += shell("Stop SmartRemote", "am force-stop ${StbPackages.SMART_REMOTE}")
        step2 += shell("Trim caches", "pm trim-caches 512M")
        step2 += EnhanceTask.Install("Install SmartRemoteService", "smartremote")
        step2 += EnhanceTask.Push(
            "Push input_helper.dex",
            StbCatalog.INPUT_HELPER,
            "/data/local/tmp/${StbCatalog.INPUT_HELPER}"
        )
        step2 += shell(
            "chmod input_helper.dex",
            "chmod 777 /data/local/tmp/${StbCatalog.INPUT_HELPER}"
        )

        val step3 = mutableListOf<EnhanceTask>()
        StbPackages.smartRemotePermissions.forEach { permission ->
            step3 += shell(
                "Grant $permission",
                "pm grant ${StbPackages.SMART_REMOTE} $permission"
            )
        }
        StbPackages.smartRemoteAppOps.forEach { op ->
            step3 += shell(
                "AppOp $op",
                "appops set ${StbPackages.SMART_REMOTE} $op allow"
            )
        }
        step3 += whitelist(StbPackages.SMART_REMOTE)
        step3 += standby(StbPackages.SMART_REMOTE)
        step3 += notificationListenerAppend(StbPackages.SMART_REMOTE_LISTENER)

        val step4 = mutableListOf<EnhanceTask>()
        step4 += settingsPut("secure", "voice_recognition_service", StbPackages.VOICE_SERVICE)
        step4 += settingsDelete("secure", "jio_key_block")
        step4 += settingsDelete("secure", "jio_block_activity")
        step4 += shell(
            "Start RemoteKeyService",
            "am start-foreground-service -n ${StbPackages.SMART_REMOTE_SERVICE}"
        )

        return listOf(
            EnhancePhase(1, "Voice engine", "SSO, voice assistant and no accessibility lag", step1),
            EnhancePhase(2, "Remote key mapper", "SmartRemoteService 2.69 and input_helper.dex", step2),
            EnhancePhase(3, "Permissions", "Runtime grants, AppOps and Doze exemption", step3),
            EnhancePhase(4, "Activation", "Voice service and RemoteKeyService started", step4)
        )
    }

    private fun debloatOnly(preserveTr069: Boolean): List<EnhancePhase> {
        val step1 = mutableListOf<EnhanceTask>()
        step1 += settingsPut("global", "ota_disable_automatic_update", "1")
        step1 += settingsPut("secure", "jio_software_update_download", "0")
        step1 += settingsPut("global", "development_settings_enabled", "1")
        step1 += settingsPut("global", "adb_allowed_connection_time", "0")
        addTelemetry(step1, preserveTr069)

        val step2 = mutableListOf<EnhanceTask>()
        StbPackages.bloatUninstallDebloatOnly.forEach { step2 += uninstall(it) }
        StbPackages.bloatDisableDebloatOnly.forEach { step2 += disableAndSuspend(it) }

        val step3 = listOf(
            shell(
                "Disable Jio launcher",
                "pm disable-user --user 0 ${StbPackages.JIO_LAUNCHER}"
            ),
            shell(
                "Set Monet as home",
                "cmd package set-home-activity ${StbPackages.MONET_HOME}"
            )
        )

        val step4 = listOf(
            settingsPut("secure", "accessibility_enabled", "0"),
            settingsDelete("secure", "enabled_accessibility_services")
        )

        val step5 = mutableListOf<EnhanceTask>()
        step5 += settingsPut("global", "window_animation_scale", "0.5")
        step5 += settingsPut("global", "transition_animation_scale", "0.5")
        step5 += settingsPut("global", "animator_duration_scale", "0.5")
        step5 += settingsDelete("secure", "jio_key_block")
        step5 += settingsDelete("secure", "jio_block_activity")
        StbPackages.wifiSettings.forEach { (key, value) ->
            step5 += settingsPut("global", key, value)
        }

        return listOf(
            EnhancePhase(1, "Telemetry and OTA", "Carrier update daemons and telemetry", step1),
            EnhancePhase(2, "Bloatware", "OTT apps removed, store and hotel launcher frozen", step2),
            EnhancePhase(3, "Launcher ads", "Jio launcher disabled, Monet kept as home", step3),
            EnhancePhase(4, "Accessibility", "Instant volume ramping", step4),
            EnhancePhase(5, "Speed and Wi-Fi", "0.5x animations and low-latency Wi-Fi", step5)
        )
    }
}
