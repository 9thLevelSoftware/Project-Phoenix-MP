package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.integration.CsvExporter
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.TestFixtures
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Both set-save paths must persist the Echo level and eccentric load that actually ran,
 * not the WorkoutSession defaults (HARDEST, 100%), and mark the row as trusted so the
 * Strong CSV Notes cell can publish them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EchoSettingsPersistenceTest {

    @Test
    fun completedEchoSetPersistsEpic130AndExportsItInNotes() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val exerciseId = requireNotNull(TestFixtures.benchPress.id)
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            harness.fakeExerciseRepo.addExercise(TestFixtures.benchPress)
            harness.dwsm.updateWorkoutParameters(
                WorkoutParameters(
                    programMode = ProgramMode.Echo,
                    reps = 8,
                    warmupReps = 0,
                    weightPerCableKg = 20f,
                    selectedExerciseId = exerciseId,
                    echoLevel = EchoLevel.EPIC,
                    eccentricLoad = EccentricLoad.LOAD_130,
                ),
            )
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()

            harness.coordinator._repCount.value = RepCount(workingReps = 8, totalReps = 8, isWarmupComplete = true)
            harness.activeSessionEngine.handleSetCompletion(
                harness.activeSessionEngine.currentExecutionLeaseForTest(),
                SetEndReason.TARGET_REPS_REACHED,
            )
            advanceUntilIdle()

            val session = harness.fakeWorkoutRepo.allSessions().single()
            assertEquals(EchoLevel.EPIC.levelValue, session.echoLevel)
            assertEquals(130, session.eccentricLoad)
            assertTrue(session.echoSettingsRecorded)
            assertEquals("Echo EPIC, eccentric 130%", CsvExporter.formatSetNotes(session))
            val row = CsvExporter.generateStrongCsv(listOf(session), WeightUnit.KG).lines()[1]
            assertTrue(row.endsWith(",\"Echo EPIC, eccentric 130%\","), row)
        } finally {
            harness.cleanup()
        }
    }

    /**
     * The parameter-update API accepts edits during an active set. They are meant for the
     * next set; the row must keep the settings in the start frame the trainer received.
     */
    @Test
    fun midSetEchoEditDoesNotRewriteTheRunningSetsSettings() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val exerciseId = requireNotNull(TestFixtures.benchPress.id)
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            harness.fakeExerciseRepo.addExercise(TestFixtures.benchPress)
            val started = WorkoutParameters(
                programMode = ProgramMode.Echo,
                reps = 8,
                warmupReps = 0,
                weightPerCableKg = 20f,
                selectedExerciseId = exerciseId,
                echoLevel = EchoLevel.EPIC,
                eccentricLoad = EccentricLoad.LOAD_130,
            )
            harness.dwsm.updateWorkoutParameters(started)
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()

            harness.dwsm.updateWorkoutParameters(
                started.copy(echoLevel = EchoLevel.HARDEST, eccentricLoad = EccentricLoad.LOAD_100),
            )
            advanceUntilIdle()
            assertEquals(
                EchoLevel.HARDEST,
                harness.coordinator._workoutParameters.value.echoLevel,
                "precondition: the mid-set edit reached the coordinator",
            )

            harness.coordinator._repCount.value = RepCount(workingReps = 8, totalReps = 8, isWarmupComplete = true)
            harness.activeSessionEngine.handleSetCompletion(
                harness.activeSessionEngine.currentExecutionLeaseForTest(),
                SetEndReason.TARGET_REPS_REACHED,
            )
            advanceUntilIdle()

            val session = harness.fakeWorkoutRepo.allSessions().single()
            assertEquals(EchoLevel.EPIC.levelValue, session.echoLevel)
            assertEquals(130, session.eccentricLoad)
            assertTrue(session.echoSettingsRecorded)
            assertEquals("Echo EPIC, eccentric 130%", CsvExporter.formatSetNotes(session))
        } finally {
            harness.cleanup()
        }
    }

    /**
     * A mid-set mode switch is for the next set: the row keeps the mode in the start frame
     * the trainer received, finished by target reps or by Stop, in both directions.
     */
    @Test
    fun midSetSwitchFromEchoToOldSchoolKeepsTheEchoSet() = runTest {
        for (stop in listOf(false, true)) {
            val session = runSetWithMidSetModeSwitch(
                startMode = ProgramMode.Echo,
                switchTo = ProgramMode.OldSchool,
                finishWithStop = stop,
            )
            assertEquals(ProgramMode.Echo.displayName, session.mode, "stop=$stop")
            assertTrue(session.echoSettingsRecorded, "stop=$stop")
            assertEquals("Echo EPIC, eccentric 130%", CsvExporter.formatSetNotes(session), "stop=$stop")
        }
    }

    @Test
    fun midSetSwitchFromOldSchoolToEchoKeepsTheOldSchoolSet() = runTest {
        for (stop in listOf(false, true)) {
            val session = runSetWithMidSetModeSwitch(
                startMode = ProgramMode.OldSchool,
                switchTo = ProgramMode.Echo,
                finishWithStop = stop,
            )
            assertEquals(ProgramMode.OldSchool.displayName, session.mode, "stop=$stop")
            assertFalse(session.echoSettingsRecorded, "stop=$stop")
            assertEquals("Old School", CsvExporter.formatSetNotes(session), "stop=$stop")
        }
    }

    private suspend fun kotlinx.coroutines.test.TestScope.runSetWithMidSetModeSwitch(
        startMode: ProgramMode,
        switchTo: ProgramMode,
        finishWithStop: Boolean,
    ): com.devil.phoenixproject.domain.model.WorkoutSession {
        val harness = DWSMTestHarness(this)
        try {
            val exerciseId = requireNotNull(TestFixtures.benchPress.id)
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            harness.fakeExerciseRepo.addExercise(TestFixtures.benchPress)
            val started = WorkoutParameters(
                programMode = startMode,
                reps = 8,
                warmupReps = 0,
                weightPerCableKg = 20f,
                selectedExerciseId = exerciseId,
                echoLevel = EchoLevel.EPIC,
                eccentricLoad = EccentricLoad.LOAD_130,
            )
            harness.dwsm.updateWorkoutParameters(started)
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()

            harness.dwsm.updateWorkoutParameters(started.copy(programMode = switchTo))
            advanceUntilIdle()
            assertEquals(
                switchTo,
                harness.coordinator._workoutParameters.value.programMode,
                "precondition: the mid-set mode switch reached the coordinator",
            )

            harness.coordinator._repCount.value = RepCount(workingReps = 8, totalReps = 8, isWarmupComplete = true)
            if (finishWithStop) {
                harness.coordinator.workoutStartTime = harness.nowMs - 10_000
                harness.dwsm.stopWorkout()
            } else {
                harness.activeSessionEngine.handleSetCompletion(
                    harness.activeSessionEngine.currentExecutionLeaseForTest(),
                    SetEndReason.TARGET_REPS_REACHED,
                )
            }
            advanceUntilIdle()
            return harness.fakeWorkoutRepo.allSessions().single()
        } finally {
            harness.cleanup()
        }
    }

    /**
     * A routine CSV can put Echo on a bodyweight row. The engine sends no frame for a
     * bodyweight set, so the row must never export an Echo level it did not run.
     */
    @Test
    fun bodyweightSetInAnEchoRowNeverExportsAnEchoLevel() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val pushUp = Exercise(
                id = "bw-echo",
                name = "Push Up",
                muscleGroup = "Chest",
                muscleGroups = "Chest",
                equipment = "",
                isCustom = true,
            )
            val routine = Routine(
                id = "bw-echo-routine",
                name = "Bodyweight Echo",
                exercises = listOf(
                    RoutineExercise(
                        id = "rex-bw-echo",
                        exercise = pushUp,
                        orderIndex = 0,
                        setReps = listOf(10),
                        weightPerCableKg = 0f,
                        programMode = ProgramMode.Echo,
                        echoLevel = EchoLevel.EPIC,
                        eccentricLoad = EccentricLoad.LOAD_130,
                        duration = 1,
                    ),
                ),
            )
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            harness.fakeExerciseRepo.addExercise(pushUp)
            harness.dwsm.loadRoutine(routine)
            advanceUntilIdle()
            harness.dwsm.enterSetReady(0, 0)
            advanceUntilIdle()
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()
            advanceTimeBy(1_500)
            runCurrent()
            val variant = com.devil.phoenixproject.domain.usecase.BodyweightVolumeCalculator
                .getDefaultVariantForExercise(pushUp.name)
            harness.activeSessionEngine.confirmBodyweightSetResult(reps = 10, variant = variant)
            advanceUntilIdle()

            val session = harness.fakeWorkoutRepo.allSessions().single()
            assertFalse(session.echoSettingsRecorded)
            val notes = CsvExporter.formatSetNotes(session)
            assertFalse(notes.startsWith("Echo "), "bodyweight set exported an Echo level: $notes")
        } finally {
            harness.cleanup()
        }
    }

    /**
     * The manual-stop branch runs only without a current lease: run a set, end the
     * workout, then press Stop again (see ManualStopProfileAttributionTest).
     */
    @Test
    fun manualStopEchoSetPersistsTheActualLevelAndEccentricLoad() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val routine = Routine(
                id = "echo-routine",
                name = "Echo",
                exercises = listOf(
                    RoutineExercise(
                        id = "rex-echo",
                        exercise = Exercise(
                            id = "ex-echo",
                            name = "Cable Row",
                            muscleGroup = "Back",
                            muscleGroups = "Back",
                            equipment = "Cable",
                        ),
                        orderIndex = 0,
                        setReps = listOf(8, 8),
                        weightPerCableKg = 20f,
                        programMode = ProgramMode.Echo,
                        echoLevel = EchoLevel.HARD,
                        eccentricLoad = EccentricLoad.LOAD_120,
                    ),
                ),
            )
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            harness.dwsm.loadRoutineAsync(routine)
            advanceUntilIdle()
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()
            harness.coordinator._repCount.value = RepCount(workingReps = 8, totalReps = 8, isWarmupComplete = true)
            harness.activeSessionEngine.handleSetCompletion(
                harness.activeSessionEngine.currentExecutionLeaseForTest(),
                SetEndReason.TARGET_REPS_REACHED,
            )
            advanceUntilIdle()
            harness.dwsm.stopWorkout(exitingWorkout = true)
            advanceUntilIdle()

            harness.coordinator._repCount.value = RepCount(workingReps = 5, totalReps = 5, isWarmupComplete = true)
            harness.coordinator.workoutStartTime = harness.nowMs - 10_000
            harness.dwsm.stopWorkout()
            advanceUntilIdle()

            val sessions = harness.fakeWorkoutRepo.allSessions()
            val completed = sessions.single { it.totalReps == 8 }
            assertTrue(completed.echoSettingsRecorded)
            assertEquals("Echo HARD, eccentric 120%", CsvExporter.formatSetNotes(completed))
            // The no-lease Stop has no start frame for this set, so the coordinator's
            // settings are not evidence of what ran: the row exports as plain Echo.
            val stopped = sessions.single { it.totalReps == 5 }
            assertEquals(ProgramMode.Echo.displayName, stopped.mode)
            assertFalse(stopped.echoSettingsRecorded)
            assertEquals("Echo", CsvExporter.formatSetNotes(stopped))
        } finally {
            harness.cleanup()
        }
    }
}
