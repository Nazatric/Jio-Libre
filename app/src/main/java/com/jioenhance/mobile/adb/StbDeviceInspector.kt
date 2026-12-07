package com.jioenhance.mobile.adb

import com.jioenhance.mobile.data.models.StbDeviceInfo
import com.jioenhance.mobile.data.models.StbModel

/**
 * Collects a verified snapshot of the connected STB's identity, firmware, and capability
 * profile using only `getprop`, `cmd package`, `wm`, `df`, and `cat` reads (never mutating).
 */
class StbDeviceInspector(private val adb: AdbConnectionManager) {

    suspend fun collect(): StbDeviceInfo {
        val serial = adb.getProp("ro.serialno")
        val model = adb.getProp("ro.product.model")
        val manufacturer = adb.getProp("ro.product.manufacturer")
        val brand = adb.getProp("ro.product.brand")
        val hardware = adb.getProp("ro.hardware")
        val board = adb.getProp("ro.board.platform")
        val androidRelease = adb.getProp("ro.build.version.release")
        val sdkInt = adb.getProp("ro.build.version.sdk").toIntOrNull() ?: 0
        val firmwareDisplayId = adb.getProp("ro.build.display.id")
        val incremental = adb.getProp("ro.build.version.incremental")
        val securityPatch = adb.getProp("ro.build.version.security_patch")

        val abiList = adb.getProp("ro.product.cpu.abilist")
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val currentHome = adb.getProp("persist.sys.home.activity")
            .ifBlank { adb.getProp("init.svc.bootanim") }

        val privateDnsMode = adb.getProp("private_dns_mode")
        val privateDnsSpecifier = adb.getProp("private_dns_specifier")

        val storage = adb.shell("df -k /data").getOrNull()?.output.orEmpty()
        val totalKb = parseDfValue(storage, "/data", 1)
        val usedKb = parseDfValue(storage, "/data", 2)
        val freeKb = parseDfValue(storage, "/data", 3)

        val memInfo = adb.shell("cat /proc/meminfo | head -3").getOrNull()?.output.orEmpty()
        val memTotalKb = Regex("MemTotal:\\s+(\\d+)").find(memInfo)?.groupValues?.get(1)?.toLongOrNull()
        val memAvailableKb = Regex("MemAvailable:\\s+(\\d+)").find(memInfo)?.groupValues?.get(1)?.toLongOrNull()

        val detectedModel = StbModel.fromModelProperty(model) ?: StbModel.fromModelProperty(board)

        val isPatched = firmwareDisplayId.contains("11.4.5") ||
            incremental.contains("11.4.5") ||
            board.contains("S002C_45")

        return StbDeviceInfo(
            host = adb.status.value.host,
            port = adb.status.value.port,
            serial = serial,
            model = model,
            detectedModel = detectedModel?.code,
            manufacturer = manufacturer,
            brand = brand,
            hardware = hardware,
            board = board,
            androidRelease = androidRelease,
            sdkInt = sdkInt,
            firmwareDisplayId = firmwareDisplayId,
            incrementalVersion = incremental,
            securityPatch = securityPatch,
            cpuAbiList = abiList,
            currentHomeComponent = currentHome.ifBlank { null },
            privateDnsMode = privateDnsMode.ifBlank { null },
            privateDnsSpecifier = privateDnsSpecifier.ifBlank { null },
            totalStorageMb = totalKb?.let { (it / 1024).toInt() },
            freeStorageMb = freeKb?.let { (it / 1024).toInt() },
            availableRamMb = memAvailableKb?.let { (it / 1024).toInt() },
            isPatched1145Plus = isPatched,
        )
    }

    /**
     * Parses a `df -k` row: columns are Filesystem, 1K-blocks, Used, Available, Use%, Mounted on.
     */
    private fun parseDfValue(dfOutput: String, mountPoint: String, columnIndex: Int): Long? {
        for (line in dfOutput.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("Filesystem")) continue
            val columns = trimmed.split(Regex("\\s+"))
            if (columns.size < 5) continue
            if (columns.last().substringAfter("/").substringAfterLast("/") != mountPoint.substringAfterLast("/")) continue
            return columns.getOrNull(columnIndex)?.toLongOrNull()
        }
        return null
    }

    /** Lists packages with their enabled/disabled state. */
    suspend fun listPackages(): List<InstalledPackage> {
        val output = adb.shell("pm list packages -d -3 -s 2>/dev/null; pm list packages 2>/dev/null")
            .getOrNull()?.output.orEmpty()
        val names = output.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()

        val disabled = adb.shell("pm list packages -d").getOrNull()?.output.orEmpty()
            .lineSequence()
            .map { it.removePrefix("package:").trim() }
            .filter { it.isNotEmpty() }
            .toSet()

        val systemPackages = adb.shell("pm list packages -s").getOrNull()?.output.orEmpty()
            .lineSequence()
            .map { it.removePrefix("package:").trim() }
            .filter { it.isNotEmpty() }
            .toSet()

        val enabledPackages = adb.shell("pm list packages -3").getOrNull()?.output.orEmpty()
            .lineSequence()
            .map { it.removePrefix("package:").trim() }
            .filter { it.isNotEmpty() }
            .toSet()

        return names.map { name ->
            InstalledPackage(
                packageName = name,
                isSystem = name in systemPackages,
                isThirdParty = name in enabledPackages,
                isDisabled = name in disabled,
            )
        }
    }

    /** Reads the currently configured default Home activity. */
    suspend fun currentHomeComponent(): String? {
        val output = adb.shell("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null")
            .getOrNull()?.output.orEmpty()
        val line = output.lineSequence()
            .map { it.trim() }
            .lastOrNull { it.contains('/') && !it.startsWith("priority") }
        return line?.takeIf { it.contains('/') }
    }

    /** Reads all currently enabled accessibility services (never disables them blindly). */
    suspend fun enabledAccessibilityServices(): List<String> {
        val output = adb.shell("settings get secure enabled_accessibility_services").getOrNull()?.output.orEmpty()
        val cleaned = output.trim().removePrefix("\"").removeSuffix("\"")
        if (cleaned.isEmpty() || cleaned.equals("null", ignoreCase = true)) return emptyList()
        return cleaned.split(':')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    /** Reads the private DNS mode currently configured on the STB. */
    suspend fun privateDnsMode(): String? {
        val mode = adb.getProp("private_dns_mode").ifBlank { return null }
        return mode
    }

    /** Reads the STB's uptime in a human-friendly form. */
    suspend fun uptime(): String {
        val raw = adb.shell("uptime").getOrNull()?.output.orEmpty().trim()
        return raw.ifBlank { "unavailable" }
    }

    /** Lists installed third-party packages only (used for Phase 9 asset matching). */
    suspend fun installedThirdPartyPackages(): Set<String> {
        val output = adb.shell("pm list packages -3").getOrNull()?.output.orEmpty()
        return output.lineSequence()
            .map { it.removePrefix("package:").trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }
}

data class InstalledPackage(
    val packageName: String,
    val isSystem: Boolean,
    val isThirdParty: Boolean,
    val isDisabled: Boolean,
)
