package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.ble.getFloatLE
import com.devil.phoenixproject.data.preferences.RoutineEffortMode
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.domain.model.AppliedRoutineModifier
import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.CycleProgress
import com.devil.phoenixproject.domain.model.DropSetConfiguration
import com.devil.phoenixproject.domain.model.DropSetFeatureGate
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.PRType
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.RepCountTiming
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.RoutineModifierType
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.Superset
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.domain.model.WarmupSet
import com.devil.phoenixproject.domain.model.WorkoutPhase
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.usecase.DropSetCandidateResolver
import com.devil.phoenixproject.domain.usecase.DropSetEligibilityPolicy
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.FakeWorkoutRepository
import com.devil.phoenixproject.testutil.TestFixtures
import com.devil.phoenixproject.testutil.WorkoutStateFixtures
import com.devil.phoenixproject.util.BleConstants
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Characterization tests for DefaultWorkoutSessionManager routine flow.
 *
 * These tests lock in EXISTING behavior. If behavior is surprising,
 * we document it with a "Characterization:" comment rather than changing it.
 *
 * Each test calls harness.cleanup() before exiting to cancel DWSM's long-running
 * init collectors and prevent UncompletedCoroutinesError.
 *
 * IMPORTANT: An advanceUntilIdle() call MUST be placed after DWSMTestHarness construction
 * and BEFORE calling loadRoutine()/enterRoutineOverview(). This lets DWSM's init block
 * coroutines (flow collectors, importExercises, etc.) settle first. Without this,
 * the init block and loadRoutine coroutines interleave and create an infinite
 * re-dispatch loop that causes advanceUntilIdle() to hang forever.
 */
class DWSMRoutineFlowTest {
    @Test
    fun exitingWhileModifiedOverviewIsPendingPreventsLatePublication() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            advanceUntilIdle()
            val routine = WorkoutStateFixtures.createTestRoutine()
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.dwsm.enterRoutineOverview(routine, AppliedRoutineModifier(RoutineModifierType.ACTIVE_RECOVERY, 50))
            harness.dwsm.exitRoutineFlow()
            runCurrent()
            assertIs<RoutineFlowState.NotInRoutine>(harness.coordinator.routineFlowState.value)
            assertNull(harness.coordinator.loadedRoutine.value)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun selectedOverviewLaunchRejectsStaleConnectionAndRequestsAgainOnlyAtSetStart() = runTest {
        var requests = 0
        val harness = DWSMTestHarness(this, onRoutineBoundary = { requests++ })
        try {
            advanceUntilIdle()
            val routine = WorkoutStateFixtures.createTestRoutine()
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.dwsm.enterRoutineOverview(routine)
            runCurrent()
            val original = assertIs<RoutineFlowState.Overview>(harness.coordinator.routineFlowState.value).routine
            assertFalse(harness.dwsm.launchOverviewExercise(original, 0, 25f, 10))
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            runCurrent()
            harness.dwsm.enterRoutineOverview(routine.copy(id = "replacement"))
            assertFalse(harness.dwsm.launchOverviewExercise(original, 0, 25f, 10))
            assertFalse(harness.dwsm.launchOverviewExercise(original, 0, 25f, 10, autoStart = true))
            assertEquals(0, requests)
            runCurrent()
            harness.dwsm.selectExerciseInOverview(1)
            val selected = assertIs<RoutineFlowState.Overview>(harness.coordinator.routineFlowState.value).routine
            assertFalse(harness.dwsm.launchOverviewExercise(original, 1, 25f, 10))
            assertEquals(0, requests)
            assertTrue(harness.dwsm.launchOverviewExercise(selected, 1, 25f, 10))
            assertFalse(harness.dwsm.launchOverviewExercise(selected, 1, 25f, 10))
            assertEquals(1, assertIs<RoutineFlowState.SetReady>(harness.coordinator.routineFlowState.value).exerciseIndex)
            harness.dwsm.updateSetReadyWeight(30f)
            assertEquals(1, requests)
            harness.dwsm.startSetFromReady()
            harness.dwsm.startSetFromReady() // Second tap before dispatch must not start a second set.
            runCurrent()
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            harness.dwsm.startSetFromReady()
            runCurrent()
            assertEquals(2, requests)
        } finally {
            harness.cleanup()
        }
    }


    // ===== A. loadRoutine =====

    @Test
    fun loadRoutine_setsFirstExerciseParams() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(
            weightKg = 30f,
            repsPerSet = 12,
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        val params = harness.dwsm.coordinator.workoutParameters.value
        assertEquals(
            30f,
            params.weightPerCableKg,
            "Weight should match first exercise's weightPerCableKg",
        )
        assertEquals(
            12,
            params.reps,
            "Reps should match first exercise's first set reps",
        )
        assertEquals(
            routine.exercises[0].exercise.id,
            params.selectedExerciseId,
            "Selected exercise ID should match first exercise",
        )
        harness.cleanup()
    }

    @Test
    fun loadRoutine_clearsStaleIdleRestEditFlagBeforeSeedingProgression() = runTest {
        val harness = DWSMTestHarness(this)
        val baseRoutine = WorkoutStateFixtures.createTestRoutine(
            weightKg = 30f,
            repsPerSet = 12,
        )
        val routine = baseRoutine.copy(
            exercises = baseRoutine.exercises.mapIndexed { index, exercise ->
                if (index == 0) exercise.copy(progressionKg = -0.75f) else exercise
            },
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.updateWorkoutParameters(
            harness.dwsm.coordinator.workoutParameters.value.copy(progressionRegressionKg = 2.5f),
        )
        assertTrue(
            harness.dwsm.coordinator._userAdjustedWeightDuringRest,
            "Idle parameter edits can set the rest-edit preservation flag before a routine is loaded.",
        )

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        assertFalse(
            harness.dwsm.coordinator._userAdjustedWeightDuringRest,
            "Loading a routine through internal parameter seeding must clear stale rest-edit flags.",
        )
        assertEquals(
            -0.75f,
            harness.dwsm.coordinator.workoutParameters.value.progressionRegressionKg,
            "Routine load must seed progression from the first routine exercise, not a stale pre-routine edit.",
        )
        harness.cleanup()
    }

    @Test
    fun loadRoutine_percentOfPRResolvesStaleSnapshotWeights() = runTest {
        val harness = DWSMTestHarness(this)
        val exercise = TestFixtures.benchPress
        val routine = Routine(
            id = "routine-pr-stale",
            name = "PR Stale Snapshot Routine",
            exercises = listOf(
                RoutineExercise(
                    id = "re-pr-stale",
                    exercise = exercise,
                    orderIndex = 0,
                    setReps = listOf(10, 10),
                    weightPerCableKg = 5f,
                    setWeightsPerCableKg = listOf(5f, 5f),
                    programMode = ProgramMode.OldSchool,
                    usePercentOfPR = true,
                    weightPercentOfPR = 80,
                    setWeightsPercentOfPR = listOf(80, 90),
                ),
            ),
        )
        harness.fakeExerciseRepo.addExercise(exercise)
        harness.fakePRRepo.addRecord(
            PersonalRecord(
                id = 1,
                exerciseId = exercise.id!!,
                exerciseName = exercise.name,
                weightPerCableKg = 50f,
                reps = 6,
                oneRepMax = 60f,
                timestamp = 1_000L,
                workoutMode = "Old School",
                prType = PRType.MAX_WEIGHT,
                volume = 300f,
            ),
        )
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        val params = harness.dwsm.coordinator.workoutParameters.value
        assertEquals(
            40f,
            params.weightPerCableKg,
            "First set should resolve from 80% of the current PR, not stale 5kg snapshot",
        )

        val loadedExercise = harness.dwsm.coordinator.loadedRoutine.value?.exercises?.single()
        assertNotNull(loadedExercise)
        assertEquals(listOf(40f, 45f), loadedExercise.setWeightsPerCableKg)
        harness.cleanup()
    }

    @Test
    fun loadRoutineFromCycleAsync_resolvesWeightsBeforeReturning() = runTest {
        val harness = DWSMTestHarness(this)
        val exercise = TestFixtures.benchPress
        val routine = Routine(
            id = "cycle-routine-pr-async",
            name = "Cycle PR Async Routine",
            exercises = listOf(
                RoutineExercise(
                    id = "re-cycle-pr-async",
                    exercise = exercise,
                    orderIndex = 0,
                    setReps = listOf(10),
                    weightPerCableKg = 5f,
                    setWeightsPerCableKg = listOf(5f),
                    programMode = ProgramMode.OldSchool,
                    usePercentOfPR = true,
                    weightPercentOfPR = 80,
                ),
            ),
        )
        harness.fakeExerciseRepo.addExercise(exercise)
        harness.fakeWorkoutRepo.addRoutine(routine)
        harness.fakePRRepo.addRecord(
            PersonalRecord(
                id = 1,
                exerciseId = exercise.id!!,
                exerciseName = exercise.name,
                weightPerCableKg = 50f,
                reps = 6,
                oneRepMax = 60f,
                timestamp = 1_000L,
                workoutMode = "Old School",
                prType = PRType.MAX_WEIGHT,
                volume = 300f,
            ),
        )
        advanceUntilIdle()

        val loaded = harness.dwsm.loadRoutineFromCycleAsync(routine.id, "cycle-1", 1)
        assertTrue(loaded, "Cycle routine should load successfully")
        assertEquals(
            40f,
            harness.dwsm.coordinator.workoutParameters.value.weightPerCableKg,
            "Async cycle load must finish PR resolution before returning",
        )
        assertEquals("cycle-1", harness.dwsm.coordinator.activeCycleId)
        assertEquals(1, harness.dwsm.coordinator.activeCycleDayNumber)
        harness.cleanup()
    }

    @Test
    fun loadRoutine_isAsync_stateNotImmediatelyAvailable() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        // Characterization: loadRoutine launches a coroutine to resolve weights,
        // so loadedRoutine is NOT set synchronously
        harness.dwsm.loadRoutine(routine)

        // Before advancing, loadedRoutine should still be null (async)
        val beforeAdvance = harness.dwsm.coordinator.loadedRoutine.value
        // Characterization: loadRoutine is async, loadedRoutine is null before coroutine runs
        assertEquals(
            null,
            beforeAdvance,
            "loadedRoutine should be null before coroutine completes",
        )

        advanceUntilIdle()

        // After advancing, it should be set
        assertNotNull(
            harness.dwsm.coordinator.loadedRoutine.value,
            "loadedRoutine should be set after advanceUntilIdle",
        )
        harness.cleanup()
    }

    @Test
    fun loadRoutine_percentOfPRUsesRoutineProfile() = runTest {
        val harness = DWSMTestHarness(this)
        val exercise = TestFixtures.benchPress
        val routine = Routine(
            id = "routine-pr-profile",
            name = "PR Profile Routine",
            profileId = "profile-b",
            exercises = listOf(
                RoutineExercise(
                    id = "re-pr-profile",
                    exercise = exercise,
                    orderIndex = 0,
                    setReps = listOf(10, 10),
                    weightPerCableKg = 5f,
                    setWeightsPerCableKg = listOf(5f, 5f),
                    programMode = ProgramMode.OldSchool,
                    usePercentOfPR = true,
                    weightPercentOfPR = 50,
                    setWeightsPercentOfPR = listOf(50, 50),
                ),
            ),
        )
        harness.fakeExerciseRepo.addExercise(exercise)
        harness.fakePRRepo.addRecord(
            PersonalRecord(
                id = 1,
                exerciseId = exercise.id!!,
                exerciseName = exercise.name,
                weightPerCableKg = 120f,
                reps = 1,
                oneRepMax = 120f,
                timestamp = 1_000L,
                workoutMode = "Old School",
                prType = PRType.MAX_WEIGHT,
                volume = 120f,
                phase = WorkoutPhase.CONCENTRIC,
                profileId = "default",
            ),
        )
        harness.fakePRRepo.addRecord(
            PersonalRecord(
                id = 2,
                exerciseId = exercise.id!!,
                exerciseName = exercise.name,
                weightPerCableKg = 80f,
                reps = 1,
                oneRepMax = 80f,
                timestamp = 2_000L,
                workoutMode = "Old School",
                prType = PRType.MAX_WEIGHT,
                volume = 80f,
                phase = WorkoutPhase.CONCENTRIC,
                profileId = "profile-b",
            ),
        )
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        val params = harness.dwsm.coordinator.workoutParameters.value
        assertEquals(
            40f,
            params.weightPerCableKg,
            "PR percentage resolution should use the routine profile, not the default profile",
        )
        harness.cleanup()
    }

