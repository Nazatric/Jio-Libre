package com.jioenhance.mobile.data

import com.jioenhance.mobile.adb.AdbSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import java.io.File
import java.util.Locale

/**
 * Executes [EnhanceTask]s against a connected STB. Every command is the same
 * one the upstream shell scripts run; nothing is simulated.
 */
class StbEnhanceExecutor(
    private val session: AdbSession,
    private val assets: StbAssetRepository,
    private val log: (String) -> Unit
) {

    interface Hooks {
        fun onPhase(index: Int, phase: EnhancePhase) = Unit
        fun onTask(task: EnhanceTask) = Unit
        fun onTaskFinished(task: EnhanceTask, success: Boolean, detail: String) = Unit
    }

    data class RunOutcome(
        val success: Boolean,
        val failures: List<String>
    )

    suspend fun run(phases: List<EnhancePhase>, hooks: Hooks = object : Hooks {}): RunOutcome {
        val failures = mutableListOf<String>()

        for ((index, phase) in phases.withIndex()) {
            coroutineContext.ensureActive()
            hooks.onPhase(index, phase)
            log("[Phase ${phase.number}] ${phase.title} — ${phase.detail}")

            for (task in phase.tasks) {
                coroutineContext.ensureActive()
                hooks.onTask(task)
                val result = try {
                    execute(task, hooks)
                } catch (error: Exception) {
                    TaskOutcome(false, error.message ?: error.javaClass.simpleName)
                }

                if (result.success) {
                    log("  ok  ${task.label}")
                } else {
                    failures += task.label
                    log("  --  ${task.label}: ${result.detail}")
                }
                hooks.onTaskFinished(task, result.success, result.detail)

                if (!result.success && isFatal(task)) {
                    log("[Phase ${phase.number}] Stopping: ${task.label} is required")
                    return RunOutcome(false, failures)
                }
            }
        }

        return RunOutcome(failures.isEmpty(), failures)
    }

    private data class TaskOutcome(val success: Boolean, val detail: String = "")

    private suspend fun execute(task: EnhanceTask, hooks: Hooks): TaskOutcome = when (task) {
        is EnhanceTask.Shell -> {
            val result = withContext(Dispatchers.IO) { session.run(task.command) }
            val detail = result.output.trim()
            TaskOutcome(result.exitCode == 0, if (detail.isEmpty()) "exit ${result.exitCode}" else detail)
        }

        is EnhanceTask.Install -> installApk(task.apkKey, task.label)

        is EnhanceTask.InstallIfMissing -> {
            val path = withContext(Dispatchers.IO) {
                session.run("pm path ${task.packageName}")
            }
            if (path.output.contains("package:")) {
                TaskOutcome(true, "already installed")
            } else {
                installApk(task.apkKey, task.label)
            }
        }

        is EnhanceTask.InstallCached -> {
            val file = assets.findCached(task.fileName)
            if (file == null) {
                TaskOutcome(
                    true,
                    "not in cache, skipped (optional)"
                )
            } else {
                withContext(Dispatchers.IO) { session.install(file, "-r", "-g") }
                TaskOutcome(true, "installed ${file.name}")
            }
        }

        is EnhanceTask.Push -> {
            val kind = if (task.fileName.endsWith(".dex", true)) AssetKind.DEX else AssetKind.APK
            log("  .... preparing ${task.fileName}")
            val file = assets.ensureRootAsset(task.fileName, kind)
            withContext(Dispatchers.IO) {
                session.push(file, task.remotePath)
                task.mode?.let { session.run("chmod $it ${task.remotePath}") }
            }
            TaskOutcome(true, "pushed ${file.length()} bytes")
        }

        is EnhanceTask.Restore -> {
            log("  .... preparing ${task.fileName}")
            val file = assets.ensureRootAsset(task.fileName, AssetKind.BACKUP)
            withContext(Dispatchers.IO) {
                session.restoreAndConfirm(file, task.tapX, task.tapY)
            }
            TaskOutcome(true, "restore streamed")
        }
    }

    private suspend fun installApk(apkKey: String, label: String): TaskOutcome {
        val apk = StbCatalog.byKey[apkKey]
            ?: return TaskOutcome(false, "unknown APK key $apkKey")

        val cached = assets.isApkReady(apk)
        if (!cached) {
            log("  .... downloading ${apk.fileName}")
        }

        var lastPercent = -1
        val file: File = assets.ensureApk(apk) { done, total ->
            if (total > 0) {
                val percent = ((done * 100) / total).toInt()
                if (percent >= lastPercent + 20) {
                    lastPercent = percent
                    log("  .... ${apk.fileName} $percent%")
                }
            }
        }

        log("  .... installing ${apk.fileName} (${humanSize(file.length())})")
        withContext(Dispatchers.IO) { session.install(file) }
        return TaskOutcome(true, "installed ${apk.label}")
    }

    private fun isFatal(task: EnhanceTask): Boolean = when (task) {
        is EnhanceTask.Shell -> !task.ignoreFailure
        is EnhanceTask.Install -> task.apkKey == "monet" || task.apkKey == "smartremote"
        else -> false
    }

    private fun humanSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
