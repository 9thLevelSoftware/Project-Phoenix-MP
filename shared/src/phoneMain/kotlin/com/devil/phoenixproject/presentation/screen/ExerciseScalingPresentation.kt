package com.devil.phoenixproject.presentation.screen

import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.usecase.RoutineScalingBaselineSource


internal enum class ScalingSubtitle { UNAVAILABLE, RESOLVED_SOURCE, MAX_WEIGHT, MAX_VOLUME, ESTIMATED }

internal fun scalingSubtitle(
    basis: ScalingBasis,
    available: Boolean,
    source: RoutineScalingBaselineSource?,
): ScalingSubtitle = when {
    !available -> ScalingSubtitle.UNAVAILABLE
    source != null -> ScalingSubtitle.RESOLVED_SOURCE
    basis == ScalingBasis.MAX_WEIGHT_PR -> ScalingSubtitle.MAX_WEIGHT
    basis == ScalingBasis.MAX_VOLUME_PR -> ScalingSubtitle.MAX_VOLUME
    else -> ScalingSubtitle.ESTIMATED
}

// A pending weight edit has no resolved percentage until a baseline is available.
internal fun differsFromExerciseDefault(percent: Int?, defaultPercent: Int?): Boolean =
    percent != null && defaultPercent != null && percent != defaultPercent
