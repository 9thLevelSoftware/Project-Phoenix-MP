package com.devil.phoenixproject.domain.usecase

import com.devil.phoenixproject.data.repository.VelocityOneRepMaxEntity
import com.devil.phoenixproject.domain.assessment.AssessmentEngine
import com.devil.phoenixproject.domain.model.CompletedSet
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.SetType
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.onerepmax.MvtProvider
import com.devil.phoenixproject.domain.onerepmax.VelocityOneRepMaxEstimator
import com.devil.phoenixproject.domain.onerepmax.WorkoutVelocityPoint
import com.devil.phoenixproject.testutil.FakeCompletedSetRepository
import com.devil.phoenixproject.testutil.FakePersonalRecordRepository
import com.devil.phoenixproject.testutil.FakeProfileExerciseBaselineRepository
import com.devil.phoenixproject.testutil.FakeVelocityOneRepMaxRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ResolveRoutineScalingBaselineUseCaseTest {
    private suspend fun resolveHistory(strongCompletedAt: Long, strongWeight: Float, strongReps: Int, sourceSessionId: String? = "other"): RoutineScalingBaseline? {
        val now = 3_000_000_000L
        // Each velocity timestamp is a session START, not the completed-set time.
        val points = listOf(
            WorkoutVelocityPoint(40f, 1200f, now - 300_000, 5),
            WorkoutVelocityPoint(60f, 900f, now - 200_000, 5),
            WorkoutVelocityPoint(80f, 600f, now - 100_000, 10, sourceSessionId,
                if (sourceSessionId == "s" && strongWeight == 80f && strongReps == 10) "set" else null),
        )
        val sets = FakeCompletedSetRepository().apply {
            registerSessionContext("s", "ex", "profile", ProgramMode.OldSchool.displayName)
            eligibleWorkingSetsForOneRepMax += CompletedSet(
                id = "set", sessionId = "s", plannedSetId = null, setNumber = 1,
                setType = SetType.STANDARD, actualReps = strongReps, actualWeightKg = strongWeight,
                loggedRpe = null, isPr = false, completedAt = strongCompletedAt,
                setEndReason = SetEndReason.TARGET_REPS_REACHED,
            )
        }
        val compute = ComputeVelocityOneRepMaxUseCase(
            workoutPoints = { _, _, _ -> points },
            exerciseLookup = { object : MvtExerciseView {
                override val name = "Back Squat"
                override val muscleGroups = "Legs"
                override val mvtOverrideMs = 0.3f
            } },
            personalMvtLookup = { _, _ -> null }, mvtProvider = MvtProvider(),
            estimator = VelocityOneRepMaxEstimator(AssessmentEngine()), persist = { _, _, _, _ -> error("unexpected write") },
        )
        return ResolveRoutineScalingBaselineUseCase(
            FakePersonalRecordRepository(), FakeProfileExerciseBaselineRepository(),
            FakeVelocityOneRepMaxRepository(), sets, { now }, compute,
        )("ex", ProgramMode.OldSchool, "profile", ScalingBasis.ESTIMATED_1RM)
    }

    @Test fun `source session completion is not newer evidence against itself`() = runTest {
        val result = assertNotNull(resolveHistory(3_000_000_000L - 90_000, 80f, 10, "s"))
        assertEquals(RoutineScalingBaselineSource.VELOCITY_ESTIMATE, result.source)
    }

    @Test fun `different set in source session can contradict fit`() = runTest {
        val result = assertNotNull(resolveHistory(3_000_000_000L - 90_000, 100f, 10, "s"))
        assertEquals(RoutineScalingBaselineSource.REP_DERIVED_ESTIMATE, result.source)
    }

    @Test fun `fit timing excludes superseded bucket points`() = runTest {
        val now = 3_000_000_000L
        val points = listOf(
            WorkoutVelocityPoint(40f, 1200f, now - 500, 5),
            WorkoutVelocityPoint(40f, 1200f, now - 300, 5),
            WorkoutVelocityPoint(60f, 900f, now - 200, 5),
            WorkoutVelocityPoint(80f, 600f, now - 100, 5),
        )
        val compute = ComputeVelocityOneRepMaxUseCase(
            workoutPoints = { _, _, _ -> points },
            exerciseLookup = { object : MvtExerciseView {
                override val name = "Back Squat"
                override val muscleGroups = "Legs"
                override val mvtOverrideMs = 0.3f
            } },
            personalMvtLookup = { _, _ -> null }, mvtProvider = MvtProvider(),
            estimator = VelocityOneRepMaxEstimator(AssessmentEngine()), persist = { _, _, _, _ -> error("unexpected write") },
        )
        val fit = assertNotNull(compute.calculate("ex", "profile", now))
        assertEquals(now - 300, fit.earliestSourceTimestamp)
        assertEquals(now - 100, fit.sourceTimestamp)
    }

    @Test fun `independent set matching source rep bound still contradicts fit`() = runTest {
        val result = assertNotNull(resolveHistory(3_000_000_000L - 90_000, 80f, 10))
        assertEquals(RoutineScalingBaselineSource.REP_DERIVED_ESTIMATE, result.source)
    }

    @Test fun `unknown source identity does not suppress independent evidence`() = runTest {
        val result = assertNotNull(resolveHistory(3_000_000_000L - 90_000, 80f, 10, null))
        assertEquals(RoutineScalingBaselineSource.REP_DERIVED_ESTIMATE, result.source)
    }

    @Test fun `source identities follow load bucket selection`() {
        val estimator = VelocityOneRepMaxEstimator(AssessmentEngine())
        val selected = estimator.selectFitPoints(listOf(
            WorkoutVelocityPoint(80f, 600f, 100, 10, "older"),
            WorkoutVelocityPoint(80f, 600f, 200, 10, "newer"),
            WorkoutVelocityPoint(0f, 600f, 300, 10, "invalid"),
        ))
        assertEquals(listOf("newer"), selected.map { it.sessionId })
    }

    @Test fun `intervening stronger working set cannot be hidden by a later source session`() = runTest {
        val result = assertNotNull(resolveHistory(3_000_000_000L - 150_000, 100f, 10))
        assertEquals(RoutineScalingBaselineSource.REP_DERIVED_ESTIMATE, result.source)
    }

    @Test fun `current source fit replaces cache without writing history`() = runTest {
        val now = 3_000_000_000L
        val points = listOf(
            WorkoutVelocityPoint(40f, 1200f, now - 3, 5),
            WorkoutVelocityPoint(60f, 900f, now - 2, 5),
            WorkoutVelocityPoint(80f, 600f, now - 1, 5),
            WorkoutVelocityPoint(0f, 600f, now, 5), // unusable, not provenance
            WorkoutVelocityPoint(80f, 600f, now + 1, 5), // future data is excluded
        )
        var writes = 0
        val velocity = FakeVelocityOneRepMaxRepository().apply {
            latestPassing = VelocityOneRepMaxEntity(1, "ex", 20f, .3f, .99f, 3, true, now, "profile")
        }
        val compute = ComputeVelocityOneRepMaxUseCase(
            workoutPoints = { exercise, profile, since ->
                assertEquals("ex", exercise)
                assertEquals("profile", profile)
                assertEquals(now - 28L * 86_400_000L, since)
                points
            },
            exerciseLookup = { object : MvtExerciseView {
                override val name = "Back Squat"
                override val muscleGroups = "Legs"
                override val mvtOverrideMs = 0.3f
            } },
            personalMvtLookup = { _, _ -> null },
            mvtProvider = MvtProvider(),
            estimator = VelocityOneRepMaxEstimator(AssessmentEngine()),
            persist = { _, _, _, _ -> writes++ },
        )
        val resolver = ResolveRoutineScalingBaselineUseCase(
            FakePersonalRecordRepository(), FakeProfileExerciseBaselineRepository(), velocity,
            FakeCompletedSetRepository(), { now }, compute,
        )
        val result = resolver("ex", ProgramMode.OldSchool, "profile", ScalingBasis.ESTIMATED_1RM)
        val expected = assertNotNull(VelocityOneRepMaxEstimator(AssessmentEngine()).estimate(points, 0.3f))
        assertNotNull(result)
        assertEquals(RoutineScalingBaselineSource.VELOCITY_ESTIMATE, result.source)
        assertEquals(expected.estimatedPerCableKg, result.weightPerCableKg)
        assertEquals(now - 1, result.sourceTimestamp)
        assertEquals(0, writes)
    }

    @Test fun `insufficient current points cannot revive historical passing estimate`() = runTest {
        val now = 3_000_000_000L
        val velocity = FakeVelocityOneRepMaxRepository().apply {
            latestPassing = VelocityOneRepMaxEntity(1, "ex", 20f, .3f, .99f, 3, true, now, "profile")
        }
        val baseline = FakeProfileExerciseBaselineRepository().apply { set("profile", "ex", 80f, now) }
        val compute = ComputeVelocityOneRepMaxUseCase(
            workoutPoints = { _, _, _ -> listOf(WorkoutVelocityPoint(40f, 1000f, now, 5)) },
            exerciseLookup = { object : MvtExerciseView {
                override val name = "Back Squat"
                override val muscleGroups = "Legs"
                override val mvtOverrideMs = null
            } },
            personalMvtLookup = { _, _ -> null }, mvtProvider = MvtProvider(),
            estimator = VelocityOneRepMaxEstimator(AssessmentEngine()), persist = { _, _, _, _ -> error("unexpected history write") },
        )
        val resolver = ResolveRoutineScalingBaselineUseCase(
            FakePersonalRecordRepository(), baseline, velocity, FakeCompletedSetRepository(), { now }, compute,
        )
        val result = resolver("ex", ProgramMode.OldSchool, "profile", ScalingBasis.ESTIMATED_1RM)
        assertNotNull(result)
        assertEquals(RoutineScalingBaselineSource.STORED_ONE_REP_MAX, result.source)
        assertEquals(80f, result.weightPerCableKg)
    }
}
