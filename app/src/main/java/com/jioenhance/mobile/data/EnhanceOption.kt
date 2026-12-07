package com.jioenhance.mobile.data

/**
 * The user-facing description of one switch in the Suite screen.
 *
 * Every entry maps to a real group of commands in [EnhancePlan]. The presets list
 * only controls where the switch is shown; it never changes what the command does.
 */
data class EnhanceOption(
    val key: String,
    val title: String,
    val summary: String,
    val presets: Set<RunPreset>
) {
    fun isAvailableFor(preset: RunPreset): Boolean = preset in presets
}

object EnhanceOptionsCatalog {

    const val MONET = "installMonet"
    const val VOICE = "installVoice"
    const val REMOTE = "installRemote"
    const val CAST = "installCast"
    const val ADGUARD = "adGuardDns"
    const val ESSENTIAL = "installEssentialApps"
    const val UI_SPEED = "uiSpeed"
    const val NETWORK = "networkTweaks"
    const val ACCESSIBILITY = "zeroAccessibility"
    const val TR069 = "preserveTr069"

    val all: List<EnhanceOption> = listOf(
        EnhanceOption(
            key = MONET,
            title = "Monet home launcher",
            summary = "Installs Monet, makes it the home screen and hides the Jio launcher. " +
                "The app restores the upstream preference backup so the Jio Voice tile stays hidden.",
            presets = setOf(RunPreset.FULL, RunPreset.DEBLOAT_ONLY)
        ),
        EnhanceOption(
            key = VOICE,
            title = "Jio SSO and voice engine",
            summary = "Installs the Jio SSO component, enables the voice engine and installs the " +
                "Jio Voice Assistant. Needed for the remote microphone button.",
            presets = setOf(RunPreset.FULL, RunPreset.VOICE_ONLY)
        ),
        EnhanceOption(
            key = REMOTE,
            title = "SmartRemote and key mapper",
            summary = "Installs SmartRemoteService, pushes input_helper.dex, grants its runtime " +
                "permissions and AppOps, and starts the key mapper service.",
            presets = setOf(RunPreset.FULL, RunPreset.VOICE_ONLY)
        ),
        EnhanceOption(
            key = CAST,
            title = "Google Cast receiver",
            summary = "Enables the built-in mediashell receiver, installs CastDiscoverySwitch and " +
                "advertises the box as a Cast target. The GoogleCast APK is not in the upstream " +
                "repository; drop it in the app cache if you have it.",
            presets = setOf(RunPreset.FULL)
        ),
        EnhanceOption(
            key = ADGUARD,
            title = "AdGuard encrypted DNS",
            summary = "Points the STB's Private DNS at dns.adguard-dns.com. This replaces NextDNS, " +
                "so the phone can no longer be reached as acs.oss.jio.com. Leave it off until you " +
                "no longer need to unlock ADB.",
            presets = setOf(RunPreset.FULL)
        ),
        EnhanceOption(
            key = ESSENTIAL,
            title = "Essential apps",
            summary = "Installs SmartTube, JTV, Castle, Shizuku, Aurora Store and AnExplorer, and " +
                "removes the Shevery stub. Optional apps you tick on the Apps screen are added too.",
            presets = setOf(RunPreset.FULL)
        ),
        EnhanceOption(
            key = UI_SPEED,
            title = "Keep awake and speed up the UI",
            summary = "Stops the screensaver and sleep timeout, halves animation scales and enables " +
                "HDMI-CEC so the TV remote can wake the box.",
            presets = setOf(RunPreset.FULL, RunPreset.DEBLOAT_ONLY)
        ),
        EnhanceOption(
            key = NETWORK,
            title = "Low-latency Wi-Fi",
            summary = "Enables background Wi-Fi scanning and wakeup, keeps Wi-Fi on during sleep " +
                "and stops Android from avoiding a weak hotspot.",
            presets = setOf(RunPreset.FULL, RunPreset.DEBLOAT_ONLY)
        ),
        EnhanceOption(
            key = ACCESSIBILITY,
            title = "Disable accessibility services",
            summary = "Turns accessibility off so the volume ramp is instant. This also turns off " +
                "TalkBack and any accessibility service you installed on the STB.",
            presets = setOf(RunPreset.FULL, RunPreset.VOICE_ONLY, RunPreset.DEBLOAT_ONLY)
        ),
        EnhanceOption(
            key = TR069,
            title = "Keep the TR-069 client",
            summary = "Leaves com.jio.tr069client installed. On JHS and newer JMSD200A builds this " +
                "is what reopens ADB on port 5555 after a cold boot. Turn it off to remove the " +
                "carrier client completely, but expect to unlock again after a power cut.",
            presets = setOf(RunPreset.FULL, RunPreset.DEBLOAT_ONLY)
        )
    )

    fun byKey(key: String): EnhanceOption? = all.firstOrNull { it.key == key }

    fun valueOf(options: EnhanceOptions, key: String): Boolean = when (key) {
        MONET -> options.installMonet
        VOICE -> options.installVoice
        REMOTE -> options.installRemote
        CAST -> options.installCast
        ADGUARD -> options.adGuardDns
        ESSENTIAL -> options.installEssentialApps
        UI_SPEED -> options.uiSpeed
        NETWORK -> options.networkTweaks
        ACCESSIBILITY -> options.zeroAccessibility
        TR069 -> options.preserveTr069
        else -> false
    }

    fun withValue(options: EnhanceOptions, key: String, value: Boolean): EnhanceOptions =
        when (key) {
            MONET -> options.copy(installMonet = value)
            VOICE -> options.copy(installVoice = value)
            REMOTE -> options.copy(installRemote = value)
            CAST -> options.copy(installCast = value)
            ADGUARD -> options.copy(adGuardDns = value)
            ESSENTIAL -> options.copy(installEssentialApps = value)
            UI_SPEED -> options.copy(uiSpeed = value)
            NETWORK -> options.copy(networkTweaks = value)
            ACCESSIBILITY -> options.copy(zeroAccessibility = value)
            TR069 -> options.copy(preserveTr069 = value)
            else -> options
        }
}
