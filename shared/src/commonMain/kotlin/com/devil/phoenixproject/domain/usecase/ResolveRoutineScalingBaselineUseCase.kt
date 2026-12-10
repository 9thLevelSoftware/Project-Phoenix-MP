package com.devil.phoenixproject.domain.usecase

import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.data.repository.ProfileExerciseBaselineRepository
import com.devil.phoenixproject.data.repository.VelocityOneRepMaxRepository
import com.devil.phoenixproject.data.repository.getBestVolumePRForWorkoutMode
import com.devil.phoenixproject.data.repository.getBestWeightPRForWorkoutMode
import com.devil.phoenixproject.data.repository.preferredPRPhaseForWorkoutMode
import com.devil.phoenixproject.domain.model.CompletedSet
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.SetType
import com.devil.phoenixproject.domain.model.WorkoutPhase
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.onerepmax.VelocityOneRepMaxEstimator
import com.devil.phoenixproject.util.OneRepMaxCalculator

/**
 * Shared resolver for routine percent-of-PR baseline lookup.
 *
 * Keeps routine editor preview and workout-start resolution on the same order:
 * current mode first, same-profile cross-mode fallback second, then no-baseline
 * fallback handled by callers.
 */
class ResolveRoutineScalingBaselineUseCase(
    private val prRepository: PersonalRecordRepository,
    private val baselineRepository: ProfileExerciseBaselineRepository,
    private val velocityOneRepMaxRepository: VelocityOneRepMaxRepository,
    private val completedSetRepository: CompletedSetRepository,
    private val nowMillis: () -> Long = ::currentTimeMillis,
    private val computeVelocityOneRepMax: ComputeVelocityOneRepMaxUseCase? = null,
) {
    suspend operator fun invoke(
        exerciseId: String,
        mode: ProgramMode,
        profileId: String = "default",
        basis: ScalingBasis,
    ): RoutineScalingBaseline? = when (basis) {
        ScalingBasis.MAX_WEIGHT_PR -> resolveMaxWeight(exerciseId, mode, profileId, basis)
        ScalingBasis.MAX_VOLUME_PR -> resolveMaxVolume(exerciseId, mode, profileId, basis)
        ScalingBasis.ESTIMATED_1RM -> resolveEstimatedOneRepMax(exerciseId, mode, profileId, basis)
    }

    private suspend fun resolveMaxWeight(
        exerciseId: String,
        mode: ProgramMode,
        profileId: String,
        basis: ScalingBasis,
    ): RoutineScalingBaseline? {
        currentModeWeightPR(exerciseId, mode, profileId)?.let { record ->
            return record.toBaseline(basis, RoutineScalingBaselineSource.CURRENT_MODE_PR)
        }
        crossModeWeightPR(exerciseId, mode, profileId)?.let { record ->
            return record.toBaseline(basis, RoutineScalingBaselineSource.CROSS_MODE_PR)
        }
        return storedOneRepMaxBaseline(profileId, exerciseId, basis)
    }

    private suspend fun resolveMaxVolume(
        exerciseId: String,
        mode: ProgramMode,
        profileId: String,
        basis: ScalingBasis,
    ): RoutineScalingBaseline? {
        currentModeVolumePR(exerciseId, mode, profileId)?.let { record ->
            return record.toBaseline(basis, RoutineScalingBaselineSource.CURRENT_MODE_PR)
        }
        crossModeVolumePR(exerciseId, mode, profileId)?.let { record ->
            return record.toBaseline(basis, RoutineScalingBaselineSource.CROSS_MODE_PR)
        }
        return storedOneRepMaxBaseline(profileId, exerciseId, basis)
    }

    private suspend fun resolveEstimatedOneRepMax(
        exerciseId: String,
        mode: ProgramMode,
        profileId: String,
        basis: ScalingBasis,
    ): RoutineScalingBaseline? {
        val now = nowMillis()
        val completedWorkingSets = if (mode == ProgramMode.Echo) {
            emptyList()
        } else {
            completedSetRepository.getEligibleWorkingSetsForOneRepMax(
                exerciseId = exerciseId,
                profileId = profileId,
                mode = mode.displayName,
                completedAtSince = now - MAX_VELOCITY_AGE_MS,
                completedAtUntil = now,
            ).filter(::isValidCompletedWorkingSet)
        }
        val repEstimates = completedWorkingSets.mapNotNull { set ->
            OneRepMaxCalculator.estimate(set.actualWeightKg, set.actualReps)
                .takeIf { it.isFinite() && it > 0f }
                ?.let { estimate -> set to estimate }
        }
        val highestRepEstimate = repEstimates.maxWithOrNull(
            compareBy<Pair<CompletedSet, Float>> { it.second }.thenBy { it.first.completedAt },
        )

        // Cached rows are historical diagnostics, not evidence that today's source fit passes.
        val velocityFit = computeVelocityOneRepMax?.calculate(exerciseId, profileId, now)
            ?.takeIf { it.result.passedQualityGate && it.result.estimatedPerCableKg.isFinite() &&
                VelocityOneRepMaxEstimator.isUsableEstimate(it.result.estimatedPerCableKg) }
        val velocityEstimate = velocityFit?.result
        // Completion and session-start timestamps cannot be ordered as if they were
        // the same event. Consider evidence since the first source start, not just
        // after the last; a later source must not erase an intervening strong set.
        // Exclude only an identified source set, not every set in its session.
        // Ambiguous session-to-set associations remain eligible evidence.
        val contradictedByWorkingLoad = velocityFit != null && repEstimates.any { (set, estimate) ->
            set.completedAt > velocityFit.earliestSourceTimestamp && set.actualReps >= 2 &&
                set.id !in velocityFit.sourceCompletedSetIds &&
                estimate > velocityFit.result.estimatedPerCableKg * (1f + CONTRADICTION_ESTIMATE_MARGIN)
        }
        if (velocityEstimate != null && !contradictedByWorkingLoad) {
            return RoutineScalingBaseline(
                weightPerCableKg = velocityEstimate.estimatedPerCableKg,
                basis = basis,
                sourceMode = null,
                source = RoutineScalingBaselineSource.VELOCITY_ESTIMATE,
                sourceTimestamp = velocityFit!!.sourceTimestamp,
                sourceAgeDays = ageInDays(now, velocityFit.sourceTimestamp),
                resolutionReason = "Current quality-passing velocity fit from the last 28 days.",
            )
        }

        highestRepEstimate?.let { (set, estimate) ->
            // Precedence guard: the binding tier order stays velocity -> rep-derived ->
            // labeled stored 1RM, but the margin reconciles that order with the
            // requirement that stored/legacy baselines are preserved — a noisy eligible
            // set must clear the stored 1RM by a margin before it may demote an explicit
            // stored baseline.
            val storedBaseline = storedOneRepMaxBaseline(profileId, exerciseId, basis)
            if (storedBaseline != null &&
                estimate <= storedBaseline.weightPerCableKg * (1f + REP_DERIVED_OVER_STORED_MARGIN)
            ) {
                return storedBaseline.copy(
                    resolutionReason = "An eligible completed working-set estimate was available but did not clear the stored 1RM by the required margin; keeping the stored 1RM.",
                )
            }
            return RoutineScalingBaseline(
                weightPerCableKg = estimate,
                basis = basis,
                sourceMode = mode.displayName,
                source = RoutineScalingBaselineSource.REP_DERIVED_ESTIMATE,
                sourceTimestamp = set.completedAt,
                sourceAgeDays = ageInDays(now, set.completedAt),
                resolutionReason = if (contradictedByWorkingLoad) {
                    "An independent completed working load exceeded the velocity estimate; using the highest eligible rep-derived estimate."
                } else {
                    "Velocity estimate unavailable or expired; using the highest eligible completed working-set estimate."
                },
            )
        }

        // Stored baseline provenance is uncertain; preserve it as a separately labeled
        // stored value. A raw max-weight PR is not interchangeable with an estimated 1RM.
        return storedOneRepMaxBaseline(profileId, exerciseId, basis)
            ?.copy(resolutionReason = "No current velocity or eligible completed working-set estimate is available.")
    }

    private fun isValidCompletedWorkingSet(set: CompletedSet): Boolean =
        set.setType == SetType.STANDARD &&
            set.setEndReason == SetEndReason.TARGET_REPS_REACHED &&
            set.actualReps > 0 &&
            set.actualReps <= MAX_REP_DERIVED_REPS &&
            set.actualWeightKg.isFinite() &&
            set.actualWeightKg > 0f &&
            set.completedAt > 0L

    private suspend fun currentModeWeightPR(
        exerciseId: String,
        mode: ProgramMode,
        profileId: String,
    ): PersonalRecord? = prRepository.getBestWeightPRForWorkoutMode(exerciseId, mode.displayName, profileId)
        ?.takeIf { it.weightPerCableKg > 0 }

    private suspend fun storedOneRepMaxBaseline(
        profileId: String,
        exerciseId: String,
        basis: ScalingBasis,
    ): RoutineScalingBaseline? {
        val stored = baselineRepository.get(profileId, exerciseId) ?: return null
        val weightPerCableKg = stored.oneRepMaxPerCableKg?.takeIf { it.isFinite() && it > 0f } ?: return null
        return RoutineScalingBaseline(
            weightPerCableKg = weightPerCableKg,
            basis = basis,
            sourceMode = null,
            source = RoutineScalingBaselineSource.STORED_ONE_REP_MAX,
            sourceTimestamp = stored.updatedAt,
            sourceAgeDays = ageInDays(nowMillis(), stored.updatedAt),
        )
    }

    private suspend fun currentModeVolumePR(
        exerciseId: String,
        mode: ProgramMode,
        profileId: String,
    ): PersonalRecord? = prRepository.getBestVolumePRForWorkoutMode(exerciseId, mode.displayName, profileId)
        ?.takeIf { it.weightPerCableKg > 0 }

    private suspend fun crossModeWeightPR(
        exerciseId: String,
        mode: ProgramMode,
        profileId: String,
    ): PersonalRecord? = bestCrossModeRecord(
        preferredPhase = preferredPRPhaseForWorkoutMode(mode.displayName),
        combinedLookup = { prRepository.getBestWeightPR(exerciseId, profileId, WorkoutPhase.COMBINED) },
        phaseLookup = { phase -> prRepository.getBestWeightPR(exerciseId, profileId, phase) },
    )

    private suspend fun crossModeVolumePR(
        exerciseId: String,
        mode: ProgramMode,
        profileId: String,
    ): PersonalRecord? = bestCrossModeRecord(
        preferredPhase = preferredPRPhaseForWorkoutMode(mode.displayName),
        combinedLookup = { prRepository.getBestVolumePR(exerciseId, profileId, WorkoutPhase.COMBINED) },
        phaseLookup = { phase -> prRepository.getBestVolumePR(exerciseId, profileId, phase) },
    )

    private suspend fun bestCrossModeRecord(
        preferredPhase: WorkoutPhase,
        phaseLookup: suspend (WorkoutPhase) -> PersonalRecord?,
        combinedLookup: suspend () -> PersonalRecord?,
    ): PersonalRecord? {
        phaseLookup(preferredPhase)?.takeIf { it.weightPerCableKg > 0 }?.let { return it }
        if (preferredPhase != WorkoutPhase.COMBINED) {
            combinedLookup()?.takeIf { it.weightPerCableKg > 0 }?.let { return it }
        }
        return null
    }

    private fun PersonalRecord.toBaseline(
        basis: ScalingBasis,
        source: RoutineScalingBaselineSource,
    ): RoutineScalingBaseline = RoutineScalingBaseline(
        weightPerCableKg = weightPerCableKg,
        basis = basis,
        sourceMode = workoutMode,
        source = source,
        sourceTimestamp = timestamp,
    )
}

