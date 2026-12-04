package com.devil.phoenixproject.data.integration

import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Watch heart-rate samples older than this on arrival are dropped. */
internal const val WATCH_HR_MAX_AGE_MS = 10_000L

/** The live watch BPM is cleared when no fresh sample arrives for this long. */
internal const val WATCH_HR_EXPIRY_MS = 15_000L

/** Mirrored sessions kept alive at once; a session leaves when it ends, fails or disconnects. */
private const val MAX_RETAINED_SESSIONS = 8

/**
 * One JSON message on the mirrored session. Every message names the Phoenix [workoutId] it belongs to.
 * Watch → phone: [started] once the watch is recording, then [heartRate] measured at [timeMs].
 * Phone → watch: [end].
 */
@Serializable
internal data class WatchWorkoutMessage(
    val workoutId: Long? = null,
    val started: Boolean? = null,
    val heartRate: Double? = null,
    val timeMs: Long? = null,
    val end: Boolean? = null,
)

/**
 * Pairs each Phoenix workout with the watch workout launched for it, by workout id.
 * Apple Health is not its concern: Phoenix and the watch each save their own workout.
 * Not thread-safe: callers confine it to one thread.
 */
internal class WatchWorkoutTracker<S : Any>(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val launch: (workoutId: Long) -> Unit,
    private val send: (S, WatchWorkoutMessage) -> Unit,
    private val onHeartRate: (Int) -> Unit,
    private val onHeartRateEnded: () -> Unit,
) {
    private var currentId: Long? = null
    private var currentStartMs = 0L
    private var mirror: S? = null
    /** Every mirrored session handed to the phone, held from handoff until it ends or disconnects. */
    private val retained = ArrayDeque<S>()
    /**
     * Recently ended workouts; each new handoff or reconnect is told to end them, because [send] cannot
     * report a failure and the watch may have missed the end. The watch ignores an end for another workout.
     */
    private val endedWorkouts = ArrayDeque<Long>()
    private var heartRateExpiry: Job? = null

    fun workoutStarted(workoutId: Long) {
        if (workoutId == currentId) return
        currentId?.let(::workoutEnded)
        currentId = workoutId
        currentStartMs = now()
        launch(workoutId)
    }

    fun workoutEnded(workoutId: Long) {
        if (workoutId != currentId) return
        currentId = null
        mirror?.let { send(it, endMessage(workoutId)) }
        // Queued even when sent: the send may fail, or there was no mirror (watch out of reach or not
        // reported yet). The next handoff or reconnect is told at once.
        endedWorkouts.addLast(workoutId)
        if (endedWorkouts.size > MAX_RETAINED_SESSIONS) endedWorkouts.removeFirst()
        mirror = null
        clearHeartRate()
    }

    /**
     * HealthKit handed over a mirrored session, new or reconnected. It is retained at once; its messages
     * say which workout it is. It is told at once to end every recently ended workout.
     */
    fun handedOff(session: S) {
        retain(session)
        endedWorkouts.forEach { send(session, endMessage(it)) }
    }

    /** A message from a mirrored watch session, new or reconnected. Its id decides where it belongs. */
    fun receive(session: S, message: WatchWorkoutMessage) {
        retain(session)
        val workoutId = message.workoutId ?: return
        if (workoutId != currentId) {
            // A workout Phoenix already ended (its end was lost, or it reconnected): end it again.
            if (mirror === session) dropMirror()
            send(session, endMessage(workoutId))
            return
        }
        mirror = session
        forwardHeartRate(message)
    }

    /** The session ended, failed or disconnected: release it, and stop using it as the mirror. */
    fun detach(session: S) {
        retained.removeAll { it === session }
        if (mirror === session) dropMirror()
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

    private fun forwardHeartRate(message: WatchWorkoutMessage) {
        val bpm = message.heartRate ?: return
        val sampledAt = message.timeMs ?: return
        if (sampledAt < currentStartMs || now() - sampledAt > WATCH_HR_MAX_AGE_MS) return
        onHeartRate(bpm.roundToInt())
        heartRateExpiry?.cancel()
        heartRateExpiry = scope.launch {
            delay(WATCH_HR_EXPIRY_MS)
            onHeartRateEnded()
        }
    }

    private fun clearHeartRate() {
        heartRateExpiry?.cancel()
        heartRateExpiry = null
        onHeartRateEnded()
    }
}
