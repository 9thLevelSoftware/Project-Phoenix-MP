package com.devil.phoenixproject.data.telemetry

import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.presentation.manager.PhoenixWorkoutEvent
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * One `phoenix.workout` span per Phoenix workout, from Set Ready to its end (after any recovery), and a
 * `phoenix.set` child for each stretch of [WorkoutState.Active]. Collect on one thread.
 */
internal class WorkoutTraces {
    private var workoutId: Long? = null
    private var workout: Span? = null
    private var set: Span? = null
    private var setNumber = 0
    private var active = false
    /** A set during the recovery starts the next workout; it belongs to that one, not this. */
    private var recovering = false

    suspend fun follow(events: Flow<PhoenixWorkoutEvent>, states: Flow<WorkoutState>) = coroutineScope {
        launch { events.collect(::onEvent) }
        launch { states.collect(::onState) }
    }

    fun onEvent(event: PhoenixWorkoutEvent) {
        when (event) {
            is PhoenixWorkoutEvent.Started -> {
                if (event.workoutId == workoutId) return
                endWorkout()
                workoutId = event.workoutId
                setNumber = 0
                recovering = false
                workout = Tracing.start(
                    "phoenix.workout",
                    attributes = mapOf("workout.id" to event.workoutId),
                    context = WorkoutTrace.context(event.workoutId),
                )
                // The engine turns Active before it reports the set that started this workout.
                if (active) startSet()
            }
            is PhoenixWorkoutEvent.Recovering -> if (event.workoutId == workoutId) {
                recovering = true
                workout?.event("recovery started", mapOf("ends_at_ms" to event.endsAtMs))
            }
            is PhoenixWorkoutEvent.Ended -> if (event.workoutId == workoutId) endWorkout()
        }
    }

    fun onState(state: WorkoutState) {
        active = state == WorkoutState.Active
        if (active) {
            if (set == null) startSet()
            return
        }
        val finished = set ?: return
        set = null
        if (state is WorkoutState.SetSummary) {
            finished.set("reps", state.repCount)
                .set("set.duration_ms", state.durationMs)
                .set("peak_load_kg_per_cable", state.peakLoadKgPerCable.toDouble())
        }
        finished.set("next_state", state::class.simpleName).end()
    }

    private fun startSet() {
        if (recovering) return
        val parent = workout ?: return
        set = Tracing.start("phoenix.set", parent.context, mapOf("set.number" to ++setNumber))
    }

    private fun endWorkout() {
        set?.end()
        set = null
        workout?.set("sets", setNumber)?.end()
        workout = null
        workoutId = null
        recovering = false
    }
}
