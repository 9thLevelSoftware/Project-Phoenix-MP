package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.ble.BluetoothReadiness
import com.devil.phoenixproject.data.ble.CompositionAdvertisement
import com.devil.phoenixproject.data.ble.CompositionGattFake
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.ble.HrmCapabilityState
import com.devil.phoenixproject.data.ble.HrmSettingsKeys
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.WorkoutStateFixtures
import com.devil.phoenixproject.util.BleConstants
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.ExperimentalUuidApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout

/**
 * Tests for Plan 41-01: Routine Auto-Start & Timer Controls.
 *
 * Section A tests validate the manager-level prerequisites that the
 * RoutineOverviewScreen LaunchedEffect checks before auto-starting.
 *
 * Section B tests validate exercise timer pause/resume/reset via
 * ActiveSessionEngine methods (pure state manipulation, no BLE).
 *
 * Each test calls harness.cleanup() before exiting to prevent
 * UncompletedCoroutinesError from DWSM's long-running init collectors.
 */
class DWSMAutoStartAndTimerTest {

    @OptIn(ExperimentalUuidApi::class)
    @Test
    fun pendingScanDoesNotDelayMachineAndNextSetReceivesOnlyLiveMeasurements() = runTest {
        val saved = CompositionAdvertisement(name = "HRM-Test", uuids = listOf(BleConstants.Hrm.HR_SERVICE_UUID))
        val other = CompositionAdvertisement(id = "00000000-0000-0000-0000-0000000000aa", name = saved.name, uuids = saved.uuids)
        val peripheral = CompositionGattFake(saved, StandardTestDispatcher(testScheduler))
        val miss = CompletableDeferred<Unit>()
        val available = CompletableDeferred<Unit>()
        var scans = 0
        var scanning = false
        val connectedIds = mutableListOf<String>()
        val sensor = HrmBleManager(
            settings = MapSettings().apply {
                putString(HrmSettingsKeys.KEY_HRM_REMEMBERED_ADDRESS, saved.identifier.toString())
                putString(HrmSettingsKeys.KEY_HRM_REMEMBERED_NAME, "HRM-Test")
            },
            scope = backgroundScope,
            bluetoothReadiness = BluetoothReadiness { true },
            advertisements = {
                flow {
                    scanning = true
                    try {
                        if (++scans == 1) miss.await() else {
                            available.await()
                            emit(other)
                            emit(saved)
                        }
                    } finally {
                        scanning = false
                    }
                }
            },
            createPeripheral = { connectedIds += it.identifier.toString(); peripheral },
        )
        var requests = 0
        val harness = DWSMTestHarness(this, hrmBleManager = sensor, onRoutineBoundary = {
            requests++
            sensor.requestRoutineBoundaryReconnect()
        })
        try {
            advanceUntilIdle()
            val routine = WorkoutStateFixtures.createTestRoutine()
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            harness.dwsm.enterRoutineOverview(routine)
            runCurrent()
            val overview = assertIs<RoutineFlowState.Overview>(harness.coordinator.routineFlowState.value)
            assertTrue(harness.dwsm.launchOverviewExercise(overview.routine, 0, 25f, 10, autoStart = true))
            runCurrent()
            assertEquals(1, requests)
            assertEquals(1, scans)
            harness.dwsm.startWorkout(skipCountdown = false)
            runCurrent()
            assertIs<WorkoutState.Countdown>(harness.coordinator.workoutState.value)
            assertEquals(2, requests)
            advanceTimeBy(5_000)
            runCurrent()
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            assertTrue(scanning, "The first scan must still be suspended when the machine starts")
            assertEquals(0, peripheral.connectCalls)
            assertNull(sensor.hrMeasurement.value)
            miss.complete(Unit)
            runCurrent()

            harness.dwsm.stopAndReturnToSetReady()
            advanceUntilIdle()
            assertIs<WorkoutState.Idle>(harness.coordinator.workoutState.value)
            harness.dwsm.setReadySkip()
            assertEquals(2, requests, "Generic ready navigation and skipping do not request a scan")
            harness.dwsm.startSetFromReady()
            runCurrent()
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            assertEquals(3, requests)
            assertEquals(2, scans)
            val recording = assertNotNull(sensor.currentRecordingSessionId)
            available.complete(Unit)
            runCurrent()
            assertTrue(sensor.isConnected.value)
            assertEquals(listOf(saved.identifier.toString()), connectedIds)
            // Connected precedes the asynchronous battery probe and HR subscription.
            withTimeout(1_000) { sensor.capabilities.first { it.standardHr == HrmCapabilityState.WAITING_FIRST_SAMPLE } }
            assertNull(sensor.hrMeasurement.value)
            peripheral.notify(BleConstants.Hrm.hrMeasurementCharacteristic, byteArrayOf(0, 92))
            runCurrent()
            assertEquals(92, sensor.hrMeasurement.value?.hr)
            assertEquals(recording, sensor.currentRecordingSessionId)
            assertEquals(92, sensor.getSessionSummary(recording)?.avgHeartRateBpm)
        } finally {
            harness.cleanup()
            sensor.shutdown()
        }
    }

