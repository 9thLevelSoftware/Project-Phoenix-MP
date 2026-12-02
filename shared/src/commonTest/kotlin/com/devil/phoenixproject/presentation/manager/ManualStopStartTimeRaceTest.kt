package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.HrMeasurement
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.SessionTiming
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.FakeDataBackupManager
import com.devil.phoenixproject.util.DataBackupManager
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The "1970" bug: the manual-stop save with no current lease runs in a launched
 * continuation, after a suspension. It read `coordinator.workoutStartTime` there, so a reset
 * that landed first (clearSharedStateForNewWorkout, a routine start) made it save
 * `timestamp = 0` and `duration = now - 0`, which the push sent as a 1970 workout lasting
 * ~56 years. The timing is now read at Stop and resolved through [SessionTiming].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ManualStopStartTimeRaceTest {
    private fun routine() = Routine(
        id = "race-routine",
        name = "Race",
        exercises = listOf(
            RoutineExercise(
                id = "rex-1",
                exercise = Exercise(
                    id = "ex-1",
                    name = "Cable Row",
                    muscleGroup = "Back",
                    muscleGroups = "Back",
                    equipment = "Cable",
                ),
                orderIndex = 0,
                setReps = listOf(8, 8),
                weightPerCableKg = 40f,
                programMode = ProgramMode.OldSchool,
            ),
        ),
    )

    private suspend fun TestScope.startRoutineSet(harness: DWSMTestHarness) {
        harness.fakeUserProfileRepo.seedReadyProfileForTest(OWNER, name = "Owner")
        harness.fakeUserProfileRepo.emitReadyForTest(OWNER)
        advanceUntilIdle()
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.dwsm.loadRoutineAsync(routine())
        advanceUntilIdle()
        harness.dwsm.startWorkout(skipCountdown = true)
        advanceUntilIdle()
    }

    /** Leaves the engine with no current lease, the state the legacy manual-stop save runs in. */
    private suspend fun TestScope.runASetThenEndTheWorkout(harness: DWSMTestHarness) {
        startRoutineSet(harness)
        harness.coordinator._repCount.value = RepCount(workingReps = 8, totalReps = 8, isWarmupComplete = true)
        harness.activeSessionEngine.handleSetCompletion(
            harness.activeSessionEngine.currentExecutionLeaseForTest(),
            SetEndReason.TARGET_REPS_REACHED,
        )
        advanceUntilIdle()
        harness.dwsm.stopWorkout(exitingWorkout = true)
        advanceUntilIdle()
        assertTrue(
            runCatching { harness.activeSessionEngine.currentExecutionLeaseForTest() }.isFailure,
            "the legacy manual-stop save only runs without a current lease",
        )
        harness.coordinator.collectedMetrics.clear()
    }

    @Test
    fun standaloneManualStopExportsTheCommittedSessionOnceUsingTheSettingAtStop() = runTest {
        val exports = mutableListOf<String?>()
        lateinit var harness: DWSMTestHarness
        val backup = object : DataBackupManager by FakeDataBackupManager() {
            override suspend fun exportSession(sessionId: String): Result<String> {
                exports += harness.fakeWorkoutRepo.getSession(sessionId)?.id
                return Result.success("test-backup")
            }
        }
        harness = DWSMTestHarness(this, dataBackupManager = backup)
        try {
            runASetThenEndTheWorkout(harness)
            harness.fakePrefsManager.setAutoBackupEnabled(true)
            harness.coordinator._repCount.value = RepCount(workingReps = REPS, totalReps = REPS)
            val commitGate = kotlinx.coroutines.CompletableDeferred<Unit>()
            var enteredCommit = false
            harness.fakeWorkoutRepo.beforeSaveSession = {
                enteredCommit = true
                commitGate.await()
            }
            harness.dwsm.stopWorkout()
            harness.fakePrefsManager.setAutoBackupEnabled(false)
            advanceUntilIdle()
            assertTrue(enteredCommit)
            assertTrue(exports.isEmpty())
            commitGate.complete(Unit)
            advanceUntilIdle()

            val saved = harness.fakeWorkoutRepo.allSessions().single { it.totalReps == REPS }
            assertEquals(null, saved.routineSessionId)
            assertEquals(listOf<String?>(saved.id), exports)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun standaloneSnapshotStillExportsTheCommittedSet() = runTest {
        val backup = FakeDataBackupManager()
        val harness = DWSMTestHarness(this, dataBackupManager = backup)
        try {
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            harness.startCableSet(targetReps = REPS)
            harness.fakePrefsManager.setAutoBackupEnabled(true)
            harness.coordinator._repCount.value = RepCount(workingReps = REPS, isWarmupComplete = true)
            val lease = harness.activeSessionEngine.currentExecutionLeaseForTest()
            harness.activeSessionEngine.handleSetCompletion(lease, SetEndReason.TARGET_REPS_REACHED)
            advanceUntilIdle()

            val saved = harness.fakeWorkoutRepo.allSessions().single { it.id == lease.sessionId }
            assertEquals(null, saved.routineSessionId)
            assertEquals(saved.id, backup.lastExportedSessionId)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun disabledManualStopDoesNotExportWhenEnabledBeforeCommit() = runTest {
        val backup = FakeDataBackupManager()
        val harness = DWSMTestHarness(this, dataBackupManager = backup)
        try {
            runASetThenEndTheWorkout(harness)
            harness.fakePrefsManager.setAutoBackupEnabled(false)
            harness.coordinator._repCount.value = RepCount(workingReps = REPS, totalReps = REPS)
            harness.dwsm.stopWorkout()
            harness.fakePrefsManager.setAutoBackupEnabled(true)
            advanceUntilIdle()

            val saved = harness.fakeWorkoutRepo.allSessions().single { it.totalReps == REPS }
            assertEquals(null, saved.routineSessionId)
            assertEquals(null, backup.lastExportedSessionId)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun routineManualStopDoesNotExportAnIndividualSet() = runTest {
        val backup = FakeDataBackupManager()
        val harness = DWSMTestHarness(this, dataBackupManager = backup)
        try {
            runASetThenEndTheWorkout(harness)
            harness.fakePrefsManager.setAutoBackupEnabled(true)
            harness.coordinator.currentRoutineSessionId = "manual-routine"
            harness.coordinator._repCount.value = RepCount(workingReps = REPS, totalReps = REPS)
            harness.dwsm.stopWorkout()
            advanceUntilIdle()

            val saved = harness.fakeWorkoutRepo.allSessions().single { it.totalReps == REPS }
            assertEquals("manual-routine", saved.routineSessionId)
            assertEquals(null, backup.lastExportedSessionId)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun abortedManualCommitDoesNotExport() = runTest {
        val backup = FakeDataBackupManager()
        val harness = DWSMTestHarness(this, dataBackupManager = backup)
        try {
            runASetThenEndTheWorkout(harness)
            harness.fakePrefsManager.setAutoBackupEnabled(true)
            harness.coordinator._repCount.value = RepCount(workingReps = REPS, totalReps = REPS)
            var attempted = false
            harness.fakeWorkoutRepo.beforeSaveSession = {
                attempted = true
                throw CancellationException("abort before session insert")
            }
            harness.dwsm.stopWorkout()
            advanceUntilIdle()

            assertTrue(attempted)
            assertTrue(harness.fakeWorkoutRepo.allSessions().none { it.totalReps == REPS })
            assertEquals(null, backup.lastExportedSessionId)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun manualStopWithoutALeasePreservesTheRecordedPolarSummary() = runTest {
        val hrmManager = HrmBleManager(scope = backgroundScope)
        val harness = DWSMTestHarness(this, hrmBleManager = hrmManager)
        try {
            runASetThenEndTheWorkout(harness)
            hrmManager.startSessionRecording("manual-polar", phase = "WORKING_SET")
            hrmManager.processRrIntervals(HrMeasurement(120, true, rrIntervalsMs = listOf(500.0)))
            hrmManager.processRrIntervals(HrMeasurement(100, true, rrIntervalsMs = listOf(600.0)))
            harness.coordinator._repCount.value = RepCount(workingReps = REPS, totalReps = REPS, isWarmupComplete = true)
            harness.coordinator.workoutStartTime = harness.nowMs - 10_000

            harness.dwsm.stopWorkout()
            advanceUntilIdle()

            val saved = harness.fakeWorkoutRepo.allSessions().single { it.totalReps == REPS }
            assertEquals(110, saved.avgHeartRateBpm)
            assertEquals(120, saved.maxHeartRateBpm)
            assertEquals(100, saved.minHeartRateBpm)
            assertEquals(550f, saved.avgRrIntervalMs)
            assertEquals(100f, saved.rmssdMs)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun aResetDuringTheInFlightManualStopSaveKeepsTheRealStartAndDuration() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            runASetThenEndTheWorkout(harness)
            val start = harness.nowMs - 10_000
            harness.coordinator._repCount.value = RepCount(workingReps = REPS, totalReps = REPS, isWarmupComplete = true)
            harness.coordinator.workoutStartTime = start
            harness.coordinator.warmupCompleteTimeMs = 0L

            harness.dwsm.stopWorkout()
            // The reset lands before the launched save continuation runs.
            harness.coordinator.workoutStartTime = 0L
            harness.coordinator.warmupCompleteTimeMs = 0L
            advanceUntilIdle()

            val saved = harness.fakeWorkoutRepo.allSessions().single { it.totalReps == REPS }
            assertEquals(start, saved.timestamp, "the start must be the one read at Stop, not the reset value")
            assertTrue(saved.duration in 10_000L..(harness.nowMs - start), "duration was ${saved.duration}")
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun aManualStopWithRepsButNoStartSavesAPlausibleStartAndNoFabricatedDuration() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            runASetThenEndTheWorkout(harness)
            harness.coordinator._repCount.value = RepCount(workingReps = REPS, totalReps = REPS, isWarmupComplete = true)
            harness.coordinator.workoutStartTime = 0L
            harness.coordinator.warmupCompleteTimeMs = 0L

            harness.dwsm.stopWorkout()
            advanceUntilIdle()

            val saved = harness.fakeWorkoutRepo.allSessions().single { it.totalReps == REPS }
            assertFalse(SessionTiming.isCorruptStartMs(saved.timestamp), "timestamp was ${saved.timestamp}")
            assertEquals(0L, saved.duration, "no real start means no duration, never now minus zero")
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun aManualStopWithNoStartNoRepsAndNoSamplesSavesNothing() = runTest {
        val backup = FakeDataBackupManager()
        val harness = DWSMTestHarness(this, dataBackupManager = backup)
        try {
            runASetThenEndTheWorkout(harness)
            harness.fakePrefsManager.setAutoBackupEnabled(true)
            val before = harness.fakeWorkoutRepo.allSessions().map { it.id }.toSet()
            harness.coordinator._repCount.value = RepCount()
            harness.coordinator.workoutStartTime = 0L
            harness.coordinator.warmupCompleteTimeMs = 0L

            harness.dwsm.stopWorkout()
            advanceUntilIdle()

            val after = harness.fakeWorkoutRepo.allSessions().map { it.id }.toSet()
            assertEquals(before, after, "a Stop with no running set must not write an empty 1970 session")
            assertEquals(null, backup.lastExportedSessionId)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun aSetCompletedWithAZeroedStartSavesAPlausibleStartAndSaneDuration() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            startRoutineSet(harness)
            harness.coordinator._repCount.value = RepCount(workingReps = 8, totalReps = 8, isWarmupComplete = true)
            harness.coordinator.workoutStartTime = 0L
            harness.coordinator.warmupCompleteTimeMs = 0L

            harness.activeSessionEngine.handleSetCompletion(
                harness.activeSessionEngine.currentExecutionLeaseForTest(),
                SetEndReason.TARGET_REPS_REACHED,
            )
            advanceUntilIdle()

            val saved = harness.fakeWorkoutRepo.allSessions().single { it.totalReps == 8 }
            assertFalse(SessionTiming.isCorruptStartMs(saved.timestamp), "timestamp was ${saved.timestamp}")
            assertTrue(
                saved.duration in 0L..SessionTiming.MAX_SESSION_DURATION_MS,
                "duration was ${saved.duration}",
            )
        } finally {
            harness.cleanup()
        }
    }

    private companion object {
        const val OWNER = "owner"
        const val REPS = 7
    }
}
