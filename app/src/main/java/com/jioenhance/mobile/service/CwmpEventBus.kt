package com.jioenhance.mobile.service

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The events of the local provisioning server, published for the whole app.
 *
 * The server lives in a foreground service, so the screens cannot hold on to it directly. Every
 * event is published here as well, which lets the setup screens show what the box is doing while
 * the service is running.
 *
 * The state is a state flow, so a screen that opens after the service started still learns that
 * the server is already listening.
 */
object CwmpEventBus {

    private val _events = MutableSharedFlow<CwmpServerEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<CwmpServerEvent> = _events.asSharedFlow()

    private val _state = MutableStateFlow(Tr069UnlockService.ServiceState.IDLE)
    val state: StateFlow<Tr069UnlockService.ServiceState> = _state.asStateFlow()

    fun publish(event: CwmpServerEvent) {
        _events.tryEmit(event)
    }

    fun publishState(state: Tr069UnlockService.ServiceState) {
        _state.value = state
    }
}
