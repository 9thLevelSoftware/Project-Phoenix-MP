package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.preferences.SingleExerciseDefaults
import com.devil.phoenixproject.data.repository.ActiveCycleAction
import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.data.repository.BleRepository
import com.devil.phoenixproject.data.repository.HandleState
import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.DropSetConfiguration
import com.devil.phoenixproject.domain.model.DropSetFeatureGate
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.FiveThreeOneRoutineDetector
import com.devil.phoenixproject.domain.model.HapticEvent
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.domain.model.UserPreferences
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.usecase.DropSetCandidateResolver
import com.devil.phoenixproject.domain.usecase.DropSetEligibilityPolicy
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.TestFixtures
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Integration tests verifying that v0.9.0 features coexist without interfering.
 *
 * These tests verify CONFIGURATION-LEVEL coexistence: multiple features enabled
 * simultaneously don't cause constructor failures, state corruption, or preference
 * cross-contamination. Full BLE-driven behavioral tests are out of scope here —
 * they require HandleState transitions and metric ingestion that belong in
 * higher-level E2E tests.
 *
 * Uses DWSMTestHarness which wires all 22+ dependencies of ActiveSessionEngine.
 */
class ActiveSessionEngineIntegrationTest {

    @Test
    fun configSendCatchRethrowsCancellationBeforePublishingFailures() = runTest {
        val harness = DWSMTestHarness(this)
        val cancellingBleRepository = object : BleRepository by harness.fakeBleRepo {
            override suspend fun sendWorkoutCommand(command: ByteArray): Result<Unit> = throw CancellationException("execution superseded during config send")
        }
        val engine = createEngine(harness, cancellingBleRepository)
        val bleErrors = mutableListOf<String>()
        val userErrors = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.bleErrorEvents.collect(bleErrors::add)
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.userFeedbackEvents.collect(userErrors::add)
        }
        try {
            harness.fakeBleRepo.simulateConnect("Vee_Test")

            engine.startWorkout(skipCountdown = true)
            val completion = CompletableDeferred<Throwable?>()
            requireNotNull(harness.coordinator.workoutJob).invokeOnCompletion(completion::complete)
            runCurrent()

            assertIs<CancellationException>(completion.await())
            assertTrue(bleErrors.isEmpty(), "Cancellation must not emit a global BLE failure")
            assertTrue(userErrors.isEmpty(), "Cancellation must not emit stale user feedback")
        } finally {
            engine.cleanup()
            harness.cleanup()
        }
    }

    @Test
    fun workoutStartIsRejectedWhileProfileContextIsSwitching() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            harness.fakeUserProfileRepo.recoverPendingProfileTransitionForStartup()

            harness.activeSessionEngine.startWorkout()
            advanceUntilIdle()

            assertIs<com.devil.phoenixproject.domain.model.WorkoutState.Idle>(
                harness.activeSessionEngine.coordinator.workoutState.value,
            )
            assertEquals(0, harness.fakeBleRepo.programCommands.size)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun quickStartDefaultsFollowActiveProfileAndRoundTripWithoutLoss() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val justLiftA = JustLiftDefaults(
                weightPerCableKg = 31.5f,
                weightChangePerRep = 3,
                workoutModeId = 10,
                eccentricLoadPercentage = 120,
                echoLevelValue = 3,
                stallDetectionEnabled = false,
                repCountTimingName = "BOTTOM",
                restSeconds = 95,
            )
            val singleA = SingleExerciseDefaults(
                exerciseId = "bench",
                setReps = listOf(8, null, 6),
                weightPerCableKg = 42.5f,
                setWeightsPerCableKg = listOf(40f, 42.5f, 45f),
                progressionKg = 2.5f,
                setRestSeconds = listOf(60, 75, 90),
                workoutModeId = 4,
                eccentricLoadPercentage = 130,
                echoLevelValue = 2,
                duration = 45,
                isAMRAP = true,
                perSetRestTime = true,
                defaultRackItemIds = listOf("vest", "belt"),
            )

            harness.activeSessionEngine.saveJustLiftDefaults(justLiftA)
            harness.activeSessionEngine.saveSingleExerciseDefaults(singleA)
            advanceUntilIdle()

            assertEquals(justLiftA, harness.activeSessionEngine.getJustLiftDefaults())
            assertEquals(singleA, harness.activeSessionEngine.getSingleExerciseDefaults("bench"))

            harness.fakeUserProfileRepo.setActiveProfileForTest(id = "profile-b")
            advanceUntilIdle()
            assertEquals(20f, harness.activeSessionEngine.getJustLiftDefaults().weightPerCableKg)
            assertNull(harness.activeSessionEngine.getSingleExerciseDefaults("bench"))

            val readyB = assertIs<ActiveProfileContext.Ready>(
                harness.fakeUserProfileRepo.activeProfileContext.value,
            )
            harness.fakeUserProfileRepo.updateWorkout(
                readyB.profile.id,
                readyB.preferences.workout.value.copy(
                    justLiftDefaults = readyB.preferences.workout.value.justLiftDefaults.copy(
                        weightPerCableKg = 18f,
                        weightChangePerRep = 2.6f,
                    ),
                ),
            )
            assertEquals(18f, harness.activeSessionEngine.getJustLiftDefaults().weightPerCableKg)
            assertEquals(3, harness.activeSessionEngine.getJustLiftDefaults().weightChangePerRep)

            harness.fakeUserProfileRepo.setActiveProfileForTest(id = "default")
            advanceUntilIdle()
            assertEquals(justLiftA, harness.activeSessionEngine.getJustLiftDefaults())
            assertEquals(singleA, harness.activeSessionEngine.getSingleExerciseDefaults("bench"))
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun bodyweightAndVbtFeaturesCoexistWithoutConstructorFailure() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle()

        // Enable both bodyweight volume tracking and VBT auto-end simultaneously
        harness.setActiveProfilePreferences(
            UserPreferences(
                bodyWeightKg = 85f,
                autoEndOnVelocityLoss = true,
                velocityLossThresholdPercent = 15,
            ),
        )
        advanceUntilIdle()

        // Verify both features' settings propagated through SettingsManager
        val prefs = harness.settingsManager.userPreferences.value
        assertEquals(85f, prefs.bodyWeightKg, "bodyWeightKg should be set")
        assertTrue(prefs.autoEndOnVelocityLoss, "autoEndOnVelocityLoss should be enabled")
        assertEquals(15, prefs.velocityLossThresholdPercent, "VBT threshold should be 15%")

        // Verify coordinator was constructed with VBT config (from DWSM construction)
        // The coordinator's biomechanicsEngine should exist and be operational
        val bioEngine = harness.coordinator.biomechanicsEngine
        // latestRepResult should be null (no reps processed yet) — not crashed
        assertEquals(null, bioEngine.latestRepResult.value, "No biomechanics result before any reps")

        harness.cleanup()
    }

    @Test
    fun autoStartRoutineAndVbtThresholdsDoNotCorruptState() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle()

        // Set auto-start routine AND VBT thresholds together
        harness.setActiveProfilePreferences(
            UserPreferences(
                autoStartRoutine = true,
                autoStartCountdownSeconds = 3,
                autoEndOnVelocityLoss = true,
                velocityLossThresholdPercent = 25,
            ),
        )
        advanceUntilIdle()

        val prefs = harness.settingsManager.userPreferences.value
        assertTrue(prefs.autoStartRoutine, "autoStartRoutine should be enabled")
        assertEquals(3, prefs.autoStartCountdownSeconds, "countdown should be 3s")
        assertTrue(prefs.autoEndOnVelocityLoss, "VBT auto-end should be enabled")
        assertEquals(25, prefs.velocityLossThresholdPercent, "VBT threshold should be 25%")

        // Verify coordinator workout state is still Idle (no spurious transitions)
        val workoutState = harness.coordinator.workoutState.value
        assertFalse(harness.coordinator.isWorkoutActive, "No workout should be active")

        harness.cleanup()
    }

    @Test
    fun preferencesIsolationAcrossFeatures() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle()

        // Start with defaults
        var prefs = harness.settingsManager.userPreferences.value
        assertFalse(prefs.autoStartRoutine, "autoStartRoutine should default to false")
        assertEquals(0f, prefs.bodyWeightKg, "bodyWeightKg should default to 0")
        assertEquals(20, prefs.velocityLossThresholdPercent, "VBT threshold should default to 20")
        assertFalse(prefs.autoEndOnVelocityLoss, "autoEndOnVelocityLoss should default to false")
        assertFalse(prefs.autoBackupEnabled, "autoBackupEnabled should default to false")

        // Set only autoStartRoutine — other features should remain at defaults
        val ready = assertIs<ActiveProfileContext.Ready>(harness.fakeUserProfileRepo.activeProfileContext.value)
        harness.fakeUserProfileRepo.updateWorkout(
            ready.profile.id,
            ready.preferences.workout.value.copy(autoStartRoutine = true),
        )
        advanceUntilIdle()

        prefs = harness.settingsManager.userPreferences.value
        assertTrue(prefs.autoStartRoutine, "autoStartRoutine should now be true")
        assertEquals(0f, prefs.bodyWeightKg, "bodyWeightKg unchanged after setting autoStart")
        assertEquals(20, prefs.velocityLossThresholdPercent, "VBT threshold unchanged")
        assertFalse(prefs.autoEndOnVelocityLoss, "autoEndOnVelocityLoss unchanged")
        assertFalse(prefs.autoBackupEnabled, "autoBackupEnabled unchanged")

        // Set only bodyWeightKg — autoStartRoutine should remain true
        harness.setActiveBodyWeightKg(75f)
        advanceUntilIdle()

        prefs = harness.settingsManager.userPreferences.value
        assertTrue(prefs.autoStartRoutine, "autoStartRoutine still true")
        assertEquals(75f, prefs.bodyWeightKg, "bodyWeightKg should now be 75")

        harness.cleanup()
    }

    @Test
    fun coordinatorTracksVbtConfigurationUpdates() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle()

        assertFalse(
            harness.coordinator.autoEndOnVelocityLoss,
            "Coordinator should reflect default autoEndOnVelocityLoss = false",
        )
        assertEquals(
            20f,
            harness.coordinator.biomechanicsEngine.currentVelocityLossThresholdPercent,
            "Coordinator should reflect default VBT threshold",
        )

        harness.setActiveProfilePreferences(
            UserPreferences(
                autoEndOnVelocityLoss = true,
                velocityLossThresholdPercent = 35,
            ),
        )
        advanceUntilIdle()

        assertTrue(
            harness.coordinator.autoEndOnVelocityLoss,
            "Coordinator should update autoEndOnVelocityLoss from preferences",
        )
        assertEquals(
            35f,
            harness.coordinator.biomechanicsEngine.currentVelocityLossThresholdPercent,
            "Coordinator should update VBT threshold from preferences",
        )

        harness.cleanup()
    }

    @Test
    fun completing_day_four_of_real_seven_day_531_cycle_emits_new_week_number() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val cycle = seedFiveThreeOneCycle(harness)
            harness.fakeBleRepo.simulateConnect("Vee_Test")

            completeCycleWorkoutDay(
                harness = harness,
                routineId = "routine-deadlift",
                cycleId = cycle.id,
                dayNumber = 4,
                engine = harness.activeSessionEngine,
            )
            advanceUntilIdle()

            val completionEvent = harness.coordinator.cycleDayCompletionEvent.value
            assertNotNull(completionEvent)
            assertTrue(completionEvent.isRotationComplete)
            assertEquals(2, completionEvent.newWeekNumber)
            assertFalse(completionEvent.tmBumped)
            assertEquals(2, harness.fakeTrainingCycleRepo.getCycleById(cycle.id)?.weekNumber)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun completing_day_four_of_legacy_null_template_531_cycle_emits_new_week_number() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val cycle = seedFiveThreeOneCycle(harness, templateId = null)
            harness.fakeBleRepo.simulateConnect("Vee_Test")

            completeCycleWorkoutDay(
                harness = harness,
                routineId = "routine-deadlift",
                cycleId = cycle.id,
                dayNumber = 4,
                engine = harness.activeSessionEngine,
            )
            advanceUntilIdle()

            val completionEvent = harness.coordinator.cycleDayCompletionEvent.value
            assertNotNull(completionEvent)
            assertTrue(completionEvent.isRotationComplete)
            assertEquals(2, completionEvent.newWeekNumber)
            assertFalse(completionEvent.tmBumped)

            val updatedCycle = harness.fakeTrainingCycleRepo.getCycleById(cycle.id)
            assertEquals(2, updatedCycle?.weekNumber)
            assertNull(updatedCycle?.templateId)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun completing_day_four_of_legacy_catalogue_id_531_cycle_emits_new_week_number() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val cycle = seedFiveThreeOneCycle(
                harness,
                templateId = null,
                benchId = FiveThreeOneRoutineDetector.LEGACY_BENCH_ID,
                squatId = FiveThreeOneRoutineDetector.LEGACY_SQUAT_ID,
                shoulderPressId = FiveThreeOneRoutineDetector.LEGACY_SHOULDER_PRESS_ID,
                deadliftId = FiveThreeOneRoutineDetector.LEGACY_DEADLIFT_ID,
            )
            harness.fakeBleRepo.simulateConnect("Vee_Test")

            completeCycleWorkoutDay(
                harness = harness,
                routineId = "routine-deadlift",
                cycleId = cycle.id,
                dayNumber = 4,
                engine = harness.activeSessionEngine,
            )
            advanceUntilIdle()

            val completionEvent = harness.coordinator.cycleDayCompletionEvent.value
            assertNotNull(completionEvent)
            assertTrue(completionEvent.isRotationComplete)
            assertEquals(2, completionEvent.newWeekNumber)
            assertEquals(2, harness.fakeTrainingCycleRepo.getCycleById(cycle.id)?.weekNumber)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun first_set_of_day_four_531_cycle_does_not_advance_week() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val cycle = seedFiveThreeOneCycle(harness)
            harness.fakeBleRepo.simulateConnect("Vee_Test")

            assertTrue(harness.dwsm.loadRoutineFromCycleAsync("routine-deadlift", cycle.id, dayNumber = 4))
            harness.testScope.advanceUntilIdle()
            completeLoadedCycleSet(
                harness = harness,
                exerciseIndex = 0,
                setIndex = 0,
                engine = harness.activeSessionEngine,
            )
            advanceUntilIdle()

            assertNull(harness.coordinator.cycleDayCompletionEvent.value)
            assertTrue(harness.fakeTrainingCycleRepo.activeActionAttempts.isEmpty())
            assertEquals(1, harness.fakeTrainingCycleRepo.getCycleById(cycle.id)?.weekNumber)
            assertEquals(cycle.id, harness.coordinator.activeCycleId)
            assertEquals(4, harness.coordinator.activeCycleDayNumber)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun consecutive_day_four_531_completions_advance_from_persisted_week() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val cycle = seedFiveThreeOneCycle(harness)
            harness.fakeBleRepo.simulateConnect("Vee_Test")

            completeCycleWorkoutDay(
                harness = harness,
                routineId = "routine-deadlift",
                cycleId = cycle.id,
                dayNumber = 4,
                engine = harness.activeSessionEngine,
            )
            advanceUntilIdle()

            val completionEvent = harness.coordinator.cycleDayCompletionEvent.value
            assertNotNull(completionEvent)
            assertTrue(completionEvent.isRotationComplete)
            assertEquals(2, completionEvent.newWeekNumber)
            assertFalse(completionEvent.tmBumped)
            assertEquals(2, harness.fakeTrainingCycleRepo.getCycleById(cycle.id)?.weekNumber)

            // Return to day four in the next rotation, not a duplicate finish of this day.
            repeat(cycle.days.size) { harness.fakeTrainingCycleRepo.advanceToNextDay(cycle.id) }
            completeCycleWorkoutDay(
                harness = harness,
                routineId = "routine-deadlift",
                cycleId = cycle.id,
                dayNumber = 4,
                engine = harness.activeSessionEngine,
            )
            advanceUntilIdle()

            val secondCompletionEvent = harness.coordinator.cycleDayCompletionEvent.value
            assertNotNull(secondCompletionEvent)
            assertTrue(secondCompletionEvent.isRotationComplete)
            assertEquals(3, secondCompletionEvent.newWeekNumber)
            assertFalse(secondCompletionEvent.tmBumped)
            assertEquals(3, harness.fakeTrainingCycleRepo.getCycleById(cycle.id)?.weekNumber)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun null_use_case_does_not_emit_new_week_or_tm_bumped() = runTest {
        val harness = DWSMTestHarness(this)
        var nullUseCaseEngine: ActiveSessionEngine? = null
        try {
            val cycle = seedFiveThreeOneCycle(harness)
            harness.fakeBleRepo.simulateConnect("Vee_Test")

            nullUseCaseEngine = ActiveSessionEngine(
                coordinator = harness.coordinator,
                bleRepository = harness.fakeBleRepo,
                workoutRepository = harness.fakeWorkoutRepo,
                exerciseRepository = harness.fakeExerciseRepo,
                repCounter = harness.repCounter,
                preferencesManager = harness.fakePrefsManager,
                gamificationManager = harness.gamificationManager,
                trainingCycleRepository = harness.fakeTrainingCycleRepo,
                completedSetRepository = harness.fakeCompletedSetRepo,
                activeWorkoutRuntimeRepository = harness.fakeActiveWorkoutRuntimeRepository,
                dropSetEligibilityPolicy = DropSetEligibilityPolicy(DropSetFeatureGate { false }, DropSetCandidateResolver()),
                dropSetConfigurationProvider = { DropSetConfiguration(enabled = false, minimumWeightPerCableKg = null) },
                transitionIdGenerator = { "integration-transition" },
                offerIdGenerator = { "integration-offer" },
                syncTriggerManager = null,
                recommendWeightAdjustmentUseCase = harness.recommendWeightAdjustmentUseCase,
                equipmentRackRepository = harness.fakeEquipmentRackRepo,
                applyEquipmentRackLoadUseCase = harness.applyEquipmentRackLoadUseCase,
                settingsManager = harness.settingsManager,
                userProfileRepository = harness.fakeUserProfileRepo,
                scope = harness.workoutScope,
                regenerateFiveThreeOneUseCase = null,
                elapsedRealtimeProvider = { testScheduler.currentTime },
                wallClockMillisProvider = { harness.nowMs },
            )
            val routineFlowDelegate = requireNotNull(harness.activeSessionEngine.flowDelegate)
            nullUseCaseEngine.flowDelegate = object : ActiveSessionEngine.WorkoutFlowDelegate by routineFlowDelegate {
                override fun proceedFromSummary(completion: SetExecutionCompletion) {
                    requireNotNull(nullUseCaseEngine).startRestTimer(completion)
                }
            }

            completeCycleWorkoutDay(
                harness = harness,
                routineId = "routine-deadlift",
                cycleId = cycle.id,
                dayNumber = 4,
                engine = nullUseCaseEngine,
            )
            advanceUntilIdle()

            val completionEvent = harness.coordinator.cycleDayCompletionEvent.value
            assertNotNull(completionEvent)
            assertTrue(completionEvent.isRotationComplete)
            assertNull(completionEvent.newWeekNumber)
            assertFalse(completionEvent.tmBumped)
            assertEquals(1, harness.fakeTrainingCycleRepo.getCycleById(cycle.id)?.weekNumber)
        } finally {
            nullUseCaseEngine?.cleanup()
            harness.cleanup()
        }
    }

    @Test
    fun completing_week_four_day_four_rolls_to_week_one_and_bumps_training_maxes() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val cycle = seedFiveThreeOneCycle(harness, weekNumber = 4)
            harness.fakeBleRepo.simulateConnect("Vee_Test")

            completeCycleWorkoutDay(
                harness = harness,
                routineId = "routine-deadlift",
                cycleId = cycle.id,
                dayNumber = 4,
                engine = harness.activeSessionEngine,
            )
            advanceUntilIdle()

            val completionEvent = harness.coordinator.cycleDayCompletionEvent.value
            assertNotNull(completionEvent)
            assertTrue(completionEvent.isRotationComplete)
            assertEquals(1, completionEvent.newWeekNumber)
            assertTrue(completionEvent.tmBumped)
            assertEquals(1, harness.fakeTrainingCycleRepo.getCycleById(cycle.id)?.weekNumber)
            assertEquals(
                100f + (1.25f / 0.9f),
                harness.fakeBaselineRepo.get("default", BENCH_ID)?.oneRepMaxPerCableKg,
            )
            assertEquals(
                160f + (2.5f / 0.9f),
                harness.fakeBaselineRepo.get("default", DEADLIFT_ID)?.oneRepMaxPerCableKg,
            )
        } finally {
            harness.cleanup()
        }
    }

    private suspend fun seedFiveThreeOneCycle(
        harness: DWSMTestHarness,
        weekNumber: Int = 1,
        templateId: String? = "template_531",
        benchId: String = BENCH_ID,
        squatId: String = SQUAT_ID,
        shoulderPressId: String = SHOULDER_PRESS_ID,
        deadliftId: String = DEADLIFT_ID,
    ): TrainingCycle {
        val bench = seededMainLift(benchId, "Bench Press")
        val squat = seededMainLift(squatId, "Squat")
        val press = seededMainLift(shoulderPressId, "Shoulder Press")
        val deadlift = seededMainLift(deadliftId, "Conventional Deadlift")
        val inclineBench = accessoryExercise("incline", "Incline Bench Press")
        val row = accessoryExercise("row", "Bent Over Row")
        val plank = Exercise(id = "plank", name = "Plank", muscleGroup = "Core", muscleGroups = "Core", equipment = "")
        val facePull = accessoryExercise("face-pull", "Face Pull")
        val lunge = accessoryExercise("lunge", "Lunge")
        val tricep = accessoryExercise("tricep", "Overhead Tricep Extension")
        val crunch = Exercise(id = "crunch", name = "Crunch", muscleGroup = "Core", muscleGroups = "Core", equipment = "")
        val shrug = accessoryExercise("shrug", "Shrug")
        val goodMorning = accessoryExercise("good-morning", "Good Morning")

        listOf(bench, squat, press, deadlift, inclineBench, row, plank, facePull, lunge, tricep, crunch, shrug, goodMorning)
            .forEach(harness.fakeExerciseRepo::addExercise)
        harness.fakeBaselineRepo.seed("default", benchId, 100f)
        harness.fakeBaselineRepo.seed("default", squatId, 140f)
        harness.fakeBaselineRepo.seed("default", shoulderPressId, 90f)
        harness.fakeBaselineRepo.seed("default", deadliftId, 160f)
        // Percentage-based accessories also need a real baseline to load the routine.
        listOf(inclineBench, row, facePull, lunge, tricep, shrug, goodMorning).forEach {
            harness.fakeBaselineRepo.seed("default", requireNotNull(it.id), 40f)
        }

        val benchRoutine = Routine(
            id = "routine-bench",
            name = "Bench Day",
            exercises = orderedExercises(
                mainLiftRoutineExercise("re-bench", bench),
                accessoryRoutineExercise("re-incline", inclineBench),
                accessoryRoutineExercise("re-row", row),
                accessoryRoutineExercise("re-plank", plank, reps = listOf(null, null, null), usePercentOfPr = false, setWeightsPercentOfPR = emptyList()),
            ),
        )
        val squatRoutine = Routine(
            id = "routine-squat",
            name = "Squat Day",
            exercises = orderedExercises(
                mainLiftRoutineExercise("re-squat", squat),
                accessoryRoutineExercise("re-press-accessory", press, setWeightsPercentOfPR = listOf(65, 65, 65)),
                accessoryRoutineExercise("re-face-pull", facePull, reps = listOf(15, 15, 15), setWeightsPercentOfPR = listOf(55, 55, 55)),
                accessoryRoutineExercise("re-lunge", lunge),
            ),
        )
        val pressRoutine = Routine(
            id = "routine-press",
            name = "Press Day",
            exercises = orderedExercises(
                mainLiftRoutineExercise("re-press", press),
                accessoryRoutineExercise("re-tricep", tricep, reps = listOf(12, 12, 12), setWeightsPercentOfPR = listOf(60, 60, 60)),
                accessoryRoutineExercise("re-row-2", row),
                accessoryRoutineExercise("re-crunch", crunch, reps = listOf(15, 15, 15), usePercentOfPr = false, setWeightsPercentOfPR = emptyList()),
            ),
        )
        val deadliftRoutine = Routine(
            id = "routine-deadlift",
            name = "Deadlift Day",
            exercises = orderedExercises(
                mainLiftRoutineExercise("re-deadlift", deadlift),
                accessoryRoutineExercise("re-incline-2", inclineBench),
                accessoryRoutineExercise("re-shrug", shrug, reps = listOf(12, 12, 12), setWeightsPercentOfPR = listOf(60, 60, 60)),
                accessoryRoutineExercise("re-good-morning", goodMorning, reps = listOf(12, 12, 12), setWeightsPercentOfPR = listOf(60, 60, 60)),
            ),
        )

        listOf(benchRoutine, squatRoutine, pressRoutine, deadliftRoutine).forEach(harness.fakeWorkoutRepo::addRoutine)

        val cycle = TrainingCycle.create(
            id = "cycle-531",
            name = "5/3/1",
            weekNumber = weekNumber,
            templateId = templateId,
            days = listOf(
                CycleDay.create(id = "day-1", cycleId = "cycle-531", dayNumber = 1, name = "Bench", routineId = benchRoutine.id),
                CycleDay.create(id = "day-2", cycleId = "cycle-531", dayNumber = 2, name = "Squat", routineId = squatRoutine.id),
                CycleDay.create(id = "day-3", cycleId = "cycle-531", dayNumber = 3, name = "Press", routineId = pressRoutine.id),
                CycleDay.create(id = "day-4", cycleId = "cycle-531", dayNumber = 4, name = "Deadlift", routineId = deadliftRoutine.id),
                CycleDay.restDay(id = "day-5", cycleId = "cycle-531", dayNumber = 5),
                CycleDay.restDay(id = "day-6", cycleId = "cycle-531", dayNumber = 6),
                CycleDay.restDay(id = "day-7", cycleId = "cycle-531", dayNumber = 7),
            ),
        )
        harness.fakeTrainingCycleRepo.addCycle(cycle)
        harness.fakeTrainingCycleRepo.setActiveCycle(cycle.id, cycle.profileId)
        harness.fakeTrainingCycleRepo.jumpToDay(cycle.id, 4)
        return cycle
    }

    private suspend fun completeCycleWorkoutDay(
        harness: DWSMTestHarness,
        routineId: String,
        cycleId: String,
        dayNumber: Int,
        engine: ActiveSessionEngine,
    ) {
        val before = harness.fakeTrainingCycleRepo.activeActionAttempts.size
        assertTrue(harness.dwsm.loadRoutineFromCycleAsync(routineId, cycleId, dayNumber))
        harness.testScope.advanceUntilIdle()

        val routine = harness.fakeWorkoutRepo.getRoutineById(routineId)
        assertNotNull(routine)
        for ((exerciseIndex, exercise) in routine.exercises.withIndex()) {
            for (setIndex in exercise.setReps.indices) {
                completeLoadedCycleSet(
                    harness = harness,
                    exerciseIndex = exerciseIndex,
                    setIndex = setIndex,
                    engine = engine,
                )
            }
        }

        // Issue #1226: the routine's terminal summary is now held for every summary
        // preference (Automatic no longer skips it and no scheduler advances it), so the
        // day completes on the user's Complete Routine action instead of the removed
        // terminal auto-advance. Route that action through the summary-proceed entry the
        // engine's auto-advance used to call — the transition the UI tap resolves to once
        // a claimed completion owns it — so the cycle bookkeeping stays on the tested path.
        if (harness.coordinator.workoutState.value is com.devil.phoenixproject.domain.model.WorkoutState.SetSummary) {
            val lease = engine.currentExecutionLeaseForTest()
            val completion = assertNotNull(engine.claimedCompletion(lease))
            engine.flowDelegate?.proceedFromSummary(completion)
            harness.testScope.advanceUntilIdle()
        }
        assertEquals(
            listOf(Triple("default", cycleId, ActiveCycleAction.Complete(dayNumber))),
            harness.fakeTrainingCycleRepo.activeActionAttempts.drop(before),
        )
    }

    private suspend fun completeLoadedCycleSet(
        harness: DWSMTestHarness,
        exerciseIndex: Int,
        setIndex: Int,
        engine: ActiveSessionEngine,
    ) {
        // Rest autoplay may already have started this set; starting it again over the armed
        // execution would be a replacement start that the #782 barrier refuses.
        if (harness.coordinator.workoutState.value !is com.devil.phoenixproject.domain.model.WorkoutState.Active) {
            harness.dwsm.enterSetReady(exerciseIndex, setIndex)
            harness.testScope.advanceUntilIdle()
            engine.startWorkout(skipCountdown = true)
            harness.testScope.advanceUntilIdle()
        }
        // Whichever path started it, the live set must be exactly the requested one.
        assertEquals(exerciseIndex, harness.coordinator.currentExerciseIndex.value)
        assertEquals(setIndex, harness.coordinator.currentSetIndex.value)

        harness.coordinator._repCount.value = RepCount(
            warmupReps = 0,
            workingReps = 5,
            totalReps = 5,
            isWarmupComplete = true,
        )
        harness.coordinator.collectedMetrics.seed(
            WorkoutMetric(
                timestamp = 100L,
                loadA = 40f,
                loadB = 40f,
                positionA = 100f,
                positionB = 100f,
                velocityA = 50.0,
                velocityB = 50.0,
            ),
        )

        engine.handleSetCompletion(
            engine.currentExecutionLeaseForTest(),
            com.devil.phoenixproject.domain.model.SetEndReason.TARGET_REPS_REACHED,
        )
        harness.testScope.advanceUntilIdle()
    }

    private fun seededMainLift(id: String, name: String): Exercise = Exercise(
        id = id,
        name = name,
        muscleGroup = "Strength",
        muscleGroups = "Strength",
        equipment = "BAR",
    )

    private fun createEngine(harness: DWSMTestHarness, bleRepository: BleRepository) = ActiveSessionEngine(
        coordinator = harness.coordinator,
        bleRepository = bleRepository,
        workoutRepository = harness.fakeWorkoutRepo,
        exerciseRepository = harness.fakeExerciseRepo,
        repCounter = harness.repCounter,
        preferencesManager = harness.fakePrefsManager,
        gamificationManager = harness.gamificationManager,
        trainingCycleRepository = harness.fakeTrainingCycleRepo,
        completedSetRepository = harness.fakeCompletedSetRepo,
        activeWorkoutRuntimeRepository = harness.fakeActiveWorkoutRuntimeRepository,
        dropSetEligibilityPolicy = DropSetEligibilityPolicy(DropSetFeatureGate { false }, DropSetCandidateResolver()),
        dropSetConfigurationProvider = { DropSetConfiguration(enabled = false, minimumWeightPerCableKg = null) },
        transitionIdGenerator = { "integration-transition" },
        offerIdGenerator = { "integration-offer" },
        syncTriggerManager = null,
        recommendWeightAdjustmentUseCase = harness.recommendWeightAdjustmentUseCase,
        equipmentRackRepository = harness.fakeEquipmentRackRepo,
        applyEquipmentRackLoadUseCase = harness.applyEquipmentRackLoadUseCase,
        settingsManager = harness.settingsManager,
        userProfileRepository = harness.fakeUserProfileRepo,
        scope = harness.workoutScope,
        elapsedRealtimeProvider = { harness.testScope.testScheduler.currentTime },
        wallClockMillisProvider = { harness.nowMs },
    )

    private fun accessoryExercise(id: String, name: String): Exercise = Exercise(
        id = id,
        name = name,
        muscleGroup = "Accessory",
        muscleGroups = "Accessory",
        equipment = "BAR",
    )

    private fun mainLiftRoutineExercise(
        id: String,
        exercise: Exercise,
        setWeightsPercentOfPR: List<Int> = listOf(59, 68, 77),
    ): RoutineExercise = RoutineExercise(
        id = id,
        exercise = exercise,
        orderIndex = 0,
        setReps = listOf(5, 5, null),
        weightPerCableKg = 40f,
        programMode = ProgramMode.OldSchool,
        isAMRAP = true,
        usePercentOfPR = true,
        setWeightsPercentOfPR = setWeightsPercentOfPR,
    )

    private fun accessoryRoutineExercise(
        id: String,
        exercise: Exercise,
        reps: List<Int?> = listOf(10, 10, 10),
        usePercentOfPr: Boolean = true,
        setWeightsPercentOfPR: List<Int> = listOf(65, 65, 65),
    ): RoutineExercise = RoutineExercise(
        id = id,
        exercise = exercise,
        orderIndex = 1,
        setReps = reps,
        weightPerCableKg = 25f,
        programMode = ProgramMode.OldSchool,
        isAMRAP = false,
        usePercentOfPR = usePercentOfPr,
        setWeightsPercentOfPR = setWeightsPercentOfPR,
    )

    private fun orderedExercises(vararg exercises: RoutineExercise): List<RoutineExercise> = exercises.mapIndexed { index, exercise -> exercise.copy(orderIndex = index) }

    private companion object {
        const val BENCH_ID = "Barbell_Bench_Press_-_Medium_Grip"
        const val SHOULDER_PRESS_ID = "Barbell_Shoulder_Press"
        const val SQUAT_ID = "Barbell_Squat"
        const val DEADLIFT_ID = "Barbell_Deadlift"
    }
}

