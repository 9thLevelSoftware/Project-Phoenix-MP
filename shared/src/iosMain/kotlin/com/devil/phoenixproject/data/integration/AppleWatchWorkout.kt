package com.devil.phoenixproject.data.integration

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.repository.ConnectionLogRepository
import com.devil.phoenixproject.data.repository.LogEventType
import com.devil.phoenixproject.presentation.components.WatchLink
import com.devil.phoenixproject.presentation.components.WatchLinkState
import com.devil.phoenixproject.presentation.manager.PhoenixWorkoutEvent
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.cValue
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.timeIntervalSince1970
import platform.HealthKit.HKAuthorizationStatusSharingAuthorized
import platform.HealthKit.HKHealthStore
import platform.HealthKit.HKObjectType
import platform.HealthKit.HKQuantity
import platform.HealthKit.HKUnit
import platform.HealthKit.HKWorkoutActivityTypeTraditionalStrengthTraining
import platform.HealthKit.HKWorkoutConfiguration
import platform.HealthKit.HKWorkoutSession
import platform.HealthKit.HKWorkoutSessionDelegateProtocol
import platform.HealthKit.HKWorkoutSessionLocationTypeIndoor
import platform.HealthKit.HKWorkoutSessionLocationTypeUnknown
import platform.HealthKit.HKWorkoutSessionState
import platform.HealthKit.HKWorkoutSessionStateEnded
import platform.HealthKit.meterUnit
import platform.HealthKit.startWatchAppWithWorkoutConfiguration
import platform.HealthKit.workoutSessionMirroringStartHandler
import platform.darwin.NSObject

/** Runs an Apple Watch strength workout alongside each Phoenix workout, on the main thread. */
internal object AppleWatchWorkout : WatchLink {
    private val log = Logger.withTag("AppleWatchWorkout")
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = MainScope()
    private val healthStore by lazy { HKHealthStore() }
    private val delegate by lazy { MirroredSessionDelegate() }
    private var following = false
    private var hrmBleManager: HrmBleManager? = null
    private var beginWorkout: (() -> Unit)? = null
    private var lastUndeliveredLogged: Long? = null

    private val tracker = WatchWorkoutTracker<HKWorkoutSession>(
        scope = scope,
        now = { (NSDate().timeIntervalSince1970 * 1000).toLong() },
        launch = ::launch,
        send = ::send,
        onHeartRate = { bpm -> hrmBleManager?.onExternalHeartRate(bpm) ?: false },
        onHeartRateEnded = { hrmBleManager?.clearExternalHeartRate() },
        log = ::record,
    )

