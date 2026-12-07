package com.devil.phoenixproject.presentation.powerloss

import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.powerloss.PowerLossConfig
import com.devil.phoenixproject.domain.powerloss.PowerLossProtocolFamily
import com.devil.phoenixproject.domain.powerloss.TargetMode
import com.devil.phoenixproject.presentation.manager.PowerLossRuntimeSettings

/**
 * Issue #1392 — config propagation helpers (P5; integration-model §4).
 *
 * RoutineFlowManager, DefaultWorkoutSessionManager, ExerciseConfigViewModel and
 * MainViewModel copy the per-exercise `ExerciseConfig.powerLoss` into the runtime
 * seam with these helpers: initial, next set/exercise, adjusted/retry and
 * transition paths. Unsupported timed/bodyweight/TUT paths and any unknown
 * persisted target enum resolve to inert REP_TARGET — POWER never arms from an
 * unknown or excluded mode (spec §7, SD1).
 */
internal fun powerLossRuntimeSettingsFor(
    config: PowerLossConfig,
    mode: ProgramMode,
    isJustLiftExecutionStyle: Boolean = false,
    savedNominalReps: Int? = config.savedNominalReps,
): PowerLossRuntimeSettings {
    val family = PowerLossProtocolFamily.of(mode, isJustLiftExecutionStyle)
    // Retained-but-inert: an excluded mode keeps the saved POWER values but the
    // effective runtime target is REP_TARGET.
    val effectiveMode =
        if (family.supportsPowerLoss) config.targetMode else TargetMode.REP_TARGET
    return PowerLossRuntimeSettings(
        targetMode = effectiveMode,
        thresholdPercent = config.thresholdPercent,
        maxWorkingReps = config.maxWorkingReps,
        requireTwoConsecutive = config.requireTwoConsecutive,
        savedNominalReps = savedNominalReps,
        protocolFamily = family,
        // Signal availability is read from the trainer at set start (ActiveSessionEngine).
    )
}

/**
 * The power-loss settings for one routine set: the exercise's own config (inert for timed and
 * bodyweight exercises), the mode in [params], and the set's own rep target as the saved nominal
 * (none for AMRAP). Every path that prepares or starts a routine set uses this, so Set Ready,
 * autoplay into the next set or exercise, the rest timer and retries all read the target the
 * destination exercise was configured with, never the previous exercise's.
 */
internal fun powerLossRuntimeSettingsForRoutineSet(
    exercise: RoutineExercise,
    params: WorkoutParameters,
): PowerLossRuntimeSettings = powerLossRuntimeSettingsFor(
    config = powerLossExecutionConfigFor(exercise),
    mode = params.programMode,
    isJustLiftExecutionStyle = false,
    savedNominalReps = if (params.isAMRAP) null else params.reps.takeIf { it >= 1 },
)

/** [exercise]'s power-loss config as a routine set executes it (see [powerLossExecutionConfig]). */
internal fun powerLossExecutionConfigFor(exercise: RoutineExercise): PowerLossConfig = powerLossExecutionConfig(
    config = exercise.powerLoss,
    isTimed = exercise.duration != null,
    isBodyweight = exercise.exercise.isBodyweight,
)

/**
 * Strict reader for persisted target-mode strings: an unknown value NEVER arms
 * POWER. Returns a full inert config carrying the remaining persisted values.
 */
internal fun powerLossConfigFromPersisted(
    persistedTargetMode: String?,
    thresholdPercent: Int = PowerLossConfig.DEFAULT.thresholdPercent,
    maxWorkingReps: Int = PowerLossConfig.DEFAULT.maxWorkingReps,
    requireTwoConsecutive: Boolean = false,
    savedNominalReps: Int? = null,
): PowerLossConfig = PowerLossConfig(
    targetMode = TargetMode.fromPersisted(persistedTargetMode) ?: TargetMode.REP_TARGET,
    thresholdPercent = thresholdPercent,
    maxWorkingReps = maxWorkingReps,
    requireTwoConsecutive = requireTwoConsecutive,
    savedNominalReps = savedNominalReps,
)

/**
 * Unsupported execution paths (timed, bodyweight) keep their saved POWER values
 * but resolve to the inert default for execution: POWER never arms from an
 * excluded mode (spec §7). TUT/TUT Beast/Eccentric-Only are excluded by the
 * protocol family inside [powerLossRuntimeSettingsFor].
 */
internal fun powerLossExecutionConfig(
    config: PowerLossConfig,
    isTimed: Boolean,
    isBodyweight: Boolean,
): PowerLossConfig = if (isTimed || isBodyweight) PowerLossConfig.DEFAULT else config
