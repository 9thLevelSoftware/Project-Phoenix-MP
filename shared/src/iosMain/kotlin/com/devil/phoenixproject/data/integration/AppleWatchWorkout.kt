package com.devil.phoenixproject.data.integration

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.domain.model.WorkoutState
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.cValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import platform.HealthKit.HKHealthStore
import platform.HealthKit.HKWorkoutActivityTypeTraditionalStrengthTraining
import platform.HealthKit.HKWorkoutConfiguration
import platform.HealthKit.HKWorkoutSession
import platform.HealthKit.HKWorkoutSessionDelegateProtocol
import platform.HealthKit.HKWorkoutSessionLocationTypeIndoor
import platform.HealthKit.HKWorkoutSessionState
import platform.HealthKit.HKWorkoutSessionStateEnded
import platform.HealthKit.startWatchAppWithWorkoutConfiguration
import platform.HealthKit.workoutSessionMirroringStartHandler
import platform.darwin.NSObject

/** Runs an Apple Watch strength workout alongside each Phoenix workout session, on the main thread. */
object AppleWatchWorkout {
    private val log = Logger.withTag("AppleWatchWorkout")
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = MainScope()
    private val healthStore by lazy { HKHealthStore() }
    private val delegate by lazy { MirroredSessionDelegate() }
    private var following = false
    private var hrmBleManager: HrmBleManager? = null

    private val tracker = WatchWorkoutTracker<HKWorkoutSession>(
        scope = scope,
        now = { NSDate().epochMs() },
        send = ::send,
        onHeartRate = { bpm -> hrmBleManager?.onExternalHeartRate(bpm) },
        onHeartRateEnded = { hrmBleManager?.clearExternalHeartRate() },
    )

    @OptIn(ExperimentalForeignApi::class)
    private val supported: Boolean by lazy {
        HKHealthStore.isHealthDataAvailable() &&
            NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(
                cValue<NSOperatingSystemVersion> { majorVersion = 17 },
            )
    }

    fun installMirroringHandler() {
        if (!supported) return
        healthStore.workoutSessionMirroringStartHandler = { session ->
            if (session != null) {
                scope.launch {
                    log.i { "Apple Watch workout mirrored to iPhone" }
                    session.delegate = delegate
                    tracker.attach(session, session.startDate?.epochMs())
                }
            }
        }
    }

    fun follow(
        inWorkoutSession: Flow<Boolean>,
        workoutState: Flow<WorkoutState>,
        hrmBleManager: HrmBleManager?,
    ) {
        if (!supported || following) return
        following = true
        this.hrmBleManager = hrmBleManager
        scope.launch {
            watchWorkoutActivity(inWorkoutSession, workoutState).collect { active ->
                if (active) {
                    start()
                } else if (tracker.wanted) {
                    log.i { "Phoenix workout ended; ending Apple Watch workout" }
                    tracker.end()
                }
            }
        }
    }

    /** True when the watch saved a workout overlapping [startMs]..[endMs], so Phoenix must not save its own. */
    suspend fun savedWorkoutCovers(startMs: Long, endMs: Long): Boolean =
        withContext(Dispatchers.Main) { tracker.savedWorkoutCovers(startMs, endMs) }

    private fun start() {
        tracker.start()
        val configuration = HKWorkoutConfiguration().apply {
            activityType = HKWorkoutActivityTypeTraditionalStrengthTraining
            locationType = HKWorkoutSessionLocationTypeIndoor
        }
        healthStore.startWatchAppWithWorkoutConfiguration(configuration) { success, error ->
            if (success) {
                log.i { "Apple Watch workout requested" }
            } else {
                log.i { "Apple Watch workout not started: ${error?.localizedDescription}" }
            }
        }
    }

    @OptIn(BetaInteropApi::class)
    private fun send(session: HKWorkoutSession, message: WatchWorkoutMessage) {
        val data = NSString.create(string = json.encodeToString(message)).dataUsingEncoding(NSUTF8StringEncoding) ?: return
        session.sendDataToRemoteWorkoutSession(data) { success, error ->
            if (!success) log.w { "Apple Watch message not delivered: ${error?.localizedDescription}" }
        }
    }

    @OptIn(BetaInteropApi::class)
    private fun decode(data: NSData): WatchWorkoutMessage? {
        val text = NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString() ?: return null
        return runCatching { json.decodeFromString<WatchWorkoutMessage>(text) }.getOrNull()
    }

    private fun NSDate.epochMs(): Long = (timeIntervalSince1970 * 1000).toLong()

    private class MirroredSessionDelegate : NSObject(), HKWorkoutSessionDelegateProtocol {
        override fun workoutSession(
            workoutSession: HKWorkoutSession,
            didChangeToState: HKWorkoutSessionState,
            fromState: HKWorkoutSessionState,
            date: NSDate,
        ) {
            if (didChangeToState == HKWorkoutSessionStateEnded) scope.launch { tracker.detach(workoutSession) }
        }

        @ObjCSignatureOverride
        override fun workoutSession(workoutSession: HKWorkoutSession, didFailWithError: NSError) {
            log.w { "Apple Watch workout failed: ${didFailWithError.localizedDescription}" }
            scope.launch { tracker.detach(workoutSession) }
        }

        @ObjCSignatureOverride
        override fun workoutSession(workoutSession: HKWorkoutSession, didDisconnectFromRemoteDeviceWithError: NSError?) {
            log.w { "Apple Watch disconnected: ${didDisconnectFromRemoteDeviceWithError?.localizedDescription}" }
            scope.launch { tracker.detach(workoutSession) }
        }

        override fun workoutSession(workoutSession: HKWorkoutSession, didReceiveDataFromRemoteWorkoutSession: List<*>) {
            val messages = didReceiveDataFromRemoteWorkoutSession.mapNotNull { (it as? NSData)?.let(::decode) }
            scope.launch {
                messages.forEach { message ->
                    if (message.saved == true) log.i { "Apple Watch saved the workout" }
                    tracker.receive(workoutSession, message)
                }
            }
        }
    }
}