    @Test
    fun acceptedRoutineSetRequestsBoundaryCheck() = runTest {
        var requests = 0
        val harness = DWSMTestHarness(this, onRoutineBoundary = { requests++ })
        try {
            advanceUntilIdle()
            val routine = WorkoutStateFixtures.createTestRoutine()
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            harness.dwsm.loadRoutine(routine)
            advanceUntilIdle()
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()
            assertEquals(1, requests)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun rejectedRoutineSetDoesNotRequestBoundaryCheck() = runTest {
        var requests = 0
        val harness = DWSMTestHarness(this, onRoutineBoundary = { requests++ })
        try {
            advanceUntilIdle()
            val routine = WorkoutStateFixtures.createTestRoutine()
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.dwsm.loadRoutine(routine)
            advanceUntilIdle()
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()
            assertEquals(0, requests)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun justLiftWithLoadedRoutineDoesNotRequestBoundaryCheck() = runTest {
        var requests = 0
        val harness = DWSMTestHarness(this, onRoutineBoundary = { requests++ })
        try {
            advanceUntilIdle()
            val routine = WorkoutStateFixtures.createTestRoutine()
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            harness.dwsm.loadRoutine(routine)
            advanceUntilIdle()
            harness.dwsm.startWorkout(skipCountdown = true, isJustLiftMode = true)
            advanceUntilIdle()
            assertEquals(0, requests)
        } finally {
            harness.cleanup()
        }
    }

    // ===== A. Auto-Start Routine Prerequisites =====

    @Test
    fun autoStart_enterSetReadyWithAdjustments_setsSetReadyState() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(
            weightKg = 30f,
            repsPerSet = 10,
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // Simulate what the auto-start LaunchedEffect does:
        // enterSetReadyWithAdjustments(0, 0, firstWeight, firstReps)
        val firstExercise = routine.exercises[0]
        val initialWeight = firstExercise.setWeightsPerCableKg.firstOrNull() ?: firstExercise.weightPerCableKg
        val initialReps = firstExercise.setReps.firstOrNull() ?: 10
        harness.dwsm.enterSetReadyWithAdjustments(0, 0, initialWeight, initialReps)

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(
            state,
            "enterSetReadyWithAdjustments should transition to SetReady",
        )
        assertEquals(0, state.exerciseIndex, "Should be at exercise 0")
        assertEquals(0, state.setIndex, "Should be at set 0")
        assertEquals(
            initialWeight,
            state.adjustedWeight,
            "SetReady weight should match first exercise weight",
        )
        assertEquals(
            initialReps,
            state.adjustedReps,
            "SetReady reps should match first exercise reps",
        )
        harness.cleanup()
    }

    @Test
    fun autoStart_emptyRoutine_noExercisesToStart() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle() // Let init block settle

        // Create an empty routine (no exercises)
        val emptyRoutine = com.devil.phoenixproject.domain.model.Routine(
            id = "empty-routine",
            name = "Empty Routine",
            exercises = emptyList(),
        )

        harness.dwsm.loadRoutine(emptyRoutine)
        advanceUntilIdle()

        // The auto-start LaunchedEffect checks routine.exercises.isNotEmpty() —
        // with empty exercises, it stays on overview. Verify the routine loaded
        // but has no exercises to auto-start from.
        val loaded = harness.dwsm.coordinator.loadedRoutine.value
        assertTrue(
            loaded == null || loaded.exercises.isEmpty(),
            "Empty routine should have no exercises to auto-start",
        )
        harness.cleanup()
    }

    @Test
    fun autoStart_hasResumableProgress_returnsTrue_blocksAutoStart() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine(setsPerExercise = 3)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // Simulate mid-routine progress: exercise 0, set 1 (not first set)
        harness.dwsm.enterSetReady(0, 1)

        // hasResumableProgress should return true — auto-start should be blocked
        assertTrue(
            harness.dwsm.hasResumableProgress(routine.id),
            "hasResumableProgress should return true when partially through a routine",
        )
        harness.cleanup()
    }

    @Test
    fun autoStart_noResumableProgress_returnsFalse_allowsAutoStart() = runTest {
        val harness = DWSMTestHarness(this)
        val routine = WorkoutStateFixtures.createTestRoutine()
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle() // Let init block settle

        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        // No sets started yet — hasResumableProgress should return false
        assertFalse(
            harness.dwsm.hasResumableProgress(routine.id),
            "hasResumableProgress should return false with no progress",
        )
        harness.cleanup()
    }

    @Test
    fun autoStart_prefDisabled_autoStartRoutineDefaultsFalse() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle() // Let init block settle

        // Default preferences should have autoStartRoutine = false
        val prefs = harness.fakePrefsManager.preferencesFlow.value
        assertFalse(
            prefs.autoStartRoutine,
            "autoStartRoutine should default to false (user must opt in)",
        )
        harness.cleanup()
    }

    // ===== B. Exercise Timer Controls =====

    @Test
    fun exerciseTimer_pauseSuspendsCountdown() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle() // Let init block settle

        // Simulate an active timer by setting state directly on coordinator
        harness.coordinator.exerciseTimerOriginalDuration = 30
        harness.coordinator._timedExerciseRemainingSeconds.value = 25
        harness.coordinator._isExerciseTimerPaused.value = false

        // Pause
        harness.activeSessionEngine.pauseExerciseTimer()

        assertTrue(
            harness.coordinator.isExerciseTimerPaused.value,
            "isExerciseTimerPaused should be true after pause",
        )
        // Remaining seconds unchanged by pause itself
        assertEquals(
            25,
            harness.coordinator.timedExerciseRemainingSeconds.value,
            "Remaining seconds should not change on pause (only flag set)",
        )
        harness.cleanup()
    }

