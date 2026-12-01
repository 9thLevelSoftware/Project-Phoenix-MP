package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.util.BleConstants
import com.devil.phoenixproject.util.BlePacketFactory
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Leaving a bodyweight set for the next routine set while the trainer is off or not ready (UX-22). */
class UxBodyweightOfflineAutoplayTest {

    private val pushUp = Exercise(name = "Push Up", muscleGroup = "Chest", equipment = "", id = "push-up-ux22", isBodyweightOverride = true)
    private val cableRow = Exercise(name = "Cable Row", muscleGroup = "Back", equipment = "Cable", id = "cable-row-ux22", isBodyweightOverride = false)

    private val routine = Routine(
        id = "ux22-mixed",
        name = "Mixed",
        exercises = listOf(
            RoutineExercise(id = "re-push-up", exercise = pushUp, orderIndex = 0, setReps = listOf(10), weightPerCableKg = 0f),
            RoutineExercise(id = "re-row", exercise = cableRow, orderIndex = 1, setReps = listOf(10, 10), weightPerCableKg = 20f),
        ),
    )

    private fun timedPushUps(sets: Int, restSeconds: Int) = RoutineExercise(
        id = "re-timed-push-up",
        exercise = pushUp,
        orderIndex = 0,
        setReps = List(sets) { 10 },
        weightPerCableKg = 0f,
        duration = PUSH_UP_SECONDS,
        setRestSeconds = List(sets) { restSeconds },
    )

    private fun cableRows(orderIndex: Int = 1) = RoutineExercise(
        id = "re-cable-row",
        exercise = cableRow,
        orderIndex = orderIndex,
        setReps = listOf(10, 10),
        weightPerCableKg = 20f,
    )

    private suspend fun TestScope.restingAfterTheBodyweightSet(connected: Boolean): DWSMTestHarness {
        val harness = DWSMTestHarness(this)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        if (connected) harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.setActiveSummaryCountdownSeconds(10)
        advanceUntilIdle()
        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()
        harness.coordinator._currentExerciseIndex.value = 0
        harness.coordinator._currentSetIndex.value = 0
        harness.coordinator._workoutState.value = WorkoutState.Resting(
            restSecondsRemaining = 0,
            nextExerciseName = cableRow.displayName,
            isLastExercise = false,
            currentSet = 1,
            totalSets = 1,
            nextExerciseIndex = 1,
        )
        return harness
    }

    /** Loads [routine] with the trainer off and opens Set Ready for its first set, as Start on the overview does. */
    private suspend fun TestScope.offlineRoutine(routine: Routine, summaryCountdownSeconds: Int): DWSMTestHarness {
        val harness = DWSMTestHarness(this)
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        harness.setActiveSummaryCountdownSeconds(summaryCountdownSeconds)
        advanceUntilIdle()
        harness.dwsm.loadRoutine(routine)
        advanceUntilIdle()
        harness.dwsm.enterSetReady(0, 0)
        advanceUntilIdle()
        return harness
    }

    /** Start on Set Ready, let the timed set run out, then confirm the reps in the dialog. */
    private fun TestScope.doBodyweightSet(harness: DWSMTestHarness) {
        harness.dwsm.startSetFromReady()
        advanceTimeBy(PUSH_UP_SECONDS * 1_000L + 100)
        runCurrent()
        val entry = assertIs<WorkoutState.BodyweightRepEntry>(harness.coordinator.workoutState.value)
        harness.dwsm.confirmBodyweightSetResult(reps = 10, variant = entry.variants.first())
    }

    /**
     * The trainer stays connected, but the RESET after an earlier cable set answers with [cableReset].
     * Then a 1 s bodyweight set with no rest, followed by a cable set, is opened on Set Ready.
     * Only runCurrent and short advances run here, so a RESET that never answers stays inside its GATT timeout.
     */
    private suspend fun TestScope.bodyweightBeforeCableAfterCableReset(
        harness: DWSMTestHarness,
        cableReset: suspend () -> Result<Unit>,
    ) {
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.startCableSet(targetReps = 3)
        harness.fakeBleRepo.stopWorkoutBlock = cableReset
        harness.dwsm.stopWorkout(exitingWorkout = true)
        runCurrent()
        val routine = Routine(
            id = "ux22-trainer-not-ready",
            name = "Trainer not ready",
            exercises = listOf(timedPushUps(sets = 1, restSeconds = 0).copy(duration = 1, isLaunchAdjustedDuration = true), cableRows()),
        )
        routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
        harness.setActiveSummaryCountdownSeconds(AUTOMATIC_SUMMARIES)
        runCurrent()
        harness.dwsm.loadRoutine(routine)
        runCurrent()
        harness.dwsm.enterSetReady(0, 0)
        runCurrent()
    }

