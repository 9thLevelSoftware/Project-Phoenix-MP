package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.repository.SqlDelightTrainingCycleRepository
import com.devil.phoenixproject.data.repository.TrainingCycleRepository
import com.devil.phoenixproject.data.repository.ActiveCycleAction
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.createTestDatabase
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Simulated trainer; real engine and SQL cycle repository, fake workout and BLE repositories. */
class CycleCompletionSqlIntegrationTest {
    @Test
    fun cycleCompletionPersistsOnceButPartialAndStandaloneDoNot() = runTest {
        val database = createTestDatabase()
        val q = database.phoenixDatabaseQueries
        q.insertProfile("default", "Default", 0L, 1L, 1L)
        q.insertRoutine("routine-1494", "Two lifts", "", 0L, null, 0L, "default", null, null)
        val repository = SqlDelightTrainingCycleRepository(database)
        val cycle = TrainingCycle.create(id = "cycle-1494", name = "Cycle", days = listOf(
            CycleDay.create(id = "day-1494", cycleId = "cycle-1494", dayNumber = 1, name = "Lift", routineId = "routine-1494"),
            CycleDay.restDay(id = "rest-1494", cycleId = "cycle-1494", dayNumber = 2),
        ))
        repository.saveCycle(cycle)
        repository.setActiveCycle(cycle.id, "default")
        val attempts = Channel<Triple<String, String, ActiveCycleAction>>(Channel.UNLIMITED)
        val observingRepository = object : TrainingCycleRepository by repository {
            override suspend fun applyActiveCycleAction(profileId: String, cycleId: String, action: ActiveCycleAction): com.devil.phoenixproject.domain.model.CycleProgress? {
                val result = repository.applyActiveCycleAction(profileId, cycleId, action)
                attempts.send(Triple(profileId, cycleId, action))
                return result
            }
        }
        val h = DWSMTestHarness(this, trainingCycleRepositoryOverride = observingRepository)
        try {
            val exercises = listOf("press", "row").mapIndexed { index, id ->
                val exercise = Exercise(id = id, name = id, muscleGroup = "Strength", muscleGroups = "Strength", equipment = "BAR")
                h.fakeExerciseRepo.addExercise(exercise)
                RoutineExercise(id = "re-$id", exercise = exercise, orderIndex = index, setReps = listOf(5), weightPerCableKg = 25f, programMode = ProgramMode.OldSchool)
            }
            val routine = Routine(id = "routine-1494", name = "Two lifts", exercises = exercises)
            h.fakeWorkoutRepo.addRoutine(routine)
            h.fakeBleRepo.simulateConnect("Vee_Test")
            advanceUntilIdle()
            val before = assertNotNull(repository.getCycleProgress(cycle.id))
            val generationBefore = assertNotNull(repository.getCycleSyncState(cycle.id))
            // An active but untouched cycle must not be completed by a standalone run.
            assertTrue(h.dwsm.loadRoutineAsync(routine))
            advanceUntilIdle()
            assertNull(h.coordinator.activeCycleId)
            completeSet(h, 0)
            completeSet(h, 1)
            finishSummary(h)
            assertEquals(before, repository.getCycleProgress(cycle.id))
            assertEquals(generationBefore, repository.getCycleSyncState(cycle.id))
            assertTrue(attempts.tryReceive().isFailure)
            assertTrue(h.dwsm.loadRoutineFromCycleAsync(routine.id, cycle.id, 1))
            advanceUntilIdle()
            assertEquals(cycle.id, h.coordinator.activeCycleId)
            assertEquals(1, h.coordinator.activeCycleDayNumber)
            completeSet(h, 0)
            assertEquals(before, SqlDelightTrainingCycleRepository(database).getCycleProgress(cycle.id))
            assertEquals(generationBefore, repository.getCycleSyncState(cycle.id))
            assertNull(h.coordinator.cycleDayCompletionEvent.value)
            completeSet(h, 1)
            finishSummary(h)
            assertEquals(Triple("default", cycle.id, ActiveCycleAction.Complete(1)), withContext(Dispatchers.IO) { withTimeout(5_000) { attempts.receive() } })
            advanceUntilIdle()
            val fresh = SqlDelightTrainingCycleRepository(database)
            val completed = assertNotNull(fresh.getCycleProgress(cycle.id))
            assertEquals(cycle.id, completed.cycleId)
            assertEquals(1, completed.currentDayNumber)
            assertEquals(setOf(1), completed.completedDays)
            assertNotNull(completed.lastCompletedDate)
            assertEquals(1, assertNotNull(h.coordinator.cycleDayCompletionEvent.value).dayNumber)
            val generationAfter = assertNotNull(fresh.getCycleSyncState(cycle.id))
            assertTrue(generationAfter.dirtyGeneration > generationBefore.dirtyGeneration)

            // Re-run the entire cycle-origin routine for the same already completed day.
            assertTrue(h.dwsm.loadRoutineFromCycleAsync(routine.id, cycle.id, 1))
            advanceUntilIdle()
            completeSet(h, 0)
            completeSet(h, 1)
            finishSummary(h)
            assertEquals(Triple("default", cycle.id, ActiveCycleAction.Complete(1)), withContext(Dispatchers.IO) { withTimeout(5_000) { attempts.receive() } })
            advanceUntilIdle()
            assertEquals(completed, fresh.getCycleProgress(cycle.id))
            assertEquals(generationAfter, fresh.getCycleSyncState(cycle.id))

            // A completed standalone routine must not affect the active cycle either.
            assertTrue(h.dwsm.loadRoutineAsync(routine))
            advanceUntilIdle()
            completeSet(h, 0)
            completeSet(h, 1)
            finishSummary(h)
            assertEquals(completed, SqlDelightTrainingCycleRepository(database).getCycleProgress(cycle.id))
            assertEquals(generationAfter, fresh.getCycleSyncState(cycle.id))
        } finally {
            h.cleanup()
        }
    }

    private fun completeSet(h: DWSMTestHarness, exerciseIndex: Int) {
        if (h.coordinator.workoutState.value !is WorkoutState.Active) {
            h.dwsm.enterSetReady(exerciseIndex, 0)
            h.testScope.testScheduler.advanceUntilIdle()
            h.activeSessionEngine.startWorkout(skipCountdown = true)
            h.testScope.testScheduler.advanceUntilIdle()
        }
        assertEquals(exerciseIndex, h.coordinator.currentExerciseIndex.value)
        assertEquals(0, h.coordinator.currentSetIndex.value)
        h.coordinator._repCount.value = RepCount(warmupReps = 0, workingReps = 5, totalReps = 5, isWarmupComplete = true)
        h.coordinator.collectedMetrics.seed(WorkoutMetric(timestamp = 100L, loadA = 40f, loadB = 40f, positionA = 100f, positionB = 100f, velocityA = 50.0, velocityB = 50.0))
        h.activeSessionEngine.handleSetCompletion(h.activeSessionEngine.currentExecutionLeaseForTest(), SetEndReason.TARGET_REPS_REACHED)
        h.testScope.testScheduler.advanceUntilIdle()
    }

    private fun finishSummary(h: DWSMTestHarness) {
        assertTrue(h.coordinator.workoutState.value is WorkoutState.SetSummary)
        val engine = h.activeSessionEngine
        val completion = assertNotNull(engine.claimedCompletion(engine.currentExecutionLeaseForTest()))
        assertNotNull(engine.flowDelegate).proceedFromSummary(completion)
        h.testScope.testScheduler.advanceUntilIdle()
    }
}
