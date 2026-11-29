package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.local.ExerciseImporter
import com.devil.phoenixproject.data.repository.SqlDelightCompletedSetRepository
import com.devil.phoenixproject.data.repository.SqlDelightExerciseRepository
import com.devil.phoenixproject.data.repository.SqlDelightWorkoutRepository
import com.devil.phoenixproject.data.sync.PortalSyncAdapter
import com.devil.phoenixproject.database.PhoenixDatabase
import com.devil.phoenixproject.domain.model.ExerciseCableIntent
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.FakePreferencesManager
import com.devil.phoenixproject.testutil.createTestDriver
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalCoroutinesApi::class)
class Issue1432RopeSummaryTest {
    private companion object {
        const val EXERCISE_ID = "Triceps_Overhead_Extension_with_Rope"
        const val WORKING_REPS = 15
        const val WARMUP_REPS = 3
        const val LOAD_KG = 85f / 2.2046226f
    }

    @Test fun cleanSingleCable() = checkSet(movesA = true, movesB = false)
    @Test fun stationaryBTransient() = checkSet(movesA = true, movesB = false, transient = true)
    @Test fun stationaryATransient() = checkSet(movesA = false, movesB = true, transient = true)
    @Test fun bothCablesMoving() = checkSet(movesA = true, movesB = true)

    private fun checkSet(movesA: Boolean, movesB: Boolean, transient: Boolean = false) = runTest {
        val driver = createTestDriver()
        try {
            val db = PhoenixDatabase(driver)
            val importer = ExerciseImporter(db)
            val exercises = SqlDelightExerciseRepository(db, importer, FakePreferencesManager())
            val resource = "src/commonMain/composeResources/files/exercises.json"
            val catalog = listOf(File(resource), File("shared", resource)).first { it.isFile }
            importer.importFromFreeExerciseJson(catalog.readText()).getOrThrow()
            val exerciseId = if (movesA && movesB) "Cable_Crossover" else EXERCISE_ID
            val exercise = assertNotNull(exercises.getExerciseById(exerciseId))
            assertEquals(ExerciseCableIntent.EITHER, exercise.cableIntent)
            assertNull(exercise.preferredCableCount)

            val completedSets = SqlDelightCompletedSetRepository(db)
            val harness = DWSMTestHarness(
                testScope = this,
                workoutRepositoryOverride = SqlDelightWorkoutRepository(db, exercises),
                completedSetRepositoryOverride = completedSets,
            )
            try {
                harness.fakeExerciseRepo.addExercise(exercise)
                harness.fakeBleRepo.simulateConnect("Vee_Test")
                harness.dwsm.updateWorkoutParameters(
                    WorkoutParameters(
                        programMode = ProgramMode.OldSchool,
                        selectedExerciseId = exerciseId,
                        weightPerCableKg = LOAD_KG,
                        warmupReps = WARMUP_REPS,
                        reps = WORKING_REPS,
                        stallDetectionEnabled = false,
                    ),
                )
                harness.dwsm.startWorkout(skipCountdown = true)
                advanceUntilIdle()
                assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
                val sessionId = harness.activeSessionEngine.currentExecutionLeaseForTest().sessionId
                val published = async(start = CoroutineStart.UNDISPATCHED) {
                    harness.coordinator.workoutState.filterIsInstance<WorkoutState.SetSummary>().first()
                }

                for (rep in 1..WARMUP_REPS + WORKING_REPS) {
                    for ((phase, position) in listOf(120f, 240f, 360f, 240f).withIndex()) {
                        advanceTimeBy(100L)
                        val velocity = if (phase == 0 || phase == 3) -120.0 else 120.0
                        // A single 8 kg load sample, without any travel on the parked side.
                        val parkedLoad = if (transient && rep == WARMUP_REPS + 2 && phase == 1) 8f else 0f
                        harness.fakeBleRepo.emitMetric(
                            WorkoutMetric(
                                timestamp = harness.nowMs,
                                positionA = if (movesA) position else 0f,
                                positionB = if (movesB) position else 0f,
                                velocityA = if (movesA) velocity else 0.0,
                                velocityB = if (movesB) velocity else 0.0,
                                loadA = if (movesA) LOAD_KG else parkedLoad,
                                loadB = if (movesB) LOAD_KG else parkedLoad,
                            ),
                        )
                        runCurrent()
                    }
                    val working = (rep - WARMUP_REPS).coerceAtLeast(0)
                    harness.fakeBleRepo.emitRepNotification(
                        harness.modernRepPacket(
                            topCounter = rep,
                            completeCounter = rep,
                            repsRomCount = minOf(rep, WARMUP_REPS),
                            repsRomTotal = WARMUP_REPS,
                            repsSetCount = working,
                            repsSetTotal = WORKING_REPS,
                            timestamp = harness.nowMs,
                        ),
                    )
                    runCurrent()
                    if (working < WORKING_REPS) assertEquals(working, harness.coordinator.repCount.value.workingReps)
                }

                val summary = published.await() // Target rep triggered completion; no manual stop or synthetic session.
                val cables = if (movesA && movesB) 2 else 1
                val perCableVolume = LOAD_KG * WORKING_REPS
                if (transient) {
                    assertEquals(1, summary.metrics.count { (if (movesA) it.loadB else it.loadA) == 8f })
                }
                assertEquals(WORKING_REPS, summary.workingReps)
                assertEquals(cables, summary.cableCount)
                assertEquals(perCableVolume * cables, summary.totalVolumeKg, 0.01f)

                // Summary publication can time out its wait for the real IO transaction.
                withContext(Dispatchers.Default) {
                    withTimeout(5_000) { completedSets.getCompletedSetsFlow(sessionId).first { it.isNotEmpty() } }
                }
                val saved = assertNotNull(SqlDelightWorkoutRepository(db, exercises).getSession(sessionId))
                assertEquals(exerciseId, saved.exerciseId)
                assertEquals(WORKING_REPS, saved.workingReps)
                assertEquals(cables, saved.cableCount)
                assertEquals(perCableVolume * cables, assertNotNull(saved.totalVolumeKg), 0.01f)

                val dto = PortalSyncAdapter.toPortalWorkoutSessions(
                    listOf(PortalSyncAdapter.SessionWithReps(saved)), "test-user",
                ).single()
                val exerciseDto = dto.exercises.single()
                assertEquals(exerciseId, exerciseDto.exerciseId)
                assertEquals(cables, exerciseDto.cableCount)
                assertEquals(perCableVolume, dto.totalVolume, 0.01f)
            } finally {
                harness.cleanup()
                harness.workoutScope.coroutineContext.job.join()
            }
        } finally {
            driver.close()
        }
    }
}