    @Test
    fun exerciseTimer_resumeContinuesFromPausedPosition() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle() // Let init block settle

        // Set up a paused timer
        harness.coordinator.exerciseTimerOriginalDuration = 30
        harness.coordinator._timedExerciseRemainingSeconds.value = 18
        harness.coordinator._isExerciseTimerPaused.value = true

        // Resume
        harness.activeSessionEngine.resumeExerciseTimer()

        assertFalse(
            harness.coordinator.isExerciseTimerPaused.value,
            "isExerciseTimerPaused should be false after resume",
        )
        assertEquals(
            18,
            harness.coordinator.timedExerciseRemainingSeconds.value,
            "Remaining seconds should be preserved at paused value after resume",
        )
        harness.cleanup()
    }

    @Test
    fun exerciseTimer_resetReturnsToOriginalDuration() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle() // Let init block settle

        // Set up a partially-elapsed timer
        harness.coordinator.exerciseTimerOriginalDuration = 30
        harness.coordinator._timedExerciseRemainingSeconds.value = 12
        harness.coordinator._isExerciseTimerPaused.value = true

        // Reset
        harness.activeSessionEngine.resetExerciseTimer()

        assertFalse(
            harness.coordinator.isExerciseTimerPaused.value,
            "Reset should unpause the timer",
        )
        assertEquals(
            30,
            harness.coordinator.timedExerciseRemainingSeconds.value,
            "Remaining seconds should be reset to original duration",
        )
        harness.cleanup()
    }

    @Test
    fun exerciseTimer_pauseNoOpWhenTimerNull() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle() // Let init block settle

        // No active timer (timedExerciseRemainingSeconds is null by default)
        assertNull(
            harness.coordinator.timedExerciseRemainingSeconds.value,
            "Timer should be null when no timed exercise is active",
        )

        // Pause should be a no-op
        harness.activeSessionEngine.pauseExerciseTimer()

        assertFalse(
            harness.coordinator.isExerciseTimerPaused.value,
            "Pause should be no-op when no timer is active",
        )
        harness.cleanup()
    }

    @Test
    fun exerciseTimer_resumeNoOpWhenTimerNull() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle() // Let init block settle

        // No active timer
        harness.activeSessionEngine.resumeExerciseTimer()

        assertFalse(
            harness.coordinator.isExerciseTimerPaused.value,
            "Resume should be no-op when no timer is active",
        )
        harness.cleanup()
    }

    @Test
    fun exerciseTimer_resetNoOpWhenTimerNull() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle() // Let init block settle

        harness.coordinator.exerciseTimerOriginalDuration = 30
        // But timedExerciseRemainingSeconds is null → no active timer

        harness.activeSessionEngine.resetExerciseTimer()

        assertNull(
            harness.coordinator.timedExerciseRemainingSeconds.value,
            "Reset should be no-op when timedExerciseRemainingSeconds is null",
        )
        harness.cleanup()
    }

    @Test
    fun exerciseTimer_resetNoOpWhenOriginalDurationZero() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle() // Let init block settle

        harness.coordinator.exerciseTimerOriginalDuration = 0
        harness.coordinator._timedExerciseRemainingSeconds.value = 5

        harness.activeSessionEngine.resetExerciseTimer()

        // Should be no-op because originalDuration is 0
        assertEquals(
            5,
            harness.coordinator.timedExerciseRemainingSeconds.value,
            "Reset should be no-op when original duration is 0",
        )
        harness.cleanup()
    }

    @Test
    fun exerciseTimer_pauseResumeResetSequence() = runTest {
        val harness = DWSMTestHarness(this)
        advanceUntilIdle() // Let init block settle

        // Set up timer
        harness.coordinator.exerciseTimerOriginalDuration = 60
        harness.coordinator._timedExerciseRemainingSeconds.value = 60

        // Pause
        harness.activeSessionEngine.pauseExerciseTimer()
        assertTrue(harness.coordinator.isExerciseTimerPaused.value)
        assertEquals(60, harness.coordinator.timedExerciseRemainingSeconds.value)

        // Simulate time passing while paused (remaining won't change since loop isn't running)
        // Manually set remaining to simulate partial countdown before pause
        harness.coordinator._timedExerciseRemainingSeconds.value = 40

        // Resume from 40
        harness.activeSessionEngine.resumeExerciseTimer()
        assertFalse(harness.coordinator.isExerciseTimerPaused.value)
        assertEquals(40, harness.coordinator.timedExerciseRemainingSeconds.value)

        // Simulate more countdown
        harness.coordinator._timedExerciseRemainingSeconds.value = 15

        // Reset back to 60
        harness.activeSessionEngine.resetExerciseTimer()
        assertFalse(harness.coordinator.isExerciseTimerPaused.value)
        assertEquals(
            60,
            harness.coordinator.timedExerciseRemainingSeconds.value,
            "Full pause→resume→reset cycle should end at original duration",
        )
        harness.cleanup()
    }
}
