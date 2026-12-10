package com.devil.phoenixproject.domain.usecase

import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise

/** One routine exercise still to do, in routine order. */
data class UpcomingExercise(
    val routineIndex: Int,
    val exercise: RoutineExercise,
    /** Working sets still to do; for the current exercise this includes the set in progress. */
    val setsLeft: Int,
    val isCurrent: Boolean,
    val supersetName: String?,
    /** [exercise] trimmed to the sets (and warm-ups) still to do: what the Up next row describes. */
    val remaining: RoutineExercise = exercise,
)

data class WorkoutProgress(
    /** 1-based position of the current exercise among the exercises not skipped. */
    val exerciseNumber: Int,
    val exerciseCount: Int,
    /** Working sets still to do across the routine, including the set in progress. Warm-ups are not counted. */
    val setsLeft: Int,
    /** The current exercise first, then the rest of the routine in order. */
    val upcoming: List<UpcomingExercise>,
    /** The same work as a routine, for [RoutineTimeEstimator]. */
    val remainingRoutine: Routine,
    /**
     * Seconds to add to the estimate of [remainingRoutine]. The estimator assumes whole superset
     * rounds, so mid-round it also counts the in-round rest of members already done this round.
     */
    val estimateCorrectionSeconds: Int = 0,
)

/**
 * What is left of a loaded routine, for the active-set and rest screens.
 *
 * "Left" is every exercise not completed or skipped, wherever it sits in the routine (the
 * navigator can jump around), plus the unfinished sets of the current one. On the rest screen
 * pass the set that comes next as [currentSetIndex]. Pure: no repository or clock.
 */
object WorkoutProgressCalculator {
    fun compute(
        routine: Routine,
        currentExerciseIndex: Int,
        currentSetIndex: Int,
        completedExercises: Set<Int>,
        skippedExercises: Set<Int>,
        /** -1 once warm-ups are done or when the exercise has none. */
        currentWarmupSetIndex: Int = -1,
    ): WorkoutProgress {
        val exercises = routine.exercises
        val supersetNames = routine.supersets.associate { it.id to it.name }
        val current = exercises.getOrNull(currentExerciseIndex)
        val currentSupersetId = current?.supersetId

        val upcoming = exercises.mapIndexedNotNull { index, exercise ->
            val isCurrent = index == currentExerciseIndex
            if (!isCurrent && (index in skippedExercises || index in completedExercises)) return@mapIndexedNotNull null
            val doneSets = doneSets(exercise, isCurrent, current, currentSetIndex)
            val setsLeft = exercise.sets - doneSets
            if (setsLeft <= 0 && !isCurrent) return@mapIndexedNotNull null
            UpcomingExercise(
                routineIndex = index,
                exercise = exercise,
                setsLeft = setsLeft.coerceAtLeast(if (isCurrent) 1 else 0),
                isCurrent = isCurrent,
                supersetName = exercise.supersetId?.let { supersetNames[it] },
            )
        }.sortedBy { if (it.isCurrent) -1 else it.routineIndex }

        val counted = exercises.indices.filter { it !in skippedExercises }
        val exerciseNumber = (counted.indexOf(currentExerciseIndex) + 1).takeIf { it > 0 } ?: 1

        val remainingExercises = upcoming.sortedBy { it.routineIndex }.map { item ->
            trimToRemaining(
                item.exercise,
                setsLeft = item.setsLeft,
                keepWarmupsFrom = when {
                    item.isCurrent -> if (currentWarmupSetIndex >= 0) currentWarmupSetIndex else Int.MAX_VALUE
                    // A superset member that has started its sets has finished its warm-ups.
                    item.exercise.supersetId != null && item.exercise.supersetId == currentSupersetId &&
                        doneSets(item.exercise, false, current, currentSetIndex) > 0 -> Int.MAX_VALUE
                    else -> 0
                },
            )
        }
        val remainingById = remainingExercises.associateBy { it.id }
        val usedSupersets = remainingExercises.mapNotNull { it.supersetId }.toSet()
        val doneThisRound = if (current?.supersetId == null) {
            0
        } else {
            remainingExercises.count { it.supersetId == current.supersetId && it.orderInSuperset < current.orderInSuperset }
        }
        val restBetween = routine.supersets.firstOrNull { it.id == currentSupersetId }?.restBetweenSeconds ?: 0
        val remainingRoutine = routine.copy(
            exercises = remainingExercises,
            // An empty container would still count as an item (and a transition) in the estimate.
            supersets = routine.supersets.filter { it.id in usedSupersets },
        )

        return WorkoutProgress(
            exerciseNumber = exerciseNumber,
            exerciseCount = counted.size.coerceAtLeast(1),
            setsLeft = upcoming.sumOf { it.setsLeft },
            upcoming = upcoming.map { it.copy(remaining = remainingById[it.exercise.id] ?: it.exercise) },
            remainingRoutine = remainingRoutine,
            estimateCorrectionSeconds = -doneThisRound * restBetween,
        )
    }

    /**
     * Sets already done. A superset runs in rounds (A1, B1, A2, B2, ...): in round r the members
     * before the current one have done r + 1 sets, the current one and those after it r.
     */
    private fun doneSets(exercise: RoutineExercise, isCurrent: Boolean, current: RoutineExercise?, round: Int): Int {
        val done = when {
            isCurrent -> round
            current?.supersetId == null || exercise.supersetId != current.supersetId -> 0
            exercise.orderInSuperset < current.orderInSuperset -> round + 1
            else -> round
        }
        return done.coerceIn(0, exercise.sets)
    }

    /** Drops finished sets (and warm-ups) so the time estimator only counts what is left. */
    private fun trimToRemaining(exercise: RoutineExercise, setsLeft: Int, keepWarmupsFrom: Int): RoutineExercise {
        val done = (exercise.sets - setsLeft).coerceAtLeast(0)
        return exercise.copy(
            setReps = exercise.setReps.drop(done),
            setWeightsPerCableKg = exercise.setWeightsPerCableKg.drop(done),
            setRestSeconds = exercise.setRestSeconds.drop(done),
            setEchoLevels = exercise.setEchoLevels.drop(done),
            setWeightsPercentOfPR = exercise.setWeightsPercentOfPR.drop(done),
            warmupSets = exercise.warmupSets.drop(keepWarmupsFrom.coerceAtMost(exercise.warmupSets.size)),
        )
    }
}