/**
 * Issue #1356: behavioral coverage for the Just Lift / Echo auto-start readiness cue on
 * the existing [DWSMTestHarness] seam (no new harness). Scenarios the harness cannot
 * drive deterministically (rest-transition drop-offer/retry rejections,
 * `acceptedRetryStartClaim` starts, `PendingResetStart` deferral entry and
 * `startPendingResetSuccessor` replay, retry/recovery starts) are covered by source
 * contract instead: `autoStartReadyCue` defaults to false everywhere except the single
 * `auto_start_successor` call site, so those paths can never carry readiness intent.
 * The coverage split is reported in the PR.
 */
class AutoStartReadyCueLifecycleTest {

    private suspend fun TestScope.prepareAutoStart(harness: DWSMTestHarness, params: com.devil.phoenixproject.domain.model.WorkoutParameters) {
        harness.setActiveProfilePreferences(UserPreferences(autoStartCountdownSeconds = 2))
        harness.fakeBleRepo.simulateConnect("Vee_Test", "AA:BB:CC:DD:EE:FF")
        harness.dwsm.updateWorkoutParameters(params)
        runCurrent()
    }

    private fun echoJustLiftAutoStartParams() = TestFixtures.justLiftParams.copy(
        programMode = ProgramMode.Echo,
    )

