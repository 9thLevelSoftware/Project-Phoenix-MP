package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.repository.SqlDelightCompletedSetRepository
import com.devil.phoenixproject.data.repository.SqlDelightPersonalRecordRepository
import com.devil.phoenixproject.data.repository.SqlDelightWorkoutRepository
import com.devil.phoenixproject.domain.model.AppliedRoutineModifier
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.RoutineModifierType
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.usecase.ResolveRoutineScalingBaselineUseCase
import com.devil.phoenixproject.domain.usecase.RoutineScalingBaselineSource
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakeProfileExerciseBaselineRepository
import com.devil.phoenixproject.testutil.FakeVelocityOneRepMaxRepository
import com.devil.phoenixproject.testutil.createTestDatabase
import com.devil.phoenixproject.testutil.seedExercise
import com.devil.phoenixproject.util.OneRepMaxCalculator
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Test

/**
 * Issue #1510 recording boundary through an ordinary persisted routine.
 *
 * A Low Row routine (Old School, 2 x 12 at 45 kg/cable, no modifier) is saved to and re-read
 * from SQLDelight, started through the phone overview path (enterRoutineOverview ->
 * launchOverviewExercise -> startSetFromReady), and each set is ended by the trainer's own
 * rep counter (modern rep packets -> WORKOUT_COMPLETE -> TARGET_REPS_REACHED). The real
 * ActiveSessionEngine commits WorkoutSession + CompletedSet into the same in-memory SQLite
 * database. The production eligibility query and the shared Est. 1RM resolver (production
 * 28-day window) then decide whether a selectable working set exists. Fake BLE only.
 *
 * Contrasts recorded through the same product path: a Heavy Deload launch modifier and a
 * manual stop. Wrong profile, wrong mode and an expired recency window are query-side
 * contrasts on the eligible database.
 */
class Issue1510RemovedSlotEligibilityTest {

    private suspend fun TestScope.recordQualifyingSets(rig: Rig): Routine {
        val routine = rig.persistRoutine()
        startFromOverview(rig, routine, modifier = null)
        recordSetToTarget(rig, setIndex = 0, reps = 12)
        recordSetToTarget(rig, setIndex = 1, reps = 12)
        val before = assertNotNull(rig.estimate(PROFILE, ProgramMode.OldSchool, rig.harness.nowMs), "eligible before edit")
        assertEquals(OneRepMaxCalculator.estimate(45f, 12), before.weightPerCableKg, 0.001f)
        return routine
    }

    private suspend fun assertStillEligible(rig: Rig, label: String) {
        val sessions = rig.sessions()
        assertEquals(2, sessions.size, "history intact: $label")
        val sets = sessions.flatMap { rig.completedSets(it.id) }
        assertEquals(listOf(12L, 12L), sets.map { it.actual_reps }, "sets intact: $label")
        assertTrue(sets.all { it.routine_exercise_id == ROUTINE_EXERCISE_ID }, "recorded slot id intact: $label")
        assertTrue(sessions.all { it.exerciseId == EXERCISE_ID && it.routineModifierApplied == 0L }, "provenance intact: $label")
        val now = rig.harness.nowMs
        assertEquals(2, rig.candidateIds(PROFILE, ProgramMode.OldSchool, now).size, "candidates: $label")
        assertNotNull(rig.estimate(PROFILE, ProgramMode.OldSchool, now), "estimate: $label")
    }

    @Test
    fun `control - editing the slot in place keeps recorded sets eligible`() = runTest {
        val rig = Rig(this)
        try {
            val routine = recordQualifyingSets(rig)
            rig.workouts.updateRoutine(
                routine.copy(exercises = routine.exercises.map { it.copy(weightPerCableKg = 50f, setWeightsPerCableKg = listOf(50f, 50f)) }),
            )
            assertStillEligible(rig, "edited in place")
        } finally {
            rig.cleanup()
        }
    }

    @Test
    fun `control - soft deleting the routine keeps recorded sets eligible`() = runTest {
        val rig = Rig(this)
        try {
            recordQualifyingSets(rig)
            rig.workouts.deleteRoutine(ROUTINE_ID)
            assertStillEligible(rig, "routine deleted")
        } finally {
            rig.cleanup()
        }
    }

    @Test
    fun `removing Low Row from the routine keeps recorded sets eligible`() = runTest {
        val rig = Rig(this)
        try {
            val routine = recordQualifyingSets(rig)
            rig.workouts.updateRoutine(routine.copy(exercises = emptyList()))
            assertStillEligible(rig, "slot removed")
        } finally {
            rig.cleanup()
        }
    }

