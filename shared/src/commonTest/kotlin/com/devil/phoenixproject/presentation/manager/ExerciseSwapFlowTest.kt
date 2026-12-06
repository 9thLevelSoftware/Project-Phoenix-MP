package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.repository.ExerciseSubstitutionSnapshot
import com.devil.phoenixproject.domain.model.AlternateDirection
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.WarmupSet
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ExerciseAlternate
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.model.prescribedExercise
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.TestFixtures
import com.devil.phoenixproject.testutil.WorkoutStateFixtures.createTestRoutine
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Exercise alternates: swapping the upcoming exercise mid-routine runs its remaining sets as
 * the alternate, keeps every set setting, records the exercise actually performed, and never
 * writes the saved routine template.
 */
class ExerciseSwapFlowTest {
    private val prescribed = TestFixtures.deadlift
    private val alternate = TestFixtures.squat

    private suspend fun TestScope.loadEchoDeadliftRoutine(harness: DWSMTestHarness) {
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.setActiveSummaryCountdownSeconds(-1)
        val source = createTestRoutine(exerciseCount = 1, setsPerExercise = 3, weightKg = 40f, repsPerSet = 8)
        val routine = source.copy(
            exercises = source.exercises.map {
                it.copy(
                    exercise = prescribed,
                    programMode = ProgramMode.Echo,
                    echoLevel = EchoLevel.HARDEST,
                    setRestSeconds = List(it.setReps.size) { 60 },
                    alternates = listOf(ExerciseAlternate(alternate, AlternateDirection.HARDER)),
                )
            },
        )
        harness.fakeExerciseRepo.addExercise(prescribed)
        harness.fakeExerciseRepo.addExercise(alternate)
        harness.fakeWorkoutRepo.addRoutine(routine)
        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()
    }

    private suspend fun TestScope.completeCurrentSet(harness: DWSMTestHarness, reps: Int = 8) {
        harness.coordinator._repCount.value = RepCount(
            warmupReps = 0,
            workingReps = reps,
            totalReps = reps,
            isWarmupComplete = true,
        )
        val lease = harness.activeSessionEngine.currentExecutionLeaseForTest()
        harness.activeSessionEngine.handleSetCompletion(lease, SetEndReason.TARGET_REPS_REACHED)
        advanceTimeBy(1_000)
        runCurrent()
    }

    /** Skip the rest and start the next set, whether autoplay lands on Set Ready or starts it. */
    private suspend fun TestScope.skipRestAndStartNextSet(harness: DWSMTestHarness) {
        harness.dwsm.skipRest()
        advanceTimeBy(500)
        runCurrent()
        if (harness.coordinator.routineFlowState.value is RoutineFlowState.SetReady &&
            harness.coordinator.workoutState.value !is WorkoutState.Active
        ) {
            harness.dwsm.startSetFromReady()
        }
        advanceTimeBy(500)
        runCurrent()
    }

    @Test
    fun `swap during rest renames up next and the remaining sets record the alternate`() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            loadEchoDeadliftRoutine(harness)
            harness.dwsm.enterSetReady(0, 0)
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()
            completeCurrentSet(harness)

            val resting = assertIs<WorkoutState.Resting>(harness.coordinator.workoutState.value)
            assertEquals(0, resting.nextExerciseIndex)
            val paramsBefore = harness.coordinator.workoutParameters.value
            assertEquals(prescribed.id, paramsBefore.selectedExerciseId)

            assertTrue(harness.dwsm.swapExercise(0, alternate), "a swap during rest is accepted")

            val swapped = harness.coordinator.loadedRoutine.value!!.exercises[0]
            assertEquals(alternate.id, swapped.exercise.id)
            assertEquals(prescribed.id, swapped.prescribedExercise.id)
            // Every set setting is kept: mode, Echo level, reps, load, rest, alternates.
            assertEquals(ProgramMode.Echo, swapped.programMode)
            assertEquals(EchoLevel.HARDEST, swapped.echoLevel)
            assertEquals(listOf(8, 8, 8), swapped.setReps)
            assertEquals(40f, swapped.weightPerCableKg)
            assertEquals(1, swapped.alternates.size)

            val paramsAfter = harness.coordinator.workoutParameters.value
            assertEquals(alternate.id, paramsAfter.selectedExerciseId, "the upcoming set targets the alternate")
            assertEquals(paramsBefore.copy(selectedExerciseId = alternate.id), paramsAfter, "only the exercise changes")
            val renamed = assertIs<WorkoutState.Resting>(harness.coordinator.workoutState.value)
            assertTrue(renamed.nextExerciseName.contains(alternate.name), "Up next shows the alternate: ${renamed.nextExerciseName}")

            // The swap is persisted into the rest's runtime document, so a restart resumes it.
            advanceTimeBy(100)
            runCurrent()
            assertEquals(
                listOf(ExerciseSubstitutionSnapshot(swapped.id, alternate.id, alternate.name)),
                harness.activeSessionEngine.activeRuntimeDocumentForTest()?.exerciseSubstitutions,
            )

            // The rest timer keeps re-publishing the live name.
            advanceTimeBy(2_100)
            runCurrent()
            val ticked = assertIs<WorkoutState.Resting>(harness.coordinator.workoutState.value)
            assertTrue(ticked.nextExerciseName.contains(alternate.name), "rest ticks keep the alternate: ${ticked.nextExerciseName}")
            assertFalse(ticked.nextExerciseName.contains(prescribed.name))

