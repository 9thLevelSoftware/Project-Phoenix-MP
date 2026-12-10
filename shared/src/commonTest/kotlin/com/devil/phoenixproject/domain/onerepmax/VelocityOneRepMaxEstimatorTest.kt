package com.devil.phoenixproject.domain.onerepmax

import com.devil.phoenixproject.domain.assessment.AssessmentEngine
import com.devil.phoenixproject.util.Constants
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VelocityOneRepMaxEstimatorTest {
    private val estimator = VelocityOneRepMaxEstimator(AssessmentEngine())

    private fun point(load: Float, mcvMmS: Float, ts: Long = 0L) =
        WorkoutVelocityPoint(loadPerCableKg = load, mcvMmS = mcvMmS, timestampMs = ts, workingReps = 5)

    @Test fun `three distinct loads produce a passing estimate`() {
        // load 40 @ 1.2 m/s, 60 @ 0.9 m/s, 80 @ 0.6 m/s → perfectly linear → 1RM ~100kg at 0.30 m/s
        val result = estimator.estimate(
            points = listOf(point(40f, 1200f), point(60f, 900f), point(80f, 600f)),
            mvtMs = 0.30f,
        )
        assertNotNull(result)
        assertTrue(result.passedQualityGate, "3 clean points on a line should pass")
        assertTrue(result.estimatedPerCableKg in 95f..105f, "expected ~100kg, got ${result.estimatedPerCableKg}")
    }

    @Test fun `per-cable extrapolation between the two ceilings is clamped to the per-cable max`() {
        // 70 @ 0.80 m/s, 90 @ 0.60, 110 @ 0.40 → slope -0.01, intercept 1.50.
        // At 0.30 m/s: (0.30 - 1.50) / -0.01 = 120 kg per cable.
        // 120 is above the per-cable max (110) and below the machine total (220),
        // so a total-machine clamp would have kept it.
        val result = estimator.estimate(
            points = listOf(point(70f, 800f), point(90f, 600f), point(110f, 400f)),
            mvtMs = 0.30f,
        )
        assertNotNull(result)
        assertEquals(Constants.MAX_WEIGHT_PER_CABLE_KG, result.estimatedPerCableKg, 0.1f)
        assertFalse(result.passedQualityGate, "an extrapolation above the per-cable ceiling must not pass")
    }

    @Test fun `per-cable extrapolation past the machine total clamps to the per-cable max`() {
        // Gentle slope: 90 @ 1.00, 95 @ 0.99, 100 @ 0.98 → at 0.30 m/s the line is ~440 kg.
        // That used to be stored as the 220 kg machine total, which is not a per-cable load.
        val result = estimator.estimate(
            points = listOf(point(90f, 1000f), point(95f, 990f), point(100f, 980f)),
            mvtMs = 0.30f,
        )
        assertNotNull(result)
        assertEquals(Constants.MAX_WEIGHT_PER_CABLE_KG, result.estimatedPerCableKg, 0.1f)
    }

    @Test fun `raw estimates far beyond the observed span fail even with perfect fit`() {
        val fixtures = listOf(
            listOf(point(10f, 610f), point(20f, 600f), point(30f, 590f)) to 320f,
            listOf(point(10f, 1200f), point(20f, 1100f), point(30f, 1000f)) to 100f,
        )
        for ((points, rawEstimate) in fixtures) {
            val result = assertNotNull(estimator.estimate(points, 0.30f))
            assertTrue(result.r2 >= 0.99f)
            assertEquals(minOf(rawEstimate, Constants.MAX_WEIGHT_PER_CABLE_KG), result.estimatedPerCableKg, 0.1f)
            assertFalse(result.passedQualityGate, "raw estimate $rawEstimate must be rejected")
        }
    }

    @Test fun `observed span boundary is inclusive`() {
        val points = listOf(point(10f, 625f), point(20f, 500f), point(30f, 375f))
        val result = assertNotNull(estimator.estimate(points, 0.125f))
        assertEquals(50f, result.estimatedPerCableKg, 0.001f)
        assertTrue(result.passedQualityGate)
        val beyond = assertNotNull(estimator.estimate(points, 0.124f))
        assertFalse(beyond.passedQualityGate)
    }

    @Test fun `hardware ceiling boundary is inclusive`() {
        val points = listOf(point(70f, 625f), point(80f, 500f), point(90f, 375f))
        val result = assertNotNull(estimator.estimate(points, 0.125f))
        assertEquals(110f, result.estimatedPerCableKg, 0.001f)
        assertTrue(result.passedQualityGate)
        val beyond = assertNotNull(estimator.estimate(points, 0.124f))
        assertFalse(beyond.passedQualityGate)
    }

    @Test fun `nonfinite extrapolation cannot pass`() {
        val points = listOf(point(10f, 625f), point(20f, 500f), point(30f, 375f))
        val result = estimator.estimate(points, Float.NEGATIVE_INFINITY)
        assertTrue(result == null || !result.passedQualityGate)
    }

    @Test fun `single distinct load returns null`() {
        assertNull(estimator.estimate(listOf(point(60f, 800f), point(60f, 790f)), mvtMs = 0.30f))
    }

    @Test fun `positive slope returns null`() {
        // velocity increasing with load is non-physiological -> AssessmentEngine rejects
        assertNull(estimator.estimate(listOf(point(40f, 600f), point(80f, 900f)), mvtMs = 0.30f))
    }

    @Test fun `duplicate loads are deduped keeping most recent`() {
        // newest 60kg point (ts=100) should win over older (ts=1); 80kg adds the required 3rd distinct load
        val result = estimator.estimate(
            points = listOf(
                point(40f, 1200f, ts = 50),
                point(60f, 900f, ts = 100),
                point(60f, 100f, ts = 1),
                point(80f, 600f, ts = 150),
            ),
            mvtMs = 0.30f,
        )
        assertNotNull(result)
        // 3 unique load buckets after dedup (40, 60-winner, 80)
        assertTrue(result.distinctLoads == 3)
    }

    @Test fun `warmup-only or zero-rep points excluded by caller contract are not required here`() {
        // estimator trusts caller to pass working points; verify it still needs 3 distinct loads
        assertNull(estimator.estimate(listOf(point(50f, 700f)), mvtMs = 0.20f))
    }

    // Issue #644: a velocity-1RM estimate that hits AssessmentEngine's 1.0 kg hardware floor
    // means the regression didn't reach the 1RM velocity — diagnostic, not a usable baseline.
    // The estimator must mark it unpassing so the resolver falls through to stored-1RM / PR
    // fallback and the producer (ComputeVelocityOneRepMaxUseCase) never persists it.

    @Test fun `estimate that lands on the 1 kg hardware floor is not passing`() {
        // Points (1kg@0.5, 2kg@0.3, 3kg@0.1 m/s) → OLS slope -0.20, intercept 0.70.
        // At mvtMs=0.50: load = (0.50 - 0.70) / -0.20 = 1.0 kg → hardware floor.
        val result = estimator.estimate(
            points = listOf(
                point(1f, 500f),
                point(2f, 300f),
                point(3f, 100f),
            ),
            mvtMs = 0.50f,
        )
        assertNotNull(result, "estimator should still return a result for visibility")
        assertTrue(result.estimatedPerCableKg <= VelocityOneRepMaxEstimator.MIN_USABLE_ESTIMATE_KG,
            "expected estimate at/below floor, got ${result.estimatedPerCableKg}")
        assertFalse(result.passedQualityGate,
            "a floor-clamped estimate must not be marked passing (Issue #644)")
    }

    @Test fun `isUsableEstimate predicate matches the documented contract`() {
        // The shared predicate is the single source of truth — verify the boundary.
        assertFalse(VelocityOneRepMaxEstimator.isUsableEstimate(0f))
        assertFalse(VelocityOneRepMaxEstimator.isUsableEstimate(1.0f))
        assertTrue(VelocityOneRepMaxEstimator.isUsableEstimate(1.5f))
        assertTrue(VelocityOneRepMaxEstimator.isUsableEstimate(100f))
    }

    @Test fun `MIN_USABLE_ESTIMATE_KG equals 1 kg`() {
        // Document the floor explicitly so a future refactor doesn't drift the contract.
        assertEquals(1.0f, VelocityOneRepMaxEstimator.MIN_USABLE_ESTIMATE_KG)
    }
}
