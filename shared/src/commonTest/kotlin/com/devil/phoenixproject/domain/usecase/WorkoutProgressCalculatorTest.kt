package com.devil.phoenixproject.domain.usecase

import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.Superset
import com.devil.phoenixproject.domain.model.WarmupSet
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkoutProgressCalculatorTest {
    private fun ex(i: Int, sets: Int = 3, supersetId: String? = null) = RoutineExercise(
        id = "re$i",
        exercise = Exercise(id = "e$i", name = "Exercise $i", muscleGroup = "Chest"),
        orderIndex = i,
        setReps = List(sets) { 10 },
        weightPerCableKg = 20f,
        setRestSeconds = List(sets) { 60 + it },
        supersetId = supersetId,
    )

    private val sixExercises = Routine(id = "r", name = "Push", exercises = (0 until 6).map { ex(it) })

    private fun compute(
        routine: Routine = sixExercises,
        exercise: Int,
        set: Int,
        completed: Set<Int> = emptySet(),
        skipped: Set<Int> = emptySet(),
        warmup: Int = -1,
    ) = WorkoutProgressCalculator.compute(routine, exercise, set, completed, skipped, warmup)

    @Test
    fun midRoutineCountsTheSetInProgressAndEveryLaterSet() {
        // Exercise 4 of 6, on its second set: 2 + 3 + 3 = 8 sets left.
        val p = compute(exercise = 3, set = 1, completed = setOf(0, 1, 2))
        assertEquals(4, p.exerciseNumber)
        assertEquals(6, p.exerciseCount)
        assertEquals(8, p.setsLeft)
        assertEquals(listOf(3, 4, 5), p.upcoming.map { it.routineIndex })
        assertEquals(listOf(2, 3, 3), p.upcoming.map { it.setsLeft })
        assertEquals(true, p.upcoming.first().isCurrent)
    }

    @Test
    fun skippedExercisesLeaveTheCountAndTheList() {
        val p = compute(exercise = 3, set = 0, completed = setOf(0, 2), skipped = setOf(1, 5))
        assertEquals(3, p.exerciseNumber)
        assertEquals(4, p.exerciseCount)
        assertEquals(listOf(3, 4), p.upcoming.map { it.routineIndex })
        assertEquals(6, p.setsLeft)
    }

    @Test
    fun anExerciseJumpedPastStillCountsAsLeft() {
        // Navigator jumped from 1 to 3; exercise 2 was neither done nor skipped.
        val p = compute(exercise = 3, set = 0, completed = setOf(0, 1))
        assertEquals(listOf(3, 2, 4, 5), p.upcoming.map { it.routineIndex })
        assertEquals(12, p.setsLeft)
    }

    @Test
    fun lastSetOfLastExerciseShowsOneSetLeft() {
        val p = compute(exercise = 5, set = 2, completed = (0 until 5).toSet())
        assertEquals(1, p.setsLeft)
        assertEquals(1, p.upcoming.size)
    }

    private val superset = Routine(
        id = "r",
        name = "SS",
        exercises = listOf(
            ex(0, supersetId = "s").copy(orderInSuperset = 0, warmupSets = listOf(WarmupSet(5, 50))),
            ex(1, supersetId = "s").copy(orderInSuperset = 1, warmupSets = listOf(WarmupSet(5, 50))),
            ex(2),
        ),
        supersets = listOf(Superset(id = "s", routineId = "r", name = "A", orderIndex = 0)),
    )

    @Test
    fun supersetCountsTheRoundPerMember() {
        // A2 in progress: A has A2, A3 left; B has B2, B3 left (B1 done).
        val onA2 = compute(superset, exercise = 0, set = 1)
        assertEquals(listOf(2, 2, 3), onA2.upcoming.map { it.setsLeft })
        assertEquals("A", onA2.upcoming.first().supersetName)
        // B2 in progress after A2: A3, B2, B3 left.
        val onB2 = compute(superset, exercise = 1, set = 1)
        assertEquals(mapOf(0 to 1, 1 to 2, 2 to 3), onB2.upcoming.associate { it.routineIndex to it.setsLeft })
        assertEquals(6, onB2.setsLeft)
    }

    @Test
    fun midRoundSupersetCorrectsTheInRoundRest() {
        // On B (round 1): A already rested into B this round, which the whole-round estimate repeats.
        assertEquals(-10, compute(superset, exercise = 1, set = 1).estimateCorrectionSeconds)
        // At the start of a round nothing is repeated.
        assertEquals(0, compute(superset, exercise = 0, set = 1).estimateCorrectionSeconds)
    }

    @Test
    fun upNextRowsDescribeOnlyTheSetsLeft() {
        val pyramid = sixExercises.copy(
            exercises = sixExercises.exercises.mapIndexed { i, e -> if (i == 3) e.copy(setReps = listOf(10, 8, 6)) else e },
        )
        val p = compute(pyramid, exercise = 3, set = 2, completed = setOf(0, 1, 2))
        assertEquals(listOf(6), p.upcoming.first().remaining.setReps)
        assertEquals(listOf(10, 8, 6), p.upcoming.first().exercise.setReps)
    }

    @Test
    fun startedSupersetMembersKeepNoWarmups() {
        val onB2 = compute(superset, exercise = 1, set = 1)
        assertEquals(listOf(0, 0), onB2.remainingRoutine.exercises.filter { it.supersetId == "s" }.map { it.warmupSets.size })
        // Round 1 on A: B has not started, so its warm-up is still ahead.
        val onA1 = compute(superset, exercise = 0, set = 0)
        assertEquals(1, onA1.remainingRoutine.exercises.first { it.id == "re1" }.warmupSets.size)
    }

    @Test
    fun finishedSupersetLeavesNoEmptyContainer() {
        val p = compute(superset, exercise = 2, set = 0, completed = setOf(0, 1))
        assertEquals(emptyList(), p.remainingRoutine.supersets)
        assertEquals(1, p.remainingRoutine.getItems().size)
    }

    @Test
    fun remainingRoutineDropsFinishedSetsAndWarmups() {
        val withWarmups = sixExercises.copy(
            exercises = sixExercises.exercises.mapIndexed { i, e ->
                if (i == 3) e.copy(warmupSets = listOf(WarmupSet(5, 50), WarmupSet(3, 70))) else e
            },
        )
        val working = compute(withWarmups, exercise = 3, set = 1, completed = setOf(0, 1, 2))
        val current = working.remainingRoutine.exercises.first { it.id == "re3" }
        assertEquals(2, current.sets)
        assertEquals(listOf(61, 62), current.setRestSeconds)
        assertEquals(0, current.warmupSets.size)

        val inWarmup = compute(withWarmups, exercise = 3, set = 0, completed = setOf(0, 1, 2), warmup = 1)
        assertEquals(1, inWarmup.remainingRoutine.exercises.first { it.id == "re3" }.warmupSets.size)
        assertEquals(9, inWarmup.setsLeft)
    }
}