            skipRestAndStartNextSet(harness)
            assertEquals(1, harness.coordinator.currentSetIndex.value)
            completeCurrentSet(harness)

            val routineSessionId = harness.coordinator.currentRoutineSessionId
            val rows = harness.fakeWorkoutRepo.allSessions()
                .filter { it.routineSessionId == routineSessionId }
                .sortedBy { it.timestamp }
            assertEquals(2, rows.size, "one row per completed set: $rows")
            assertEquals(prescribed.id, rows[0].exerciseId, "set 1 ran before the swap")
            assertEquals(prescribed.name, rows[0].exerciseName)
            assertEquals(alternate.id, rows[1].exerciseId, "set 2 records the exercise actually performed")
            assertEquals(alternate.name, rows[1].exerciseName)
            // The rest after the alternate's set records that it ran, for cold-recovery validation.
            assertEquals(
                listOf(ExerciseSubstitutionSnapshot(swapped.id, alternate.id, alternate.name)),
                harness.activeSessionEngine.activeRuntimeDocumentForTest()?.performedAlternates,
            )

            // The saved template is untouched.
            val stored = harness.fakeWorkoutRepo.getRoutineById(harness.coordinator.loadedRoutine.value!!.id)
            assertNotNull(stored)
            assertEquals(prescribed.id, stored.exercises[0].exercise.id)
            assertNull(stored.exercises[0].swappedFrom)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `swap back before the set starts restores the prescribed exercise`() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            loadEchoDeadliftRoutine(harness)
            assertTrue(harness.dwsm.swapExercise(0, alternate))
            assertEquals(alternate.id, harness.coordinator.loadedRoutine.value!!.exercises[0].exercise.id)

            assertTrue(harness.dwsm.swapExercise(0, null), "swap back is accepted")
            val restored = harness.coordinator.loadedRoutine.value!!.exercises[0]
            assertEquals(prescribed.id, restored.exercise.id)
            assertNull(restored.swappedFrom)

            // Swapping to the prescribed exercise itself is also a swap back.
            assertTrue(harness.dwsm.swapExercise(0, alternate))
            assertTrue(harness.dwsm.swapExercise(0, prescribed))
            assertNull(harness.coordinator.loadedRoutine.value!!.exercises[0].swappedFrom)

            // Overview start after a swap runs the alternate.
            assertTrue(harness.dwsm.swapExercise(0, alternate))
            harness.dwsm.enterSetReady(0, 0)
            assertEquals(alternate.id, harness.coordinator.workoutParameters.value.selectedExerciseId)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `swap is refused while a set runs`() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            loadEchoDeadliftRoutine(harness)
            harness.dwsm.enterSetReady(0, 0)
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()
            assertEquals(WorkoutState.Active, harness.coordinator.workoutState.value)
            val before = harness.coordinator.loadedRoutine.value

            assertFalse(harness.dwsm.swapExercise(0, alternate), "no swap mid-set")
            assertEquals(before, harness.coordinator.loadedRoutine.value)
            assertFalse(harness.dwsm.swapExercise(5, alternate), "unknown index refused")
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `an open swap picker holds rest autoplay at zero until it closes`() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            loadEchoDeadliftRoutine(harness)
            harness.dwsm.enterSetReady(0, 0)
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()
            completeCurrentSet(harness)
            assertIs<WorkoutState.Resting>(harness.coordinator.workoutState.value)

            harness.dwsm.setSwapPickerOpen(true)
            advanceTimeBy(70_000)
            runCurrent()
            assertIs<WorkoutState.Resting>(harness.coordinator.workoutState.value, "the picker holds the expired rest")
            assertEquals(0, harness.coordinator.currentSetIndex.value)

            // Swap while held, then close the picker: autoplay continues into the alternate.
            assertTrue(harness.dwsm.swapExercise(0, alternate))
            harness.dwsm.setSwapPickerOpen(false)
            advanceTimeBy(2_000)
            runCurrent()
            assertFalse(harness.coordinator.workoutState.value is WorkoutState.Resting, "released hold lets autoplay advance")
            assertEquals(1, harness.coordinator.currentSetIndex.value)
            assertEquals(alternate.id, harness.coordinator.workoutParameters.value.selectedExerciseId)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `single exercise workouts offer no swap`() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val source = createTestRoutine(exerciseCount = 1, setsPerExercise = 2)
            val single = source.copy(id = DefaultWorkoutSessionManager.TEMP_SINGLE_EXERCISE_PREFIX + "x")
            single.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.fakeExerciseRepo.addExercise(alternate)
            harness.dwsm.loadRoutine(single)
            advanceUntilIdle()
            assertFalse(harness.dwsm.canSwapExercise(0))
            assertFalse(harness.dwsm.swapExercise(0, alternate))
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `a swap to a different exercise type is refused`() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            loadEchoDeadliftRoutine(harness)
            val plank = Exercise(id = "plank-001", name = "Plank", muscleGroup = "Core", isBodyweightOverride = true)
            harness.fakeExerciseRepo.addExercise(plank)
            val before = harness.coordinator.loadedRoutine.value

            assertFalse(harness.dwsm.swapExercise(0, plank), "a cable set cannot become a bodyweight set")
            assertEquals(before, harness.coordinator.loadedRoutine.value)
            assertTrue(harness.dwsm.swapExercise(0, alternate), "cable to cable is fine")
        } finally {
            harness.cleanup()
        }
    }
}
