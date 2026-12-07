package com.jioenhance.mobile.data

import com.jioenhance.mobile.data.TlsChain
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class UnlockSnapshot(
    val running: Boolean = false,
    val ports: List<Int> = emptyList(),
    val stage: Int = 0,
    val chain: TlsChain? = null,
    val stbIp: String? = null,
    val productClass: String? = null,
    val serial: String? = null,
    val softwareVersion: String? = null,
    val adbOpen: Boolean = false,
    val patchedFirmwareSuspected: Boolean = false,
    val tlsRejections: Int = 0,
    val lastError: String? = null,
    val logs: List<String> = emptyList()
) {
    companion object {
        const val STAGE_IDLE = 0
        const val STAGE_SERVER = 1
        const val STAGE_TLS = 2
        const val STAGE_INFORM = 3
        const val STAGE_INJECTED = 4
        const val STAGE_ADB_OPEN = 5
    }
}

object UnlockBus {
    private val _state = MutableStateFlow(UnlockSnapshot())
    val state: StateFlow<UnlockSnapshot> = _state.asStateFlow()

    fun update(transform: (UnlockSnapshot) -> UnlockSnapshot) {
        _state.update(transform)
    }

    fun log(line: String) {
        val stamped = line.trimEnd()
        if (stamped.isEmpty()) return
        _state.update { current ->
            current.copy(logs = (current.logs + stamped).takeLast(400))
        }
    }

    fun reset() {
        _state.value = UnlockSnapshot()
    }

    fun stage(value: Int) {
        _state.update { if (it.stage >= value) it else it.copy(stage = value) }
    }
}