    /** Start the 1 s bodyweight set from Set Ready, confirm its reps, and check that the cable set waits on Set Ready. */
    private fun TestScope.assertConfirmedRepsOpenSetReadyForTheCableSet(harness: DWSMTestHarness) {
        val commandsBefore = harness.fakeBleRepo.commandsReceived.size
        harness.dwsm.startSetFromReady()
        advanceTimeBy(1_100)
        runCurrent()
        val entry = assertIs<WorkoutState.BodyweightRepEntry>(harness.coordinator.workoutState.value)
        harness.dwsm.confirmBodyweightSetResult(reps = 10, variant = entry.variants.first())
        advanceTimeBy(1_000)
        runCurrent()

        harness.assertSetReadyFor(1, 0, "After the confirmed bodyweight set")
        assertEquals(commandsBefore, harness.fakeBleRepo.commandsReceived.size, "No trainer command may be sent before the trainer is ready")
    }

    private fun DWSMTestHarness.assertSetReadyFor(exerciseIndex: Int, setIndex: Int, step: String) {
        assertIs<WorkoutState.Idle>(coordinator.workoutState.value, "$step: the workout must be Idle so the app leaves for Set Ready")
        val ready = assertIs<RoutineFlowState.SetReady>(coordinator.routineFlowState.value, step)
        assertEquals(exerciseIndex to setIndex, ready.exerciseIndex to ready.setIndex, step)
    }

