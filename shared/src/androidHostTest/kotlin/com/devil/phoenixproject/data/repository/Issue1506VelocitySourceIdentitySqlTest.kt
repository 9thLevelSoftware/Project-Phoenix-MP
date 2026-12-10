package com.devil.phoenixproject.data.repository

import com.devil.phoenixproject.domain.assessment.AssessmentEngine
import com.devil.phoenixproject.domain.model.*
import com.devil.phoenixproject.domain.onerepmax.MvtProvider
import com.devil.phoenixproject.domain.onerepmax.VelocityOneRepMaxEstimator
import com.devil.phoenixproject.domain.usecase.*
import com.devil.phoenixproject.testutil.*
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class Issue1506VelocitySourceIdentitySqlTest {
    @Test fun `real session query preserves identity through fit and completed sets`() = runTest {
        val db = createTestDatabase()
        db.seedExercise("ex", "Bench")
        val workouts = SqlDelightWorkoutRepository(db, FakeExerciseRepository())
        val sets = SqlDelightCompletedSetRepository(db)
        val now = 3_000_000_000L
        for ((index, load) in listOf(40f, 60f, 80f).withIndex()) {
            val id = "session-$index"
            val start = now - (3 - index) * 1000L
            workouts.commitCompletedSet(
                session = WorkoutSession(id = id, timestamp = start, mode = ProgramMode.OldSchool.displayName,
                    reps = 10, weightPerCableKg = load, totalReps = 10, workingReps = 10,
                    exerciseId = "ex", profileId = "default", routineModifierApplied = false,
                    avgMcvMmS = 1200f - index * 300f),
                metrics = emptyList(),
                completedSet = CompletedSet(id = "$id-set", sessionId = id, plannedSetId = null,
                    setNumber = 0, setType = SetType.STANDARD, actualReps = 10, actualWeightKg = load,
                    loggedRpe = null, isPr = false, completedAt = start + 100,
                    setEndReason = SetEndReason.TARGET_REPS_REACHED),
                repMetrics = emptyList(), repBiomechanics = emptyList(),
            )
        }
        val points = workouts.getVelocityPointsForExercise("ex", "default", now - 5000)
        assertEquals(setOf("session-0", "session-1", "session-2"), points.mapNotNull { it.sessionId }.toSet())
        val completed = sets.getEligibleWorkingSetsForOneRepMax("ex", "default", ProgramMode.OldSchool.displayName, now - 5000, now)
        assertEquals(points.mapNotNull { it.sessionId }.toSet(), completed.map { it.sessionId }.toSet())
        val compute = ComputeVelocityOneRepMaxUseCase(
            workoutPoints = workouts::getVelocityPointsForExercise,
            exerciseLookup = { object : MvtExerciseView {
                override val name = "Bench"; override val muscleGroups = "Chest"; override val mvtOverrideMs = 0.3f
            } }, personalMvtLookup = { _, _ -> null }, mvtProvider = MvtProvider(),
            estimator = VelocityOneRepMaxEstimator(AssessmentEngine()), persist = { _, _, _, _ -> error("unexpected write") },
        )
        val fit = assertNotNull(compute.calculate("ex", "default", now))
        assertEquals(completed.map { it.sessionId }.toSet(), fit.sourceSessionIds)
        val resolver = ResolveRoutineScalingBaselineUseCase(FakePersonalRecordRepository(),
            FakeProfileExerciseBaselineRepository(), FakeVelocityOneRepMaxRepository(), sets, { now }, compute)
        assertEquals(RoutineScalingBaselineSource.VELOCITY_ESTIMATE,
            assertNotNull(resolver("ex", ProgramMode.OldSchool, "default", ScalingBasis.ESTIMATED_1RM)).source)

        // A second set shares the session, so session identity alone cannot identify
        // which completed set produced the captured velocity point.
        db.phoenixDatabaseQueries.insertCompletedSetRow(CompletedSet(
            id = "independent", sessionId = "session-2", plannedSetId = null,
            setNumber = 1, setType = SetType.STANDARD, actualReps = 10, actualWeightKg = 110f,
            loggedRpe = null, isPr = false, completedAt = now - 500,
            setEndReason = SetEndReason.TARGET_REPS_REACHED,
        ))
        val ambiguous = workouts.getVelocityPointsForExercise("ex", "default", now - 5000)
            .single { it.sessionId == "session-2" }
        assertEquals(null, ambiguous.completedSetId)
        assertEquals(RoutineScalingBaselineSource.REP_DERIVED_ESTIMATE,
            assertNotNull(resolver("ex", ProgramMode.OldSchool, "default", ScalingBasis.ESTIMATED_1RM)).source)
    }
}
