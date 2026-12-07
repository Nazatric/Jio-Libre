package com.jioenhance.mobile.data

/**
 * Package and settings lists copied 1:1 from the upstream stb-enhance shell scripts.
 *
 *  1_CLICK_FULL_SETUP.sh            -> Phase 1, 2 and 3 lists
 *  APPLY_DEBLOAT_AND_OPTIMIZATIONS.sh -> debloat-only differences (com.jio.store,
 *                                        com.jio.stb.hotellauncher)
 *  INSTALL_VOICE_AND_REMOTE_MAPPER.sh -> voice-only lists
 */
object StbPackages {

    /** The TR-069 client reopens ADB after a cold boot on JHS units. */
    const val TR069 = "com.jio.tr069client"

    /** Phase 1: carrier telemetry, force update daemons and remote exploits. */
    val telemetry: List<String> = listOf(
        TR069,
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
        "com.bluebank.resetservice"
    )

    /** Phase 2: preinstalled OTT and carrier bloat, removed for user 0. */
    val bloatUninstall: List<String> = listOf(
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
        "com.netflix.partnertoken"
    )

    /** APPLY_DEBLOAT_AND_OPTIMIZATIONS.sh does not touch Flutter HBB. */
    val bloatUninstallDebloatOnly: List<String> =
        bloatUninstall.filterNot { it == "com.carriez.flutter_hbb" }

    /** Phase 2: frozen (disable + suspend) packages. */
    val bloatDisable: List<String> = listOf(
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
        "com.jio.yt"
    )

    /** The debloat-only script also freezes the store and hotel launcher. */
    val bloatDisableDebloatOnly: List<String> =
        bloatDisable + listOf("com.jio.store", "com.jio.stb.hotellauncher")

    const val JIO_LAUNCHER = "com.iwedia.ui.rjio.launcher.reliance"
    const val MONET = "com.klevico.monet"
    const val MONET_HOME = "com.klevico.monet/.HomeActivity"
    const val SMART_REMOTE = "com.stb.smartremote"
    const val SMART_REMOTE_SERVICE = "com.stb.smartremote/.RemoteKeyService"
    const val SMART_REMOTE_LISTENER =
        "com.stb.smartremote/com.stb.smartremote.MediaNotificationListener"
    const val MEDIASHELL = "com.google.android.apps.mediashell"
    const val CAST_TOGGLE = "com.stb.casttoggle"
    const val ADGUARD = "com.adguard.dnstoggle"
    const val SSO = "com.media.jio.sso.stb"
    const val VOICE = "com.android.app.jio.voiceassist"
    const val VOICE_SERVICE =
        "com.android.app.jio.voiceassist/com.android.app.jio.voiceassist.voice.VoiceService.VoiceServiceWrapper"
    const val AURORA = "com.aurora.store"
    const val SHIZUKU = "moe.shizuku.privileged.api"
    const val SMARTTUBE = "org.smarttube.stable"

    /** The exact composite listener string written by Phase 3 of the full setup. */
    const val FULL_LISTENERS =
        "com.jio.controlcentre/com.jio.controlcentre.services.notification.SystemNotificationListener:" +
            "com.klevico.monet/com.klevico.monet.LauncherNotificationListenerService:" +
            "com.stb.smartremote/com.stb.smartremote.MediaNotificationListener"

    val smartRemotePermissions: List<String> = listOf(
        "android.permission.RECORD_AUDIO",
        "android.permission.READ_LOGS",
        "android.permission.WRITE_SECURE_SETTINGS",
        "android.permission.READ_EXTERNAL_STORAGE",
        "android.permission.WRITE_EXTERNAL_STORAGE"
    )

    val smartRemoteAppOps: List<String> = listOf(
        "SYSTEM_ALERT_WINDOW",
        "MANAGE_EXTERNAL_STORAGE",
        "RUN_IN_BACKGROUND",
        "START_FOREGROUND",
        "PROJECT_MEDIA",
        "WRITE_SETTINGS",
        "RECORD_AUDIO",
        "TAKE_AUDIO_FOCUS",
        "WRITE_CLIPBOARD"
    )

    val auroraAppOps: List<String> = listOf(
        "REQUEST_INSTALL_PACKAGES",
        "MANAGE_EXTERNAL_STORAGE",
        "SYSTEM_ALERT_WINDOW"
    )

    val wifiSettings: List<Pair<String, String>> = listOf(
        "wifi_scan_always_enabled" to "1",
        "wifi_scan_throttle_enabled" to "0",
        "wifi_wakeup_enabled" to "1",
        "wifi_sleep_policy" to "2",
        "wifi_on" to "1",
        "network_avoid_bad_wifi" to "0"
    )
}