data class RoutineScalingBaseline(
    val weightPerCableKg: Float,
    val basis: ScalingBasis,
    val sourceMode: String?,
    val source: RoutineScalingBaselineSource,
    val sourceTimestamp: Long? = null,
    val sourceAgeDays: Long? = null,
    val resolutionReason: String? = null,
)


enum class RoutineScalingBaselineSource(val displayLabel: String) {
    CURRENT_MODE_PR("Current-mode PR"),
    CROSS_MODE_PR("Cross-mode PR"),
    VELOCITY_ESTIMATE("Velocity 1RM estimate"),
    REP_DERIVED_ESTIMATE("Completed working-set estimate"),
    STORED_ONE_REP_MAX("Stored 1RM"),
}

private const val MAX_VELOCITY_AGE_MS = 28L * 24L * 60L * 60L * 1_000L
private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1_000L

// Hybrid Brzycki/Epley estimates beyond ~12 reps are not comparable evidence: Epley
// linearizes and util/Constants.kt notes overestimation risk at high rep counts.
private const val MAX_REP_DERIVED_REPS = 12

// A candidate working set only contradicts a velocity estimate when its 1RM estimate
// exceeds the velocity estimate by more than this margin.
private const val CONTRADICTION_ESTIMATE_MARGIN = 0.05f

// A rep-derived estimate must clear a stored 1RM baseline by this margin before it may
// demote the explicit stored baseline.
private const val REP_DERIVED_OVER_STORED_MARGIN = 0.05f

private fun ageInDays(now: Long, timestamp: Long?): Long? =
    timestamp?.takeIf { it > 0L }?.let { (now - it).coerceAtLeast(0L) / MILLIS_PER_DAY }
