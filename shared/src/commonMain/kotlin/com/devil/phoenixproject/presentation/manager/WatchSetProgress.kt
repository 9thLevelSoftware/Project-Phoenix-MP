package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.model.currentTimeMillis
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The [WatchSetProgress.v] the watch understands. Fields are only ever added (an older watch ignores
 * them); bump it only for a change an older watch would misread, which makes that watch ignore the
 * whole snapshot.
 */
internal const val WATCH_SET_PROGRESS_VERSION = 1

/** A countdown deadline that moves less than this is the same countdown, so it is not sent again. */
internal const val WATCH_DEADLINE_TOLERANCE_MS = 1_500L

@Serializable
internal enum class WatchSetPhase {
    /** No set in focus: the watch shows heart rate only. */
    @SerialName("idle") IDLE,

    /** Waiting to start the set (Set Ready, Just Lift before a grab). */
    @SerialName("ready") READY,

    /** The set is running: live reps, or the countdown of a timed set. */
    @SerialName("lifting") LIFTING,

    /** The set finished and Phoenix shows its summary or asks for reps. */
    @SerialName("done") DONE,

    /** Resting; the snapshot describes the next set. */
    @SerialName("rest") REST,

    /** The workout or routine is complete. */
    @SerialName("complete") COMPLETE,
}

/**
 * What the Apple Watch shows about the set in focus: the current set, or the next one during a rest.
 * Null fields are unknown or do not apply, and are left out of the JSON.
 * A countdown (rest, or a timed set) runs to [endsAtMs] (wall clock), or is paused with [pausedRemainingS] left.
 */
@Serializable
internal data class WatchSetProgress(
    val v: Int,
    val phase: WatchSetPhase,
    val exercise: String? = null,
    val exerciseNumber: Int? = null,
    val exerciseCount: Int? = null,
    val setNumber: Int? = null,
    val setCount: Int? = null,
    /** The set is a warm-up set before the working sets: [setNumber] of [setCount] counts warm-up sets. */
    val warmupSet: Boolean? = null,
    val targetReps: Int? = null,
    val amrap: Boolean? = null,
    /** Length of a timed set, in seconds. */
    val durationS: Int? = null,
    /** Working reps done in the set. */
    val reps: Int? = null,
    /** While the machine's warm-up reps run: how many are done, of [warmupTarget]. */
    val warmupReps: Int? = null,
    val warmupTarget: Int? = null,
    /** The load as Phoenix shows it, in the user's unit: "45 lb/cable", "Echo Harder" or "Bodyweight". */
    val load: String? = null,
    val endsAtMs: Long? = null,
    val pausedRemainingS: Int? = null,
) {
    /** Equal for the watch: the same apart from a countdown deadline that moved within [WATCH_DEADLINE_TOLERANCE_MS]. */
    fun sameOnWatch(other: WatchSetProgress): Boolean {
        val a = endsAtMs
        val b = other.endsAtMs
        if ((a == null) != (b == null)) return false
        if (a != null && b != null && abs(a - b) > WATCH_DEADLINE_TOLERANCE_MS) return false
        return copy(endsAtMs = null) == other.copy(endsAtMs = null)
    }
}

/** The workout state [watchSetProgress] reads. */
internal data class WatchSetSources(
    val workoutState: WorkoutState,
    val routineFlowState: RoutineFlowState,
    val routine: Routine?,
    val exerciseIndex: Int,
    val setIndex: Int,
    /** -1 outside the warm-up sets. */
    val warmupSetIndex: Int,
    val repCount: RepCount,
    val parameters: WorkoutParameters,
    val isBodyweight: Boolean,
    val timedRemainingS: Int?,
    val timerPaused: Boolean,
    val restRemainingS: Int,
    val restPaused: Boolean,
    val justLiftRestS: Int?,
)

internal fun watchSetProgress(
    sources: WatchSetSources,
    nowMs: Long,
    formatWeight: (Float) -> String,
): WatchSetProgress = WatchSetProjection(sources, nowMs, formatWeight).project()

