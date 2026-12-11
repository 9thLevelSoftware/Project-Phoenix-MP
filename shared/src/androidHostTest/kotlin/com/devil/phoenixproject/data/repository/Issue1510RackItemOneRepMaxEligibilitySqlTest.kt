package com.devil.phoenixproject.data.repository

import com.devil.phoenixproject.domain.model.CompletedSet
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.SetType
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.usecase.ResolveRoutineScalingBaselineUseCase
import com.devil.phoenixproject.domain.usecase.RoutineScalingBaselineSource
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakePersonalRecordRepository
import com.devil.phoenixproject.testutil.FakeProfileExerciseBaselineRepository
import com.devil.phoenixproject.testutil.FakeVelocityOneRepMaxRepository
import com.devil.phoenixproject.testutil.createTestDatabase
import com.devil.phoenixproject.testutil.seedExercise
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Issue #1510: a selected rack item makes a set ineligible for the rep-derived Est. 1RM only
 * through the load it adds or offsets. The session's resolved externalAddedLoadKg and
 * counterweightKg carry that load; an item with no load effect leaves the cable load whole.
 */
class Issue1510RackItemOneRepMaxEligibilitySqlTest {
    @Test
    fun `rack items exclude a set only when they add or offset load`() = runTest {
        val database = createTestDatabase()
        val workoutRepository = SqlDelightWorkoutRepository(database, FakeExerciseRepository())
        val completedSetRepository = SqlDelightCompletedSetRepository(database)
        val now = currentTimeMillis()
        database.seedExercise(EXERCISE_ID, name = "Low Row")

        val handle = RackItem(id = "handle", name = "Row Handle", weightKg = 0.5f, behavior = RackItemBehavior.DISPLAY_ONLY)
        val bar = RackItem(id = "bar", name = "Row Bar", weightKg = 2f, behavior = RackItemBehavior.ADDED_RESISTANCE)
        val assist = RackItem(id = "assist", name = "Assist Band", weightKg = 5f, behavior = RackItemBehavior.COUNTERWEIGHT)

        commitCandidate(workoutRepository, "no-rack", now - 4_000L, weightKg = 40f)
        commitCandidate(workoutRepository, "display-only", now - 3_000L, weightKg = 50f, rackItems = listOf(handle))
        commitCandidate(
            workoutRepository,
            "added-resistance",
            now - 2_000L,
            weightKg = 90f,
            rackItems = listOf(bar),
            externalAddedLoadKg = 2f,
        )
        commitCandidate(
            workoutRepository,
            "counterweight",
            now - 1_000L,
            weightKg = 95f,
            rackItems = listOf(assist),
            counterweightKg = 5f,
        )

        val candidates = completedSetRepository.getEligibleWorkingSetsForOneRepMax(
            exerciseId = EXERCISE_ID,
            profileId = PROFILE_ID,
            mode = ProgramMode.OldSchool.displayName,
            completedAtSince = now - VALIDITY_WINDOW_MS,
            completedAtUntil = now,
        )

        assertEquals(setOf("no-rack", "display-only"), candidates.map { it.sessionId }.toSet())

        val resolved = ResolveRoutineScalingBaselineUseCase(
            prRepository = FakePersonalRecordRepository(),
            baselineRepository = FakeProfileExerciseBaselineRepository(),
            velocityOneRepMaxRepository = FakeVelocityOneRepMaxRepository(),
            completedSetRepository = completedSetRepository,
            nowMillis = { now },
        )(
            exerciseId = EXERCISE_ID,
            mode = ProgramMode.OldSchool,
            profileId = PROFILE_ID,
            basis = ScalingBasis.ESTIMATED_1RM,
        )

        assertNotNull(resolved)
        assertEquals(RoutineScalingBaselineSource.REP_DERIVED_ESTIMATE, resolved.source)
        // Brzycki at 10 reps from the display-only set, not the excluded heavier loads.
        assertEquals(50f * 36f / 27f, resolved.weightPerCableKg, 0.0001f)
        assertEquals(now - 3_000L, resolved.sourceTimestamp)
    }

    private suspend fun commitCandidate(
        repository: SqlDelightWorkoutRepository,
        sessionId: String,
        completedAt: Long,
        weightKg: Float,
        reps: Int = 10,
        rackItems: List<RackItem> = emptyList(),
        externalAddedLoadKg: Float = 0f,
        counterweightKg: Float = 0f,
    ) {
        repository.commitCompletedSet(
            session = WorkoutSession(
                id = sessionId,
                timestamp = completedAt,
                mode = ProgramMode.OldSchool.displayName,
                reps = reps,
                weightPerCableKg = weightKg,
                totalReps = reps,
                workingReps = reps,
                exerciseId = EXERCISE_ID,
                routineModifierApplied = false,
                profileId = PROFILE_ID,
                externalAddedLoadKg = externalAddedLoadKg,
                counterweightKg = counterweightKg,
                rackItemsJson = Json.encodeToString(rackItems),
            ),
            metrics = emptyList(),
            completedSet = CompletedSet(
                id = "$sessionId-set",
                sessionId = sessionId,
                plannedSetId = null,
                routineExerciseId = null,
                setNumber = 0,
                setType = SetType.STANDARD,
                attemptNumber = 1,
                actualReps = reps,
                actualWeightKg = weightKg,
                loggedRpe = null,
                isPr = false,
                completedAt = completedAt,
                setEndReason = SetEndReason.TARGET_REPS_REACHED,
            ),
            repMetrics = emptyList(),
            repBiomechanics = emptyList(),
        )
    }

    private companion object {
        const val PROFILE_ID = "issue-1510-profile"
        const val EXERCISE_ID = "issue-1510-low-row"
        const val VALIDITY_WINDOW_MS = 28L * 24L * 60L * 60L * 1_000L
    }
}
