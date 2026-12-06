package com.devil.phoenixproject.data.integration

import com.devil.phoenixproject.presentation.components.WatchLinkState
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Watch heart-rate samples older than this on arrival are dropped. */
internal const val WATCH_HR_MAX_AGE_MS = 10_000L

/** The live watch BPM is cleared when no fresh sample arrives for this long. */
internal const val WATCH_HR_EXPIRY_MS = 15_000L

/** Mirrored sessions kept alive at once; a session leaves when it ends, fails or disconnects. */
private const val MAX_RETAINED_SESSIONS = 8

/** A launched workout whose watch has not reported within this long is logged as unanswered. */
internal const val WATCH_REPLY_TIMEOUT_MS = 60_000L

internal enum class WatchLogLevel { INFO, WARNING }

/**
 * One JSON message on the mirrored session. Every message names the Phoenix [workoutId] it belongs to.
 * Watch → phone: [started] once the watch is recording (with the [lapLength] it was launched with), then
 * [heartRate] measured at [timeMs], and [watchError] for each failure on the watch.
 * Phone → watch: [end], or [endAtMs] (wall clock) for a workout recording its recovery, so the watch ends
 * it even if the phone is suspended.
 */
@Serializable
internal data class WatchWorkoutMessage(
    val workoutId: Long? = null,
    val started: Boolean? = null,
    val heartRate: Double? = null,
    val timeMs: Long? = null,
    val end: Boolean? = null,
    val lapLength: Double? = null,
    val watchError: String? = null,
    val endAtMs: Long? = null,
)

/**
 * Pairs each Phoenix workout with the watch workout launched for it, by workout id.
 * Apple Health is not its concern: Phoenix and the watch each save their own workout.
 * Not thread-safe: callers confine it to one thread.
 */
