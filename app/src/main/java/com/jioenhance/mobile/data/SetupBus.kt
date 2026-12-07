package com.jioenhance.mobile.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class SetupSnapshot(
    val running: Boolean = false,
    val finished: Boolean = false,
    val preset: RunPreset? = null,
    val phaseTitles: List<String> = emptyList(),
    val phaseIndex: Int = -1,
    val taskLabel: String = "",
    val completedTasks: Int = 0,
    val totalTasks: Int = 0,
    val log: List<String> = emptyList(),
    val error: String? = null,
    val failures: List<String> = emptyList()
) {
    val progress: Float
        get() = if (totalTasks <= 0) 0f else completedTasks.toFloat() / totalTasks
}

object SetupBus {
    private val _state = MutableStateFlow(SetupSnapshot())
    val state: StateFlow<SetupSnapshot> = _state.asStateFlow()

    fun begin(preset: RunPreset, phases: List<EnhancePhase>) {
        _state.value = SetupSnapshot(
            running = true,
            preset = preset,
            phaseTitles = phases.map { it.title },
            totalTasks = phases.sumOf { it.tasks.size }
        )
    }

    fun phase(index: Int) {
        _state.update { it.copy(phaseIndex = index) }
    }

    fun task(label: String) {
        _state.update { it.copy(taskLabel = label) }
    }

    fun taskDone(failed: Boolean, label: String) {
        _state.update { current ->
            current.copy(
                completedTasks = current.completedTasks + 1,
                failures = if (failed) current.failures + label else current.failures
            )
        }
    }

    fun log(line: String) {
        val text = line.trimEnd()
        if (text.isEmpty()) return
        _state.update { current ->
            current.copy(log = (current.log + text).takeLast(600))
        }
    }

    fun finish(error: String? = null) {
        _state.update {
            it.copy(running = false, finished = true, error = error, taskLabel = "")
        }
    }

    fun reset() {
        _state.value = SetupSnapshot()
    }
}
