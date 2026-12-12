package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.currentTimeMillis
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** A Phoenix workout began or ended. Each workout has its own [workoutId]. */
internal sealed interface PhoenixWorkoutEvent {
    val workoutId: Long

    data class Started(override val workoutId: Long) : PhoenixWorkoutEvent

    data class Ended(override val workoutId: Long) : PhoenixWorkoutEvent

    /** The workout finished and records its heart-rate recovery; it ends by [endsAtMs] (wall clock) at the latest. */
    data class Recovering(override val workoutId: Long, val endsAtMs: Long) : PhoenixWorkoutEvent
}

internal data class WatchRepCue(val workoutId: Long, val atMs: Long)

/** Heart rate around a Phoenix workout: a baseline before its first set and a recovery after it. */
internal interface WorkoutHeartRate {
    fun startBaseline()

    fun endBaseline()

    /** Starts the post-workout recovery; [onEnded] runs once it ends for any reason. */
    fun startRecovery(onEnded: () -> Unit)

    fun stopRecovery()
}

/**
 * One Phoenix workout, from the moment the user starts it (Set Ready, the workout screen or Just Lift)
 * to completion or End Workout plus its heart-rate recovery, or to abandonment. Heart rate before the
 * first set is its baseline. The engine and screens report those moments explicitly; [events]
 * delivers them in order and never conflates them, unlike workout state. [heartRate] is called outside
 * the lock, so its own locks never nest inside this one.
 */
internal class PhoenixWorkoutLifecycle(private val clock: () -> Long = ::currentTimeMillis) {
    companion object {
        /** Ids stay below 2^24 so they survive any float conversion on the way to the watch (lapLength). */
        const val WORKOUT_ID_LIMIT = 1L shl 24
    }

    private val lock = reentrantLock()
    // The last event is replayed so a collector that subscribes late still sees the running workout.
    private val _events = MutableSharedFlow<PhoenixWorkoutEvent>(replay = 1, extraBufferCapacity = 64)
    val events: SharedFlow<PhoenixWorkoutEvent> = _events.asSharedFlow()

    // Rep taps are live only. Unlike the workout state, they must never replay on reconnect.
    private val _repCues = MutableSharedFlow<WatchRepCue>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val repCues = _repCues.asSharedFlow()

    fun cueRep(atMs: Long) {
        val id = lock.withLock { runningId } ?: return
        _repCues.tryEmit(WatchRepCue(id, atMs))
    }

    /** Set once by the engine when a heart-rate source exists. */
    var heartRate: WorkoutHeartRate? = null

    private var runningId: Long? = null
    private var runningJustLift = false
    private var setStarted = false
    private var recoveringId: Long? = null
    /** A workout screen opened during a recovery: the workout (Just Lift if true) starts when the recovery ends. */
    private var pendingEntry: Boolean? = null
    private var lastSequence = 0L

    /**
     * The user opened a workout screen. Starts a workout unless one is running. During a recovery it
     * starts when the recovery ends: returning to Just Lift after End must not cut it short. A set ends
     * a recovery at once ([setActive]).
     */
    fun begin(justLift: Boolean) {
        lock.withLock {
            if (runningId != null) return
            if (recoveringId != null) {
                pendingEntry = justLift
                return
            }
            startLocked(justLift)
        }
        heartRate?.startBaseline()
    }

    /** A set became active: starts a workout if none runs (ending any recovery). The first set ends the baseline. */
    fun setActive(justLift: Boolean) {
        var recoveryEnded = false
        var started = false
        var firstSet = false
        lock.withLock {
            if (runningId == null) {
                pendingEntry = null
                recoveryEnded = endRecoveryLocked()
                startLocked(justLift)
                started = true
            }
            if (justLift) runningJustLift = true
            if (!setStarted) {
                setStarted = true
                firstSet = true
            }
        }
        val heartRate = heartRate ?: return
        if (recoveryEnded) heartRate.stopRecovery()
        if (started) heartRate.startBaseline()
        if (firstSet) heartRate.endBaseline()
    }

    /**
     * Completion or End Workout. The heart-rate recovery runs and the workout ends when it does. A
     * workout with no set ends at once.
     */
    fun finish() {
        val recovery = heartRate
        val id = lock.withLock {
            val id = runningId ?: return
            runningId = null
            if (!setStarted || recovery == null) return emit(PhoenixWorkoutEvent.Ended(id))
            recoveringId = id
            emit(PhoenixWorkoutEvent.Recovering(id, clock() + RECOVERY_MS + WATCH_RECOVERY_GRACE_MS))
            id
        }
        recovery?.startRecovery { recoveryEnded(id) }
    }

    /** Abandoned: the running workout ends at once. A recovery in progress is left alone. */
    fun end(): Unit = lock.withLock {
        pendingEntry = null
        val id = runningId ?: return
        runningId = null
        emit(PhoenixWorkoutEvent.Ended(id))
    }

    /** Ends the recovery in progress, and its workout, now. */
    fun endRecovery() {
        val ended = lock.withLock {
            pendingEntry = null
            endRecoveryLocked()
        }
        if (ended) heartRate?.stopRecovery()
    }

    /** The user left Just Lift. Just Lift has no completion, so this finishes its workout. */
    fun endJustLift() {
        val finishing = lock.withLock {
            if (pendingEntry == true) pendingEntry = null
            runningJustLift && runningId != null
        }
        if (finishing) finish()
    }

    private fun startLocked(justLift: Boolean) {
        val id = nextId()
        runningId = id
        runningJustLift = justLift
        setStarted = false
        emit(PhoenixWorkoutEvent.Started(id))
    }

    private fun endRecoveryLocked(): Boolean {
        val id = recoveringId ?: return false
        recoveringId = null
        emit(PhoenixWorkoutEvent.Ended(id))
        return true
    }

    private fun recoveryEnded(id: Long) {
        lock.withLock {
            if (recoveringId != id) return
            recoveringId = null
            emit(PhoenixWorkoutEvent.Ended(id))
            val justLift = pendingEntry ?: return
            pendingEntry = null
            startLocked(justLift)
        }
        heartRate?.startBaseline()
    }

    /** From an increasing wall-clock-seconds sequence, mapped into 1 until [WORKOUT_ID_LIMIT]. */
    private fun nextId(): Long {
        lastSequence = maxOf(clock() / 1000, lastSequence + 1)
        return lastSequence % (WORKOUT_ID_LIMIT - 1) + 1
    }

    private fun emit(event: PhoenixWorkoutEvent) {
        _events.tryEmit(event)
    }
}
