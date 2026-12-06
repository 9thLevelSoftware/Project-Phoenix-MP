package com.devil.phoenixproject.data.integration

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.Foundation.NSError
import platform.WatchConnectivity.WCSession
import platform.WatchConnectivity.WCSessionActivationState
import platform.WatchConnectivity.WCSessionActivationStateActivated
import platform.WatchConnectivity.WCSessionDelegateProtocol
import platform.darwin.NSObject

/**
 * Reads pairing and install state from WatchConnectivity. Phoenix sends no messages over it; the
 * workout itself runs through HealthKit mirroring ([AppleWatchWorkout]). WCSession allows one
 * delegate per app, so any later WatchConnectivity use must go through this class.
 */
internal class IosWatchCompanionStatusSource : WatchCompanionStatusSource {
    private val _state = MutableStateFlow(WatchCompanionState.CHECKING)
    override val state: StateFlow<WatchCompanionState> = _state.asStateFlow()

    private val delegate = Delegate(
        onActivated = { session, error ->
            _state.value = if (error != null || session.activationState != WCSessionActivationStateActivated) {
                WatchCompanionState.UNAVAILABLE
            } else {
                read(session)
            }
        },
        onChange = { session -> _state.value = read(session) },
    )

    init {
        if (!WCSession.isSupported()) {
            _state.value = WatchCompanionState.UNSUPPORTED
        } else {
            val session = WCSession.defaultSession
            session.delegate = delegate
            session.activateSession()
        }
    }

    private class Delegate(
        private val onActivated: (WCSession, NSError?) -> Unit,
        private val onChange: (WCSession) -> Unit,
    ) : NSObject(), WCSessionDelegateProtocol {
        override fun session(
            session: WCSession,
            activationDidCompleteWithState: WCSessionActivationState,
            error: NSError?,
        ) = onActivated(session, error)

        override fun sessionWatchStateDidChange(session: WCSession) = onChange(session)

        override fun sessionDidBecomeInactive(session: WCSession) = Unit

        // Apple: reactivate after switching watches so the next watch's state is reported.
        override fun sessionDidDeactivate(session: WCSession) = session.activateSession()
    }

    companion object {
        internal fun read(session: WCSession): WatchCompanionState = when {
            session.activationState != WCSessionActivationStateActivated -> WatchCompanionState.CHECKING
            !session.isPaired() -> WatchCompanionState.NO_WATCH
            !session.isWatchAppInstalled() -> WatchCompanionState.APP_NOT_INSTALLED
            else -> WatchCompanionState.READY
        }
    }
}