    @Test
    fun loadRoutine_resetsWorkoutStateToIdle() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // Characterization: loadRoutineInternal explicitly resets workout state to Idle
        assertEquals(
            WorkoutState.Idle,
            harness.dwsm.coordinator.workoutState.value,
            "loadRoutine should reset workoutState to Idle",
        )
        harness.cleanup()
    }

    @Test
    fun loadRoutine_doesNotSetRoutineFlowState() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // Characterization: loadRoutine does NOT set routineFlowState.
        // Only enterRoutineOverview does that. loadRoutine only loads parameters.
        assertIs<RoutineFlowState.NotInRoutine>(
            harness.dwsm.coordinator.routineFlowState.value,
            "loadRoutine should NOT change routineFlowState (stays NotInRoutine)",
        )
        harness.cleanup()
    }

    // ===== B. enterSetReady =====

    @Test
    fun enterSetReady_updatesRoutineFlowState() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        harness.dwsm.enterSetReady(0, 0)

        assertIs<RoutineFlowState.SetReady>(
            harness.dwsm.coordinator.routineFlowState.value,
            "enterSetReady should set routineFlowState to SetReady",
        )
        harness.cleanup()
    }

    @Test
    fun enterSetReady_setsCorrectWeightAndReps() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(
            weightKg = 35f,
            repsPerSet = 8,
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        harness.dwsm.enterSetReady(0, 0)

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(state)
        assertEquals(
            35f,
            state.adjustedWeight,
            "SetReady weight should match exercise weight",
        )
        assertEquals(
            8,
            state.adjustedReps,
            "SetReady reps should match exercise set reps",
        )
        harness.cleanup()
    }

    @Test
    fun enterSetReady_legacyLastSetAmrapUsesExerciseFlag() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = Routine(
            id = "routine-legacy-amrap",
            name = "Legacy AMRAP",
            exercises = listOf(
                RoutineExercise(
                    id = "re-legacy-amrap",
                    exercise = TestFixtures.benchPress,
                    orderIndex = 0,
                    setReps = listOf(8, 8),
                    weightPerCableKg = 30f,
                    setWeightsPerCableKg = listOf(30f, 30f),
                    programMode = ProgramMode.OldSchool,
                    isAMRAP = true,
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        harness.dwsm.enterSetReady(0, 0)
        assertEquals(
            false,
            harness.dwsm.coordinator.workoutParameters.value.isAMRAP,
            "Legacy last-set AMRAP must stay finite on earlier sets.",
        )

        harness.dwsm.enterSetReady(0, 1)
        assertEquals(
            true,
            harness.dwsm.coordinator.workoutParameters.value.isAMRAP,
            "Legacy last-set AMRAP must apply when entering the last configured set.",
        )
        harness.cleanup()
    }

    @Test
    fun enterSetReady_secondSet_incrementsSetIndex() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(setsPerExercise = 3)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        harness.dwsm.enterSetReady(0, 1)

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(state)
        assertEquals(0, state.exerciseIndex, "exerciseIndex should be 0")
        assertEquals(1, state.setIndex, "setIndex should be 1")
        harness.cleanup()
    }

    @Test
    fun enterSetReady_updatesWorkoutParameters() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(
            weightKg = 40f,
            repsPerSet = 6,
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        harness.dwsm.enterSetReady(0, 0)

        val params = harness.dwsm.coordinator.workoutParameters.value
        assertEquals(
            40f,
            params.weightPerCableKg,
            "workoutParameters weight should match set weight",
        )
        assertEquals(
            6,
            params.reps,
            "workoutParameters reps should match set reps",
        )
        // Characterization: enterSetReady explicitly sets isJustLift=false (Issue #209)
        assertEquals(
            false,
            params.isJustLift,
            "enterSetReady should set isJustLift=false for routines",
        )
        harness.cleanup()
    }

    @Test
    fun enterSetReady_seedsAdjustedProgressionFromRoutineExercise() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = Routine(
            id = "routine-progress-set-ready",
            name = "Progress Set Ready",
            exercises = listOf(
                RoutineExercise(
                    id = "re-progress-set-ready",
                    exercise = TestFixtures.benchPress,
                    orderIndex = 0,
                    setReps = listOf(8),
                    weightPerCableKg = 32f,
                    setWeightsPerCableKg = listOf(32f),
                    programMode = ProgramMode.OldSchool,
                    progressionKg = 1.25f,
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()
        harness.dwsm.enterSetReady(0, 0)

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(state)
        assertEquals(1.25f, state.adjustedProgressionKg)
        assertEquals(1.25f, harness.dwsm.coordinator.workoutParameters.value.progressionRegressionKg)
        assertEquals(
            1.25f,
            routine.exercises.single().progressionKg,
            "Set Ready runtime progression must not mutate the saved routine default.",
        )
        harness.cleanup()
    }

    @Test
    fun enterSetReady_surfacesStoredProgressionUnchangedAndLeavesTheBoundToTheCommand() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = Routine(
            id = "routine-progress-set-ready-clamp",
            name = "Progress Set Ready Clamp",
            exercises = listOf(
                RoutineExercise(
                    id = "re-progress-set-ready-clamp",
                    exercise = TestFixtures.benchPress,
                    orderIndex = 0,
                    setReps = listOf(8),
                    weightPerCableKg = 32f,
                    setWeightsPerCableKg = listOf(32f),
                    programMode = ProgramMode.OldSchool,
                    progressionKg = 5f,
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()
        harness.dwsm.enterSetReady(0, 0)

        // KD-9: entering Set Ready no longer carries its own copy of the +/-3kg bound. The
        // stored value is surfaced as it is, and CommandLimits.resolve bounds the frame at
        // command-resolution time with a user-visible notice (StoredRoutineLimitsTest).
        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(state)
        assertEquals(5f, state.adjustedProgressionKg)
        assertEquals(5f, harness.dwsm.coordinator.workoutParameters.value.progressionRegressionKg)
        assertEquals(
            5f,
            routine.exercises.single().progressionKg,
            "Entering Set Ready must not mutate the saved routine default.",
        )
        harness.cleanup()
    }

    @Test
    fun enterSetReady_ignoresStaleIdleRestEditFlagWhenSeedingProgression() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = Routine(
            id = "routine-progress-stale-flag",
            name = "Progress Stale Flag",
            exercises = listOf(
                RoutineExercise(
                    id = "re-progress-stale-first",
                    exercise = TestFixtures.benchPress,
                    orderIndex = 0,
                    setReps = listOf(8),
                    weightPerCableKg = 32f,
                    setWeightsPerCableKg = listOf(32f),
                    programMode = ProgramMode.OldSchool,
                    progressionKg = 2.5f,
                ),
                RoutineExercise(
                    id = "re-progress-stale-second",
                    exercise = TestFixtures.bicepCurl,
                    orderIndex = 1,
                    setReps = listOf(10),
                    weightPerCableKg = 18f,
                    setWeightsPerCableKg = listOf(18f),
                    programMode = ProgramMode.OldSchool,
                    progressionKg = -1.25f,
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()
        harness.dwsm.updateWorkoutParameters(
            harness.dwsm.coordinator.workoutParameters.value.copy(progressionRegressionKg = 2.5f),
        )
        harness.dwsm.enterSetReady(1, 0)

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(state)
        assertEquals(-1.25f, state.adjustedProgressionKg)
        assertEquals(-1.25f, harness.dwsm.coordinator.workoutParameters.value.progressionRegressionKg)
        assertEquals(
            false,
            harness.dwsm.coordinator._userAdjustedWeightDuringRest,
            "Entering Set Ready from Idle must clear the stale rest-edit flag.",
        )
        harness.cleanup()
    }

    @Test
    fun enterSetReadyWithAdjustments_seedsAdjustedProgressionFromRoutineExercise() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = Routine(
            id = "routine-progress-adjusted",
            name = "Progress Adjusted",
            exercises = listOf(
                RoutineExercise(
                    id = "re-progress-adjusted",
                    exercise = TestFixtures.benchPress,
                    orderIndex = 0,
                    setReps = listOf(10),
                    weightPerCableKg = 30f,
                    setWeightsPerCableKg = listOf(30f),
                    programMode = ProgramMode.OldSchool,
                    progressionKg = -0.75f,
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()
        harness.dwsm.enterSetReadyWithAdjustments(0, 0, adjustedWeight = 34f, adjustedReps = 7)

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(state)
        assertEquals(34f, state.adjustedWeight)
        assertEquals(7, state.adjustedReps)
        assertEquals(-0.75f, state.adjustedProgressionKg)
        assertEquals(-0.75f, harness.dwsm.coordinator.workoutParameters.value.progressionRegressionKg)
        harness.cleanup()
    }

    @Test
    fun updateSetReadyProgressionKg_updatesStateAndWorkoutParameters() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 1)
        val routineWithProgression = routine.copy(
            exercises = listOf(routine.exercises.single().copy(progressionKg = 0.5f)),
        )
        routineWithProgression.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routineWithProgression)
        advanceUntilIdle()
        harness.dwsm.enterSetReady(0, 0)
        harness.dwsm.updateSetReadyProgressionKg(-2.5f)

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(state)
        assertEquals(-2.5f, state.adjustedProgressionKg)
        assertEquals(-2.5f, harness.dwsm.coordinator.workoutParameters.value.progressionRegressionKg)
        assertEquals(
            0.5f,
            routineWithProgression.exercises.single().progressionKg,
            "Updating Set Ready progression is an upcoming-set override only.",
        )

        harness.dwsm.updateSetReadyProgressionKg(9f)
        val clampedState = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(clampedState)
        assertEquals(3f, clampedState.adjustedProgressionKg)
        assertEquals(3f, harness.dwsm.coordinator.workoutParameters.value.progressionRegressionKg)
        harness.cleanup()
    }

    @Test
    fun startSetFromReady_usesAdjustedProgressionKg() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 1)
        val routineWithProgression = routine.copy(
            exercises = listOf(routine.exercises.single().copy(progressionKg = 0.25f)),
        )
        routineWithProgression.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routineWithProgression)
        advanceUntilIdle()
        harness.dwsm.enterSetReady(0, 0)
        harness.dwsm.updateSetReadyProgressionKg(1.5f)
        harness.dwsm.startSetFromReady()
        advanceUntilIdle()

        assertEquals(
            1.5f,
            harness.dwsm.coordinator.workoutParameters.value.progressionRegressionKg,
            "Starting from Set Ready must keep the adjusted per-rep progression in WorkoutParameters.",
        )
        assertEquals(
            0.25f,
            routineWithProgression.exercises.single().progressionKg,
            "Starting from Set Ready must not mutate the saved routine default.",
        )
        harness.cleanup()
    }

    @Test
    fun `Issue687 routine Set Ready start creates one guarded routine execution`() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 1)
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            advanceUntilIdle()
            harness.dwsm.loadRoutine(routine)
            advanceUntilIdle()
            harness.dwsm.enterSetReady(0, 0)
            advanceUntilIdle()

            harness.dwsm.startSetFromReady()
            runCurrent()

            val lease = harness.activeSessionEngine.currentExecutionLeaseForTest()
            assertTrue(lease.requiresMachine)
            assertFalse(lease.isBodyweight)
            assertFalse(lease.isJustLift)
            assertFalse(lease.isTimedCable)
            assertEquals(routine.exercises.single().setReps.single(), lease.workingRepTarget)
            assertEquals(routine.id, harness.coordinator.currentRoutineId)
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `Issue687 temporary single Set Ready start creates one guarded nonroutine execution`() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val tempRoutine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 1).copy(
                id = "${DefaultWorkoutSessionManager.TEMP_SINGLE_EXERCISE_PREFIX}issue-687",
            )
            tempRoutine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            advanceUntilIdle()
            harness.dwsm.loadRoutine(tempRoutine)
            advanceUntilIdle()
            harness.dwsm.enterSetReady(0, 0)
            advanceUntilIdle()

            harness.dwsm.startSetFromReady()
            runCurrent()

            val lease = harness.activeSessionEngine.currentExecutionLeaseForTest()
            assertTrue(lease.requiresMachine)
            assertFalse(lease.isBodyweight)
            assertFalse(lease.isJustLift)
            assertFalse(lease.isTimedCable)
            assertEquals(tempRoutine.exercises.single().setReps.single(), lease.workingRepTarget)
            assertEquals(null, harness.coordinator.currentRoutineId)
            assertEquals(null, harness.coordinator.currentRoutineSessionId)
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
        } finally {
            harness.cleanup()
        }
    }

    // ===== C. Navigation =====

    @Test
    fun advanceToNextExercise_movesToNextIndex() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 3)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // Exercise navigation enters Set Ready without starting a workout.
        harness.dwsm.advanceToNextExercise()
        advanceUntilIdle()

        val params = harness.dwsm.coordinator.workoutParameters.value
        assertEquals(
            routine.exercises[1].exercise.id,
            params.selectedExerciseId,
            "After advance, selected exercise should be the second exercise",
        )
        assertIs<RoutineFlowState.SetReady>(harness.dwsm.coordinator.routineFlowState.value)
        assertIs<WorkoutState.Idle>(harness.dwsm.coordinator.workoutState.value)
        harness.cleanup()
    }

    @Test
    fun jumpToExercise_navigatesToSpecificIndex() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 3)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        harness.dwsm.jumpToExercise(2)
        advanceUntilIdle()

        val params = harness.dwsm.coordinator.workoutParameters.value
        assertEquals(
            routine.exercises[2].exercise.id,
            params.selectedExerciseId,
            "After jumpToExercise(2), selected exercise should be the third exercise",
        )
        val ready = assertIs<RoutineFlowState.SetReady>(harness.dwsm.coordinator.routineFlowState.value)
        assertEquals(2, ready.exerciseIndex)
        assertEquals(0, ready.setIndex)
        assertIs<WorkoutState.Idle>(harness.dwsm.coordinator.workoutState.value)
        harness.cleanup()
    }

    @Test
    fun jumpToExercise_clearsWorkingRepsSoSecondJumpDoesNotMarkDestinationCompleted() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 3)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()
        harness.dwsm.coordinator._repCount.value = RepCount(workingReps = 8, totalReps = 8)

        harness.dwsm.jumpToExercise(1)
        advanceUntilIdle()

        assertEquals(0, harness.dwsm.coordinator.repCount.value.workingReps)
        assertTrue(0 in harness.dwsm.coordinator.completedExercises.value)

        harness.dwsm.jumpToExercise(2)
        advanceUntilIdle()

        assertEquals(0, harness.dwsm.coordinator.repCount.value.workingReps)
        assertFalse(
            1 in harness.dwsm.coordinator.completedExercises.value,
            "A second jump before START must not mark the unstarted destination as completed.",
        )
        assertTrue(1 in harness.dwsm.coordinator.skippedExercises.value)
        harness.cleanup()
    }

    @Test
    fun jumpToExercise_discardsRestEditedProgressionForDestination() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = Routine(
            id = "routine-jump-rest-progress",
            name = "Jump Rest Progress",
            exercises = listOf(
                RoutineExercise(
                    id = "re-jump-rest-first",
                    exercise = TestFixtures.benchPress,
                    orderIndex = 0,
                    setReps = listOf(8),
                    weightPerCableKg = 32f,
                    setWeightsPerCableKg = listOf(32f),
                    programMode = ProgramMode.OldSchool,
                    progressionKg = 2.5f,
                ),
                RoutineExercise(
                    id = "re-jump-rest-second",
                    exercise = TestFixtures.bicepCurl,
                    orderIndex = 1,
                    setReps = listOf(10),
                    weightPerCableKg = 18f,
                    setWeightsPerCableKg = listOf(18f),
                    programMode = ProgramMode.OldSchool,
                    progressionKg = -1.25f,
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()
        harness.dwsm.enterSetReady(0, 0)
        harness.dwsm.coordinator._workoutState.value = WorkoutState.Resting(
            restSecondsRemaining = 30,
            nextExerciseName = TestFixtures.bicepCurl.name,
            isLastExercise = false,
            currentSet = 1,
            totalSets = 1,
        )
        harness.dwsm.updateWorkoutParameters(
            harness.dwsm.coordinator.workoutParameters.value.copy(progressionRegressionKg = 2.5f),
        )
        assertTrue(harness.dwsm.coordinator._userAdjustedWeightDuringRest)

        harness.dwsm.jumpToExercise(1)
        advanceUntilIdle()

        val ready = assertIs<RoutineFlowState.SetReady>(harness.dwsm.coordinator.routineFlowState.value)
        assertEquals(-1.25f, ready.adjustedProgressionKg)
        assertEquals(
            -1.25f,
            harness.dwsm.coordinator.workoutParameters.value.progressionRegressionKg,
            "Jumping exercises must load the destination progression, not a rest edit from the previous exercise.",
        )
        assertEquals(false, harness.dwsm.coordinator._userAdjustedWeightDuringRest)
        harness.cleanup()
    }

    @Test
    fun jumpToExercise_reinitializesWarmupsWhenRestartingCurrentExercise() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = Routine(
            id = "routine-jump-warmup-restart",
            name = "Jump Warmup Restart",
            exercises = listOf(
                RoutineExercise(
                    id = "re-jump-warmup",
                    exercise = TestFixtures.benchPress,
                    orderIndex = 0,
                    setReps = listOf(8),
                    weightPerCableKg = 40f,
                    setWeightsPerCableKg = listOf(40f),
                    programMode = ProgramMode.OldSchool,
                    warmupSets = listOf(WarmupSet(reps = 5, percentOfWorking = 50)),
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()
        harness.dwsm.enterSetReady(0, 0)
        assertEquals(0, harness.dwsm.coordinator.currentWarmupSetIndex.value)

        harness.dwsm.coordinator._currentWarmupSetIndex.value = -1
        harness.dwsm.jumpToExercise(0)
        advanceUntilIdle()

        assertEquals(
            0,
            harness.dwsm.coordinator.currentWarmupSetIndex.value,
            "Restarting the current exercise from the navigator must reinitialize its warm-up sets.",
        )
        harness.cleanup()
    }

    @Test
    fun jumpToExercise_preservesLegacyAmrapOnSingleSetDestination() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = Routine(
            id = "routine-jump-legacy-amrap",
            name = "Jump Legacy AMRAP",
            exercises = listOf(
                RoutineExercise(
                    id = "re-jump-amrap-first",
                    exercise = TestFixtures.benchPress,
                    orderIndex = 0,
                    setReps = listOf(8),
                    weightPerCableKg = 30f,
                    setWeightsPerCableKg = listOf(30f),
                    programMode = ProgramMode.OldSchool,
                ),
                RoutineExercise(
                    id = "re-jump-amrap-second",
                    exercise = TestFixtures.bicepCurl,
                    orderIndex = 1,
                    setReps = listOf(10),
                    weightPerCableKg = 15f,
                    setWeightsPerCableKg = listOf(15f),
                    programMode = ProgramMode.OldSchool,
                    isAMRAP = true,
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()
        harness.dwsm.jumpToExercise(1)
        advanceUntilIdle()

        assertEquals(
            true,
            harness.dwsm.coordinator.workoutParameters.value.isAMRAP,
            "Jumping onto a single-set legacy AMRAP exercise must keep isAMRAP for START.",
        )
        harness.cleanup()
    }

    @Test
    fun `jump successor does not navigate or start until reset succeeds`() = runTest {
        val harness = DWSMTestHarness(this)
        val resetResult = CompletableDeferred<Result<Unit>>()
        try {
            val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 3)
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            advanceUntilIdle()
            harness.dwsm.loadRoutine(routine)
            advanceUntilIdle()
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()
            harness.coordinator._workoutState.value = WorkoutState.Idle
            val outgoingExecutionId = harness.activeSessionEngine.currentExecutionLeaseForTest().executionId
            harness.fakeBleRepo.stopWorkoutBlock = { resetResult.await() }

            harness.dwsm.jumpToExercise(2)
            runCurrent()

            assertEquals(1, harness.fakeBleRepo.stopWorkoutCallCount)
            assertEquals(0, harness.coordinator.currentExerciseIndex.value)
            assertEquals(
                outgoingExecutionId,
                harness.activeSessionEngine.currentExecutionLeaseForTest().executionId,
            )

            resetResult.complete(Result.success(Unit))
            runCurrent()

            assertEquals(2, harness.coordinator.currentExerciseIndex.value)
            assertEquals(
                outgoingExecutionId,
                harness.activeSessionEngine.currentExecutionLeaseForTest().executionId,
                "Jump must not mint a destination execution lease before START",
            )
            assertIs<RoutineFlowState.SetReady>(harness.coordinator.routineFlowState.value)
            assertIs<WorkoutState.Idle>(harness.coordinator.workoutState.value)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun jumpToExercise_blockedDuringActiveState() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 3)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // Start a workout to get to Active state
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.dwsm.startWorkout(skipCountdown = true)
        advanceUntilIdle()
        assertIs<WorkoutState.Active>(harness.dwsm.coordinator.workoutState.value)

        val exerciseBefore = harness.dwsm.coordinator.workoutParameters.value.selectedExerciseId

        // Characterization: jumpToExercise is blocked during Active state (Issue #125)
        harness.dwsm.jumpToExercise(2)
        advanceUntilIdle()

        val exerciseAfter = harness.dwsm.coordinator.workoutParameters.value.selectedExerciseId
        assertEquals(
            exerciseBefore,
            exerciseAfter,
            "jumpToExercise should be blocked during Active state - exercise should not change",
        )
        harness.cleanup()
    }

    @Test
    fun skipCurrentExercise_advancesToNext() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 3)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // Skipping navigates through jumpToExercise and lands on Set Ready.
        harness.dwsm.skipCurrentExercise()
        advanceUntilIdle()

        val params = harness.dwsm.coordinator.workoutParameters.value
        assertEquals(
            routine.exercises[1].exercise.id,
            params.selectedExerciseId,
            "After skip, selected exercise should be the second exercise",
        )
        assertIs<RoutineFlowState.SetReady>(harness.dwsm.coordinator.routineFlowState.value)
        assertIs<WorkoutState.Idle>(harness.dwsm.coordinator.workoutState.value)
        harness.cleanup()
    }

    @Test
    fun perSetCompletionWritesForCapturedOwnerWithoutOpeningEffortPrompt() = runTest {
        val commits = mutableListOf<Pair<String, String>>()
        val repo = object : WorkoutRepository by FakeWorkoutRepository() {
            override suspend fun markRoutineWorkoutComplete(profileId: String, routineSessionId: String, completedAtMs: Long) {
                commits += profileId to routineSessionId
            }
        }
        val harness = DWSMTestHarness(this, workoutRepositoryOverride = repo)
        val effort = RoutineEffortCompletion(backgroundScope, { _, _ -> true }, { _, _, _ -> true })
        try {
            advanceUntilIdle()
            val routine = WorkoutStateFixtures.createTestRoutine()
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.dwsm.loadRoutine(routine)
            advanceUntilIdle()
            harness.dwsm.coordinator.currentRoutineSessionId = "captured-run"
            harness.dwsm.activeSessionEngine.routineEffortRun.start("captured-owner", "captured-run", RoutineEffortMode.AFTER_EACH_SET)
            harness.dwsm.routineFlowManager.routineEffortCompletion = effort
            harness.dwsm.showRoutineComplete()
            runCurrent()
            assertEquals(listOf("captured-owner" to "captured-run"), commits)
            assertEquals(RoutineEffortStatus.HIDDEN, effort.state.value.status)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun visibleCompleteCanRetryFailedWriterWithOriginalIdentityAndTimestamp() = runTest {
        val attempts = mutableListOf<Triple<String, String, Long>>()
        val repo = object : WorkoutRepository by FakeWorkoutRepository() {
            override suspend fun markRoutineWorkoutComplete(profileId: String, routineSessionId: String, completedAtMs: Long) {
                attempts += Triple(profileId, routineSessionId, completedAtMs)
                if (attempts.size == 1) error("completion writer unavailable")
            }
        }
        val harness = DWSMTestHarness(this, workoutRepositoryOverride = repo)
        val checked = mutableListOf<Pair<String, String>>()
        val effort = RoutineEffortCompletion(backgroundScope, { owner, run -> checked.add(owner to run) }, { _, _, _ -> false })
        try {
            advanceUntilIdle()
            val routine = WorkoutStateFixtures.createTestRoutine()
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.dwsm.loadRoutine(routine)
            advanceUntilIdle()
            val coordinator = harness.dwsm.coordinator
            coordinator.currentRoutineSessionId = "captured-run"
            harness.dwsm.activeSessionEngine.routineEffortRun.start("captured-owner", "captured-run", RoutineEffortMode.AT_END)
            harness.dwsm.routineFlowManager.routineEffortCompletion = effort
            harness.dwsm.showRoutineComplete()
            runCurrent()
            assertIs<RoutineFlowState.Complete>(coordinator.routineFlowState.value)
            assertEquals(RoutineEffortStatus.UNAVAILABLE, effort.state.value.status)
            assertTrue(checked.isEmpty())
            effort.select(effort.state.value, 8)
            assertNull(effort.state.value.score)
            coordinator.currentRoutineSessionId = null // Retry must not resample cleaned-up run state.
            harness.dwsm.showRoutineComplete() // Duplicate navigation must not act as a retry.
            assertEquals(1, attempts.size)
            effort.retry(effort.state.value)
            runCurrent()
            assertEquals(2, attempts.size)
            assertEquals(attempts.first(), attempts.last())
            assertEquals("captured-owner" to "captured-run", attempts.last().let { it.first to it.second })
            assertEquals(listOf("captured-owner" to "captured-run"), checked)
            assertEquals(RoutineEffortStatus.READY, effort.state.value.status)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun showRoutineComplete_countsOnlyCompletedNonSkippedExercisesAndSets() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 3, setsPerExercise = 2)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        harness.dwsm.coordinator._completedRoutineSetKeys.value = setOf(
            0 to 0,
            0 to 1,
            2 to 0,
        )
        harness.dwsm.coordinator._completedExercises.value = setOf(0, 1, 2)
        harness.dwsm.coordinator._skippedExercises.value = setOf(1)

        harness.dwsm.showRoutineComplete()

        val complete = assertIs<RoutineFlowState.Complete>(harness.dwsm.coordinator.routineFlowState.value)
        assertEquals(3, complete.totalSets, "Skipped exercises should not contribute completed set count")
        assertEquals(2, complete.totalExercises, "Skipped exercises should not contribute completed exercise count")
        harness.cleanup()
    }

    @Test
    fun proceedFromSummary_warmupOnlySetDoesNotMarkExerciseCompleted() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 1)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        harness.dwsm.coordinator._workoutState.value = WorkoutState.SetSummary(
            metrics = emptyList(),
            peakLoadKgPerCable = 20f,
            avgLoadKgPerCable = 18f,
            repCount = 3,
            workingReps = 0,
            warmupReps = 3,
        )

        harness.dwsm.proceedFromSummary()
        advanceUntilIdle()

        assertEquals(
            emptySet(),
            harness.dwsm.coordinator.completedExercises.value,
            "Warmup-only summary should not mark the exercise complete",
        )
        val complete = assertIs<RoutineFlowState.Complete>(harness.dwsm.coordinator.routineFlowState.value)
        assertEquals(0, complete.totalExercises, "Warmup-only completion should not count as a completed exercise")
        harness.cleanup()
    }

    /**
     * Issue #689: Regression test for the autoplay exercise-boundary transition.
     *
     * ActiveSessionEngine.startNextSetOrExercise must replace the preceding exercise's
     * stopAtTop and repCountTiming values with the next RoutineExercise's values.
     */
    @Test
    fun startNextSet_propagatesPerExerciseStopAtTopAndRepCountTiming() = runTest {
        val harness = DWSMTestHarness(this)
        val exercise0 = TestFixtures.allExercises[0]
        val exercise1 = TestFixtures.allExercises[1]
        val routine = Routine(
            id = "test-689-autoplay-stopAtTop-repCountTiming",
            name = "Issue689 Autoplay Regression",
            exercises = listOf(
                RoutineExercise(
                    id = "re-0-stopAtTop-true",
                    exercise = exercise0,
                    orderIndex = 0,
                    setReps = listOf(10),
                    weightPerCableKg = 25f,
                    stopAtTop = true,
                    repCountTiming = RepCountTiming.TOP,
                ),
                RoutineExercise(
                    id = "re-1-stopAtTop-false",
                    exercise = exercise1,
                    orderIndex = 1,
                    setReps = listOf(12),
                    weightPerCableKg = 15f,
                    stopAtTop = false,
                    repCountTiming = RepCountTiming.BOTTOM,
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // Exercise 0 has the values that the report says leaked into later exercises.
        assertEquals(true, harness.dwsm.coordinator.workoutParameters.value.stopAtTop)
        assertEquals(RepCountTiming.TOP, harness.dwsm.coordinator.workoutParameters.value.repCountTiming)

        // Simulate a completed rest countdown advancing from exercise 0 to exercise 1.
        harness.setActiveSummaryCountdownSeconds(0)
        harness.dwsm.coordinator._currentExerciseIndex.value = 0
        harness.dwsm.coordinator._currentSetIndex.value = 0
        harness.dwsm.coordinator._workoutState.value = WorkoutState.Resting(
            restSecondsRemaining = 0,
            nextExerciseName = exercise1.displayName,
            isLastExercise = false,
            currentSet = 1,
            totalSets = 1,
        )

        harness.dwsm.skipRest()
        advanceUntilIdle()

        val params = harness.dwsm.coordinator.workoutParameters.value
        assertEquals(
            false,
            params.stopAtTop,
            "stopAtTop must not leak from exercise 0 to exercise 1 (Issue #689 regression)",
        )
        assertEquals(
            RepCountTiming.BOTTOM,
            params.repCountTiming,
            "repCountTiming must not leak from exercise 0 to exercise 1 (Issue #689 regression)",
        )
        assertEquals(
            exercise1.id,
            params.selectedExerciseId,
            "Selected exercise should advance to exercise 1",
        )
        harness.cleanup()
    }

    @Test
    fun goToPreviousExercise_navigatesBackward() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 3)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // Advance to exercise 1; jump navigation lands on Set Ready.
        harness.dwsm.advanceToNextExercise()
        advanceUntilIdle()
        assertEquals(
            routine.exercises[1].exercise.id,
            harness.dwsm.coordinator.workoutParameters.value.selectedExerciseId,
        )

        // Now go back while Set Ready is idle.
        harness.dwsm.goToPreviousExercise()
        advanceUntilIdle()

        val params = harness.dwsm.coordinator.workoutParameters.value
        assertEquals(
            routine.exercises[0].exercise.id,
            params.selectedExerciseId,
            "After goToPreviousExercise, should be back to the first exercise",
        )
        harness.cleanup()
    }

    // ===== D. Superset navigation =====

    @Test
    fun supersetRoutine_loadRoutine_setsFirstExerciseParams() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createSupersetRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        val params = harness.dwsm.coordinator.workoutParameters.value
        // First exercise in superset routine is Bench Press with 25f weight
        assertEquals(
            25f,
            params.weightPerCableKg,
            "Superset routine should load first exercise weight",
        )
        assertEquals(
            TestFixtures.benchPress.id,
            params.selectedExerciseId,
            "Superset routine should select first exercise (Bench Press)",
        )
        harness.cleanup()
    }

    @Test
    fun supersetRoutine_enterSetReady_secondExercise() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createSupersetRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // Enter set ready for second exercise (Bicep Curl in superset)
        harness.dwsm.enterSetReady(1, 0)

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(state)
        assertEquals(1, state.exerciseIndex)
        assertEquals(
            15f,
            state.adjustedWeight,
            "Second exercise weight should be 15f (Bicep Curl)",
        )
        assertEquals(
            12,
            state.adjustedReps,
            "Second exercise reps should be 12",
        )
        harness.cleanup()
    }

    @Test
    fun supersetRoutine_navigateThroughAll() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createSupersetRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // Navigate through all 3 exercises without starting a set.
        val exerciseIds = mutableListOf<String?>()
        exerciseIds.add(harness.dwsm.coordinator.workoutParameters.value.selectedExerciseId)

        harness.dwsm.advanceToNextExercise()
        advanceUntilIdle()
        exerciseIds.add(harness.dwsm.coordinator.workoutParameters.value.selectedExerciseId)

        harness.dwsm.advanceToNextExercise()
        advanceUntilIdle()
        exerciseIds.add(harness.dwsm.coordinator.workoutParameters.value.selectedExerciseId)

        assertEquals(3, exerciseIds.size, "Should have visited 3 exercises")
        assertEquals(TestFixtures.benchPress.id, exerciseIds[0])
        assertEquals(TestFixtures.bicepCurl.id, exerciseIds[1])
        assertEquals(TestFixtures.squat.id, exerciseIds[2])
        harness.cleanup()
    }

    // ===== E. Overview =====

    @Test
    fun enterRoutineOverview_setsOverviewState() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.enterRoutineOverview(routine)
        advanceUntilIdle()

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.Overview>(
            state,
            "enterRoutineOverview should set routineFlowState to Overview",
        )
        assertEquals(
            0,
            state.selectedExerciseIndex,
            "Overview should start with first exercise selected",
        )
        harness.cleanup()
    }

    @Test
    fun enterRoutineOverview_withActiveRecoveryUsesRoutineProfilePR() = runTest {
        val harness = DWSMTestHarness(this)
        val exercise = TestFixtures.benchPress
        val routine = Routine(
            id = "routine-modifier-profile",
            name = "Modifier Profile Routine",
            profileId = "profile-b",
            exercises = listOf(
                RoutineExercise(
                    id = "re-modifier-profile",
                    exercise = exercise,
                    orderIndex = 0,
                    setReps = listOf(10, 10),
                    weightPerCableKg = 20f,
                    setWeightsPerCableKg = listOf(20f, 20f),
                    programMode = ProgramMode.OldSchool,
                ),
            ),
        )
        harness.fakeExerciseRepo.addExercise(exercise)
        harness.fakePRRepo.addRecord(
            PersonalRecord(
                id = 1,
                exerciseId = exercise.id!!,
                exerciseName = exercise.name,
                weightPerCableKg = 120f,
                reps = 1,
                oneRepMax = 120f,
                timestamp = 1_000L,
                workoutMode = "Old School",
                prType = PRType.MAX_WEIGHT,
                volume = 120f,
                phase = WorkoutPhase.CONCENTRIC,
                profileId = "default",
            ),
        )
        harness.fakePRRepo.addRecord(
            PersonalRecord(
                id = 2,
                exerciseId = exercise.id!!,
                exerciseName = exercise.name,
                weightPerCableKg = 80f,
                reps = 1,
                oneRepMax = 80f,
                timestamp = 2_000L,
                workoutMode = "Old School",
                prType = PRType.MAX_WEIGHT,
                volume = 80f,
                phase = WorkoutPhase.CONCENTRIC,
                profileId = "profile-b",
            ),
        )
        advanceUntilIdle()

        harness.dwsm.enterRoutineOverview(
            routine,
            AppliedRoutineModifier(RoutineModifierType.ACTIVE_RECOVERY, 50),
        )
        advanceUntilIdle()

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.Overview>(state)
        assertEquals(
            40f,
            state.routine.exercises.single().weightPerCableKg,
            "Active Recovery should derive launch weights from the routine profile PR",
        )
        assertEquals(listOf(40f, 40f), state.routine.exercises.single().setWeightsPerCableKg)
        harness.cleanup()
    }

    @Test
    fun selectExerciseInOverview_updatesSelectedIndex() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 3)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.enterRoutineOverview(routine)
        advanceUntilIdle()

        harness.dwsm.selectExerciseInOverview(1)

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.Overview>(state)
        assertEquals(
            1,
            state.selectedExerciseIndex,
            "selectExerciseInOverview(1) should update selectedExerciseIndex to 1",
        )
        harness.cleanup()
    }

    @Test
    fun selectExerciseInOverview_outOfBounds_noChange() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 3)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.enterRoutineOverview(routine)
        advanceUntilIdle()

        // Characterization: out-of-bounds index is silently ignored
        harness.dwsm.selectExerciseInOverview(10)

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.Overview>(state)
        assertEquals(
            0,
            state.selectedExerciseIndex,
            "Out-of-bounds selectExerciseInOverview should be silently ignored",
        )
        harness.cleanup()
    }

    @Test
    fun enterRoutineOverview_thenEnterSetReady_transitions() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.enterRoutineOverview(routine)
        advanceUntilIdle()

        assertIs<RoutineFlowState.Overview>(harness.dwsm.coordinator.routineFlowState.value)

        harness.dwsm.enterSetReady(0, 0)

        assertIs<RoutineFlowState.SetReady>(
            harness.dwsm.coordinator.routineFlowState.value,
            "Should transition from Overview to SetReady",
        )
        harness.cleanup()
    }

    @Test
    fun returnToOverview_fromSetReady() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        harness.dwsm.enterSetReady(0, 0)
        assertIs<RoutineFlowState.SetReady>(harness.dwsm.coordinator.routineFlowState.value)

        harness.dwsm.returnToOverview()

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.Overview>(
            state,
            "returnToOverview should transition back to Overview",
        )
        assertEquals(
            0,
            state.selectedExerciseIndex,
            "returnToOverview should preserve current exercise index",
        )
        harness.cleanup()
    }

    @Test
    fun exitRoutineFlow_resetsToNotInRoutine() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.enterRoutineOverview(routine)
        advanceUntilIdle()

        harness.dwsm.exitRoutineFlow()

        assertIs<RoutineFlowState.NotInRoutine>(
            harness.dwsm.coordinator.routineFlowState.value,
            "exitRoutineFlow should reset routineFlowState to NotInRoutine",
        )
        assertEquals(
            null,
            harness.dwsm.coordinator.loadedRoutine.value,
            "exitRoutineFlow should clear loadedRoutine",
        )
        assertEquals(
            WorkoutState.Idle,
            harness.dwsm.coordinator.workoutState.value,
            "exitRoutineFlow should reset workoutState to Idle",
        )
        harness.cleanup()
    }

    // ===== F. Non-contiguous superset regression (Issue #334) =====

    @Test
    fun nonContiguousSuperset_getNextStep_navigatesToStandaloneAfterSuperset() = runTest {
        val harness = DWSMTestHarness(this)
        // Non-contiguous: superset A at 0, standalone at 1, superset B at 2
        val routine = WorkoutStateFixtures.createNonContiguousSupersetRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // After loading, normalizeExerciseOrder heals the routine so superset
        // members are adjacent. The loaded routine should have exercises
        // reordered: [BenchPress(ss), BicepCurl(ss), Squat(standalone)].
        val loaded = harness.dwsm.coordinator.loadedRoutine.value
        assertNotNull(loaded, "Routine should be loaded")

        // After completing the last set of the last superset exercise (BicepCurl),
        // getNextStep should return the standalone exercise (Squat), not null.
        // The superset has 3 sets each. Simulate completing all sets by asking
        // for the next step after the last set of the last superset member.
        val lastSupersetExIndex = loaded.exercises.indexOfFirst {
            it.supersetId != null && it.orderInSuperset == 1
        }
        assertTrue(lastSupersetExIndex >= 0, "Should find the second superset member")

        // Ask what comes after the last set (index 2) of the last superset member
        val nextStep = harness.routineFlowManager.getNextStep(
            loaded,
            lastSupersetExIndex,
            currentSetIndex = 2, // last set (0-indexed, 3 sets = indices 0,1,2)
        )

        assertNotNull(
            nextStep,
            "getNextStep should return standalone exercise after superset completion, not null",
        )
        val nextExercise = loaded.exercises[nextStep.first]
        assertEquals(
            TestFixtures.squat.id,
            nextExercise.exercise.id,
            "Next exercise after superset should be the standalone Squat",
        )
        assertEquals(
            0,
            nextStep.second,
            "Next step should start at set index 0",
        )
        harness.cleanup()
    }

    @Test
    fun nonContiguousSuperset_normalizeExerciseOrder_healsOnLoad() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createNonContiguousSupersetRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        // Before loading, exercises are non-contiguous:
        // [BenchPress(ss,order=0), Squat(standalone), BicepCurl(ss,order=1)]
        assertEquals(
            TestFixtures.benchPress.id,
            routine.exercises[0].exercise.id,
            "Pre-load: index 0 should be BenchPress (superset A)",
        )
        assertEquals(
            TestFixtures.squat.id,
            routine.exercises[1].exercise.id,
            "Pre-load: index 1 should be Squat (standalone, splitting the superset)",
        )
        assertEquals(
            TestFixtures.bicepCurl.id,
            routine.exercises[2].exercise.id,
            "Pre-load: index 2 should be BicepCurl (superset B)",
        )

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // After loading, normalizeExerciseOrder should heal the routine so
        // superset members are adjacent: [BenchPress(ss), BicepCurl(ss), Squat]
        val loaded = harness.dwsm.coordinator.loadedRoutine.value
        assertNotNull(loaded, "Routine should be loaded")
        assertEquals(3, loaded.exercises.size, "Should still have 3 exercises")

        assertEquals(
            TestFixtures.benchPress.id,
            loaded.exercises[0].exercise.id,
            "Post-heal: index 0 should be BenchPress (superset member A)",
        )
        assertEquals(
            TestFixtures.bicepCurl.id,
            loaded.exercises[1].exercise.id,
            "Post-heal: index 1 should be BicepCurl (superset member B, now adjacent)",
        )
        assertEquals(
            TestFixtures.squat.id,
            loaded.exercises[2].exercise.id,
            "Post-heal: index 2 should be Squat (standalone, moved after superset)",
        )

        // Verify orderIndex values were updated correctly
        assertEquals(0, loaded.exercises[0].orderIndex, "BenchPress orderIndex should be 0")
        assertEquals(1, loaded.exercises[1].orderIndex, "BicepCurl orderIndex should be 1")
        assertEquals(2, loaded.exercises[2].orderIndex, "Squat orderIndex should be 2")

        harness.cleanup()
    }

    // ===== G. Same-exercise continuation (Issue #572) =====

    /**
     * Build a routine that mirrors the user's "Legs" report from issue #572:
     *  - Lunge (2x8 OldSchool)
     *  - Lunge (1x8 TUT)             <- same exercise, different mode
     *  - Squat   (2x8 OldSchool)
     *  - Squat   (1x8 TUT)           <- same exercise, different mode
     *  - Calf Raise (1x30 OldSchool) <- different exercise
     */
    private fun createLegsStyleRoutine(): Routine {
        val lunge = TestFixtures.squat.copy(name = "Lunge", id = "lunge-572")
        val lungeTut = TestFixtures.squat.copy(name = "Lunge", id = "lunge-572")
        val squat = TestFixtures.squat.copy(name = "Squat", id = "squat-572")
        val squatTut = TestFixtures.squat.copy(name = "Squat", id = "squat-572")
        val calfRaise = TestFixtures.squat.copy(name = "Calf Raise", id = "calf-572")
        return Routine(
            id = "test-legs-routine-572",
            name = "Legs (Issue #572)",
            exercises = listOf(
                RoutineExercise(
                    id = "re-lunge-1",
                    exercise = lunge,
                    orderIndex = 0,
                    setReps = listOf(8, 8),
                    setWeightsPerCableKg = listOf(40f, 40f),
                    weightPerCableKg = 40f,
                    programMode = ProgramMode.OldSchool,
                ),
                RoutineExercise(
                    id = "re-lunge-2-tut",
                    exercise = lungeTut,
                    orderIndex = 1,
                    setReps = listOf(8),
                    setWeightsPerCableKg = listOf(40f),
                    weightPerCableKg = 40f,
                    programMode = ProgramMode.TUT,
                ),
                RoutineExercise(
                    id = "re-squat-1",
                    exercise = squat,
                    orderIndex = 2,
                    setReps = listOf(8, 8),
                    setWeightsPerCableKg = listOf(60f, 60f),
                    weightPerCableKg = 60f,
                    programMode = ProgramMode.OldSchool,
                ),
                RoutineExercise(
                    id = "re-squat-2-tut",
                    exercise = squatTut,
                    orderIndex = 3,
                    setReps = listOf(8),
                    setWeightsPerCableKg = listOf(60f),
                    weightPerCableKg = 60f,
                    programMode = ProgramMode.TUT,
                ),
                RoutineExercise(
                    id = "re-calf",
                    exercise = calfRaise,
                    orderIndex = 4,
                    setReps = listOf(30),
                    setWeightsPerCableKg = listOf(20f),
                    weightPerCableKg = 20f,
                    programMode = ProgramMode.OldSchool,
                ),
            ),
        )
    }

    /**
     * Issue #572 acceptance criterion #1: getNextStep returns (currentExIndex, currentSetIndex + 1)
     * while the current entry's setReps still have unrun sets, even if the next entry is the
     * same exercise. The 0->1 advance inside entry #0 (Lunge 2x8) must stay in entry #0.
     */
    @Test
    fun sameExercise_getNextStep_advancesWithinEntryWhenUnrunSetsRemain() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = createLegsStyleRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        val nextStep = harness.routineFlowManager.getNextStep(routine, currentExIndex = 0, currentSetIndex = 0)
        assertNotNull(nextStep, "Should have a next step from set 0 of entry #0")
        assertEquals(
            0,
            nextStep.first,
            "Should stay in entry #0 (Lunge 2x8) for set 1, not jump to entry #1 (Lunge TUT)",
        )
        assertEquals(
            1,
            nextStep.second,
            "Should advance to set 1 of entry #0",
        )
        harness.cleanup()
    }

    /**
     * Issue #572 acceptance criterion #2: with the user's exact Legs-style routine, walking
     * getNextStep from set 0 of #0 (Lunge 2x8 OldSchool) produces the sequence
     * (0, 1) -> (1, 0) -> (2, 0) [next non-skipped different exercise: Squat].
     * The 0->1 transition stays inside #0; the 0 of #0 -> 0 of #1 is the same-exercise
     * boundary (Lunge OldSchool -> Lunge TUT); the 0 of #1 -> 0 of #2 is a true exercise
     * change (Lunge -> Squat).
     */
    @Test
    fun sameExercise_getNextStep_legsRoutineFullSequence() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = createLegsStyleRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        // Start: (0, 0)
        // After set 0 of #0 -> (0, 1) (still inside Lunge 2x8)
        val s1 = harness.routineFlowManager.getNextStep(routine, 0, 0)
        assertNotNull(s1)
        assertEquals(0 to 1, s1, "After set 0 of Lunge 2x8 -> set 1 of Lunge 2x8")

        // After set 1 of #0 -> (1, 0) (Lunge 2x8 -> Lunge 1x8 TUT, same-exercise boundary)
        val s2 = harness.routineFlowManager.getNextStep(routine, 0, 1)
        assertNotNull(s2)
        assertEquals(1 to 0, s2, "After set 1 of Lunge 2x8 -> set 0 of Lunge 1x8 TUT")

        // After set 0 of #1 -> (2, 0) (Lunge TUT -> Squat, true exercise change)
        val s3 = harness.routineFlowManager.getNextStep(routine, 1, 0)
        assertNotNull(s3)
        assertEquals(2 to 0, s3, "After set 0 of Lunge TUT -> set 0 of Squat (different exercise)")

        // After set 0 of #2 -> (2, 1) (inside Squat 2x8)
        val s4 = harness.routineFlowManager.getNextStep(routine, 2, 0)
        assertNotNull(s4)
        assertEquals(2 to 1, s4, "After set 0 of Squat 2x8 -> set 1 of Squat 2x8")

        // After set 1 of #2 -> (3, 0) (Squat OldSchool -> Squat TUT, same-exercise boundary)
        val s5 = harness.routineFlowManager.getNextStep(routine, 2, 1)
        assertNotNull(s5)
        assertEquals(3 to 0, s5, "After set 1 of Squat 2x8 -> set 0 of Squat 1x8 TUT")

        // After set 0 of #3 -> (4, 0) (Squat TUT -> Calf Raise, true exercise change)
        val s6 = harness.routineFlowManager.getNextStep(routine, 3, 0)
        assertNotNull(s6)
        assertEquals(4 to 0, s6, "After set 0 of Squat TUT -> set 0 of Calf Raise")

        // After set 0 of #4 -> null (end of routine)
        val s7 = harness.routineFlowManager.getNextStep(routine, 4, 0)
        assertEquals(null, s7, "After last set of last entry -> null")
        harness.cleanup()
    }

    /**
     * Issue #572 acceptance criterion #5: a routine with NO adjacent same-exercise entries
     * (existing fixture) must produce identical getNextStep outputs to the pre-fix code.
     * The 0->1 advance inside an entry stays in the entry, and the cross-entry advance
     * jumps to the next entry's set 0 just like before the fix.
     */
    @Test
    fun sameExercise_getNextStep_noAdjacentSameExercises_behavesAsBefore() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(
            exerciseCount = 3,
            setsPerExercise = 3,
            weightKg = 25f,
            repsPerSet = 10,
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        // Internal-to-entry: (0, 0) -> (0, 1)
        val internal = harness.routineFlowManager.getNextStep(routine, 0, 0)
        assertNotNull(internal)
        assertEquals(0 to 1, internal)

        // Cross-entry: (0, 2) [last set of entry 0] -> (1, 0)
        val cross = harness.routineFlowManager.getNextStep(routine, 0, 2)
        assertNotNull(cross)
        assertEquals(1 to 0, cross)

        // Cross-entry from a middle entry: (1, 2) -> (2, 0)
        val middle = harness.routineFlowManager.getNextStep(routine, 1, 2)
        assertNotNull(middle)
        assertEquals(2 to 0, middle)

        harness.cleanup()
    }

    /**
     * Issue #572 acceptance criterion #5b: when two adjacent entries share the same name
     * but have different non-null ids (a malformed-but-possible state, e.g. an old routine
     * edited with two exercise-library entries of the same display name), the same-exercise
     * detection must NOT fire and the routine should advance to the next entry normally.
     */
    @Test
    fun sameExercise_getNextStep_differentIdsSameName_doesNotMerge() = runTest {
        val harness = DWSMTestHarness(this)
        val lungeA = TestFixtures.squat.copy(name = "Lunge", id = "lunge-A")
        val lungeB = TestFixtures.squat.copy(name = "Lunge", id = "lunge-B")
        val routine = Routine(
            id = "test-572-different-ids",
            name = "Lunge A then Lunge B (different ids)",
            exercises = listOf(
                RoutineExercise(
                    id = "re-lunge-A",
                    exercise = lungeA,
                    orderIndex = 0,
                    setReps = listOf(8),
                    setWeightsPerCableKg = listOf(40f),
                    weightPerCableKg = 40f,
                    programMode = ProgramMode.OldSchool,
                ),
                RoutineExercise(
                    id = "re-lunge-B",
                    exercise = lungeB,
                    orderIndex = 1,
                    setReps = listOf(8),
                    setWeightsPerCableKg = listOf(40f),
                    weightPerCableKg = 40f,
                    programMode = ProgramMode.TUT,
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        // Same name but different ids -> NOT same exercise.
        // After set 0 of entry #0, advance to set 0 of entry #1 as before the fix.
        val next = harness.routineFlowManager.getNextStep(routine, 0, 0)
        assertNotNull(next)
        assertEquals(1 to 0, next, "Different ids with same name must not be treated as same exercise")

        // And isSameExercise() agrees.
        assertEquals(
            false,
            harness.routineFlowManager.isSameExercise(routine.exercises[0], routine.exercises[1]),
            "isSameExercise must be false when both ids are present and differ",
        )
        harness.cleanup()
    }

    /**
     * Issue #572 acceptance criterion #5c: same-name entries with one or both ids null
     * (legacy / unlinked exercise data) must still be detected as same-exercise.
     */
    @Test
    fun sameExercise_isSameExercise_handlesNullIdsGracefully() = runTest {
        val harness = DWSMTestHarness(this)
        // Two same-name entries where the second has id=null (legacy link)
        val namedA = TestFixtures.squat.copy(name = "Lunge", id = "lunge-572")
        val namedB = TestFixtures.squat.copy(name = "Lunge", id = null)
        val routine = Routine(
            id = "test-572-null-ids",
            name = "Lunge (with id) -> Lunge (id=null)",
            exercises = listOf(
                RoutineExercise(
                    id = "re-A",
                    exercise = namedA,
                    orderIndex = 0,
                    setReps = listOf(8),
                    setWeightsPerCableKg = listOf(40f),
                    weightPerCableKg = 40f,
                    programMode = ProgramMode.OldSchool,
                ),
                RoutineExercise(
                    id = "re-B",
                    exercise = namedB,
                    orderIndex = 1,
                    setReps = listOf(8),
                    setWeightsPerCableKg = listOf(40f),
                    weightPerCableKg = 40f,
                    programMode = ProgramMode.TUT,
                ),
            ),
        )
        assertEquals(
            true,
            harness.routineFlowManager.isSameExercise(routine.exercises[0], routine.exercises[1]),
            "isSameExercise must be true when names match and at least one id is null",
        )

        // Both ids null: still same-exercise (names match)
        val bothNull = TestFixtures.squat.copy(name = "Lunge", id = null)
        val routineBothNull = Routine(
            id = "test-572-both-null",
            name = "Lunge (id=null) -> Lunge (id=null)",
            exercises = listOf(
                RoutineExercise(
                    id = "re-A-null",
                    exercise = bothNull,
                    orderIndex = 0,
                    setReps = listOf(8),
                    setWeightsPerCableKg = listOf(40f),
                    weightPerCableKg = 40f,
                    programMode = ProgramMode.OldSchool,
                ),
                RoutineExercise(
                    id = "re-B-null",
                    exercise = bothNull,
                    orderIndex = 1,
                    setReps = listOf(8),
                    setWeightsPerCableKg = listOf(40f),
                    weightPerCableKg = 40f,
                    programMode = ProgramMode.TUT,
                ),
            ),
        )
        assertEquals(
            true,
            harness.routineFlowManager.isSameExercise(routineBothNull.exercises[0], routineBothNull.exercises[1]),
            "isSameExercise must be true when names match and both ids are null",
        )
        harness.cleanup()
    }

    /**
     * Issue #572 acceptance criterion #6: superset behaviour is unchanged. A superset
     * containing two same-exercise entries must continue to interleave per the existing
     * superset branch (no regression to issue-334 / DWSMRoutineFlowTest).
     */
    @Test
    fun sameExercise_supersetBranchUnchangedForSameExerciseEntries() = runTest {
        val harness = DWSMTestHarness(this)
        // Build a superset of two same-name entries with different ids (so they are NOT
        // same-exercise per isSameExercise). The superset branch should interleave them.
        val lungeA = TestFixtures.squat.copy(name = "Lunge", id = "lunge-A")
        val lungeB = TestFixtures.squat.copy(name = "Lunge", id = "lunge-B")
        val supersetId = "ss-572"
        val routine = Routine(
            id = "test-572-superset",
            name = "Lunge superset (different ids)",
            exercises = listOf(
                RoutineExercise(
                    id = "re-A",
                    exercise = lungeA,
                    orderIndex = 0,
                    setReps = listOf(8, 8, 8),
                    setWeightsPerCableKg = listOf(40f, 40f, 40f),
                    weightPerCableKg = 40f,
                    programMode = ProgramMode.OldSchool,
                    supersetId = supersetId,
                    orderInSuperset = 0,
                ),
                RoutineExercise(
                    id = "re-B",
                    exercise = lungeB,
                    orderIndex = 1,
                    setReps = listOf(8, 8, 8),
                    setWeightsPerCableKg = listOf(50f, 50f, 50f),
                    weightPerCableKg = 50f,
                    programMode = ProgramMode.OldSchool,
                    supersetId = supersetId,
                    orderInSuperset = 1,
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()

        // Superset interleaves A1 -> B1 -> A2 -> B2. From (0, 0) we expect (1, 0).
        val s1 = harness.routineFlowManager.getNextStep(routine, 0, 0)
        assertNotNull(s1)
        assertEquals(1 to 0, s1, "Superset set 0 -> next member set 0")
        val s2 = harness.routineFlowManager.getNextStep(routine, 1, 0)
        assertNotNull(s2)
        assertEquals(0 to 1, s2, "Superset set 0 of B -> set 1 of A")
        harness.cleanup()
    }

    @Test
    fun sameExercise_startNextSet_doesNotBypassAfterSkippedInterveningExercise() = runTest {
        val harness = DWSMTestHarness(this)
        val lunge = TestFixtures.squat.copy(name = "Lunge", id = "lunge-572-skipped")
        val squat = TestFixtures.squat.copy(name = "Squat", id = "squat-572-skipped")
        val routine = Routine(
            id = "test-572-skipped-between-same-exercise",
            name = "Lunge, skipped Squat, Lunge",
            exercises = listOf(
                RoutineExercise(
                    id = "re-lunge-oldschool",
                    exercise = lunge,
                    orderIndex = 0,
                    setReps = listOf(8),
                    setWeightsPerCableKg = listOf(40f),
                    weightPerCableKg = 40f,
                    programMode = ProgramMode.OldSchool,
                ),
                RoutineExercise(
                    id = "re-skipped-squat",
                    exercise = squat,
                    orderIndex = 1,
                    setReps = listOf(8),
                    setWeightsPerCableKg = listOf(60f),
                    weightPerCableKg = 60f,
                    programMode = ProgramMode.OldSchool,
                ),
                RoutineExercise(
                    id = "re-lunge-tut",
                    exercise = lunge,
                    orderIndex = 2,
                    setReps = listOf(8),
                    setWeightsPerCableKg = listOf(40f),
                    weightPerCableKg = 40f,
                    programMode = ProgramMode.TUT,
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.setActiveSummaryCountdownSeconds(10)
        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        harness.dwsm.coordinator._skippedExercises.value = setOf(1)
        harness.dwsm.coordinator._currentExerciseIndex.value = 0
        harness.dwsm.coordinator._currentSetIndex.value = 0
        harness.dwsm.coordinator.skipCountdownRequested = false
        harness.dwsm.coordinator._workoutState.value = WorkoutState.Resting(
            restSecondsRemaining = 0,
            nextExerciseName = "Lunge",
            isLastExercise = false,
            currentSet = 1,
            totalSets = 1,
        )

        harness.dwsm.skipRest()

        assertEquals(2, harness.dwsm.coordinator.currentExerciseIndex.value)
        assertEquals(
            true,
            harness.dwsm.coordinator.skipCountdownRequested,
            "A skipped intervening exercise means this is not an adjacent same-exercise continuation",
        )

        harness.cleanup()
    }

    @Test
    fun sameExercise_startNextSet_doesNotBypassSupersetMemberTransition() = runTest {
        val harness = DWSMTestHarness(this)
        val lunge = TestFixtures.squat.copy(name = "Lunge", id = "lunge-572-superset")
        val supersetId = "ss-572-same-exercise"
        val routine = Routine(
            id = "test-572-same-exercise-superset",
            name = "Same Exercise Superset",
            exercises = listOf(
                RoutineExercise(
                    id = "re-lunge-a",
                    exercise = lunge,
                    orderIndex = 0,
                    setReps = listOf(8, 8),
                    setWeightsPerCableKg = listOf(40f, 40f),
                    weightPerCableKg = 40f,
                    programMode = ProgramMode.OldSchool,
                    supersetId = supersetId,
                    orderInSuperset = 0,
                ),
                RoutineExercise(
                    id = "re-lunge-b",
                    exercise = lunge,
                    orderIndex = 1,
                    setReps = listOf(8, 8),
                    setWeightsPerCableKg = listOf(45f, 45f),
                    weightPerCableKg = 45f,
                    programMode = ProgramMode.TUT,
                    supersetId = supersetId,
                    orderInSuperset = 1,
                ),
            ),
            supersets = listOf(
                Superset(
                    id = supersetId,
                    routineId = "test-572-same-exercise-superset",
                    name = "Lunge Pair",
                    orderIndex = 0,
                ),
            ),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.setActiveSummaryCountdownSeconds(10)
        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        harness.dwsm.coordinator._currentExerciseIndex.value = 0
        harness.dwsm.coordinator._currentSetIndex.value = 0
        harness.dwsm.coordinator.skipCountdownRequested = false
        harness.dwsm.coordinator._workoutState.value = WorkoutState.Resting(
            restSecondsRemaining = 0,
            nextExerciseName = "Lunge",
            isLastExercise = false,
            currentSet = 1,
            totalSets = 2,
        )

        harness.dwsm.skipRest()

        assertEquals(1, harness.dwsm.coordinator.currentExerciseIndex.value)
        assertEquals(0, harness.dwsm.coordinator.currentSetIndex.value)
        assertEquals(
            true,
            harness.dwsm.coordinator.skipCountdownRequested,
            "Superset member transitions must keep the normal autoplay exercise-change path",
        )

        harness.cleanup()
    }

    /**
     * Issue #572 regression: same-exercise continuation must leave workoutState Idle
     * (not Resting) so navigation to SetReady can occur. Otherwise autoplay rest
     * completion strands the user on the rest screen and Skip Rest double-advances,
     * skipping the deferred TUT finisher set.
     */
    @Test
    fun sameExercise_startNextSet_transitionsToIdleSetReadyWithoutDoubleAdvance() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = createLegsStyleRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        harness.setActiveSummaryCountdownSeconds(0)
        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // Finished last set of Lunge OldSchool (entry #0); rest timer at 0 with autoplay off.
        harness.dwsm.coordinator._currentExerciseIndex.value = 0
        harness.dwsm.coordinator._currentSetIndex.value = 1
        harness.dwsm.coordinator._workoutState.value = WorkoutState.Resting(
            restSecondsRemaining = 0,
            nextExerciseName = "Lunge",
            isLastExercise = false,
            currentSet = 2,
            totalSets = 2,
        )

        harness.dwsm.skipRest()
        advanceUntilIdle()

        assertIs<WorkoutState.Idle>(
            harness.dwsm.coordinator.workoutState.value,
            "Same-exercise continuation must set Idle so SetReady navigation can fire",
        )
        assertIs<RoutineFlowState.SetReady>(harness.dwsm.coordinator.routineFlowState.value)
        assertEquals(1, harness.dwsm.coordinator.currentExerciseIndex.value, "Should advance to TUT entry")
        assertEquals(0, harness.dwsm.coordinator.currentSetIndex.value)
        assertEquals(ProgramMode.TUT, harness.dwsm.coordinator.workoutParameters.value.programMode)

        // A second advance attempt must not skip the TUT set (would jump to Squat at index 2).
        harness.dwsm.skipRest()
        advanceUntilIdle()
        assertEquals(
            1,
            harness.dwsm.coordinator.currentExerciseIndex.value,
            "Must not double-advance past the deferred same-exercise set",
        )

        harness.cleanup()
    }

    /**
     * Issue #572: isSameExercise is false for genuinely different adjacent exercises.
     */
    @Test
    fun sameExercise_isSameExercise_falseForDifferentExercises() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine()
        val a = routine.exercises[0]
        val b = routine.exercises[1]
        assertEquals(
            false,
            harness.routineFlowManager.isSameExercise(a, b),
            "Adjacent different exercises (e.g. Bench Press -> Bicep Curl) must not be same-exercise",
        )
        harness.cleanup()
    }

    // ===== H. Issue #1018: session-only Add Exercise from the terminal set summary =====

    /**
     * T1: append-at-end standalone on a linear routine. getNextStep from the old last set
     * returns the appended exercise's flat index with set 0.
     */
    @Test
    fun sessionAppend_linearRoutine_getNextStepFromOldLastSetReturnsAppendedExercise() = runTest {
        val harness = DWSMTestHarness(this, finalRestAddExerciseEnabled = true)
        try {
            val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 2, setsPerExercise = 2)
            harness.enterFinalRest(routine, exerciseIndex = 1, setIndex = 1)

            assertTrue(harness.acceptFinalExercise(extraExercise(harness)), "append must be accepted")
            val updated = harness.coordinator.loadedRoutine.value
            assertNotNull(updated)
            val appendedIndex = updated.exercises.lastIndex
            assertEquals(2, appendedIndex, "the extra must be appended at the end")

            val nextStep = harness.routineFlowManager.getNextStep(updated, 1, 1)
            assertEquals(
                appendedIndex to 0,
                nextStep,
                "getNextStep from the old last set must return the appended exercise at set 0",
            )
        } finally {
            harness.cleanup()
        }
    }

    /**
     * T2: a routine whose last getItems() entry is a superset. The appended exercise is a new
     * standalone AFTER the superset (never inside it), and getNextStep from the last superset
     * set returns it.
     */
    @Test
    fun sessionAppend_supersetTail_getNextStepReturnsStandaloneAfterSuperset() = runTest {
        val harness = DWSMTestHarness(this, finalRestAddExerciseEnabled = true)
        try {
            val routine = supersetTailRoutine()
            harness.enterFinalRest(routine, exerciseIndex = 2, setIndex = 2)

            assertTrue(harness.acceptFinalExercise(extraExercise(harness)), "append must be accepted")
            val updated = harness.coordinator.loadedRoutine.value
            assertNotNull(updated)

            // Display order: the superset is still the last superset item; the extra follows it.
            val items = updated.getItems()
            assertTrue(
                items.last() is com.devil.phoenixproject.domain.model.RoutineItem.Single,
                "the appended exercise must be the last display item, after the superset",
            )

            val nextStep = harness.routineFlowManager.getNextStep(updated, 2, 2)
            assertNotNull(nextStep, "getNextStep from the last superset set must not be null")
            val appendedIndex = updated.exercises.lastIndex
            assertEquals(appendedIndex to 0, nextStep, "the successor must be the appended standalone at set 0")
            assertEquals(
                null,
                updated.exercises[appendedIndex].supersetId,
                "the appended exercise must not join the superset just finished",
            )
        } finally {
            harness.cleanup()
        }
    }

    /** Routine shaped [standalone, superset(2 members)] — the last display item is the superset. */
    private fun supersetTailRoutine(): Routine {
        val supersetId = "ss-tail"
        return Routine(
            id = "test-superset-tail",
            name = "Superset Tail",
            exercises = listOf(
                RoutineExercise(
                    id = "tail-solo",
                    exercise = TestFixtures.squat,
                    orderIndex = 0,
                    setReps = listOf(8),
                    weightPerCableKg = 40f,
                ),
                RoutineExercise(
                    id = "tail-ss-a",
                    exercise = TestFixtures.benchPress,
                    orderIndex = 1,
                    setReps = listOf(10, 10, 10),
                    weightPerCableKg = 25f,
                    supersetId = supersetId,
                    orderInSuperset = 0,
                ),
                RoutineExercise(
                    id = "tail-ss-b",
                    exercise = TestFixtures.bicepCurl,
                    orderIndex = 2,
                    setReps = listOf(10, 10, 10),
                    weightPerCableKg = 15f,
                    supersetId = supersetId,
                    orderInSuperset = 1,
                ),
            ),
            supersets = listOf(
                Superset(
                    id = supersetId,
                    routineId = "test-superset-tail",
                    name = "SS Tail",
                    restBetweenSeconds = 10,
                    orderIndex = 1,
                ),
            ),
        )
    }

    /** Sheet-shaped extra: the session append must normalize id / superset / orderIndex. */
    private fun extraExercise(harness: DWSMTestHarness): RoutineExercise {
        val template = harness.coordinator.loadedRoutine.value!!.exercises.last()
        return template.copy(
            id = "sheet-returned-id",
            supersetId = "leaked-superset",
            orderInSuperset = 3,
            orderIndex = 0,
        )
    }

    /** Directly install a terminal SetSummary at the given routine coordinates. */
    private fun installTerminalSummaryState(
        harness: DWSMTestHarness,
        routine: Routine,
        exerciseIndex: Int,
        setIndex: Int,
    ) {
        harness.coordinator._loadedRoutine.value = routine
        harness.coordinator._currentExerciseIndex.value = exerciseIndex
        harness.coordinator._currentSetIndex.value = setIndex
        harness.coordinator._workoutState.value = WorkoutState.SetSummary(
            metrics = emptyList(),
            peakLoadKgPerCable = 0f,
            avgLoadKgPerCable = 0f,
            repCount = 8,
        )
    }

    // ===== Wave 3 Regression Guards (AUD-007, AUD-028, AUD-030, AUD-031, AUD-032) =====

    @Test
    fun stopAndReturnToSetReadyMidVariableWarmupReturnsToSetReadyWithoutRestarting() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            val routine = Routine(
                id = "routine-aud007",
                name = "Variable Warmup Abort",
                exercises = listOf(
                    RoutineExercise(
                        id = "re-warmup-abort",
                        exercise = TestFixtures.benchPress,
                        orderIndex = 0,
                        setReps = listOf(8),
                        weightPerCableKg = 40f,
                        setWeightsPerCableKg = listOf(40f),
                        programMode = ProgramMode.OldSchool,
                        warmupSets = listOf(WarmupSet(reps = 5, percentOfWorking = 50)),
                    ),
                ),
            )
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            advanceUntilIdle()

            assertTrue(harness.dwsm.loadRoutineAsync(routine))
            advanceUntilIdle()
            assertEquals(0, harness.coordinator.currentWarmupSetIndex.value)

            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)

            // 3 calibration + 1 warmup rep => workingReps == 1 while still in variable warmup
            harness.fakeBleRepo.emitRepNotification(
                harness.modernRepPacket(repsSetCount = 1, repsSetTotal = 5, timestamp = harness.nowMs + 10L, topCounter = 4, completeCounter = 4, repsRomCount = 3),
            )
            advanceUntilIdle()
            assertEquals(1, harness.coordinator.repCount.value.workingReps)

            harness.fakeBleRepo.commandsReceived.clear()
            harness.dwsm.stopAndReturnToSetReady()
            advanceUntilIdle()

            assertIs<WorkoutState.Idle>(harness.coordinator.workoutState.value)
            assertIs<RoutineFlowState.SetReady>(harness.coordinator.routineFlowState.value)
            assertTrue(
                harness.fakeBleRepo.commandsReceived.none { it.firstOrNull() == 0x04.toByte() },
                "Aborting mid-variable-warmup must return to SetReady without issuing a new activation command",
            )
            assertTrue(harness.fakeWorkoutRepo.saveSessionAttempts.isEmpty())
            assertEquals(40f, harness.coordinator.workoutParameters.value.weightPerCableKg)
            assertEquals(8, harness.coordinator.workoutParameters.value.reps)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun variableWarmupPreservesSetReadyAdjustmentsAndAmrapForWorkingSet() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            val routine = Routine(
                id = "routine-aud028-amrap",
                name = "Warmup SetReady Preservation",
                exercises = listOf(
                    RoutineExercise(
                        id = "re-warmup-amrap",
                        exercise = TestFixtures.benchPress,
                        orderIndex = 0,
                        setReps = listOf(null),
                        weightPerCableKg = 40f,
                        setWeightsPerCableKg = listOf(40f),
                        programMode = ProgramMode.OldSchool,
                        isAMRAP = true,
                        warmupSets = listOf(WarmupSet(reps = 4, percentOfWorking = 50)),
                    ),
                ),
            )
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            advanceUntilIdle()

            assertTrue(harness.dwsm.loadRoutineAsync(routine))
            advanceUntilIdle()
            harness.dwsm.enterSetReady(0, 0)
            harness.dwsm.updateSetReadyWeight(55f)
            harness.fakeBleRepo.commandsReceived.clear()

            harness.dwsm.startSetFromReady()
            advanceUntilIdle()

            val warmupPacket = harness.fakeBleRepo.commandsReceived.first { it.firstOrNull() == 0x04.toByte() }
            assertEquals(
                27.5f,
                getFloatLE(warmupPacket, BleConstants.ActivationPacket.OFFSET_TARGET_WEIGHT),
            )
            assertEquals(7.toByte(), warmupPacket[0x04])

            harness.fakeBleRepo.commandsReceived.clear()
            val warmupLease = harness.activeSessionEngine.currentExecutionLeaseForTest()
            harness.activeSessionEngine.handleSetCompletion(warmupLease, SetEndReason.TARGET_REPS_REACHED)
            advanceUntilIdle()

            assertEquals(-1, harness.coordinator.currentWarmupSetIndex.value)
            val workingPacket = harness.fakeBleRepo.commandsReceived.first { it.firstOrNull() == 0x04.toByte() }
            assertEquals(
                55f,
                getFloatLE(workingPacket, BleConstants.ActivationPacket.OFFSET_TARGET_WEIGHT),
            )
            assertEquals(
                0xFF.toByte(),
                workingPacket[0x04],
                "AMRAP flag must survive variable warmup and emit 0xFF unlimited rep sentinel on working set",
            )
            assertTrue(harness.coordinator.workoutParameters.value.isAMRAP)
            assertEquals(55f, harness.coordinator.workoutParameters.value.weightPerCableKg)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun timedCableExerciseDoesNotStartTimerDuringVariableWarmup() = runTest {
        var requests = 0
        val harness = DWSMTestHarness(this, onRoutineBoundary = { requests++ })
        try {
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            val routine = Routine(
                id = "routine-aud028-timed",
                name = "Timed Cable Variable Warmup",
                exercises = listOf(
                    RoutineExercise(
                        id = "re-timed-warmup",
                        exercise = TestFixtures.benchPress,
                        orderIndex = 0,
                        setReps = listOf(10),
                        weightPerCableKg = 40f,
                        setWeightsPerCableKg = listOf(40f),
                        programMode = ProgramMode.TUT,
                        duration = 30,
                        warmupSets = listOf(WarmupSet(reps = 5, percentOfWorking = 50)),
                    ),
                ),
            )
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            advanceUntilIdle()

            assertTrue(harness.dwsm.loadRoutineAsync(routine))
            advanceUntilIdle()
            harness.fakeBleRepo.commandsReceived.clear()

            harness.dwsm.startWorkout(skipCountdown = true)
            runCurrent()

            assertFalse(harness.coordinator.isCurrentTimedCableExercise)
            assertNull(harness.coordinator.timedExerciseRemainingSeconds.value)
            assertEquals(1, requests)
            val warmupPacket = harness.fakeBleRepo.commandsReceived.first { it.firstOrNull() == 0x04.toByte() }
            assertEquals(
                8.toByte(),
                warmupPacket[0x04],
                "Variable warmup on a timed cable exercise must use fixed warmup reps (3+5=8), not 0xFF",
            )

            val warmupLease = harness.activeSessionEngine.currentExecutionLeaseForTest()
            harness.activeSessionEngine.handleSetCompletion(warmupLease, SetEndReason.TARGET_REPS_REACHED)
            advanceUntilIdle()

            assertEquals(-1, harness.coordinator.currentWarmupSetIndex.value)
            assertTrue(harness.coordinator.isCurrentTimedCableExercise)

            // Timed cable timer starts once the working set's 3 firmware warmup reps complete.
            assertEquals(2, requests)
            harness.fakeBleRepo.emitRepNotification(
                harness.modernRepPacket(
                    repsSetCount = 0,
                    repsSetTotal = 0,
                    timestamp = harness.nowMs + 20L,
                    topCounter = 3,
                    completeCounter = 3,
                    repsRomCount = 3,
                ),
            )
            runCurrent()
            advanceTimeBy(1_000)
            runCurrent()

            assertNotNull(harness.coordinator.timedExerciseRemainingSeconds.value)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun stopAndSkipCurrentExercise_onFinalExercise_updatesCycleProgressAndClearsRoutineContext() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 1).copy(
                id = "cycle_routine_aud030_skip",
            )
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.fakeWorkoutRepo.saveRoutine(routine)
            harness.fakeTrainingCycleRepo.addCycle(
                TrainingCycle.create(
                    id = "cycle-aud030-skip",
                    name = "Cycle Skip",
                    profileId = "default",
                    days = listOf(
                        CycleDay.create(
                            id = "d1",
                            cycleId = "cycle-aud030-skip",
                            dayNumber = 1,
                            routineId = routine.id,
                        ),
                    ),
                    isActive = true,
                ),
            )
            harness.fakeTrainingCycleRepo.initializeProgress("cycle-aud030-skip")
            advanceUntilIdle()

            assertTrue(harness.dwsm.loadRoutineFromCycleAsync(routine.id, "cycle-aud030-skip", 1))
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()

            harness.dwsm.stopAndSkipCurrentExercise()
            advanceUntilIdle()

            assertIs<RoutineFlowState.Complete>(harness.coordinator.routineFlowState.value)
            assertIs<WorkoutState.Idle>(harness.coordinator.workoutState.value)
            assertNull(harness.coordinator.activeCycleId)
            assertNull(harness.coordinator.activeCycleDayNumber)
            assertNull(harness.coordinator.currentRoutineSessionId)
            assertNull(harness.coordinator.currentRoutineId)
            assertNull(harness.coordinator.currentRoutineName)
            assertTrue(harness.coordinator._completedRoutineSetKeys.value.isEmpty())
            assertEquals(setOf(1), harness.fakeTrainingCycleRepo.getCycleProgress("cycle-aud030-skip")?.completedDays)
            assertNotNull(harness.coordinator.cycleDayCompletionEvent.value)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun proceedFromSummary_manualFinalStep_updatesCycleProgressAndClearsContext() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            harness.setActiveSummaryCountdownSeconds(0)
            val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 1).copy(
                id = "cycle_routine_aud030_manual",
            )
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.fakeWorkoutRepo.saveRoutine(routine)
            harness.fakeTrainingCycleRepo.addCycle(
                TrainingCycle.create(
                    id = "cycle-aud030-manual",
                    name = "Cycle Manual",
                    profileId = "default",
                    days = listOf(
                        CycleDay.create(
                            id = "d1",
                            cycleId = "cycle-aud030-manual",
                            dayNumber = 1,
                            routineId = routine.id,
                        ),
                    ),
                    isActive = true,
                ),
            )
            harness.fakeTrainingCycleRepo.initializeProgress("cycle-aud030-manual")
            advanceUntilIdle()

            assertTrue(harness.dwsm.loadRoutineFromCycleAsync(routine.id, "cycle-aud030-manual", 1))
            harness.coordinator.currentRoutineSessionId = "manual-final-session"
            harness.coordinator.currentRoutineName = routine.name
            harness.coordinator.currentRoutineId = routine.id
            harness.coordinator._completedRoutineSetKeys.value = setOf(0 to 0)
            installTerminalSummaryState(harness, routine, exerciseIndex = 0, setIndex = 0)

            harness.dwsm.proceedFromSummary()
            advanceUntilIdle()

            assertIs<RoutineFlowState.Complete>(harness.coordinator.routineFlowState.value)
            assertIs<WorkoutState.Idle>(harness.coordinator.workoutState.value)
            assertNull(harness.coordinator.activeCycleId)
            assertNull(harness.coordinator.activeCycleDayNumber)
            assertNull(harness.coordinator.currentRoutineSessionId)
            assertEquals(0, harness.coordinator.currentSetIndex.value)
            assertEquals(0, harness.coordinator.currentExerciseIndex.value)
            assertEquals(setOf(1), harness.fakeTrainingCycleRepo.getCycleProgress("cycle-aud030-manual")?.completedDays)
            assertNotNull(harness.coordinator.cycleDayCompletionEvent.value)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun echoRoutine_nonAutoplay_usesPerSetEchoLevelOnLoadAndSetReady() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            harness.setActiveSummaryCountdownSeconds(0)
            val echoExercise = RoutineExercise(
                id = "re-echo-per-set",
                exercise = TestFixtures.benchPress,
                orderIndex = 0,
                setReps = listOf(5, 5),
                weightPerCableKg = 20f,
                programMode = ProgramMode.Echo,
                echoLevel = EchoLevel.HARDER,
                setEchoLevels = listOf(EchoLevel.HARD, EchoLevel.EPIC),
            )
            val routine = Routine(
                id = "routine-aud031",
                name = "Echo Per-Set Routine",
                exercises = listOf(echoExercise),
            )
            harness.fakeExerciseRepo.addExercise(echoExercise.exercise)
            advanceUntilIdle()

            assertTrue(harness.dwsm.loadRoutineAsync(routine))
            assertEquals(EchoLevel.HARD, harness.coordinator.workoutParameters.value.echoLevel)

            harness.dwsm.enterSetReady(0, 0)
            val set0Ready = assertIs<RoutineFlowState.SetReady>(harness.coordinator.routineFlowState.value)
            assertEquals(EchoLevel.HARD, set0Ready.echoLevel)
            assertEquals(EchoLevel.HARD, harness.coordinator.workoutParameters.value.echoLevel)

            installTerminalSummaryState(harness, routine, exerciseIndex = 0, setIndex = 0)
            harness.dwsm.proceedFromSummary()
            advanceUntilIdle()

            val set1Ready = assertIs<RoutineFlowState.SetReady>(harness.coordinator.routineFlowState.value)
            assertEquals(1, set1Ready.setIndex)
            assertEquals(EchoLevel.EPIC, set1Ready.echoLevel)
            assertEquals(EchoLevel.EPIC, harness.coordinator.workoutParameters.value.echoLevel)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun skipCurrentExercise_afterPartialReps_preservesSkippedStatus() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 2, setsPerExercise = 2)
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            advanceUntilIdle()

            assertTrue(harness.dwsm.loadRoutineAsync(routine))
            harness.dwsm.enterSetReady(0, 0)
            harness.coordinator._repCount.value = RepCount(workingReps = 4, totalReps = 4)

            harness.dwsm.skipCurrentExercise()
            advanceUntilIdle()

            assertTrue(0 in harness.coordinator.skippedExercises.value)
            assertFalse(0 in harness.coordinator.completedExercises.value)
            assertEquals(1, harness.coordinator.currentExerciseIndex.value)
            assertIs<RoutineFlowState.SetReady>(harness.coordinator.routineFlowState.value)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun skipCurrentExercise_onFinalExercise_completesRoutine() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 2, setsPerExercise = 1)
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            advanceUntilIdle()

            assertTrue(harness.dwsm.loadRoutineAsync(routine))
            harness.dwsm.jumpToExercise(1)
            advanceUntilIdle()

            harness.dwsm.skipCurrentExercise()
            advanceUntilIdle()

            assertTrue(1 in harness.coordinator.skippedExercises.value)
            assertIs<RoutineFlowState.Complete>(harness.coordinator.routineFlowState.value)
            assertIs<WorkoutState.Idle>(harness.coordinator.workoutState.value)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun loadRoutine_orphanedSupersetId_healsToStandaloneWithoutCrash() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val routine = Routine(
                id = "routine-aud032-orphaned",
                name = "Orphaned Superset Load",
                exercises = listOf(
                    RoutineExercise(
                        id = "re-orphaned-1",
                        exercise = TestFixtures.benchPress,
                        orderIndex = 0,
                        setReps = listOf(8),
                        weightPerCableKg = 20f,
                        supersetId = "missing-ss",
                        orderInSuperset = 2,
                    ),
                    RoutineExercise(
                        id = "re-standalone-2",
                        exercise = TestFixtures.squat,
                        orderIndex = 1,
                        setReps = listOf(8),
                        weightPerCableKg = 20f,
                    ),
                ),
                supersets = emptyList(),
            )
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            advanceUntilIdle()

            assertTrue(harness.dwsm.loadRoutineAsync(routine))
            val loaded = assertNotNull(harness.coordinator.loadedRoutine.value)
            assertEquals(2, loaded.exercises.size)
            assertNull(loaded.exercises[0].supersetId)
            assertEquals(0, loaded.exercises[0].orderInSuperset)
            assertEquals(1 to 0, harness.routineFlowManager.getNextStep(loaded, 0, 0))
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun skipCurrentExercise_finalSupersetExerciseOnSecondSet_completesRoutine() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val supersetId = "ss-aud032-skip"
            val routine = Routine(
                id = "routine-aud032-superset-skip",
                name = "Superset Skip On Set 2",
                exercises = listOf(
                    RoutineExercise(
                        id = "re-ss-a",
                        exercise = TestFixtures.benchPress,
                        orderIndex = 0,
                        setReps = listOf(10, 10),
                        weightPerCableKg = 20f,
                        supersetId = supersetId,
                        orderInSuperset = 0,
                    ),
                    RoutineExercise(
                        id = "re-ss-b",
                        exercise = TestFixtures.bicepCurl,
                        orderIndex = 1,
                        setReps = listOf(10, 10),
                        weightPerCableKg = 15f,
                        supersetId = supersetId,
                        orderInSuperset = 1,
                    ),
                ),
                supersets = listOf(
                    Superset(
                        id = supersetId,
                        routineId = "routine-aud032-superset-skip",
                        name = "A + B",
                        orderIndex = 0,
                    ),
                ),
            )
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            advanceUntilIdle()

            assertTrue(harness.dwsm.loadRoutineAsync(routine))
            // Advance to (exIndex = 1, setIndex = 1), i.e., second set of final superset exercise
            harness.dwsm.enterSetReady(1, 1)
            val ready = assertIs<RoutineFlowState.SetReady>(harness.coordinator.routineFlowState.value)
            assertEquals(1, ready.exerciseIndex)
            assertEquals(1, ready.setIndex)

            harness.dwsm.skipCurrentExercise()
            advanceUntilIdle()

            assertTrue(1 in harness.coordinator.skippedExercises.value)
            assertIs<RoutineFlowState.Complete>(harness.coordinator.routineFlowState.value)
            assertIs<WorkoutState.Idle>(harness.coordinator.workoutState.value)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun skipCurrentExercise_firstSupersetExerciseOnSecondSet_advancesToSecondExerciseSecondSet() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val supersetId = "ss-aud032-skip-first"
            val routine = Routine(
                id = "routine-aud032-superset-skip-first",
                name = "Superset Skip First On Set 2",
                exercises = listOf(
                    RoutineExercise(
                        id = "re-ss-a-1",
                        exercise = TestFixtures.benchPress,
                        orderIndex = 0,
                        setReps = listOf(10, 10),
                        weightPerCableKg = 20f,
                        supersetId = supersetId,
                        orderInSuperset = 0,
                    ),
                    RoutineExercise(
                        id = "re-ss-b-1",
                        exercise = TestFixtures.bicepCurl,
                        orderIndex = 1,
                        setReps = listOf(10, 10),
                        weightPerCableKg = 15f,
                        supersetId = supersetId,
                        orderInSuperset = 1,
                    ),
                ),
                supersets = listOf(
                    Superset(
                        id = supersetId,
                        routineId = "routine-aud032-superset-skip-first",
                        name = "A + B",
                        orderIndex = 0,
                    ),
                ),
            )
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            advanceUntilIdle()

            assertTrue(harness.dwsm.loadRoutineAsync(routine))
            harness.dwsm.enterSetReady(0, 1)
            harness.dwsm.skipCurrentExercise()
            advanceUntilIdle()

            val nextReady = assertIs<RoutineFlowState.SetReady>(harness.coordinator.routineFlowState.value)
            assertEquals(1, nextReady.exerciseIndex)
            assertEquals(1, nextReady.setIndex)
            assertIs<WorkoutState.Idle>(harness.coordinator.workoutState.value)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun skipExerciseDuringUnresolvedDropOffer_allowsStartingNextExercise() = runTest {
        suspend fun verifySkipDuringUnresolvedDropOffer(useStopAndSkip: Boolean) {
            val harness = DWSMTestHarness(
                this,
                dropSetEligibilityPolicy = DropSetEligibilityPolicy(
                    DropSetFeatureGate { true },
                    DropSetCandidateResolver(),
                ),
                dropSetConfigurationProvider = { exercise ->
                    DropSetConfiguration(
                        enabled = exercise.dropSetEnabled,
                        minimumWeightPerCableKg = exercise.dropSetMinWeightKg,
                    )
                },
            )
            try {
                harness.fakeBleRepo.simulateConnect("Vee_Test", "AA:BB:CC:DD:EE:FF")
                harness.setActiveSummaryCountdownSeconds(0)
                val routine = Routine(
                    id = "routine-aud032-drop-skip-$useStopAndSkip",
                    name = "Drop Offer Skip",
                    exercises = listOf(
                        RoutineExercise(
                            id = "re-drop-ex0",
                            exercise = TestFixtures.benchPress,
                            orderIndex = 0,
                            setReps = listOf(10, 10),
                            weightPerCableKg = 30f,
                            setRestSeconds = listOf(60, 60),
                            dropSetEnabled = true,
                            dropSetMinWeightKg = 10f,
                        ),
                        RoutineExercise(
                            id = "re-drop-ex1",
                            exercise = TestFixtures.squat,
                            orderIndex = 1,
                            setReps = listOf(10),
                            weightPerCableKg = 25f,
                        ),
                    ),
                )
                routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
                advanceUntilIdle()

                assertTrue(harness.dwsm.loadRoutineAsync(routine))
                harness.dwsm.enterSetReady(0, 0)
                harness.dwsm.startSetFromReady()
                advanceUntilIdle()
                assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)

                val lease = harness.activeSessionEngine.currentExecutionLeaseForTest()
                harness.coordinator._repCount.value = RepCount(workingReps = 3, totalReps = 3, isWarmupComplete = true)
                harness.activeSessionEngine.handleSetCompletion(lease, SetEndReason.STALL_FAILURE)
                advanceTimeBy(1_000)
                runCurrent()

                assertIs<WorkoutState.Resting>(harness.coordinator.workoutState.value)
                assertIs<RestTransitionPlan.UnresolvedDropOffer>(harness.restTransitionPlan.value)

                if (useStopAndSkip) {
                    harness.dwsm.stopAndSkipCurrentExercise()
                } else {
                    harness.dwsm.skipCurrentExercise()
                }
                advanceUntilIdle()

                val nextReady = assertIs<RoutineFlowState.SetReady>(harness.coordinator.routineFlowState.value)
                assertEquals(1, nextReady.exerciseIndex)
                assertEquals(0, nextReady.setIndex)
                assertNull(harness.restTransitionPlan.value, "Skip must clear active RestTransitionPlan")

                harness.dwsm.startSetFromReady()
                advanceUntilIdle()

                assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
                assertEquals(1, harness.coordinator.currentExerciseIndex.value)
            } finally {
                harness.cleanup()
            }
        }

        verifySkipDuringUnresolvedDropOffer(useStopAndSkip = false)
        verifySkipDuringUnresolvedDropOffer(useStopAndSkip = true)
    }
}