    /** Each step goes to Settings → Connection Logs as well as the system log. */
    private fun record(level: WatchLogLevel, message: String) {
        val logs = ConnectionLogRepository.instance
        when (level) {
            WatchLogLevel.INFO -> {
                log.i { message }
                logs.info(LogEventType.APPLE_WATCH, message, tag = "AppleWatch")
            }
            WatchLogLevel.WARNING -> {
                log.w { message }
                logs.warning(LogEventType.APPLE_WATCH, message, tag = "AppleWatch")
            }
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    val supported: Boolean by lazy {
        HKHealthStore.isHealthDataAvailable() &&
            NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(
                cValue<NSOperatingSystemVersion> { majorVersion = 17 },
            )
    }

    private fun recordUnsupported() {
        record(
            WatchLogLevel.WARNING,
            if (!HKHealthStore.isHealthDataAvailable()) "Apple Watch workouts unavailable: HealthKit is not available"
            else "Apple Watch workouts unavailable: iOS 17 or later is required",
        )
    }

    fun installMirroringHandler() {
        if (!supported) return recordUnsupported()
        healthStore.workoutSessionMirroringStartHandler = { session ->
            if (session != null) {
                session.delegate = delegate
                // Apple: keep a strong reference from the handoff, or the mirrored session is released.
                // Its messages say which workout it belongs to.
                scope.launch { tracker.handedOff(session) }
            }
        }
    }

    override val state: StateFlow<WatchLinkState> get() = tracker.state

    override fun connect() {
        scope.launch {
            record(WatchLogLevel.INFO, "Connect watch tapped")
            if (tracker.relaunch()) return@launch
            val begin = beginWorkout ?: return@launch record(WatchLogLevel.WARNING, "Connect watch: Phoenix is not ready yet")
            record(WatchLogLevel.INFO, "Connect watch: no Phoenix workout running; starting one")
            begin()
        }
    }

    /** [beginWorkout] starts a Phoenix workout for Connect watch when none is running. */
    fun follow(events: Flow<PhoenixWorkoutEvent>, hrmBleManager: HrmBleManager?, beginWorkout: () -> Unit) {
        if (following) return
        following = true
        if (!supported) return recordUnsupported()
        this.hrmBleManager = hrmBleManager
        this.beginWorkout = beginWorkout
        scope.launch {
            events.collect { event ->
                // One failing event must not stop the collector, or every later workout would be ignored.
                runCatching {
                    when (event) {
                        is PhoenixWorkoutEvent.Started -> tracker.workoutStarted(event.workoutId)
                        is PhoenixWorkoutEvent.Ended -> tracker.workoutEnded(event.workoutId)
                        is PhoenixWorkoutEvent.Recovering -> tracker.workoutRecovering(event.workoutId, event.endsAtMs)
                    }
                }.onFailure { record(WatchLogLevel.WARNING, "Apple Watch event $event failed: $it") }
            }
        }
    }

    private fun launch(workoutId: Long, attempt: Int, automatic: Boolean) {
        val configuration = HKWorkoutConfiguration().apply {
            activityType = HKWorkoutActivityTypeTraditionalStrengthTraining
            // The watch builds its own (indoor) configuration; an unknown location marks Phoenix's own relaunch,
            // which the watch ignores for a workout the user ended on it.
            locationType = if (automatic) HKWorkoutSessionLocationTypeUnknown else HKWorkoutSessionLocationTypeIndoor
            // The only free field a launch configuration carries. The watch reads the id and starts its
            // session without it, so it never reaches Apple Health.
            lapLength = HKQuantity.quantityWithUnit(HKUnit.meterUnit(), doubleValue = workoutId.toDouble())
        }
        // Apple's mirroring flow authorizes workout sharing on the iPhone before launching the watch app.
        healthStore.requestAuthorizationToShareTypes(setOf(HKObjectType.workoutType()), readTypes = null) { processed, authError ->
            scope.launch {
                if (!processed) {
                    record(WatchLogLevel.WARNING, "iPhone HealthKit authorization request failed: ${authError?.localizedDescription}")
                }
                if (healthStore.authorizationStatusForType(HKObjectType.workoutType()) != HKAuthorizationStatusSharingAuthorized) {
                    record(WatchLogLevel.WARNING, "iPhone Health access to save workouts is not granted to Phoenix")
                }
                // The workout may have ended, been launched again, or (for an automatic relaunch) started its
                // recovery or been ended on the watch while the authorization sheet was open.
                if (!tracker.isCurrentAttempt(workoutId, attempt)) {
                    return@launch record(WatchLogLevel.INFO, "Apple Watch launch for workout $workoutId skipped: superseded")
                }
                healthStore.startWatchAppWithWorkoutConfiguration(configuration) { success, error ->
                    val reason = error?.localizedDescription ?: "unknown error"
                    scope.launch {
                        if (success) {
                            record(WatchLogLevel.INFO, "startWatchApp succeeded for workout $workoutId")
                        } else {
                            record(WatchLogLevel.WARNING, "startWatchApp failed for workout $workoutId: $reason")
                            tracker.launchFailed(workoutId, attempt, reason)
                        }
                    }
                }
            }
        }
    }

    @OptIn(BetaInteropApi::class)
    private fun send(session: HKWorkoutSession, message: WatchWorkoutMessage) {
        val data = NSString.create(string = json.encodeToString(message)).dataUsingEncoding(NSUTF8StringEncoding) ?: return
        session.sendDataToRemoteWorkoutSession(data) { success, error ->
            if (!success) {
                scope.launch {
                    // A stale watch session can keep failing; one line per workout is enough.
                    if (message.workoutId == lastUndeliveredLogged) return@launch
                    lastUndeliveredLogged = message.workoutId
                    record(WatchLogLevel.WARNING, "Message to Apple Watch not delivered ($message): ${error?.localizedDescription}")
                }
            }
        }
    }

    @OptIn(BetaInteropApi::class)
    private fun decode(data: NSData): WatchWorkoutMessage? {
        val text = NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString() ?: return null
        return runCatching { json.decodeFromString<WatchWorkoutMessage>(text) }.getOrNull()
    }

    private class MirroredSessionDelegate : NSObject(), HKWorkoutSessionDelegateProtocol {
        override fun workoutSession(
            workoutSession: HKWorkoutSession,
            didChangeToState: HKWorkoutSessionState,
            fromState: HKWorkoutSessionState,
            date: NSDate,
        ) {
            if (didChangeToState == HKWorkoutSessionStateEnded) scope.launch { tracker.detach(workoutSession, "ended", final = true) }
        }

        @ObjCSignatureOverride
        override fun workoutSession(workoutSession: HKWorkoutSession, didFailWithError: NSError) {
            val reason = "failed: ${didFailWithError.localizedDescription}"
            scope.launch { tracker.detach(workoutSession, reason, final = true) }
        }

        @ObjCSignatureOverride
        override fun workoutSession(workoutSession: HKWorkoutSession, didDisconnectFromRemoteDeviceWithError: NSError?) {
            val reason = "disconnected: ${didDisconnectFromRemoteDeviceWithError?.localizedDescription}"
            scope.launch { tracker.detach(workoutSession, reason) }
        }

        override fun workoutSession(workoutSession: HKWorkoutSession, didReceiveDataFromRemoteWorkoutSession: List<*>) {
            val messages = didReceiveDataFromRemoteWorkoutSession.mapNotNull { data ->
                (data as? NSData)?.let(::decode).also {
                    if (it == null) scope.launch { record(WatchLogLevel.WARNING, "Undecodable message from the Apple Watch") }
                }
            }
            scope.launch { messages.forEach { tracker.receive(workoutSession, it) } }
        }
    }
}
