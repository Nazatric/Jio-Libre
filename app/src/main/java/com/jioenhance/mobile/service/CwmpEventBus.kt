package com.jioenhance.mobile.service

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * The events of the local provisioning server, published for the whole app.
 *
 * The server lives in a foreground service, so the screens cannot hold on to it directly. Every
 * event is published here as well, which lets the setup screens show what the box is doing while
 * the service is running.
 */
object CwmpEventBus {

    private val _events = MutableSharedFlow<CwmpServerEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<CwmpServerEvent> = _events.asSharedFlow()

    private val _state = MutableSharedFlow<Tr069UnlockService.ServiceState>(extraBufferCapacity = 8)
    val state: SharedFlow<Tr069UnlockService.ServiceState> = _state.asSharedFlow()

    fun publish(event: CwmpServerEvent) {
        _events.tryEmit(event)
    }

    fun publishState(state: Tr069UnlockService.ServiceState) {
        _state.tryEmit(state)
    }
}