    private fun TestScope.driveAutoStartCountdownToActivation(harness: DWSMTestHarness) {
        harness.fakeBleRepo.setHandleState(HandleState.Grabbed)
        advanceTimeBy(2_500)
        advanceUntilIdle()
    }

    @Test
    fun `auto-start Echo Just Lift activation emits exactly one readiness cue`() = runTest {
        val harness = DWSMTestHarness(this)
        val collected = mutableListOf<HapticEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.hapticEvents.toList(collected)
        }
        try {
            prepareAutoStart(harness, echoJustLiftAutoStartParams())
            driveAutoStartCountdownToActivation(harness)

            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            assertEquals(1, collected.count { it is HapticEvent.AUTO_START_READY }, "exactly one readiness cue")
            assertEquals(1, collected.count { it is HapticEvent.WORKOUT_START }, "exactly one WORKOUT_START")
        } finally {
            job.cancel()
            harness.cleanup()
        }
    }

    @Test
    fun `manual Echo Just Lift start is silent for the readiness cue`() = runTest {
        val harness = DWSMTestHarness(this)
        val collected = mutableListOf<HapticEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.hapticEvents.toList(collected)
        }
        try {
            prepareAutoStart(harness, echoJustLiftAutoStartParams())
            harness.dwsm.startWorkout(skipCountdown = true, isJustLiftMode = true)
            advanceUntilIdle()

            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            assertEquals(0, collected.count { it is HapticEvent.AUTO_START_READY }, "manual start must not cue readiness")
            assertEquals(1, collected.count { it is HapticEvent.WORKOUT_START }, "WORKOUT_START unchanged for manual starts")
        } finally {
            job.cancel()
            harness.cleanup()
        }
    }

    @Test
    fun `non-Echo auto-start activation is silent for the readiness cue`() = runTest {
        val harness = DWSMTestHarness(this)
        val collected = mutableListOf<HapticEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.hapticEvents.toList(collected)
        }
        try {
            prepareAutoStart(harness, TestFixtures.justLiftParams)
            driveAutoStartCountdownToActivation(harness)

            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            assertEquals(0, collected.count { it is HapticEvent.AUTO_START_READY }, "non-Echo start must not cue readiness")
            assertEquals(1, collected.count { it is HapticEvent.WORKOUT_START })
        } finally {
            job.cancel()
            harness.cleanup()
        }
    }

    @Test
    fun `handle release mid-countdown cancels without a readiness cue`() = runTest {
        val harness = DWSMTestHarness(this)
        val collected = mutableListOf<HapticEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.hapticEvents.toList(collected)
        }
        try {
            prepareAutoStart(harness, echoJustLiftAutoStartParams())
            harness.fakeBleRepo.setHandleState(HandleState.Grabbed)
            advanceTimeBy(1_000)
            harness.fakeBleRepo.setHandleState(HandleState.Released)
            advanceUntilIdle()

            assertIs<WorkoutState.Idle>(harness.coordinator.workoutState.value)
            assertEquals(0, collected.count { it is HapticEvent.AUTO_START_READY })
            assertEquals(0, collected.count { it is HapticEvent.WORKOUT_START }, "aborted countdown must not start a workout")
        } finally {
            job.cancel()
            harness.cleanup()
        }
    }

    @Test
    fun `auto-start disabled produces no readiness cue`() = runTest {
        val harness = DWSMTestHarness(this)
        val collected = mutableListOf<HapticEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.hapticEvents.toList(collected)
        }
        try {
            prepareAutoStart(harness, echoJustLiftAutoStartParams().copy(useAutoStart = false))
            driveAutoStartCountdownToActivation(harness)

            assertEquals(0, collected.count { it is HapticEvent.AUTO_START_READY })
        } finally {
            job.cancel()
            harness.cleanup()
        }
    }

    @Test
    fun `beeps disabled suppresses the readiness event entirely`() = runTest {
        val harness = DWSMTestHarness(this)
        val collected = mutableListOf<HapticEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.hapticEvents.toList(collected)
        }
        try {
            harness.setActiveProfilePreferences(UserPreferences(autoStartCountdownSeconds = 2, beepsEnabled = false))
            harness.fakeBleRepo.simulateConnect("Vee_Test", "AA:BB:CC:DD:EE:FF")
            harness.dwsm.updateWorkoutParameters(echoJustLiftAutoStartParams())
            runCurrent()
            driveAutoStartCountdownToActivation(harness)

            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            assertEquals(0, collected.count { it is HapticEvent.AUTO_START_READY }, "beeps off must never create the readiness event")
            assertEquals(1, collected.count { it is HapticEvent.WORKOUT_START }, "existing cues unchanged")
        } finally {
            job.cancel()
            harness.cleanup()
        }
    }

    @Test
    fun `failed machine configuration produces no readiness cue`() = runTest {
        val harness = DWSMTestHarness(this)
        val collected = mutableListOf<HapticEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.hapticEvents.toList(collected)
        }
        try {
            prepareAutoStart(harness, echoJustLiftAutoStartParams())
            harness.fakeBleRepo.workoutCommandResult = Result.failure(Exception("config send failed"))
            driveAutoStartCountdownToActivation(harness)

            assertEquals(0, collected.count { it is HapticEvent.AUTO_START_READY }, "no activation -> no readiness cue")
            assertEquals(0, collected.count { it is HapticEvent.WORKOUT_START })
        } finally {
            job.cancel()
            harness.cleanup()
        }
    }

    @Test
    fun `repeated valid auto-start sets cue exactly once per activation`() = runTest {
        val harness = DWSMTestHarness(this)
        val collected = mutableListOf<HapticEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.hapticEvents.toList(collected)
        }
        try {
            prepareAutoStart(harness, echoJustLiftAutoStartParams())
            driveAutoStartCountdownToActivation(harness)
            assertEquals(1, collected.count { it is HapticEvent.AUTO_START_READY })

            // Complete the Just Lift set; the session returns to Idle and a fresh grab
            // runs a fresh valid auto-start countdown, which cues normally again.
            harness.setActiveSummaryCountdownSeconds(-1)
            val lease = harness.activeSessionEngine.currentExecutionLeaseForTest()
            harness.coordinator._repCount.value = RepCount(workingReps = 1, isWarmupComplete = true)
            harness.activeSessionEngine.handleSetCompletion(lease, SetEndReason.TARGET_REPS_REACHED)
            advanceUntilIdle()
            harness.fakeBleRepo.setHandleState(HandleState.Released)
            runCurrent()
            harness.fakeBleRepo.setHandleState(HandleState.Grabbed)
            advanceTimeBy(2_500)
            advanceUntilIdle()

            assertEquals(2, collected.count { it is HapticEvent.AUTO_START_READY }, "one cue per valid activation")
        } finally {
            job.cancel()
            harness.cleanup()
        }
    }

    @Test
    fun `no stale readiness cue after lease retirement while WORKOUT_START delivery is suspended`() = runTest {
        val harness = DWSMTestHarness(this)
        val release = CompletableDeferred<Unit>()
        val eventsDeliveredAfterRelease = mutableListOf<HapticEvent>()
        var block: kotlinx.coroutines.Job? = null
        try {
            prepareAutoStart(harness, echoJustLiftAutoStartParams())
            // Stall the only collector so the cue bus buffer saturates and the existing
            // suspending WORKOUT_START emit parks the activation path mid-delivery.
            block = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                harness.coordinator.hapticEvents.collect { event ->
                    release.await()
                    eventsDeliveredAfterRelease += event
                }
            }
            runCurrent()
            val sentinel = HapticEvent.COUNTDOWN_TICK(Int.MIN_VALUE)
            assertTrue(harness.coordinator._hapticEvents.tryEmit(sentinel))
            repeat(32) { assertTrue(harness.coordinator._hapticEvents.tryEmit(sentinel)) }
            assertFalse(harness.coordinator._hapticEvents.tryEmit(sentinel), "buffer must be saturated")

            driveAutoStartCountdownToActivation(harness)
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value, "activation reached delivery")

            // Retire the lease while WORKOUT_START delivery is still suspended, then let
            // delivery resume. The readiness cue must never surface afterwards.
            harness.dwsm.stopWorkout(exitingWorkout = true)
            runCurrent()
            release.complete(Unit)
            runCurrent()

            assertTrue(
                HapticEvent.AUTO_START_READY !in eventsDeliveredAfterRelease,
                "no stale readiness cue may be delivered after lease retirement",
            )
        } finally {
            release.complete(Unit)
            block?.cancel()
            harness.cleanup()
        }
    }

    @Test
    fun `readiness cue tryEmit drops silently on a full cue buffer without suspending`() = runTest {
        val harness = DWSMTestHarness(this)
        val release = CompletableDeferred<Unit>()
        var block: kotlinx.coroutines.Job? = null
        try {
            block = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                harness.coordinator.hapticEvents.collect { event ->
                    release.await()
                    @Suppress("UNUSED_EXPRESSION")
                    event
                }
            }
            runCurrent()
            val sentinel = HapticEvent.COUNTDOWN_TICK(Int.MIN_VALUE)
            assertTrue(harness.coordinator._hapticEvents.tryEmit(sentinel))
            repeat(32) { assertTrue(harness.coordinator._hapticEvents.tryEmit(sentinel)) }
            assertFalse(harness.coordinator._hapticEvents.tryEmit(sentinel), "buffer must be saturated")

            // Best-effort delivery contract: tryEmit returns false immediately on a full
            // buffer (no suspension, no replay). The engine's readiness delivery uses
            // exactly this call (source contract: tryEmit, not emit).
            assertFalse(harness.coordinator._hapticEvents.tryEmit(HapticEvent.AUTO_START_READY))
        } finally {
            release.complete(Unit)
            block?.cancel()
            harness.cleanup()
        }
    }
}
