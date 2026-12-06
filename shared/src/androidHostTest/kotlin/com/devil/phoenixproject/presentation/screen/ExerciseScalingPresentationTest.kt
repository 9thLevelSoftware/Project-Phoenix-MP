package com.devil.phoenixproject.presentation.screen

import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.usecase.RoutineScalingBaselineSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseScalingPresentationTest {
    @Test
    fun `unavailable selected basis never uses an unrelated PR`() {
        assertEquals(ScalingSubtitle.UNAVAILABLE, scalingSubtitle(ScalingBasis.ESTIMATED_1RM, false, null))
    }

    @Test
    fun `stored baseline is identified even for PR basis`() {
        assertEquals(ScalingSubtitle.RESOLVED_SOURCE, scalingSubtitle(ScalingBasis.MAX_WEIGHT_PR, true, RoutineScalingBaselineSource.STORED_ONE_REP_MAX))
    }

    @Test
    fun `row divergence compares percentages even if weights round equally`() {
        assertFalse(differsFromExerciseDefault(80, 80))
        assertTrue(differsFromExerciseDefault(81, 80))
        assertFalse(differsFromExerciseDefault(null, 80))
        assertFalse(differsFromExerciseDefault(81, null))
    }
}
