package com.devil.phoenixproject.domain.usecase

import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.util.roundToHalfKg

/**
 * Resolves the programmed per-cable weight for one routine set.
 *
 * Routine loading resolves PR-backed exercises before execution. [currentPrKg] is kept
 * here for pure callers that need to resolve a still-programmed PR percentage; routine
 * execution normally consumes that already-resolved occurrence with a null PR.
 */
data class RoutineSetWeightRequest(
    val exercise: RoutineExercise,
    val setIndex: Int,
    val currentPrKg: Float?,
    val occurrenceMultiplier: Float = 1f,
    val manualAdjustmentPerCableKg: Float? = null,
)

/**
 * Applies the routine weight precedence without validating or clamping the result.
 */
object RoutineSetWeightResolver {
    operator fun invoke(request: RoutineSetWeightRequest): Float {
        val exercise = request.exercise
        // A cable set swapped to a bodyweight alternate runs (and records) no cable load.
        val prescribed = exercise.swappedFrom
        if (prescribed != null && exercise.exercise.isBodyweight && !prescribed.isBodyweight) return 0f
        val percent = exercise.setWeightsPercentOfPR.getOrNull(request.setIndex)
            ?: exercise.weightPercentOfPR
        val hasValidPr = exercise.usePercentOfPR &&
            request.currentPrKg != null &&
            request.currentPrKg > 0f
        val usesPrPercentage = hasValidPr && percent > 0

        val programmedWeight = when {
            usesPrPercentage -> request.currentPrKg * percent / 100f
            hasValidPr -> exercise.weightPerCableKg
            else -> exercise.setWeightsPerCableKg.getOrNull(request.setIndex) ?: exercise.weightPerCableKg
        }
        val occurrenceWeight = programmedWeight * request.occurrenceMultiplier
        val roundedWeight = if (usesPrPercentage) occurrenceWeight.roundToHalfKg() else occurrenceWeight

        return roundedWeight + (request.manualAdjustmentPerCableKg ?: 0f)
    }
}
