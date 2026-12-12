package com.devil.phoenixproject.data.integration

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.repository.ConnectionLogRepository
import com.devil.phoenixproject.data.repository.LogEventType
import com.devil.phoenixproject.data.telemetry.Span
import com.devil.phoenixproject.data.telemetry.Tracing
import com.devil.phoenixproject.data.telemetry.WorkoutTrace
import com.devil.phoenixproject.presentation.components.WatchLink
import com.devil.phoenixproject.presentation.components.WatchLinkState
import com.devil.phoenixproject.presentation.manager.PhoenixWorkoutEvent
import com.devil.phoenixproject.presentation.manager.WatchRepCue
import com.devil.phoenixproject.presentation.manager.WatchSetPhase
import com.devil.phoenixproject.presentation.manager.WatchSetProgress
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
import platform.Foundation.NSUnderlyingErrorKey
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
    private var companion: WatchCompanionStatusSource? = null
    /** The `apple_watch.workout` span of the running Phoenix workout; every [record] line becomes one of its events. */
    private var watchSpan: Span? = null
    private var watchSpanWorkoutId: Long? = null
    /** The last set step traced; reps and edits within the same step add no span event. */
    private var tracedSetStep: List<Any?>? = null
    /** The traced workout finished; set steps from here on belong to the next workout. */
    private var watchSpanRecovering = false
    /** The step on screen when a workout starts is its first traced step. */
    private var latestSetProgress: WatchSetProgress? = null

    private val tracker = WatchWorkoutTracker<HKWorkoutSession>(
        scope = scope,
        now = { (NSDate().timeIntervalSince1970 * 1000).toLong() },
        launch = ::launch,
        send = ::send,
        onHeartRate = { bpm -> hrmBleManager?.onExternalHeartRate(bpm) ?: false },
        onHeartRateEnded = { hrmBleManager?.clearExternalHeartRate() },
        logLine = { level, message, workoutId -> record(level, message, workoutId) },
    )

    /**
     * Each step goes to Settings → Connection Logs, the system log and the trace of [workoutId] (default: the
     * running workout; none for a line about no workout). A late callback for an earlier workout lands in that
     * workout's trace.
     */
    private fun record(level: WatchLogLevel, message: String, workoutId: Long? = watchSpanWorkoutId) {
        val attributes = mapOf("level" to level.name)
        val span = watchSpan?.takeIf { workoutId == watchSpanWorkoutId }
        span?.event(message, attributes)
            ?: Tracing.record("apple_watch.log", message, attributes, workoutId?.let(WorkoutTrace::context))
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
    fun follow(
        events: Flow<PhoenixWorkoutEvent>,
        setProgress: Flow<WatchSetProgress>,
        repCues: Flow<WatchRepCue>,
        hrmBleManager: HrmBleManager?,
        companion: WatchCompanionStatusSource,
        beginWorkout: () -> Unit,
    ) {
        if (following) return
        following = true
        if (!supported) return recordUnsupported()
        this.hrmBleManager = hrmBleManager
        this.companion = companion
        this.beginWorkout = beginWorkout
        scope.launch {
            events.collect { event ->
                // One failing event must not stop the collector, or every later workout would be ignored.
                runCatching {
                    when (event) {
                        is PhoenixWorkoutEvent.Started -> {
                            startTrace(event.workoutId)
                            tracker.workoutStarted(event.workoutId)
                        }
                        is PhoenixWorkoutEvent.Ended -> {
                            tracker.workoutEnded(event.workoutId)
                            if (event.workoutId == watchSpanWorkoutId) endTrace()
                        }
                        is PhoenixWorkoutEvent.Recovering -> {
                            if (event.workoutId == watchSpanWorkoutId) watchSpanRecovering = true
                            tracker.workoutRecovering(event.workoutId, event.endsAtMs)
                        }
                    }
                }.onFailure { record(WatchLogLevel.WARNING, "Apple Watch event $event failed: $it") }
            }
        }
        scope.launch {
            repCues.collect { cue ->
                runCatching { tracker.cueRep(cue) }
                    .onFailure { record(WatchLogLevel.WARNING, "Apple Watch rep cue failed: $it") }
            }
        }
        scope.launch {
            setProgress.collect { progress ->
                runCatching {
                    latestSetProgress = progress
                    traceSetStep(progress)
                    tracker.setProgress(progress)
                }
                    .onFailure { record(WatchLogLevel.WARNING, "Apple Watch set progress failed: $it") }
            }
        }
    }

    private fun startTrace(workoutId: Long) {
        if (workoutId == watchSpanWorkoutId) return
        endTrace()
        watchSpanWorkoutId = workoutId
        watchSpanRecovering = false
        watchSpan = Tracing.start("apple_watch.workout", WorkoutTrace.context(workoutId), mapOf("workout.id" to workoutId))
        latestSetProgress?.let(::traceSetStep)
    }

    private fun endTrace() {
        watchSpan?.end()
        watchSpan = null
        watchSpanWorkoutId = null
    }

    private fun launch(workoutId: Long, attempt: Int, automatic: Boolean) {
        val span = Tracing.start(
            "apple_watch.launch",
            watchSpan?.context ?: WorkoutTrace.context(workoutId),
            mapOf("workout.id" to workoutId, "attempt" to attempt, "automatic" to automatic),
        )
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
                val sharing = healthStore.authorizationStatusForType(HKObjectType.workoutType())
                span.set("healthkit.auth.processed", processed)
                    .set("healthkit.auth.error", authError?.let(::describe))
                    .set("healthkit.workout_sharing_authorized", sharing == HKAuthorizationStatusSharingAuthorized)
                if (!processed) {
                    record(WatchLogLevel.WARNING, "iPhone HealthKit authorization request failed: ${authError?.let(::describe)}", workoutId)
                }
                if (sharing != HKAuthorizationStatusSharingAuthorized) {
                    record(WatchLogLevel.WARNING, "iPhone Health access to save workouts is not granted to Phoenix", workoutId)
                }
                // The workout may have ended, been launched again, or (for an automatic relaunch) started its
                // recovery or been ended on the watch while the authorization sheet was open.
                if (!tracker.isCurrentAttempt(workoutId, attempt)) {
                    span.set("outcome", "superseded").end()
                    return@launch record(WatchLogLevel.INFO, "Apple Watch launch for workout $workoutId skipped: superseded", workoutId)
                }
                span.event("startWatchApp")
                healthStore.startWatchAppWithWorkoutConfiguration(configuration) { success, error ->
                    scope.launch {
                        // Whether the active watch is paired and has the Phoenix app, as WatchConnectivity sees it now.
                        val watchState = companion?.state?.value?.name
                        span.set("watch.companion_state", watchState)
                        if (success) {
                            span.set("outcome", "launched").end()
                            record(WatchLogLevel.INFO, "startWatchApp succeeded for workout $workoutId", workoutId)
                        } else {
                            val reason = error?.localizedDescription ?: "unknown error"
                            span.set("outcome", "failed")
                                .set("error.domain", error?.domain)
                                .set("error.code", error?.code)
                                .set("error.message", reason)
                                .fail("startWatchApp: $reason")
                                .end()
                            record(
                                WatchLogLevel.WARNING,
                                "startWatchApp failed for workout $workoutId: ${error?.let(::describe) ?: reason} (watch: $watchState)",
                                workoutId,
                            )
                            tracker.launchFailed(workoutId, attempt, reason)
                        }
                    }
                }
            }
        }
    }

    /** "<description> (<domain> <code>)", plus the underlying error when there is one. */
    private fun describe(error: NSError): String {
        val underlying = error.userInfo[NSUnderlyingErrorKey] as? NSError
        return "${error.localizedDescription} (${error.domain} ${error.code})" +
            (underlying?.let { "; underlying: ${it.localizedDescription} (${it.domain} ${it.code})" } ?: "")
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
                    record(
                        WatchLogLevel.WARNING,
                        "Message to Apple Watch not delivered ($message): ${error?.let(::describe)}",
                        message.workoutId ?: watchSpanWorkoutId,
                    )
                }
            }
        }
    }

    private fun traceSetStep(set: WatchSetProgress) {
        // Completion reaches this stream after the recovery has started, and still belongs to the finishing workout.
        val span = watchSpan?.takeIf { !watchSpanRecovering || set.phase == WatchSetPhase.COMPLETE } ?: return
        val step = listOf(watchSpanWorkoutId, set.phase, set.exerciseNumber, set.setNumber, set.warmupSet)
        if (step == tracedSetStep) return
        tracedSetStep = step
        span.event(
            "apple_watch.set_progress",
            mapOf(
                "phase" to set.phase.name.lowercase(),
                "exercise.number" to set.exerciseNumber,
                "set.number" to set.setNumber,
                "set.warmup" to set.warmupSet,
                "countdown_ms" to set.endsAtMs?.let { it - (NSDate().timeIntervalSince1970 * 1000).toLong() },
            ),
        )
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
            val reason = "failed: ${describe(didFailWithError)}"
            scope.launch { tracker.detach(workoutSession, reason, final = true) }
        }

        @ObjCSignatureOverride
        override fun workoutSession(workoutSession: HKWorkoutSession, didDisconnectFromRemoteDeviceWithError: NSError?) {
            val reason = "disconnected: ${didDisconnectFromRemoteDeviceWithError?.let(::describe)}"
            scope.launch { tracker.detach(workoutSession, reason) }
        }

        override fun workoutSession(workoutSession: HKWorkoutSession, didReceiveDataFromRemoteWorkoutSession: List<*>) {
            val messages = didReceiveDataFromRemoteWorkoutSession.mapNotNull { data ->
                (data as? NSData)?.let(::decode).also {
                    if (it == null) scope.launch { record(WatchLogLevel.WARNING, "Undecodable message from the Apple Watch") }
                }
            }
            scope.launch {
                messages.forEach { message ->
                    if (message.started == true && message.workoutId == watchSpanWorkoutId) {
                        watchSpan?.set("watch.model", message.watchModel)
                            ?.set("watch.os_version", message.watchOs)
                            ?.set("watch.app_build", message.watchAppBuild)
                    }
                    tracker.receive(workoutSession, message)
                }
            }
        }
    }
}
