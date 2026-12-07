package com.jioenhance.mobile.data

/**
 * Every upstream `adb` command translated into a typed task.
 *
 * The plans below are a direct transcription of:
 *  - 1_CLICK_FULL_SETUP.sh (10 phases)
 *  - INSTALL_VOICE_AND_REMOTE_MAPPER.sh (4 steps)
 *  - APPLY_DEBLOAT_AND_OPTIMIZATIONS.sh (5 steps)
 *
 * The switches in [EnhanceOptions] only remove whole, self-contained groups of
 * commands. They never invent a command and they never pretend a step ran.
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

/**
 * Plain-language choices shown on the Suite screen.
 *
 * Defaults reproduce the upstream "full" script. Turning a switch off removes
 * that group from the plan; the app never shows a switch that does nothing.
 */
data class EnhanceOptions(
    val selectedApps: Set<String> = emptySet(),
    val preserveTr069: Boolean = true,
    val installMonet: Boolean = true,
    val zeroAccessibility: Boolean = true,
    val installVoice: Boolean = true,
    val installRemote: Boolean = true,
    val installCast: Boolean = true,
    val adGuardDns: Boolean = false,
    val installEssentialApps: Boolean = true,
    val uiSpeed: Boolean = true,
    val networkTweaks: Boolean = true
)

object EnhancePlan {

    fun build(preset: RunPreset, options: EnhanceOptions): List<EnhancePhase> = when (preset) {
        RunPreset.FULL -> full(options)
        RunPreset.VOICE_ONLY -> voiceOnly(options)
        RunPreset.DEBLOAT_ONLY -> debloatOnly(options)
    }

    /** Keeps the old call sites and tests working. */
    fun build(
        preset: RunPreset,
        selectedApps: Set<String>,
        preserveTr069: Boolean = false
    ): List<EnhancePhase> = build(
        preset,
        EnhanceOptions(selectedApps = selectedApps, preserveTr069 = preserveTr069)
    )

