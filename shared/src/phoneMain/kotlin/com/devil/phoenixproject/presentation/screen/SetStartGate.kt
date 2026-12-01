package com.devil.phoenixproject.presentation.screen

import com.devil.phoenixproject.domain.model.ConnectionState

internal fun machineReadyFor(requiresMachine: Boolean, connectionState: ConnectionState): Boolean =
    !requiresMachine || connectionState is ConnectionState.Connected

internal enum class RoutineAutoStart { WAIT, CONNECT, ENTER_SET_READY }

internal fun routineAutoStart(firstRequiresMachine: Boolean, connectionState: ConnectionState): RoutineAutoStart = when {
    machineReadyFor(firstRequiresMachine, connectionState) -> RoutineAutoStart.ENTER_SET_READY
    connectionState is ConnectionState.Disconnected -> RoutineAutoStart.CONNECT
    else -> RoutineAutoStart.WAIT
}

internal class SetStartLauncher {
    private var latestRequest = 0

    fun launch(
        requiresMachine: Boolean,
        ensureConnection: (onConnected: () -> Unit) -> Unit,
        start: () -> Unit,
    ) {
        val request = ++latestRequest
        if (!requiresMachine) {
            start()
            return
        }
        ensureConnection { if (request == latestRequest) start() }
    }

    fun launchAutoStart(start: () -> Unit) {
        if (latestRequest != 0) return
        latestRequest++
        start()
    }

    fun cancel() {
        latestRequest++
    }
}
