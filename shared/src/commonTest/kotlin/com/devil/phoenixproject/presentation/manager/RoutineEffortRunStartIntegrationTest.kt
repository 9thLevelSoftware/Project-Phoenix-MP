package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.preferences.RoutineEffortMode
import com.devil.phoenixproject.data.preferences.SettingsRoutineEffortPreferenceStore
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeDiscoveryResult
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeLoadResult
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeResumeResult
import com.devil.phoenixproject.data.repository.RoutineRunStartDocument
import com.devil.phoenixproject.domain.model.RoutineLaunchOrigin
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.WorkoutStateFixtures
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class RoutineEffortRunStartIntegrationTest {
    @Test
    fun overviewLaunchPersistsRunBeforeFirstRest() = runTest {
        val store = SettingsRoutineEffortPreferenceStore(MapSettings())
        val h = DWSMTestHarness(this, routineEffortStore = store)
        try {
            advanceUntilIdle()
            val owner = requireNotNull(h.fakeUserProfileRepo.activeProfile.value).id
            val routine = WorkoutStateFixtures.createTestRoutine().copy(profileId = owner)
            routine.exercises.forEach { h.fakeExerciseRepo.addExercise(it.exercise) }
            store.write(owner, RoutineEffortMode.AT_END)
            h.fakeBleRepo.simulateConnect("Vee_Test")
            h.dwsm.enterRoutineOverview(routine)
            runCurrent()
            val overview = h.coordinator.routineFlowState.value as RoutineFlowState.Overview
            assertTrue(h.dwsm.launchOverviewExercise(overview.routine, 0, 25f, 10))
            val started = assertNotNull(h.dwsm.activeSessionEngine.routineEffortRun.value.value)
            store.write(owner, RoutineEffortMode.AFTER_EACH_SET)
            runCurrent()
            val found = h.fakeActiveWorkoutRuntimeRepository.discover(owner, routine.id)
            assertTrue(found is ActiveWorkoutRuntimeDiscoveryResult.Found, "started run must be discoverable before its first rest")
            assertEquals(started.run, found.lookupKey.routineSessionId)
            val checkpoint = found.loadResult as ActiveWorkoutRuntimeLoadResult.Started
            assertEquals(owner, checkpoint.document.profileId)
            assertEquals(RoutineEffortMode.AT_END.name, checkpoint.document.routineEffortMode)
            val cold = DWSMTestHarness(this, routineEffortStore = store, fakeActiveWorkoutRuntimeRepository = h.fakeActiveWorkoutRuntimeRepository)
            try {
                runCurrent()
                routine.exercises.forEach { cold.fakeExerciseRepo.addExercise(it.exercise) }
                val candidate = cold.dwsm.discoverRoutineResume(routine, RoutineLaunchOrigin.DAILY_ROUTINES) as RoutineResumeDiscovery.Candidate
                val handle = candidate.handle as RoutineResumeHandle.Persisted
                assertEquals(ActiveWorkoutRuntimeResumeResult.RestoredSetReady, cold.dwsm.resumeRoutine(handle))
                assertEquals(started, cold.dwsm.activeSessionEngine.routineEffortRun.value.value)
                assertEquals(started.run, cold.coordinator.currentRoutineSessionId)
                val ready = cold.coordinator.routineFlowState.value as RoutineFlowState.SetReady
                assertEquals(0, ready.exerciseIndex)
                assertEquals(0, ready.setIndex)
                assertTrue(cold.coordinator._completedRoutineSetKeys.value.isEmpty())
                assertEquals(null, cold.dwsm.activeSessionEngine.currentExecutionLeaseOrNull())
                cold.dwsm.exitRoutineFlow()
                runCurrent()
                assertEquals(ActiveWorkoutRuntimeDiscoveryResult.Missing, cold.fakeActiveWorkoutRuntimeRepository.discover(owner, routine.id))
            } finally {
                cold.cleanup()
            }
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun coldActionsRequireCurrentOwnerAndExactStartRevision() = runTest {
        val h = DWSMTestHarness(this)
        try {
            advanceUntilIdle()
            val repo = h.fakeActiveWorkoutRuntimeRepository
            val owner = requireNotNull(h.fakeUserProfileRepo.activeProfile.value).id
            val routine = WorkoutStateFixtures.createTestRoutine().copy(profileId = owner)
            val start = RoutineRunStartDocument(profileId = owner, routineId = routine.id, routineSessionId = "run-a",
                routineExerciseId = routine.exercises.first().id, sourceExerciseIndex = 0, sourceSetIndex = 0,
                routineEffortMode = RoutineEffortMode.AT_END.name, cycleId = null, cycleDayNumber = null)
            suspend fun discover() = (h.dwsm.discoverRoutineResume(routine, RoutineLaunchOrigin.DAILY_ROUTINES) as RoutineResumeDiscovery.Candidate).handle
            val first = requireNotNull(repo.insertRunStart(start))
            val stale = discover()
            assertTrue(repo.deleteIfRevisionMatches(owner, start.routineSessionId, first))
            val successor = requireNotNull(repo.insertRunStart(start))
            assertEquals(ActiveWorkoutRuntimeResumeResult.Superseded, h.dwsm.resumeRoutine(stale))
            assertEquals(RoutineResumeDiscardResult.Superseded, h.dwsm.discardRoutineResume(stale))
            val current = discover()
            h.fakeUserProfileRepo.setActiveProfileForTest("other")
            assertEquals(ActiveWorkoutRuntimeResumeResult.Superseded, h.dwsm.resumeRoutine(current))
            assertEquals(RoutineResumeDiscardResult.Superseded, h.dwsm.discardRoutineResume(current))
            assertEquals(ActiveWorkoutRuntimeLoadResult.Started(start, successor), repo.load(owner, start.routineSessionId))
            h.fakeUserProfileRepo.setActiveProfileForTest(owner)
            assertEquals(RoutineResumeDiscardResult.Discarded, h.dwsm.discardRoutineResume(discover()))
            assertEquals(ActiveWorkoutRuntimeLoadResult.Missing, repo.load(owner, start.routineSessionId))
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun overviewLaunchSnapshotsPreferenceBeforeFirstSet() = runTest {
        val store = SettingsRoutineEffortPreferenceStore(MapSettings())
        val h = DWSMTestHarness(this, routineEffortStore = store)
        try {
            advanceUntilIdle()
            val owner = requireNotNull(h.fakeUserProfileRepo.activeProfile.value).id
            val routine = WorkoutStateFixtures.createTestRoutine().copy(profileId = owner)
            routine.exercises.forEach { h.fakeExerciseRepo.addExercise(it.exercise) }
            store.write(owner, RoutineEffortMode.AT_END)
            h.fakeBleRepo.simulateConnect("Vee_Test")
            h.dwsm.enterRoutineOverview(routine)
            runCurrent()
            val overview = h.coordinator.routineFlowState.value as RoutineFlowState.Overview
            assertTrue(h.dwsm.launchOverviewExercise(overview.routine, 0, 25f, 10))
            val started = assertNotNull(h.dwsm.activeSessionEngine.routineEffortRun.value.value)
            assertEquals(owner, started.owner)
            assertEquals(RoutineEffortMode.AT_END, started.mode)
            store.write(owner, RoutineEffortMode.AFTER_EACH_SET)
            h.dwsm.startSetFromReady()
            runCurrent()
            assertEquals(started, h.dwsm.activeSessionEngine.routineEffortRun.value.value)
        } finally {
            h.cleanup()
        }
    }
}