    @Test
    fun `skip rest into a cable set with the trainer off opens Set Ready for that set`() = runTest {
        val harness = restingAfterTheBodyweightSet(connected = false)
        try {
            val commandsBefore = harness.fakeBleRepo.commandsReceived.size

            harness.dwsm.skipRest()
            advanceUntilIdle()

            assertIs<WorkoutState.Idle>(harness.coordinator.workoutState.value, "Rest must hand over to Set Ready")
            val ready = assertIs<RoutineFlowState.SetReady>(harness.coordinator.routineFlowState.value)
            assertEquals(1 to 0, ready.exerciseIndex to ready.setIndex)
            assertEquals(commandsBefore, harness.fakeBleRepo.commandsReceived.size, "No trainer command may be sent while it is off")

            harness.dwsm.skipRest()
            advanceUntilIdle()
            assertEquals(
                1 to 0,
                harness.coordinator.currentExerciseIndex.value to harness.coordinator.currentSetIndex.value,
                "A second Skip Rest must not skip the unstarted cable set",
            )
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `rest screen edits carry into Set Ready for the offline cable set`() = runTest {
        val harness = restingAfterTheBodyweightSet(connected = false)
        try {
            harness.dwsm.updateWorkoutParameters(
                harness.coordinator.workoutParameters.value.copy(weightPerCableKg = 42f, reps = 11),
            )

            harness.dwsm.skipRest()
            advanceUntilIdle()

            val ready = assertIs<RoutineFlowState.SetReady>(harness.coordinator.routineFlowState.value)
            assertEquals(42f to 11, ready.adjustedWeight to ready.adjustedReps)
            assertEquals(42f, harness.coordinator.workoutParameters.value.weightPerCableKg)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `skip rest into a cable set with the trainer on still autoplays it`() = runTest {
        val harness = restingAfterTheBodyweightSet(connected = true)
        try {
            val commandsBefore = harness.fakeBleRepo.commandsReceived.size

            harness.dwsm.skipRest()
            advanceUntilIdle()

            assertEquals(1 to 0, harness.coordinator.currentExerciseIndex.value to harness.coordinator.currentSetIndex.value)
            assertTrue(harness.fakeBleRepo.commandsReceived.size > commandsBefore, "Autoplay must start the cable set")
            assertFalse(harness.coordinator.routineFlowState.value is RoutineFlowState.SetReady)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `confirming bodyweight reps with no rest opens Set Ready for the offline cable set`() = runTest {
        val harness = offlineRoutine(
            Routine(id = "ux22-zero-rest", name = "Zero rest", exercises = listOf(timedPushUps(sets = 1, restSeconds = 0), cableRows())),
            summaryCountdownSeconds = AUTOMATIC_SUMMARIES,
        )
        try {
            doBodyweightSet(harness)
            advanceUntilIdle()

            harness.assertSetReadyFor(1, 0, "After the confirmed bodyweight set")
            assertTrue(harness.fakeBleRepo.commandsReceived.isEmpty(), "No trainer command may be sent while it is off")
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `confirming bodyweight reps with no rest autoplays the cable set when the trainer is on`() = runTest {
        val harness = offlineRoutine(
            Routine(id = "ux22-zero-rest-on", name = "Zero rest", exercises = listOf(timedPushUps(sets = 1, restSeconds = 0), cableRows())),
            summaryCountdownSeconds = AUTOMATIC_SUMMARIES,
        )
        try {
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            advanceUntilIdle()
            doBodyweightSet(harness)
            advanceUntilIdle()

            assertEquals(1 to 0, harness.coordinator.currentExerciseIndex.value to harness.coordinator.currentSetIndex.value)
            assertFalse(harness.coordinator.workoutState.value is WorkoutState.BodyweightRepEntry, "The rep dialog must close")
            assertTrue(
                harness.fakeBleRepo.commandsReceived.any { it.size == BleConstants.ActivationPacket.SIZE && it[0] == PROGRAM_COMMAND_ID },
                "Autoplay must send the cable set's program to the trainer",
            )
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `confirming bodyweight reps with no rest opens Set Ready while the connected trainer needs recovery`() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            bodyweightBeforeCableAfterCableReset(harness) { Result.failure(IllegalStateException("RESET failed")) }
            assertIs<MachineTeardownState.RecoveryRequired>(harness.dwsm.machineTeardownState.value, "The failed RESET must leave the trainer in recovery")
            assertIs<ConnectionState.Connected>(harness.fakeBleRepo.connectionState.value)

            assertConfirmedRepsOpenSetReadyForTheCableSet(harness)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `confirming bodyweight reps with no rest opens Set Ready while the connected trainer is still resetting`() = runTest {
        val harness = DWSMTestHarness(this)
        val unansweredReset = CompletableDeferred<Result<Unit>>()
        try {
            bodyweightBeforeCableAfterCableReset(harness) { unansweredReset.await() }
            assertIs<MachineTeardownState.TearingDown>(harness.dwsm.machineTeardownState.value, "The RESET must still be in flight")

            assertConfirmedRepsOpenSetReadyForTheCableSet(harness)
            assertIs<MachineTeardownState.TearingDown>(harness.dwsm.machineTeardownState.value, "The RESET must still be in flight")
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `continue on a manual summary opens Set Ready for the next bodyweight or cable set`() = runTest {
        val harness = offlineRoutine(
            Routine(id = "ux22-manual", name = "Manual", exercises = listOf(timedPushUps(sets = 2, restSeconds = 60), cableRows())),
            summaryCountdownSeconds = MANUAL_SUMMARIES,
        )
        try {
            doBodyweightSet(harness)
            advanceUntilIdle()
            assertIs<WorkoutState.SetSummary>(harness.coordinator.workoutState.value)
            harness.dwsm.proceedFromSummary()
            advanceUntilIdle()
            harness.assertSetReadyFor(0, 1, "Continue before the second bodyweight set")

            doBodyweightSet(harness)
            advanceUntilIdle()
            assertIs<WorkoutState.SetSummary>(harness.coordinator.workoutState.value)
            harness.dwsm.proceedFromSummary()
            advanceUntilIdle()
            harness.assertSetReadyFor(1, 0, "Continue before the cable set")
            assertTrue(harness.fakeBleRepo.commandsReceived.isEmpty(), "No trainer command may be sent while it is off")
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun `Set Ready for the offline Echo set keeps the Echo level of that set through reconnect and start`() = runTest {
        val echoRows = cableRows().copy(programMode = ProgramMode.Echo, echoLevel = EchoLevel.HARDER, setEchoLevels = listOf(EchoLevel.EPIC, null))
        val harness = offlineRoutine(
            Routine(id = "ux22-echo", name = "Echo", exercises = listOf(timedPushUps(sets = 1, restSeconds = 60), echoRows)),
            summaryCountdownSeconds = AUTOMATIC_SUMMARIES,
        )
        try {
            doBodyweightSet(harness)
            advanceUntilIdle()

            harness.assertSetReadyFor(1, 0, "After the rest runs out")
            val ready = assertIs<RoutineFlowState.SetReady>(harness.coordinator.routineFlowState.value)
            assertEquals(EchoLevel.EPIC, ready.echoLevel)

            harness.fakeBleRepo.simulateConnect("Vee_Test")
            advanceUntilIdle()
            harness.dwsm.startSetFromReady()
            advanceTimeBy(1_000)
            runCurrent()

            val echoFrame = assertNotNull(
                harness.fakeBleRepo.commandsReceived.lastOrNull { it.size == 32 && it[0] == ECHO_COMMAND_ID },
                "Start must send an Echo frame",
            )
            assertContentEquals(
                BlePacketFactory.createEchoControl(level = EchoLevel.EPIC).echoParameters(),
                echoFrame.echoParameters(),
                "The trainer must get the set's Epic level, not the exercise's Harder default",
            )
        } finally {
            harness.cleanup()
        }
    }

    private fun ByteArray.echoParameters() = copyOfRange(0x08, 0x20)

    private companion object {
        const val PUSH_UP_SECONDS = 10
        const val AUTOMATIC_SUMMARIES = -1
        const val MANUAL_SUMMARIES = 0
        const val ECHO_COMMAND_ID: Byte = 0x4E
        const val PROGRAM_COMMAND_ID: Byte = 0x04
    }
}
