package com.jioenhance.mobile

import com.jioenhance.mobile.data.EnhanceOptions
import com.jioenhance.mobile.data.EnhanceOptionsCatalog
import com.jioenhance.mobile.data.EnhancePlan
import com.jioenhance.mobile.data.EnhanceTask
import com.jioenhance.mobile.data.NextDnsGuide
import com.jioenhance.mobile.data.RunPreset
import com.jioenhance.mobile.data.StbModel
import com.jioenhance.mobile.data.StbCatalog
import com.jioenhance.mobile.data.StbPackages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancePlanTest {

    private fun allCommands(plan: List<com.jioenhance.mobile.data.EnhancePhase>): List<String> =
        plan.flatMap { phase -> phase.tasks.mapNotNull { (it as? EnhanceTask.Shell)?.command } }

    @Test
    fun fullPlanHasTenUpstreamPhases() {
        // AdGuard is off by default so it cannot replace the NextDNS profile the
        // unlock depends on; turn it on to exercise the complete upstream script.
        val plan = EnhancePlan.build(RunPreset.FULL, EnhanceOptions(adGuardDns = true))
        assertEquals(10, plan.size)
        assertEquals((1..10).toList(), plan.map { it.number })
        assertTrue(plan.all { it.tasks.isNotEmpty() })
    }

    @Test
    fun phaseOneMatchesUpstreamTelemetrySettings() {
        val commands = allCommands(EnhancePlan.build(RunPreset.FULL, emptySet()))
        assertTrue(commands.contains("settings put global ota_disable_automatic_update 1"))
        assertTrue(commands.contains("settings put secure jio_software_update_download 0"))
        assertTrue(commands.contains("settings put global development_settings_enabled 1"))
        assertTrue(commands.contains("settings put global adb_allowed_connection_time 0"))
        StbPackages.telemetry.forEach { pkg ->
            assertTrue(
                "Missing telemetry uninstall for $pkg",
                commands.contains("pm uninstall -k --user 0 $pkg")
            )
        }
    }

    @Test
    fun tr069IsRemovedByDefaultAndKeptWhenPreserved() {
        val removed = allCommands(EnhancePlan.build(RunPreset.FULL, emptySet()))
        assertTrue(removed.contains("pm uninstall -k --user 0 ${StbPackages.TR069}"))

        val kept = allCommands(
            EnhancePlan.build(RunPreset.FULL, emptySet(), preserveTr069 = true)
        )
        assertFalse(kept.contains("pm uninstall -k --user 0 ${StbPackages.TR069}"))
        assertTrue(kept.contains("pm uninstall -k --user 0 com.jio.httpupdate"))

        val debloat = allCommands(
            EnhancePlan.build(RunPreset.DEBLOAT_ONLY, emptySet(), preserveTr069 = true)
        )
        assertFalse(debloat.contains("pm uninstall -k --user 0 ${StbPackages.TR069}"))
    }

    @Test
    fun debloatOnlyAddsStoreAndHotelLauncher() {
        val plan = EnhancePlan.build(RunPreset.DEBLOAT_ONLY, emptySet())
        assertEquals(5, plan.size)
        val commands = allCommands(plan)
        assertTrue(commands.any { it.contains("com.jio.store") })
        assertTrue(commands.any { it.contains("com.jio.stb.hotellauncher") })
        assertFalse(commands.any { it.contains("com.carriez.flutter_hbb") })
    }

    @Test
    fun voiceOnlyPushesInputHelper() {
        val plan = EnhancePlan.build(RunPreset.VOICE_ONLY, emptySet())
        assertEquals(4, plan.size)
        assertTrue(
            plan.flatMap { it.tasks }.any {
                it is EnhanceTask.Push && it.fileName == StbCatalog.INPUT_HELPER
            }
        )
        val commands = allCommands(plan)
        assertTrue(commands.contains("chmod 777 /data/local/tmp/input_helper.dex"))
    }

    @Test
    fun optionalAppsFollowTheSelection() {
        val without = EnhancePlan.build(RunPreset.FULL, emptySet())
        assertFalse(
            without.flatMap { it.tasks }.any {
                it is EnhanceTask.Install && it.apkKey == "hotstar"
            }
        )

        val with = EnhancePlan.build(RunPreset.FULL, setOf("hotstar"))
        assertTrue(
            with.flatMap { it.tasks }.any {
                it is EnhanceTask.Install && it.apkKey == "hotstar"
            }
        )
    }

    @Test
    fun catalogMatchesUpstreamApkDirectory() {
        assertEquals(16, StbCatalog.apks.size)
        assertFalse(StbCatalog.apks.any { it.fileName == StbCatalog.GOOGLE_CAST_FILE })
        assertEquals(6, StbCatalog.requiredKeys.size)
        assertTrue(StbCatalog.requiredKeys.contains("monet"))
        assertTrue(StbCatalog.requiredKeys.contains("smartremote"))
        assertEquals(
            "https://raw.githubusercontent.com/Adityaraj3136/stb-enhance/main/apks/MonetLauncher.apk",
            StbCatalog.apkUrl("MonetLauncher.apk")
        )
    }

    @Test
    fun debloatDisableListIncludesUpstreamExtras() {
        assertTrue(StbPackages.bloatDisableDebloatOnly.contains("com.jio.store"))
        assertTrue(StbPackages.bloatDisableDebloatOnly.contains("com.jio.stb.hotellauncher"))
        assertFalse(StbPackages.bloatDisable.contains("com.jio.store"))
    }

    @Test
    fun everySwitchRemovesItsOwnPhase() {
        val allOff = EnhancePlan.build(
            RunPreset.FULL,
            EnhanceOptions(
                installMonet = false,
                zeroAccessibility = false,
                installVoice = false,
                installRemote = false,
                installCast = false,
                adGuardDns = false,
                installEssentialApps = false,
                uiSpeed = false,
                networkTweaks = false
            )
        )
        val titles = allOff.map { it.title }
        assertFalse(titles.any { it.contains("Monet") })
        assertFalse(titles.any { it.contains("accessibility", ignoreCase = true) })
        assertFalse(titles.any { it.contains("voice", ignoreCase = true) })
        assertFalse(titles.any { it.contains("SmartRemote", ignoreCase = true) })
        assertFalse(titles.any { it.contains("Cast", ignoreCase = true) })
        assertFalse(titles.any { it.contains("AdGuard", ignoreCase = true) })
        assertFalse(titles.any { it.contains("Essential", ignoreCase = true) })
        assertFalse(titles.any { it.contains("Display", ignoreCase = true) })
        assertEquals(listOf("Telemetry, OTA and remote exploits", "Carrier bloatware and preinstalled OTT"), titles)
    }

    @Test
    fun adGuardCanBeTurnedOffSoNextDnsSurvives() {
        val plan = EnhancePlan.build(
            RunPreset.FULL,
            EnhanceOptions(adGuardDns = false)
        )
        assertFalse(plan.any { it.title.contains("AdGuard", ignoreCase = true) })
        assertTrue(EnhanceOptionsCatalog.all.any { it.key == EnhanceOptionsCatalog.ADGUARD })
    }

    @Test
    fun optionCatalogCoversEveryPlanSwitch() {
        val keys = EnhanceOptionsCatalog.all.map { it.key }.toSet()
        assertEquals(
            setOf(
                EnhanceOptionsCatalog.MONET,
                EnhanceOptionsCatalog.VOICE,
                EnhanceOptionsCatalog.REMOTE,
                EnhanceOptionsCatalog.CAST,
                EnhanceOptionsCatalog.ADGUARD,
                EnhanceOptionsCatalog.ESSENTIAL,
                EnhanceOptionsCatalog.UI_SPEED,
                EnhanceOptionsCatalog.NETWORK,
                EnhanceOptionsCatalog.ACCESSIBILITY,
                EnhanceOptionsCatalog.TR069
            ),
            keys
        )
    }

    @Test
    fun jmsd200aStartsWithTheUniversalChainAndHasAFallback() {
        assertEquals(StbModel.JMSD200A, StbModel.default)
        assertEquals(com.jioenhance.mobile.data.TlsChain.EMUDHRA, StbModel.JMSD200A.chain)
        assertEquals(com.jioenhance.mobile.data.TlsChain.RILROOTCA, StbModel.JMSD200A.alternateChain)
        assertTrue(StbModel.JMSD200A.preserveTr069ByDefault)
    }

    @Test
    fun nextDnsGuideBuildsTheTvHostname() {
        assertEquals("b23f8a.dns.nextdns.io", NextDnsGuide.privateDnsHost("b23f8a"))
        assertEquals("https://my.nextdns.io/b23f8a/setup", NextDnsGuide.setupUrl("b23f8a"))
        assertEquals("acs.oss.jio.com", NextDnsGuide.REWRITE_HOST)
    }
}