private class WatchSetProjection(
    private val s: WatchSetSources,
    private val nowMs: Long,
    private val formatWeight: (Float) -> String,
) {
    private val routine = s.routine
    private val params = s.parameters

    fun project(): WatchSetProgress = when (val state = s.workoutState) {
        is WorkoutState.Resting -> rest(state)
        is WorkoutState.Countdown, WorkoutState.Initializing, WorkoutState.Active, WorkoutState.Paused -> lifting()
        is WorkoutState.SetSummary -> current(WatchSetPhase.DONE).copy(reps = state.workingReps.takeIf { it > 0 } ?: state.repCount)
        is WorkoutState.BodyweightRepEntry -> current(WatchSetPhase.DONE).copy(exercise = state.exerciseName)
        WorkoutState.Completed, WorkoutState.RoutineComplete -> WatchSetProgress(v = WATCH_SET_PROGRESS_VERSION, phase = WatchSetPhase.COMPLETE)
        WorkoutState.Idle, is WorkoutState.Error -> idle()
    }

    private fun idle(): WatchSetProgress {
        s.justLiftRestS?.let { return countdown(WatchSetProgress(v = WATCH_SET_PROGRESS_VERSION, phase = WatchSetPhase.REST), it, paused = false) }
        return when (val flow = s.routineFlowState) {
            is RoutineFlowState.SetReady -> ready(flow)
            is RoutineFlowState.Complete -> WatchSetProgress(v = WATCH_SET_PROGRESS_VERSION, phase = WatchSetPhase.COMPLETE)
            else -> if (params.isJustLift) current(WatchSetPhase.READY) else WatchSetProgress(v = WATCH_SET_PROGRESS_VERSION, phase = WatchSetPhase.IDLE)
        }
    }

    private fun ready(flow: RoutineFlowState.SetReady): WatchSetProgress {
        val exercise = routine?.exercises?.getOrNull(flow.exerciseIndex)
            ?: return current(WatchSetPhase.READY)
        val warmup = currentWarmup(exercise, flow.exerciseIndex, flow.setIndex)
        val base = describe(WatchSetPhase.READY, exercise, flow.exerciseIndex, flow.setIndex, warmup)
        val weightKg = flow.adjustedWeight * (warmup?.let { exercise.warmupSets[it].percentOfWorking } ?: 100) / 100f
        val load = load(exercise, flow.setIndex, weightKg, flow.echoLevel)
        if (base.warmupSet == true || base.durationS != null) return base.copy(load = load)
        val amrap = exercise.isAmrapSet(flow.setIndex)
        return base.copy(targetReps = flow.adjustedReps.takeIf { !amrap }, amrap = true.takeIf { amrap }, load = load)
    }

    private fun lifting(): WatchSetProgress {
        val base = current(WatchSetPhase.LIFTING)
        val warmupTarget = params.warmupReps.takeIf { it > 0 && !s.repCount.isWarmupComplete && !s.isBodyweight }
        val withReps = base.copy(
            reps = s.repCount.workingReps,
            warmupReps = warmupTarget?.let { s.repCount.warmupReps },
            warmupTarget = warmupTarget,
        )
        val remaining = s.timedRemainingS ?: return withReps
        return countdown(withReps, remaining, s.timerPaused)
    }

    /** The set Phoenix is on now, with the live parameters for its target and load. */
    private fun current(phase: WatchSetPhase): WatchSetProgress {
        val exercise = routine?.exercises?.getOrNull(s.exerciseIndex)
        val base = exercise?.let { describe(phase, it, s.exerciseIndex, s.setIndex, currentWarmup(it, s.exerciseIndex, s.setIndex)) }
            ?: WatchSetProgress(v = WATCH_SET_PROGRESS_VERSION, phase = phase)
        if (base.warmupSet == true || base.durationS != null) return base.copy(load = liveLoad())
        return base.copy(
            targetReps = params.reps.takeIf { !params.isAMRAP && it > 0 },
            amrap = true.takeIf { params.isAMRAP },
            load = liveLoad(),
        )
    }

    private fun rest(state: WorkoutState.Resting): WatchSetProgress {
        val base = WatchSetProgress(v = WATCH_SET_PROGRESS_VERSION, phase = WatchSetPhase.REST)
        val nextIndex = state.nextExerciseIndex
        val next = routine?.exercises?.getOrNull(nextIndex ?: -1)
        val described = when {
            state.isLastExercise -> base
            next == null || nextIndex == null -> base.copy(exercise = state.nextExerciseName.ifBlank { null })
            else -> {
                val nextSet = state.currentSet
                // A new exercise starts with its warm-up sets; Phoenix moves between warm-up sets without a rest.
                val warmup = 0.takeIf {
                    nextIndex != s.exerciseIndex && nextSet == 0 && next.warmupSets.isNotEmpty() && !next.exercise.isBodyweight
                }
                val described = describe(WatchSetPhase.REST, next, nextIndex, nextSet, warmup)
                // Phoenix loads the next set's parameters into the rest screen, except for bodyweight sets.
                val liveIsNext = params.selectedExerciseId == next.exercise.id && !next.exercise.isBodyweight
                if (warmup != null) {
                    val workingKg = if (liveIsNext) params.weightPerCableKg else next.setWeightsPerCableKg.getOrNull(0) ?: next.weightPerCableKg
                    val echoLevel = params.echoLevel.takeIf { liveIsNext }
                    described.copy(load = load(next, 0, workingKg * next.warmupSets[warmup].percentOfWorking / 100f, echoLevel))
                } else if (liveIsNext) {
                    described.copy(
                        targetReps = params.reps.takeIf { next.duration == null && !params.isAMRAP && it > 0 },
                        amrap = true.takeIf { next.duration == null && params.isAMRAP },
                        load = liveLoad(next.exercise.isBodyweight),
                    )
                } else {
                    described.copy(
                        targetReps = next.setReps.getOrNull(nextSet).takeIf { next.duration == null && !next.isAmrapSet(nextSet) },
                        amrap = true.takeIf { next.duration == null && next.isAmrapSet(nextSet) },
                        load = load(next, nextSet, null, null),
                    )
                }
            }
        }
        return countdown(described, s.restRemainingS, s.restPaused)
    }

    /** The warm-up set Phoenix is on, if [setIndex] of the exercise at [exerciseIndex] is still warming up. */
    private fun currentWarmup(exercise: RoutineExercise, exerciseIndex: Int, setIndex: Int): Int? =
        s.warmupSetIndex.takeIf { exerciseIndex == s.exerciseIndex && setIndex == 0 && it in exercise.warmupSets.indices }

    /** [warmupIndex] names a warm-up set before the working sets. */
    private fun describe(
        phase: WatchSetPhase,
        exercise: RoutineExercise,
        exerciseIndex: Int,
        setIndex: Int,
        warmupIndex: Int?,
    ): WatchSetProgress {
        val warmup = warmupIndex?.let { exercise.warmupSets[it] }
        return WatchSetProgress(
            v = WATCH_SET_PROGRESS_VERSION,
            phase = phase,
            exercise = exercise.exercise.displayName,
            exerciseNumber = exerciseIndex + 1,
            exerciseCount = routine?.exercises?.size,
            setNumber = if (warmupIndex != null) warmupIndex + 1 else setIndex + 1,
            setCount = if (warmup != null) exercise.warmupSets.size else exercise.setReps.size,
            warmupSet = true.takeIf { warmup != null },
            targetReps = warmup?.reps,
            durationS = exercise.duration.takeIf { warmup == null },
        )
    }

    private fun countdown(progress: WatchSetProgress, remainingS: Int, paused: Boolean): WatchSetProgress = if (paused) {
        progress.copy(pausedRemainingS = remainingS.coerceAtLeast(0))
    } else {
        progress.copy(endsAtMs = nowMs + remainingS.coerceAtLeast(0) * 1_000L)
    }

    private fun liveLoad(bodyweight: Boolean = s.isBodyweight): String = loadLabel(
        bodyweight = bodyweight,
        mode = params.programMode,
        echoLevel = params.echoLevel,
        weightKg = params.weightPerCableKg,
    )

    private fun load(exercise: RoutineExercise, setIndex: Int, weightKg: Float?, echoLevel: EchoLevel?): String = loadLabel(
        bodyweight = exercise.exercise.isBodyweight,
        mode = exercise.programMode,
        echoLevel = echoLevel ?: exercise.getEchoLevelForSet(setIndex),
        weightKg = weightKg ?: exercise.setWeightsPerCableKg.getOrNull(setIndex) ?: exercise.weightPerCableKg,
    )

    private fun loadLabel(bodyweight: Boolean, mode: ProgramMode, echoLevel: EchoLevel, weightKg: Float): String = when {
        bodyweight -> "Bodyweight"
        mode == ProgramMode.Echo -> "Echo ${echoLevel.displayName}"
        else -> "${formatWeight(weightKg)}/cable"
    }
}