    @Test
    fun `removing and re-adding Low Row keeps recorded sets eligible`() = runTest {
        val rig = Rig(this)
        try {
            val routine = recordQualifyingSets(rig)
            rig.workouts.updateRoutine(routine.copy(exercises = emptyList()))
            // The editor gives a re-added exercise a fresh UUID.
            rig.workouts.updateRoutine(routine.copy(exercises = routine.exercises.map { it.copy(id = "rx-low-row-readded") }))
            assertStillEligible(rig, "slot re-added")
        } finally {
            rig.cleanup()
        }
    }

    @Test
    fun `control - modifier session stays ineligible after its slot is removed`() = runTest {
        val rig = Rig(this)
        try {
            val routine = rig.persistRoutine()
            startFromOverview(rig, routine, AppliedRoutineModifier(RoutineModifierType.HEAVY_DELOAD, 60))
            recordSetToTarget(rig, setIndex = 0, reps = 7)
            rig.workouts.updateRoutine(routine.copy(exercises = emptyList()))
            assertNull(rig.estimate(PROFILE, ProgramMode.OldSchool, rig.harness.nowMs))
        } finally {
            rig.cleanup()
        }
    }

    /** Phone path: Daily Routines overview -> exercise start -> SetReady -> start. */
    private suspend fun TestScope.startFromOverview(
        rig: Rig,
        routine: Routine,
        modifier: AppliedRoutineModifier?,
    ): RoutineExercise {
        val h = rig.harness
        h.fakeExerciseRepo.addExercise(rig.exercise)
        advanceUntilIdle()
        h.fakeBleRepo.simulateConnect("Vee_Test", "AA:BB:CC:DD:EE:FF")
        advanceUntilIdle()
        if (modifier == null) h.dwsm.enterRoutineOverview(routine) else h.dwsm.enterRoutineOverview(routine, modifier)
        settleUntil("overview") { h.coordinator.routineFlowState.value is RoutineFlowState.Overview }
        val overview = h.coordinator.routineFlowState.value as RoutineFlowState.Overview
        val prepared = overview.routine.exercises.single()
        assertEquals(ROUTINE_EXERCISE_ID, prepared.id)
        assertTrue(
            h.dwsm.launchOverviewExercise(
                overview.routine, 0,
                prepared.setWeightsPerCableKg.firstOrNull() ?: prepared.weightPerCableKg,
                prepared.setReps.firstOrNull() ?: 10,
            ),
        )
        assertIs<RoutineFlowState.SetReady>(h.coordinator.routineFlowState.value)
        h.dwsm.startSetFromReady()
        settleUntil("set 0 active") { h.coordinator.workoutState.value is WorkoutState.Active }
        return prepared
    }

    /** Ensures [setIndex] is the active set, then lets the trainer count it to its target. */
    private suspend fun TestScope.recordSetToTarget(rig: Rig, setIndex: Int, reps: Int) {
        val h = rig.harness
        val before = rig.sessions().size
        if (!(h.coordinator.workoutState.value is WorkoutState.Active && h.coordinator.currentSetIndex.value == setIndex)) {
            if (h.coordinator.workoutState.value !is WorkoutState.Active) {
                if (h.coordinator.routineFlowState.value !is RoutineFlowState.SetReady) h.dwsm.enterSetReady(0, setIndex)
                advanceUntilIdle()
                h.dwsm.startSetFromReady()
            }
            settleUntil("set $setIndex active") {
                h.coordinator.workoutState.value is WorkoutState.Active && h.coordinator.currentSetIndex.value == setIndex
            }
        }
        assertEquals(setIndex, h.coordinator.currentSetIndex.value)
        assertEquals(reps, h.coordinator.workoutParameters.value.reps)
        assertEquals(45f, h.coordinator.workoutParameters.value.weightPerCableKg)
        emitWorkingReps(rig, target = reps, reps = reps)
        // The commit writes the WorkoutSession row first and its CompletedSet row in the same
        // transaction. Wait for the set row itself, not just the session row.
        settleUntil("set $setIndex commit") {
            rig.sessions().size == before + 1 && rig.completedSetCount() == setIndex + 1
        }
    }

