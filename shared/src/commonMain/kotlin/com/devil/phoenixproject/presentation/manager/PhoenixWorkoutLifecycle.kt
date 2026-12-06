package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.currentTimeMillis
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** A Phoenix workout began or ended. Each workout has its own [workoutId]. */
internal sealed interface PhoenixWorkoutEvent {
    val workoutId: Long

    data class Started(override val workoutId: Long) : PhoenixWorkoutEvent

    data class Ended(override val workoutId: Long) : PhoenixWorkoutEvent
}

/**
 * One Phoenix workout, from the moment its first set is active (the trainer accepted the set, or a
 * bodyweight set began) to completion, End Workout, or abandonment. A start that fails never begins
 * one. The engine reports those moments explicitly; [events] delivers them in order and never
 * conflates them, unlike workout state.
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

    private var runningId: Long? = null
    private var runningJustLift = false
    private var lastSequence = 0L

    /** A set became active. Starts a workout unless one is running. */
    fun begin(justLift: Boolean): Unit = lock.withLock {
        if (runningId != null) return
        val id = nextId()
        runningId = id
        runningJustLift = justLift
        _events.tryEmit(PhoenixWorkoutEvent.Started(id))
    }

    /** From an increasing wall-clock-seconds sequence, mapped into 1 until [WORKOUT_ID_LIMIT]. */
    private fun nextId(): Long {
        lastSequence = maxOf(clock() / 1000, lastSequence + 1)
        return lastSequence % (WORKOUT_ID_LIMIT - 1) + 1
    }

    fun end(): Unit = lock.withLock {
        val id = runningId ?: return
        runningId = null
        _events.tryEmit(PhoenixWorkoutEvent.Ended(id))
    }

    /** The user left Just Lift. Just Lift has no completion, so this ends its workout. */
    fun endJustLift(): Unit = lock.withLock {
        if (runningJustLift) end()
    }
}