/** The watch's view of [coordinator], emitted whenever it changes for the watch. */
internal fun WorkoutCoordinator.watchSetProgress(
    formatWeight: (Float) -> String,
    now: () -> Long = ::currentTimeMillis,
): Flow<WatchSetProgress> = combine(
    listOf(
        _workoutState, _routineFlowState, _loadedRoutine, _currentExerciseIndex, _currentSetIndex,
        _currentWarmupSetIndex, _repCount, _workoutParameters, _isCurrentExerciseBodyweight,
        _timedExerciseRemainingSeconds, _isExerciseTimerPaused, _restSecondsRemaining, _isRestPaused,
        _justLiftRestCountdown,
    ),
) { values ->
    val sources = WatchSetSources(
        workoutState = values[0] as WorkoutState,
        routineFlowState = values[1] as RoutineFlowState,
        routine = values[2] as Routine?,
        exerciseIndex = values[3] as Int,
        setIndex = values[4] as Int,
        warmupSetIndex = values[5] as Int,
        repCount = values[6] as RepCount,
        parameters = values[7] as WorkoutParameters,
        isBodyweight = values[8] as Boolean,
        timedRemainingS = values[9] as Int?,
        timerPaused = values[10] as Boolean,
        restRemainingS = values[11] as Int,
        restPaused = values[12] as Boolean,
        justLiftRestS = values[13] as Int?,
    )
    watchSetProgress(sources, now(), formatWeight)
}.distinctUntilChanged { old, new -> old.sameOnWatch(new) }
