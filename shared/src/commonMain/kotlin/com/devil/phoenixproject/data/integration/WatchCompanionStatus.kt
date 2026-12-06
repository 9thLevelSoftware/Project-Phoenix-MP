package com.devil.phoenixproject.data.integration

import kotlinx.coroutines.flow.StateFlow

enum class WatchCompanionState { CHECKING, UNAVAILABLE, UNSUPPORTED, NO_WATCH, APP_NOT_INSTALLED, READY }

/** Whether a paired Apple Watch has the Phoenix companion. Registered on iOS only. */
interface WatchCompanionStatusSource {
    val state: StateFlow<WatchCompanionState>
}
