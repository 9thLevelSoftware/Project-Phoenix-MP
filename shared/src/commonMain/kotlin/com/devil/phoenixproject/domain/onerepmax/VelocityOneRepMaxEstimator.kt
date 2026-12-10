package com.devil.phoenixproject.domain.onerepmax

import com.devil.phoenixproject.domain.assessment.AssessmentConfig
import com.devil.phoenixproject.domain.assessment.AssessmentEngine
import com.devil.phoenixproject.domain.assessment.LoadCeiling
import com.devil.phoenixproject.domain.assessment.LoadVelocityPoint
import kotlin.math.roundToInt

/** One completed-set data point fed into velocity-1RM estimation. Load is per-cable; MCV in mm/s. */
data class WorkoutVelocityPoint(
    val loadPerCableKg: Float,
    val mcvMmS: Float,
    val timestampMs: Long,
    val workingReps: Int,
    val sessionId: String? = null,
    val completedSetId: String? = null,
)

/** Result of a velocity-based 1RM estimate. Estimate is per-cable kg. */
data class VelocityOneRepMaxResult(
    val estimatedPerCableKg: Float,
    val mvtUsedMs: Float,
    val r2: Float,
    val distinctLoads: Int,
    val passedQualityGate: Boolean,
)

/**
 * Builds load-velocity points from completed sets and fits a 1RM via the existing
 * [AssessmentEngine]. Pure: no I/O. The caller supplies an already-windowed list of
 * working-set points and the resolved MVT.
 */
class VelocityOneRepMaxEstimator(private val assessmentEngine: AssessmentEngine) {

    fun estimate(points: List<WorkoutVelocityPoint>, mvtMs: Float): VelocityOneRepMaxResult? {
        val deduped = selectFitPoints(points)

        val distinctLoads = deduped.size
        if (distinctLoads < MIN_DISTINCT_LOADS) return null

        val lvPoints = deduped.map {
            LoadVelocityPoint(loadKg = it.loadPerCableKg, meanVelocityMs = it.mcvMmS / 1000f)
        }

        // minSets=MIN_DISTINCT_LOADS matches our gate; oneRmVelocityMs is the resolved MVT.
        // Points are per-cable kilograms, so the fit is capped at the per-cable hardware max.
        val config = AssessmentConfig(minSets = MIN_DISTINCT_LOADS, oneRmVelocityMs = mvtMs)
        val assessment = assessmentEngine.estimateOneRepMax(
            points = lvPoints,
            config = config,
            loadCeiling = LoadCeiling.PER_CABLE,
        ) ?: return null

        // Issue #644: AssessmentEngine clamps the extrapolated load to the 1.0 kg hardware
        // floor. A result at the floor means the regression couldn't reach the 1RM velocity
        // — that's a diagnostic value, not a usable per-cable 1RM. Mark it unpassing so the
        // resolver falls through to stored-1RM / max-weight PR fallback.
        val minLoad = deduped.minOf { it.loadPerCableKg }.toDouble()
        val maxLoad = deduped.maxOf { it.loadPerCableKg }.toDouble()
        val rawEstimate = assessment.rawEstimatedOneRepMaxKg
        val passed = assessment.estimatedOneRepMaxKg > MIN_USABLE_ESTIMATE_KG &&
            rawEstimate.isFinite() &&
            rawEstimate <= maxLoad + (maxLoad - minLoad) &&
            rawEstimate <= LoadCeiling.PER_CABLE.maxKg().toDouble() &&
            distinctLoads >= MIN_DISTINCT_LOADS &&
            assessment.r2 >= R2_PASS_THRESHOLD
        return VelocityOneRepMaxResult(
            estimatedPerCableKg = assessment.estimatedOneRepMaxKg,
            mvtUsedMs = mvtMs,
            r2 = assessment.r2,
            distinctLoads = distinctLoads,
            passedQualityGate = passed,
        )
    }

    internal fun selectFitPoints(points: List<WorkoutVelocityPoint>): List<WorkoutVelocityPoint> = points
        .filter { it.loadPerCableKg > 0f && it.mcvMmS > 0f && it.workingReps > 0 }
        .groupBy { bucketOf(it.loadPerCableKg) }
        .map { (_, group) -> group.maxByOrNull { it.timestampMs }!! }

    private fun bucketOf(loadKg: Float): Int = (loadKg / LOAD_BUCKET_KG).roundToInt()

    companion object {
        const val R2_PASS_THRESHOLD = 0.8f
        const val MIN_DISTINCT_LOADS = 3
        const val LOAD_BUCKET_KG = 0.5f

        /**
         * Minimum per-cable 1RM estimate that may be treated as a real baseline. Values at or
         * below the AssessmentEngine hardware floor (1.0 kg) are diagnostic, not actionable —
         * the regression couldn't reach the 1RM velocity, so 80% of that rounds to 0 and
         * collapses the routine to a meaningless weight. Issue #644.
         */
        const val MIN_USABLE_ESTIMATE_KG = 1.0f

        /**
         * Predicate: true when [estimatedPerCableKg] is a usable velocity-1RM baseline. Shared
         * by producer, repository, resolver, and editor so they all reject floor-clamped rows.
         */
        fun isUsableEstimate(estimatedPerCableKg: Float): Boolean =
            estimatedPerCableKg > MIN_USABLE_ESTIMATE_KG
    }
}
