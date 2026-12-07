package com.jioenhance.mobile.ui.hub

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.jioenhance.mobile.AppContainer
import com.jioenhance.mobile.data.AssetValidationResult
import com.jioenhance.mobile.data.StbAssetRepository
import com.jioenhance.mobile.data.models.StbAssetId
import com.jioenhance.mobile.data.models.VoiceCommandCatalog
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * A single virtual remote key.
 */
data class RemoteKey(
    val label: String,
    val androidKeyCode: Int,
    val iconDescription: String,
)

data class HubUiState(
    val remoteLog: List<String> = emptyList(),
    val textInput: String = "",
    val shellInput: String = "",
    val shellOutput: List<String> = emptyList(),
    val shellBusy: Boolean = false,
    val screenshotPath: String? = null,
    val screenshotMessage: String = "",
    val sideloadStatus: String = "",
    val sideloadBusy: Boolean = false,
    val controlStatus: String = "",
    val voiceStatus: String = "",
    val backups: List<String> = emptyList(),
    val selectedBackupLabel: String? = null,
)

/**
 * Drives Screen 4 — the everyday TV hub with the virtual remote, the sideloader, the voice cheat
 * sheet, the quick system controls and the recovery tools.
 */
class EverydayHubViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(HubUiState())
    val uiState: StateFlow<HubUiState> = _uiState.asStateFlow()

    private var holdJob: Job? = null

    val voiceCommands = VoiceCommandCatalog.COMMANDS

    // ------------------------------------------------------------------ remote

    fun sendKey(keyCode: Int, label: String) {
        viewModelScope.launch {
            val result = container.adbConnectionManager.shell("input keyevent $keyCode")
            appendRemoteLog(
                if (result.isSuccess) {
                    "Sent $label (keyevent $keyCode)."
                } else {
                    "Could not send $label: ${result.exceptionOrNull()?.message ?: "the device refused the command"}"
                }
            )
        }
    }

    /**
     * Starts a held key. A single event is sent straight away so that a normal tap behaves like
     * a press of the physical remote; the key is then repeated while the button stays pressed.
     */
    fun beginKeyHold(keyCode: Int, label: String) {
        endKeyHold()
        holdJob = viewModelScope.launch {
            val first = container.adbConnectionManager.shell("input keyevent $keyCode")
            appendRemoteLog(
                if (first.isSuccess) {
                    "Sent $label (keyevent $keyCode)."
                } else {
                    "Could not send $label: ${first.exceptionOrNull()?.message ?: "the device refused the command"}"
                }
            )
            // Give the user a moment before the key starts repeating.
            delay(HOLD_REPEAT_DELAY_MS)
            while (isActive) {
                val result = container.adbConnectionManager.shell("input keyevent $keyCode")
                if (result.isFailure) {
                    appendRemoteLog("Held $label stopped: the connection dropped.")
                    break
                }
                delay(HOLD_REPEAT_INTERVAL_MS)
            }
        }
    }

    /** Stops the repetition that was started by [beginKeyHold]. */
    fun endKeyHold() {
        holdJob?.cancel()
        holdJob = null
    }

    fun updateTextInput(value: String) {
        _uiState.value = _uiState.value.copy(textInput = value)
    }

    fun sendText() {
        val text = _uiState.value.textInput.trim()
        if (text.isEmpty()) return
        viewModelScope.launch {
            val escaped = text.replace("\\", "\\\\").replace(" ", "%s").replace("'", "\\'")
            val result = container.adbConnectionManager.shell("input text '$escaped'")
            appendRemoteLog(
                if (result.isSuccess) {
                    "Typed \"$text\" on the television."
                } else {
                    "Could not type the text: ${result.exceptionOrNull()?.message}"
                }
            )
            _uiState.value = _uiState.value.copy(textInput = "")
        }
    }

    // ------------------------------------------------------------------ sideloader

    fun sideloadApk(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(sideloadBusy = true, sideloadStatus = "Copying the selected APK…")
            val repository: StbAssetRepository = container.assetRepository
            val temporaryAsset = StbAssetId.GOOGLE_CAST_RECEIVER
            val validation = repository.importFromUri(temporaryAsset, uri)
            when (validation) {
                is AssetValidationResult.Invalid -> {
                    _uiState.value = _uiState.value.copy(
                        sideloadBusy = false,
                        sideloadStatus = "Rejected: ${validation.reason}",
                    )
                }
                is AssetValidationResult.Valid -> {
                    val file = repository.localFileFor(temporaryAsset)
                    val remotePath = "/data/local/tmp/${file.name}"
                    _uiState.value = _uiState.value.copy(sideloadStatus = "Uploading ${file.name}…")
                    val push = container.adbConnectionManager.push(file, remotePath)
                    if (push.isFailure) {
                        _uiState.value = _uiState.value.copy(
                            sideloadBusy = false,
                            sideloadStatus = "Upload failed: ${push.exceptionOrNull()?.message}",
                        )
                        return@launch
                    }
                    _uiState.value = _uiState.value.copy(sideloadStatus = "Installing ${file.name}…")
                    val install = container.adbConnectionManager.install(file, "-r", "-g")
                    val message = if (install.isSuccess) {
                        "Installed ${file.name} (${validation.signerDescription})."
                    } else {
                        "Installation failed: ${install.exceptionOrNull()?.message}"
                    }
                    _uiState.value = _uiState.value.copy(sideloadBusy = false, sideloadStatus = message)
                    file.delete()
                }
            }
        }
    }

    // ------------------------------------------------------------------ voice

    fun launchVoiceTarget(packageName: String, activityName: String?, description: String) {
        viewModelScope.launch {
            val target = if (activityName.isNullOrBlank()) packageName else "$packageName/$activityName"
            val command = if (activityName.isNullOrBlank()) {
                "monkey -p $packageName -c android.intent.category.LAUNCHER 1"
            } else {
                "am start -n $target"
            }
            val result = container.adbConnectionManager.shell(command)
            _uiState.value = _uiState.value.copy(
                voiceStatus = if (result.isSuccess) {
                    "$description → started $target."
                } else {
                    "$description → the television refused to start $target."
                },
            )
        }
    }

    // ------------------------------------------------------------------ quick controls

    fun runQuickControl(label: String, command: String) {
        viewModelScope.launch {
            val result = container.adbConnectionManager.shell(command)
            _uiState.value = _uiState.value.copy(
                controlStatus = if (result.isSuccess) {
                    "$label → applied."
                } else {
                    "$label → failed: ${result.exceptionOrNull()?.message ?: "unknown error"}"
                },
            )
        }
    }

    // ------------------------------------------------------------------ recovery

    fun captureScreenshot() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(screenshotMessage = "Capturing the TV screen…")
            val localFile = File(getApplication<Application>().cacheDir, "jioenhance_screen.png")
            val shot = container.adbConnectionManager.shell("screencap -p $SCREENSHOT_REMOTE_PATH")
            if (shot.isFailure) {
                _uiState.value = _uiState.value.copy(
                    screenshotMessage = "screencap failed: ${shot.exceptionOrNull()?.message}",
                )
                return@launch
            }
            val pull = container.adbConnectionManager.pull(SCREENSHOT_REMOTE_PATH, localFile)
            if (pull.isFailure || !localFile.exists() || localFile.length() == 0L) {
                _uiState.value = _uiState.value.copy(
                    screenshotMessage = "Could not pull the screenshot: ${pull.exceptionOrNull()?.message}",
                )
                return@launch
            }
            _uiState.value = _uiState.value.copy(
                screenshotPath = localFile.absolutePath,
                screenshotMessage = "Captured ${localFile.length() / 1024} KB from the television.",
            )
        }
    }

    fun updateShellInput(value: String) {
        _uiState.value = _uiState.value.copy(shellInput = value)
    }

    fun runShellCommand() {
        val command = _uiState.value.shellInput.trim()
        if (command.isEmpty()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(shellBusy = true)
            val result = container.adbConnectionManager.shell(command, timeoutMs = 30_000)
            val output = result.getOrNull()?.allOutput?.trim().orEmpty()
            _uiState.value = _uiState.value.copy(
                shellBusy = false,
                shellInput = "",
                shellOutput = (_uiState.value.shellOutput + listOf("$ $command", output))
                    .takeLast(80),
            )
        }
    }

    fun clearShellOutput() {
        _uiState.value = _uiState.value.copy(shellOutput = emptyList())
    }

    // ------------------------------------------------------------------ backups

    fun refreshBackups() {
        viewModelScope.launch {
            val backups = container.packageBackupRepository.listBackups()
            _uiState.value = _uiState.value.copy(
                backups = backups.map {
                    "${it.label} — ${it.deviceModel} ${it.firmwareVersion} (${it.createdAtEpochMs})"
                },
            )
        }
    }

    fun restoreBackup(label: String) {
        viewModelScope.launch {
            val backups = container.packageBackupRepository.listBackups()
            val entity = backups.firstOrNull { it.label == label }
            if (entity == null) {
                _uiState.value = _uiState.value.copy(controlStatus = "The backup '$label' no longer exists.")
                return@launch
            }
            val snapshot = container.packageBackupRepository.parseSnapshotJson(entity.snapshotJson)
            if (snapshot == null) {
                _uiState.value = _uiState.value.copy(controlStatus = "The backup '$label' could not be parsed.")
                return@launch
            }
            val report = container.packageBackupRepository.restoreSnapshot(snapshot)
            _uiState.value = _uiState.value.copy(
                controlStatus = "Restore finished: ${report.successCount} action(s) applied, " +
                    "${report.failureCount} failed.",
            )
        }
    }

    private fun appendRemoteLog(line: String) {
        _uiState.value = _uiState.value.copy(remoteLog = (_uiState.value.remoteLog + line).takeLast(120))
    }

    companion object {
        const val KEYCODE_HOME = 3
        const val KEYCODE_BACK = 4
        const val KEYCODE_UP = 19
        const val KEYCODE_DOWN = 20
        const val KEYCODE_LEFT = 21
        const val KEYCODE_RIGHT = 22
        const val KEYCODE_CENTER = 23
        const val KEYCODE_VOLUME_UP = 24
        const val KEYCODE_VOLUME_DOWN = 25
        const val KEYCODE_VOLUME_MUTE = 164
        const val KEYCODE_PLAY = 126
        const val KEYCODE_PAUSE = 127
        const val KEYCODE_STOP = 86
        const val KEYCODE_NEXT = 85
        const val KEYCODE_PREVIOUS = 88
        const val KEYCODE_REWIND = 89
        const val KEYCODE_FAST_FORWARD = 90
        const val KEYCODE_APP_SWITCH = 187
        const val KEYCODE_SETTINGS = 176
        const val KEYCODE_POWER = 26
        const val KEYCODE_SEARCH = 84

        const val SCREENSHOT_REMOTE_PATH = "/data/local/tmp/jioenhance_screen.png"

        /** How long a key must be held before it starts repeating. */
        const val HOLD_REPEAT_DELAY_MS = 400L

        /** The delay between two repeated key events. */
        const val HOLD_REPEAT_INTERVAL_MS = 120L

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                EverydayHubViewModel(
                    application = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application,
                    container = container,
                )
            }
        }
    }
}