    /**
     * `1_CLICK_FULL_SETUP.sh` uninstalls every telemetry package. The app exposes a
     * "keep TR-069" switch for JHS and newer JMSD200A units where
     * `com.jio.tr069client` is what reopens ADB on a cold boot.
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

    private fun listenerList(options: EnhanceOptions): String = buildList {
        add("com.jio.controlcentre/com.jio.controlcentre.services.notification.SystemNotificationListener")
        if (options.installMonet) {
            add("com.klevico.monet/com.klevico.monet.LauncherNotificationListenerService")
        }
        if (options.installRemote) {
            add("com.stb.smartremote/com.stb.smartremote.MediaNotificationListener")
        }
    }.joinToString(":")

    private fun MutableList<EnhancePhase>.addIfNotEmpty(
        number: Int,
        title: String,
        detail: String,
        tasks: List<EnhanceTask>
    ) {
        if (tasks.isNotEmpty()) add(EnhancePhase(number, title, detail, tasks))
    }

    private fun full(options: EnhanceOptions): List<EnhancePhase> {
        val phases = mutableListOf<EnhancePhase>()

        // 1. OTA, telemetry and remote exploits ------------------------------------------------
        val phase1 = mutableListOf<EnhanceTask>()
        phase1 += settingsPut("global", "ota_disable_automatic_update", "1")
        phase1 += settingsPut("secure", "jio_software_update_download", "0")
        phase1 += settingsPut("global", "development_settings_enabled", "1")
        phase1 += settingsPut("global", "adb_allowed_connection_time", "0")
        addTelemetry(phase1, options.preserveTr069)
        phases.addIfNotEmpty(
            1,
            "Telemetry, OTA and remote exploits",
            "Disables carrier updates and removes telemetry, TeamViewer add-ons and the remote-control helpers",
            phase1
        )

        // 2. Carrier bloatware -----------------------------------------------------------------
        val phase2 = mutableListOf<EnhanceTask>()
        StbPackages.bloatUninstall.forEach { phase2 += uninstall(it) }
        StbPackages.bloatDisable.forEach { phase2 += disableAndSuspend(it) }
        phases.addIfNotEmpty(
            2,
            "Carrier bloatware and preinstalled OTT",
            "Removes OTT apps and freezes carrier services for user 0",
            phase2
        )

        // 3. Monet launcher --------------------------------------------------------------------
        if (options.installMonet) {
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
            phase3 += shell("Stop Jio launcher", "am force-stop ${StbPackages.JIO_LAUNCHER}")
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
            phase3 += settingsPut(
                "secure",
                "enabled_notification_listeners",
                "\"${listenerList(options)}\""
            )
            phase3 += shell("Open Monet home", "am start -n ${StbPackages.MONET_HOME}")
            phases.addIfNotEmpty(
                3,
                "Monet launcher",
                "Installs Monet, hides the Jio launcher and makes Monet the home screen",
                phase3
            )
        }

        // 4. Display, sleep and speed ----------------------------------------------------------
        if (options.uiSpeed) {
            val phase4 = mutableListOf<EnhanceTask>()
            phase4 += settingsPut("secure", "screensaver_enabled", "0")
            phase4 += settingsPut("secure", "screensaver_activate_on_dock", "0")
            phase4 += settingsPut("secure", "screensaver_activate_on_sleep", "0")
            phase4 += settingsPut("global", "stb_dream_service", "0")
            phase4 += settingsPut("global", "stb_dream_service_timeout", "2147483647")
            phase4 += settingsPut("secure", "jio_dream_service", "1800000")
            phase4 += settingsPut("secure", "sleep_timeout", "-1")
            phase4 += settingsPut("global", "stay_on_while_plugged_in", "1")
            phase4 += settingsPut("system", "screen_off_timeout", "2147483647")
            phase4 += settingsPut("secure", "lockscreen.disabled", "1")
            phase4 += settingsPut("secure", "install_non_market_apps", "1")
            phase4 += settingsPut("secure", "unknown_sources_default_reversed", "1")
            phase4 += settingsPut("global", "window_animation_scale", "0.5")
            phase4 += settingsPut("global", "transition_animation_scale", "0.5")
            phase4 += settingsPut("global", "animator_duration_scale", "0.5")
            phase4 += settingsPut("global", "auto_time", "1")
            phase4 += settingsPut("global", "ntp_server", "time.google.com")
            phase4 += settingsPut("global", "ntp_server_list", "in.pool.ntp.org,time.google.com")
            phase4 += settingsPut("global", "hdmi_control_enabled", "1")
            phase4 += settingsPut("global", "hdmi_control_one_touch_play_enabled", "1")
            phase4 += settingsPut("global", "jio_talkback_enabled", "0")
            phase4 += settingsPut("system", "sound_effects_enabled", "1")
            phases.addIfNotEmpty(
                4,
                "Display, sleep and speed",
                "Keeps the screen awake, halves animation scales and enables HDMI-CEC",
                phase4
            )
        }

        // 5. Accessibility ---------------------------------------------------------------------
        if (options.zeroAccessibility) {
            phases.addIfNotEmpty(
                5,
                "Zero accessibility",
                "Turns accessibility services off so remote volume ramping stays instant",
                listOf(
                    settingsPut("secure", "accessibility_enabled", "0"),
                    settingsDelete("secure", "enabled_accessibility_services")
                )
            )
        }

        // 6. Jio SSO and voice -----------------------------------------------------------------
        if (options.installVoice) {
            val phase6 = mutableListOf<EnhanceTask>()
            phase6 += shell("Trim caches", "pm trim-caches 512M")
            phase6 += EnhanceTask.InstallIfMissing("Install Jio SSO", "sso", StbPackages.SSO)
            phase6 += shell("Enable voice engine", "pm enable ${StbPackages.VOICE}")
            phase6 += EnhanceTask.Install(
                "Install Jio Voice Assistant",
                "voice",
                ignoreFailure = true
            )
            phases.addIfNotEmpty(
                6,
                "Jio SSO and voice services",
                "Adds the login component and the Jio voice engine",
                phase6
            )
        }

        // 7. SmartRemote and key mapper --------------------------------------------------------
        if (options.installRemote) {
            val phase7 = mutableListOf<EnhanceTask>()
            phase7 += shell("Stop SmartRemote", "am force-stop ${StbPackages.SMART_REMOTE}")
            phase7 += shell("Trim caches", "pm trim-caches 512M")
            phase7 += EnhanceTask.Install("Install SmartRemoteService", "smartremote")
            phase7 += EnhanceTask.Push(
                "Push input_helper.dex",
                StbCatalog.INPUT_HELPER,
                "/data/local/tmp/${StbCatalog.INPUT_HELPER}"
            )
            phase7 += shell(
                "chmod input_helper.dex",
                "chmod 777 /data/local/tmp/${StbCatalog.INPUT_HELPER}"
            )
            StbPackages.smartRemotePermissions.forEach { permission ->
                phase7 += shell(
                    "Grant $permission",
                    "pm grant ${StbPackages.SMART_REMOTE} $permission"
                )
            }
            StbPackages.smartRemoteAppOps.forEach { op ->
                phase7 += shell(
                    "AppOp $op",
                    "appops set ${StbPackages.SMART_REMOTE} $op allow"
                )
            }
            phase7 += whitelist(StbPackages.SMART_REMOTE)
            phase7 += standby(StbPackages.SMART_REMOTE)
            phase7 += settingsPut(
                "secure",
                "voice_recognition_service",
                StbPackages.VOICE_SERVICE
            )
            phase7 += settingsDelete("secure", "jio_key_block")
            phase7 += settingsDelete("secure", "jio_block_activity")
            if (options.networkTweaks) {
                StbPackages.wifiSettings.forEach { (key, value) ->
                    phase7 += settingsPut("global", key, value)
                }
            }
            phase7 += shell(
                "Start RemoteKeyService",
                "am start-foreground-service -n ${StbPackages.SMART_REMOTE_SERVICE}"
            )
            phases.addIfNotEmpty(
                7,
                "SmartRemote and key mapper",
                "Installs the hidden voice helper, input_helper.dex and its AppOps",
                phase7
            )
        }

        // 8. Google Cast -----------------------------------------------------------------------
        if (options.installCast) {
            val phase8 = mutableListOf<EnhanceTask>()
            phase8 += shell(
                "Enable mediashell receiver",
                "pm enable ${StbPackages.MEDIASHELL}"
            )
            phase8 += EnhanceTask.InstallCached(
                "Install GoogleCast from cache",
                StbCatalog.GOOGLE_CAST_FILE
            )
            phase8 += EnhanceTask.Install("Install Cast Discovery Switch", "castswitch")
            phase8 += shell(
                "Cast overlay AppOp",
                "appops set ${StbPackages.CAST_TOGGLE} SYSTEM_ALERT_WINDOW allow"
            )
            phase8 += shell(
                "Cast background AppOp",
                "appops set ${StbPackages.CAST_TOGGLE} RUN_IN_BACKGROUND allow"
            )
            phase8 += shell(
                "Cast foreground AppOp",
                "appops set ${StbPackages.CAST_TOGGLE} START_FOREGROUND allow"
            )
            phase8 += whitelist(StbPackages.MEDIASHELL)
            phase8 += whitelist(StbPackages.CAST_TOGGLE)
            phase8 += standby(StbPackages.MEDIASHELL)
            phase8 += standby(StbPackages.CAST_TOGGLE)
            phase8 += settingsPut("global", "device_name", "\"Jio 4K TV\"")
            phase8 += settingsPut("global", "google_cast_status", "1")
            phase8 += shell(
                "Start Cast receiver",
                "am startservice ${StbPackages.MEDIASHELL}/.CastReceiverProxyService || " +
                    "am startservice ${StbPackages.MEDIASHELL}/com.google.android.apps.cast.CastReceiverProxyService"
            )
            phases.addIfNotEmpty(
                8,
                "Google Cast receiver",
                "Enables mediashell and advertises the box as a Cast receiver",
                phase8
            )
        }

        // 9. AdGuard encrypted DNS -------------------------------------------------------------
        if (options.adGuardDns) {
            val phase9 = mutableListOf<EnhanceTask>()
            phase9 += EnhanceTask.Install("Install AdGuard DNS toggle", "adguard")
            phase9 += shell(
                "Grant AdGuard WRITE_SECURE_SETTINGS",
                "pm grant ${StbPackages.ADGUARD} android.permission.WRITE_SECURE_SETTINGS"
            )
            phase9 += shell(
                "AdGuard overlay AppOp",
                "appops set ${StbPackages.ADGUARD} SYSTEM_ALERT_WINDOW allow"
            )
            phase9 += shell(
                "AdGuard background AppOp",
                "appops set ${StbPackages.ADGUARD} RUN_IN_BACKGROUND allow"
            )
            phase9 += whitelist(StbPackages.ADGUARD)
            phase9 += settingsPut("global", "private_dns_mode", "hostname")
            phase9 += settingsPut("global", "private_dns_specifier", "dns.adguard-dns.com")
            phases.addIfNotEmpty(
                9,
                "AdGuard encrypted DNS",
                "Private DNS over TLS through dns.adguard-dns.com",
                phase9
            )
        }

        // 10. Essential and optional apps ------------------------------------------------------
        val phase10 = mutableListOf<EnhanceTask>()
        if (options.installEssentialApps) {
            phase10 += EnhanceTask.Install("Install SmartTube", "smarttube")
            phase10 += whitelist(StbPackages.SMARTTUBE)
            phase10 += EnhanceTask.Install("Install JTV", "jtv")
            phase10 += EnhanceTask.Install("Install Castle", "castle")
            phase10 += shell("Remove Shevery", "pm uninstall com.hamondev.shevery")
            phase10 += EnhanceTask.Install("Install Shizuku", "shizuku")
            phase10 += whitelist(StbPackages.SHIZUKU)
            phase10 += shell(
                "Start Shizuku provider",
                "lib=\$(dirname \$(pm path ${StbPackages.SHIZUKU} | cut -d: -f2))/lib/arm/libshizuku.so; " +
                    "[ -f \"\$lib\" ] && \$lib"
            )
            phase10 += EnhanceTask.Install("Install Aurora Store", "aurora")
            StbPackages.auroraAppOps.forEach { op ->
                phase10 += shell(
                    "Aurora AppOp $op",
                    "appops set ${StbPackages.AURORA} $op allow"
                )
            }
            phase10 += shell(
                "Grant Aurora Shizuku API",
                "pm grant ${StbPackages.AURORA} moe.shizuku.manager.permission.API_V23"
            )
            phase10 += shell(
                "Grant Aurora storage",
                "pm grant ${StbPackages.AURORA} android.permission.READ_EXTERNAL_STORAGE"
            )
            phase10 += shell(
                "Grant Aurora write storage",
                "pm grant ${StbPackages.AURORA} android.permission.WRITE_EXTERNAL_STORAGE"
            )
            phase10 += whitelist(StbPackages.AURORA)
            phase10 += EnhanceTask.Install("Install AnExplorer", "anexplorer")
        }
        val optional = listOf("myjio", "jiotvplus", "hotstar", "saavn")
        for (key in optional) {
            if (options.selectedApps.contains(key)) {
                val apk = StbCatalog.byKey[key] ?: continue
                phase10 += EnhanceTask.Install("Install ${apk.label}", key, ignoreFailure = true)
            }
        }
        phases.addIfNotEmpty(
            10,
            "Essential apps",
            "SmartTube, JTV, Castle, Shizuku, Aurora, AnExplorer and your optional picks",
            phase10
        )

        return phases
    }

    private fun voiceOnly(options: EnhanceOptions): List<EnhancePhase> {
        val phases = mutableListOf<EnhancePhase>()

        if (options.installVoice) {
            val step1 = mutableListOf<EnhanceTask>()
            if (options.zeroAccessibility) {
                step1 += settingsPut("secure", "accessibility_enabled", "0")
                step1 += settingsDelete("secure", "enabled_accessibility_services")
            }
            step1 += EnhanceTask.InstallIfMissing("Install Jio SSO", "sso", StbPackages.SSO)
            step1 += shell("Enable voice engine", "pm enable ${StbPackages.VOICE}")
            step1 += EnhanceTask.Install(
                "Install Jio Voice Assistant",
                "voice",
                ignoreFailure = true
            )
            phases.addIfNotEmpty(
                1,
                "Voice engine",
                "Jio SSO and the voice assistant, with accessibility lag disabled",
                step1
            )
        }

        if (options.installRemote) {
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
            phases.addIfNotEmpty(
                2,
                "Remote key mapper",
                "SmartRemoteService and the input_helper.dex helper",
                step2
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
            phases.addIfNotEmpty(
                3,
                "Permissions",
                "Runtime grants, AppOps and Doze exemption",
                step3
            )

            val step4 = mutableListOf<EnhanceTask>()
            if (options.installVoice) {
                step4 += settingsPut(
                    "secure",
                    "voice_recognition_service",
                    StbPackages.VOICE_SERVICE
                )
            }
            step4 += settingsDelete("secure", "jio_key_block")
            step4 += settingsDelete("secure", "jio_block_activity")
            step4 += shell(
                "Start RemoteKeyService",
                "am start-foreground-service -n ${StbPackages.SMART_REMOTE_SERVICE}"
            )
            phases.addIfNotEmpty(
                4,
                "Activation",
                "Voice service and RemoteKeyService started",
                step4
            )
        }

        return phases
    }

    private fun debloatOnly(options: EnhanceOptions): List<EnhancePhase> {
        val phases = mutableListOf<EnhancePhase>()

        val step1 = mutableListOf<EnhanceTask>()
        step1 += settingsPut("global", "ota_disable_automatic_update", "1")
        step1 += settingsPut("secure", "jio_software_update_download", "0")
        step1 += settingsPut("global", "development_settings_enabled", "1")
        step1 += settingsPut("global", "adb_allowed_connection_time", "0")
        addTelemetry(step1, options.preserveTr069)
        phases.addIfNotEmpty(
            1,
            "Telemetry and OTA",
            "Carrier update daemons and telemetry",
            step1
        )

        val step2 = mutableListOf<EnhanceTask>()
        StbPackages.bloatUninstallDebloatOnly.forEach { step2 += uninstall(it) }
        StbPackages.bloatDisableDebloatOnly.forEach { step2 += disableAndSuspend(it) }
        phases.addIfNotEmpty(
            2,
            "Bloatware",
            "OTT apps removed, store and hotel launcher frozen",
            step2
        )

        val step3 = mutableListOf<EnhanceTask>()
        if (options.installMonet) {
            step3 += EnhanceTask.Install("Install Monet launcher", "monet")
        }
        step3 += shell(
            "Disable Jio launcher",
            "pm disable-user --user 0 ${StbPackages.JIO_LAUNCHER}"
        )
        step3 += shell(
            "Use Monet as home if installed",
            "pm path ${StbPackages.MONET} >/dev/null 2>&1 && " +
                "cmd package set-home-activity ${StbPackages.MONET_HOME}"
        )
        phases.addIfNotEmpty(
            3,
            "Launcher ads",
            "Jio launcher disabled and Monet kept as home when it is installed",
            step3
        )

        if (options.zeroAccessibility) {
            phases.addIfNotEmpty(
                4,
                "Accessibility",
                "Instant volume ramping",
                listOf(
                    settingsPut("secure", "accessibility_enabled", "0"),
                    settingsDelete("secure", "enabled_accessibility_services")
                )
            )
        }

        val step5 = mutableListOf<EnhanceTask>()
        if (options.uiSpeed) {
            step5 += settingsPut("global", "window_animation_scale", "0.5")
            step5 += settingsPut("global", "transition_animation_scale", "0.5")
            step5 += settingsPut("global", "animator_duration_scale", "0.5")
        }
        step5 += settingsDelete("secure", "jio_key_block")
        step5 += settingsDelete("secure", "jio_block_activity")
        if (options.networkTweaks) {
            StbPackages.wifiSettings.forEach { (key, value) ->
                step5 += settingsPut("global", key, value)
            }
        }
        phases.addIfNotEmpty(
            5,
            "Speed and Wi-Fi",
            "0.5x animations and low-latency Wi-Fi",
            step5
        )

        return phases
    }
}
