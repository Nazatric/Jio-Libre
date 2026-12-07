package com.jioenhance.mobile.data

enum class StbFamily { JMS, JHS }

enum class TlsChain(val assetPath: String, val label: String) {
    RILROOTCA("tls/acs_chain.pem", "RILROOTCA"),
    EMUDHRA("tls/forged_chain.pem", "eMudhra")
}

/**
 * Hardware matrix verified against FerroSTB/CONTEXT.md and the Jio STB toolkit.
 * JMS = JioOS 1.x, Device.JSTB.*, RILROOTCA. JHS = JioOS 2.0, Device.JioSTB.*, eMudhra.
 */
enum class StbModel(
    val display: String,
    val family: StbFamily,
    val chain: TlsChain,
    val primaryRoot: String,
    val detail: String
) {
    /**
     * JMSD200A exists in both a JioOS 1.x and a JioOS 2.0 revision. The universal
     * unlock starts with the eMudhra chain and the JioSTB tree, then retries the
     * RILROOTCA chain and the JSTB tree automatically. That is the same order the
     * upstream "universal auto-select" uses.
     */
    JMSD200A(
        "JMSD200A",
        StbFamily.JHS,
        TlsChain.EMUDHRA,
        "Device.JioSTB.",
        "JioOS 1.x or 2.0 / Amlogic / the app tries both certificate chains"
    ),
    JMSB200A("JMSB200A", StbFamily.JMS, TlsChain.RILROOTCA, "Device.JSTB.", "JioOS 1.x / RILROOTCA"),
    JMSC200A("JMSC200A", StbFamily.JMS, TlsChain.RILROOTCA, "Device.JSTB.", "JioOS 1.x / RILROOTCA"),
    JHSD200("JHSD200", StbFamily.JHS, TlsChain.EMUDHRA, "Device.JioSTB.", "JioOS 2.0 / eMudhra chain"),
    JHSC200("JHSC200", StbFamily.JHS, TlsChain.EMUDHRA, "Device.JioSTB.", "JioOS 2.0 / eMudhra chain");

    val alternateRoot: String
        get() = if (primaryRoot == "Device.JSTB.") "Device.JioSTB." else "Device.JSTB."

    val alternateChain: TlsChain
        get() = if (chain == TlsChain.EMUDHRA) TlsChain.RILROOTCA else TlsChain.EMUDHRA

    /**
     * On JHS and on the JioOS 2.0 JMSD200A the TR-069 client is what reopens
     * ADB after a cold boot. Keeping it is the safer default; the Suite switch
     * explains the privacy trade-off.
     */
    val preserveTr069ByDefault: Boolean
        get() = this == JMSD200A || family == StbFamily.JHS

    companion object {
        val default: StbModel = JMSD200A
        fun fromName(name: String?): StbModel =
            entries.firstOrNull { it.name == name } ?: default
    }
}

enum class RunPreset(val title: String, val subtitle: String) {
    FULL("Full 1-Click Suite", "All ten phases: debloat, Monet, voice, Cast, DNS and apps"),
    VOICE_ONLY("Voice and Key Mapper", "Jio voice engine, SmartRemoteService and input_helper only"),
    DEBLOAT_ONLY("Debloat and Speed", "Telemetry, OTT bloat, launcher takeover and UI speed")
}

data class StbApk(
    val key: String,
    val fileName: String,
    val label: String,
    val packageName: String,
    val required: Boolean = false,
    val defaultSelected: Boolean = true,
    val note: String? = null
)

object StbCatalog {
    const val REPO = "Adityaraj3136/stb-enhance"
    const val REF = "main"

    const val INPUT_HELPER = "input_helper.dex"
    const val MONET_BACKUP = "monet_backup.ab"
    const val GOOGLE_CAST_FILE = "GoogleCast_v1.68.410410_armeabi-v7a.apk"

    fun remoteUrl(path: String): String =
        "https://raw.githubusercontent.com/$REPO/$REF/$path"

    fun apkUrl(fileName: String): String = remoteUrl("apks/$fileName")

    fun rootAssetUrl(fileName: String): String = remoteUrl(fileName)

    /**
     * Filenames verified 1:1 against the upstream apks/ directory.
     * There is no GoogleCast APK in that directory, so it is deliberately not listed here.
     */
    val apks: List<StbApk> = listOf(
        StbApk("monet", "MonetLauncher.apk", "Monet Home Launcher", "com.klevico.monet", required = true),
        StbApk("smartremote", "SmartRemoteService.apk", "SmartRemoteService 2.69", "com.stb.smartremote", required = true),
        StbApk("sso", "jio_sso_base.apk", "Jio SSO base", "com.media.jio.sso.stb", required = true),
        StbApk("voice", "voiceassist_base.apk", "Jio Voice Assistant", "com.android.app.jio.voiceassist", required = true),
        StbApk("castswitch", "CastDiscoverySwitch.apk", "Cast Discovery Switch", "com.stb.casttoggle", required = true),
        StbApk("adguard", "AdGuardDNS.apk", "AdGuard DNS toggle", "com.adguard.dnstoggle", required = true),
        StbApk("smarttube", "smarttube.apk", "SmartTube", "org.smarttube.stable"),
        StbApk("jtv", "JTV-v2.0-beta.34.apk", "JTV Live TV", "com.jtv.tv"),
        StbApk("castle", "castle.apk", "Castle", "com.castle.tv"),
        StbApk("shizuku", "Shizuku.apk", "Shizuku", "moe.shizuku.privileged.api"),
        StbApk("aurora", "AuroraStore.apk", "Aurora Store", "com.aurora.store"),
        StbApk("anexplorer", "AnExplorer.apk", "AnExplorer", "dev.dworks.apps.anexplorer"),
        StbApk("myjio", "MyJio.apk", "MyJio", "com.jio.myjio", defaultSelected = false),
        StbApk("jiotvplus", "JioTVPlus.apk", "JioTV+", "com.jio.tvplus", defaultSelected = false),
        StbApk("hotstar", "JioHotstar.apk", "JioHotstar", "in.startv.hotstar", defaultSelected = false),
        StbApk("saavn", "JioSaavn.apk", "JioSaavn", "com.jio.media.jiobeats", defaultSelected = false)
    )

    val byKey: Map<String, StbApk> = apks.associateBy { it.key }

    val requiredKeys: Set<String> = apks.filter { it.required }.map { it.key }.toSet()

    val optionalKeys: Set<String> = apks.filter { !it.required }.map { it.key }.toSet()

    const val GOOGLE_CAST_NOTE =
        "Upstream does not ship the GoogleCast APK. The preinstalled mediashell receiver plus " +
            "CastDiscoverySwitch are used. Drop $GOOGLE_CAST_FILE into the app cache to install it too."
}
