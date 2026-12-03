package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.TestFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

class RoutineOverviewEchoEditsTest {

    private val echoRoutine = Routine(
        id = "routine-echo",
        name = "Echo",
        exercises = listOf(
            RoutineExercise(
                id = "re-echo",
                exercise = TestFixtures.benchPress,
                orderIndex = 0,
                setReps = listOf(10, 10),
                weightPerCableKg = 0f,
                programMode = ProgramMode.Echo,
                echoLevel = EchoLevel.HARDER,
                eccentricLoad = EccentricLoad.LOAD_100,
            ),
        ),
    )

    @Test
    fun eccentricPercentSnapsToTheLoadTheTrainerRuns() {
        assertEquals(EccentricLoad.LOAD_50, EccentricLoad.nearest(30))
        assertEquals(EccentricLoad.LOAD_75, EccentricLoad.nearest(85))
        assertEquals(EccentricLoad.LOAD_0, EccentricLoad.nearest(25))
        assertEquals(EccentricLoad.LOAD_100, EccentricLoad.nearest(105))
        assertEquals(EccentricLoad.LOAD_150, EccentricLoad.nearest(200))
        assertEquals(EccentricLoad.LOAD_0, EccentricLoad.nearest(-5))
    }

    @Test
    fun setReadyEccentricEditStoresTheLoadTheMachineRuns() = runTest {
        val harness = DWSMTestHarness(this)
        echoRoutine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()
        harness.dwsm.loadRoutine(echoRoutine)
        advanceUntilIdle()
        harness.dwsm.enterSetReady(0, 0)

        harness.dwsm.updateSetReadyEccentricLoad(85)

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(state)
        assertEquals(75, state.eccentricLoadPercent)
        assertEquals(EccentricLoad.LOAD_75, harness.dwsm.coordinator.workoutParameters.value.eccentricLoad)
        harness.cleanup()
    }

    @Test
    fun setReadyWithoutAnEchoEditKeepsThePerSetLevel() = runTest {
        val routine = echoRoutine.copy(
            exercises = echoRoutine.exercises.map { it.copy(setEchoLevels = listOf(EchoLevel.EPIC, EchoLevel.HARD)) },
        )
        val harness = DWSMTestHarness(this)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        advanceUntilIdle()
        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()

        harness.dwsm.enterSetReadyWithAdjustments(exerciseIndex = 0, setIndex = 1, adjustedWeight = 0f, adjustedReps = 10)

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(state)
        assertEquals(EchoLevel.HARD, state.echoLevel)
        assertEquals(EchoLevel.HARD, harness.dwsm.coordinator.workoutParameters.value.echoLevel)
        harness.cleanup()
    }

    @Test
    fun overviewEchoEditsReachSetReadyAndTheSet() = runTest {
        val harness = DWSMTestHarness(this)
        echoRoutine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        advanceUntilIdle()
        harness.dwsm.loadRoutine(echoRoutine)
        advanceUntilIdle()

        harness.dwsm.enterSetReadyWithAdjustments(
            exerciseIndex = 0,
            setIndex = 0,
            adjustedWeight = 0f,
            adjustedReps = 8,
            adjustedEchoLevel = EchoLevel.EPIC,
            adjustedEccentricLoad = EccentricLoad.LOAD_120,
        )

        val state = harness.dwsm.coordinator.routineFlowState.value
        assertIs<RoutineFlowState.SetReady>(state)
        assertEquals(EchoLevel.EPIC, state.echoLevel)
        assertEquals(120, state.eccentricLoadPercent)

        harness.dwsm.startSetFromReady()
        advanceUntilIdle()

        val params = harness.dwsm.coordinator.workoutParameters.value
        assertEquals(EchoLevel.EPIC, params.echoLevel)
        assertEquals(EccentricLoad.LOAD_120, params.eccentricLoad)
        assertEquals(120, harness.fakeBleRepo.echoCommands.last().eccentricOverload)
        harness.cleanup()
    }
}