internal class WatchWorkoutTracker<S : Any>(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    /** Launches the watch for [workoutId]; [attempt] scopes the result to this launch. */
    private val launch: (workoutId: Long, attempt: Int) -> Unit,
    private val send: (S, WatchWorkoutMessage) -> Unit,
    /** Returns false when Phoenix ignored the sample (a strap is connected). */
    private val onHeartRate: (Int) -> Boolean,
    private val onHeartRateEnded: () -> Unit,
    private val log: (WatchLogLevel, String) -> Unit = { _, _ -> },
) {
    private var currentId: Long? = null
    private var mirror: S? = null
    private var heardFromWatch = false
    private var loggedHeartRate = false
    private var replyTimeout: Job? = null
    private var attempt = 0
    private var lastMismatchLogged: Long? = null
    private var recoveryEndsAtMs: Long? = null
    private var recoveryDeadlineSentTo: S? = null
    /** Every mirrored session handed to the phone, held from handoff until it ends or disconnects. */
    private val retained = ArrayDeque<S>()
    /**
     * Recently ended workouts; each new handoff or reconnect is told to end them, because [send] cannot
     * report a failure and the watch may have missed the end. The watch ignores an end for another workout.
     */
    private val endedWorkouts = ArrayDeque<Long>()
    private var heartRateExpiry: Job? = null
    private val _state = MutableStateFlow<WatchLinkState>(WatchLinkState.Idle)
    val state: StateFlow<WatchLinkState> = _state.asStateFlow()

    fun workoutStarted(workoutId: Long) {
        if (workoutId == currentId) return
        currentId?.let(::workoutEnded)
        currentId = workoutId
        recoveryEndsAtMs = null
        recoveryDeadlineSentTo = null
        endedWorkouts.remove(workoutId)
        loggedHeartRate = false
        log(WatchLogLevel.INFO, "Phoenix workout $workoutId started; launching the Apple Watch workout")
        launchCurrent(workoutId)
    }

    /** The workout finished and records its recovery until [endsAtMs]; the watch is told so it can end it itself. */
    fun workoutRecovering(workoutId: Long, endsAtMs: Long) {
        if (workoutId != currentId) return
        recoveryEndsAtMs = endsAtMs
        log(WatchLogLevel.INFO, "Phoenix workout $workoutId finished; the Apple Watch records the recovery (ends by $endsAtMs)")
        mirror?.let(::sendRecoveryDeadline)
    }

    private fun sendRecoveryDeadline(session: S) {
        val workoutId = currentId ?: return
        val endsAtMs = recoveryEndsAtMs ?: return
        if (recoveryDeadlineSentTo === session) return
        recoveryDeadlineSentTo = session
        send(session, WatchWorkoutMessage(workoutId = workoutId, endAtMs = endsAtMs))
    }

    /** Connect watch: launches the watch again for the running workout. False when no workout is running. */
    fun relaunch(): Boolean {
        val workoutId = currentId ?: return false
        log(WatchLogLevel.INFO, "Connect watch: launching the Apple Watch again for workout $workoutId")
        launchCurrent(workoutId)
        return true
    }

    /** True while [attempt] is the latest launch of the running workout [workoutId]. */
    fun isCurrentAttempt(workoutId: Long, attempt: Int): Boolean = workoutId == currentId && attempt == this.attempt

    /** startWatchApp reported [reason] for that launch. */
    fun launchFailed(workoutId: Long, attempt: Int, reason: String) {
        if (isCurrentAttempt(workoutId, attempt) && _state.value != WatchLinkState.Connected) {
            _state.value = WatchLinkState.Failed(reason)
        }
    }

    private fun launchCurrent(workoutId: Long) {
        heardFromWatch = false
        _state.value = WatchLinkState.Connecting
        val launchAttempt = ++attempt
        launch(workoutId, launchAttempt)
        replyTimeout?.cancel()
        replyTimeout = scope.launch {
            delay(WATCH_REPLY_TIMEOUT_MS)
            if (isCurrentAttempt(workoutId, launchAttempt) && !heardFromWatch) {
                log(
                    WatchLogLevel.WARNING,
                    "No message from the Apple Watch for workout $workoutId after ${WATCH_REPLY_TIMEOUT_MS / 1000} s " +
                        "(launch failed, watch app not started, or mirroring to the iPhone failed)",
                )
                if (_state.value == WatchLinkState.Connecting) _state.value = WatchLinkState.Failed("no reply from the watch")
            }
        }
    }

    fun workoutEnded(workoutId: Long) {
        if (workoutId != currentId) return
        currentId = null
        replyTimeout?.cancel()
        replyTimeout = null
        log(
            WatchLogLevel.INFO,
            if (mirror != null) "Phoenix workout $workoutId ended; sending end to the Apple Watch"
            else "Phoenix workout $workoutId ended with no mirrored watch session; end queued for the next handoff",
        )
        mirror?.let { send(it, endMessage(workoutId)) }
        // Queued even when sent: the send may fail, or there was no mirror (watch out of reach or not
        // reported yet). The next handoff or reconnect is told at once.
        endedWorkouts.addLast(workoutId)
        if (endedWorkouts.size > MAX_RETAINED_SESSIONS) endedWorkouts.removeFirst()
        mirror = null
        clearHeartRate()
        _state.value = WatchLinkState.Idle
    }

    /**
     * HealthKit handed over a mirrored session, new or reconnected. It is retained at once; its messages
     * say which workout it is. It is told at once to end every recently ended workout.
     */
    fun handedOff(session: S) {
        retain(session)
        log(WatchLogLevel.INFO, "Apple Watch mirrored session handed off (current workout ${currentId ?: "none"})")
        endedWorkouts.filter { it != currentId }.forEach { send(session, endMessage(it)) }
    }

    /** A message from a mirrored watch session, new or reconnected. Its id decides where it belongs. */
    fun receive(session: S, message: WatchWorkoutMessage) {
        retain(session)
        message.watchError?.let { error ->
            log(WatchLogLevel.WARNING, "Apple Watch (workout ${message.workoutId}): $error")
            if (message.workoutId == currentId) {
                heardFromWatch = true
                _state.value = WatchLinkState.Failed(error)
            }
            // A failure report carries the workout it happened in, which may be an earlier one.
            if (message.started != true && message.heartRate == null) return
        }
        val workoutId = message.workoutId ?: return
        if (workoutId != currentId) {
            // A workout Phoenix already ended (its end was lost, or it reconnected): end it again.
            if (message.started == true || workoutId != lastMismatchLogged) {
                lastMismatchLogged = workoutId
                log(
                    WatchLogLevel.WARNING,
                    "Apple Watch sent workout $workoutId but Phoenix's current workout is ${currentId ?: "none"}; " +
                        "replying end($workoutId)" + (message.lapLength?.let { " (watch launch lapLength $it)" } ?: ""),
                )
            }
            if (mirror === session) dropMirror()
            send(session, endMessage(workoutId))
            return
        }
        heardFromWatch = true
        if (message.started == true) {
            _state.value = WatchLinkState.Connected
            log(WatchLogLevel.INFO, "Apple Watch workout $workoutId is recording" + (message.lapLength?.let { " (lapLength $it)" } ?: ""))
        }
        mirror = session
        sendRecoveryDeadline(session)
        forwardHeartRate(workoutId, message)
    }

    /** The session ended, failed or disconnected: release it, and stop using it as the mirror. */
    fun detach(session: S, reason: String) {
        retained.removeAll { it === session }
        if (mirror === session) {
            log(WatchLogLevel.WARNING, "Apple Watch session for workout $currentId $reason")
            dropMirror()
            if (currentId != null) _state.value = WatchLinkState.Failed("watch session $reason")
        }
    }

    private fun dropMirror() {
        mirror = null
        clearHeartRate()
    }

    /** True while [session] is held. */
    fun isRetained(session: S): Boolean = retained.any { it === session }

    private fun retain(session: S) {
        if (isRetained(session)) return
        retained.addLast(session)
        if (retained.size > MAX_RETAINED_SESSIONS) {
            val oldest = retained.first { it !== mirror }
            retained.removeAll { it === oldest }
        }
    }

    private fun endMessage(workoutId: Long) = WatchWorkoutMessage(workoutId = workoutId, end = true)

    private fun forwardHeartRate(workoutId: Long, message: WatchWorkoutMessage) {
        val bpm = message.heartRate ?: return
        val sampledAt = message.timeMs ?: return
        val ageMs = now() - sampledAt
        if (ageMs > WATCH_HR_MAX_AGE_MS) {
            logFirstHeartRate { "First Apple Watch heart rate for workout $workoutId dropped: sample is $ageMs ms old" }
            return
        }
        val accepted = onHeartRate(bpm.roundToInt())
        _state.value = WatchLinkState.Connected
        logFirstHeartRate {
            "First Apple Watch heart rate for workout $workoutId received (${ageMs} ms old)" +
                if (accepted) "" else "; ignored because a heart rate strap is connected"
        }
        heartRateExpiry?.cancel()
        heartRateExpiry = scope.launch {
            delay(WATCH_HR_EXPIRY_MS)
            onHeartRateEnded()
        }
    }

    private fun logFirstHeartRate(message: () -> String) {
        if (loggedHeartRate) return
        loggedHeartRate = true
        log(WatchLogLevel.INFO, message())
    }

    private fun clearHeartRate() {
        heartRateExpiry?.cancel()
        heartRateExpiry = null
        onHeartRateEnded()
    }
}
