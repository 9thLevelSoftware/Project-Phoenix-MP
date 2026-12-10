package com.devil.phoenixproject.domain.usecase

import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.testutil.FakeCompletedSetRepository
import com.devil.phoenixproject.testutil.FakePersonalRecordRepository
import com.devil.phoenixproject.testutil.FakeProfileExerciseBaselineRepository
import com.devil.phoenixproject.testutil.FakeVelocityOneRepMaxRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class UnavailableRoutineWeightsTest {
    private val resolver = ResolveRoutineWeightsUseCase(
        FakePersonalRecordRepository(), FakeProfileExerciseBaselineRepository(),
        FakeVelocityOneRepMaxRepository(), FakeCompletedSetRepository(),
    )

    private fun exercise(id: String? = "bench", percent: Boolean = true) = RoutineExercise(
        id = "entry", exercise = Exercise(id = id, name = "Bench", muscleGroup = "Chest"),
        orderIndex = 0, usePercentOfPR = percent, scalingBasis = ScalingBasis.ESTIMATED_1RM,
        weightPerCableKg = 42f, setWeightsPerCableKg = listOf(43f),
    )

    @Test
    fun missingEstimateIsExplicitlyUnavailable() = runTest {
        val result = resolver(exercise())
        assertTrue(!result.isAvailable)
        assertTrue(result.fallbackReason?.startsWith("Unavailable:") == true)
    }

    @Test
    fun missingExerciseIdIsExplicitlyUnavailable() = runTest {
        val result = resolver(exercise(id = null))
        assertTrue(!result.isAvailable)
        assertTrue(result.fallbackReason?.startsWith("Unavailable:") == true)
    }

    @Test
    fun switchingPercentBasisCannotReviveSavedDerivedWeights() = runTest {
        val previouslyDerived = exercise().copy(weightPercentOfPR = 80, setWeightsPercentOfPR = listOf(85))
        for (basis in listOf(ScalingBasis.MAX_WEIGHT_PR, ScalingBasis.MAX_VOLUME_PR)) {
            val result = resolver(previouslyDerived.copy(scalingBasis = basis))
            assertTrue(!result.isAvailable, "Missing $basis baseline must not revive saved weights")
            assertTrue(result.fallbackReason?.startsWith("Unavailable:") == true)
        }
    }

    @Test
    fun manualWeightsRemainUnchanged() = runTest {
        val result = resolver(exercise(id = null, percent = false))
        assertEquals(42f, result.baseWeight)
        assertEquals(listOf(43f), result.setWeights)
        assertEquals(null, result.fallbackReason)
    }
}
