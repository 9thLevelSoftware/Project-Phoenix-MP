package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.preferences.RoutineEffortMode
import com.devil.phoenixproject.data.preferences.SettingsRoutineEffortPreferenceStore
import com.devil.phoenixproject.data.repository.ActiveWorkoutRuntimeDiscoveryResult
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