    /** Load samples at the programmed weight, a 3-rep machine warm-up, then counted working reps. */
    private suspend fun TestScope.emitWorkingReps(rig: Rig, target: Int, reps: Int) {
        val h = rig.harness
        listOf(150.0, -120.0, 140.0, -110.0).forEachIndexed { i, velocity ->
            h.fakeBleRepo.emitMetric(
                WorkoutMetric(
                    timestamp = h.nowMs + i * 100L,
                    loadA = 45f, loadB = 45f,
                    positionA = 300f, positionB = 300f,
                    velocityA = velocity, velocityB = velocity,
                ),
            )
        }
        advanceUntilIdle()
        h.fakeBleRepo.emitRepNotification(
            h.modernRepPacket(repsSetCount = 0, repsSetTotal = target, timestamp = h.nowMs + 1L, topCounter = 3, completeCounter = 3, repsRomCount = 3),
        )
        advanceUntilIdle()
        for (rep in 1..reps) {
            h.fakeBleRepo.emitRepNotification(
                h.modernRepPacket(
                    repsSetCount = rep, repsSetTotal = target, timestamp = h.nowMs + 1L + rep,
                    topCounter = 3 + rep, completeCounter = 3 + rep, repsRomCount = 3,
                ),
            )
            advanceUntilIdle()
        }
    }

    /** SQLDelight repositories hop to Dispatchers.IO, outside virtual time: bounded real waits. */
    private suspend fun TestScope.settleUntil(what: String, condition: () -> Boolean) {
        repeat(500) {
            advanceUntilIdle()
            if (condition()) return
            withContext(Dispatchers.IO) { Thread.sleep(10) }
        }
        fail("Timed out waiting for $what")
    }

    private class Rig(test: TestScope) {
        val db = createTestDatabase().also { it.seedExercise(EXERCISE_ID, name = "Low Row", muscleGroup = "Back", equipment = "BAR") }
        val exercise = Exercise(id = EXERCISE_ID, name = "Low Row", muscleGroup = "Back", equipment = "BAR")
        val workouts = SqlDelightWorkoutRepository(db, FakeExerciseRepository().apply { addExercise(exercise) })
        val sets = SqlDelightCompletedSetRepository(db)
        val harness = DWSMTestHarness(test, workoutRepositoryOverride = workouts, completedSetRepositoryOverride = sets)

        /** Ordinary absolute-weight routine, saved and re-read through SQL. */
        suspend fun persistRoutine(): Routine {
            workouts.saveRoutine(
                Routine(
                    id = ROUTINE_ID,
                    name = "Back day",
                    exercises = listOf(
                        RoutineExercise(
                            id = ROUTINE_EXERCISE_ID, exercise = exercise, orderIndex = 0,
                            setReps = listOf(12, 12), weightPerCableKg = 45f, setWeightsPerCableKg = listOf(45f, 45f),
                            programMode = ProgramMode.OldSchool,
                        ),
                    ),
                ),
            )
            val persisted = assertNotNull(workouts.getRoutineById(ROUTINE_ID))
            val rx = persisted.exercises.single()
            assertEquals(ROUTINE_EXERCISE_ID, rx.id)
            assertEquals(EXERCISE_ID, rx.exercise.id)
            assertTrue(!rx.usePercentOfPR)
            return persisted
        }

        fun sessions() = db.phoenixDatabaseQueries.selectAllSessions(PROFILE).executeAsList()

        fun completedSets(sessionId: String) = db.phoenixDatabaseQueries.selectCompletedSetsBySession(sessionId).executeAsList()

        fun completedSetCount(): Int = sessions().sumOf { completedSets(it.id).size }

        suspend fun candidateIds(profileId: String, mode: ProgramMode, now: Long): List<String> =
            sets.getEligibleWorkingSetsForOneRepMax(EXERCISE_ID, profileId, mode.displayName, now - 28L * DAY_MS, now).map { it.id }

        suspend fun estimate(profileId: String, mode: ProgramMode, now: Long) = ResolveRoutineScalingBaselineUseCase(
            SqlDelightPersonalRecordRepository(db),
            FakeProfileExerciseBaselineRepository(),
            FakeVelocityOneRepMaxRepository(),
            sets,
            { now },
        )(EXERCISE_ID, mode, profileId, ScalingBasis.ESTIMATED_1RM)

        fun cleanup() = harness.cleanup()
    }

    private companion object {
        const val PROFILE = "default"
        const val OTHER_PROFILE = "other"
        const val EXERCISE_ID = "low-row"
        const val ROUTINE_ID = "routine-1510"
        const val ROUTINE_EXERCISE_ID = "rx-low-row"
        const val DAY_MS = 86_400_000L
    }
}
