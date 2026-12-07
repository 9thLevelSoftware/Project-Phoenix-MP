package com.devil.phoenixproject.domain.model

import com.devil.phoenixproject.util.roundToHalfKg
import kotlinx.serialization.Serializable

/**
 * Named group for organizing routines.
 * Groups are local-only in v1 (not synced to portal).
 */
data class RoutineGroup(
    val id: String,
    val name: String,
    val profileId: String = "default",
    val orderIndex: Int = 0,
    val createdAt: Long = currentTimeMillis(),
)

/**
 * A single warm-up set definition for a routine exercise.
 *
 * Warm-up sets execute before working sets with reduced weight.
 * Each warm-up set is a full BLE stop/start cycle (same as between-set transitions),
 * so weight changes are safe — no mid-exercise packet required.
 *
 * @param reps Number of repetitions for this warm-up set
 * @param percentOfWorking Percentage of the working weight (e.g., 50 = 50%)
 */
@Serializable
data class WarmupSet(
    val reps: Int,
    /** e.g., 50 = 50% of working weight */
    val percentOfWorking: Int,
)

/**
 * Domain model for a workout routine
 */
data class Routine(
    val id: String,
    val name: String,
    val description: String = "",
    val exercises: List<RoutineExercise> = emptyList(),
    val supersets: List<Superset> = emptyList(), // Superset containers
    val createdAt: Long = currentTimeMillis(),
    val lastUsed: Long? = null,
    val useCount: Int = 0,
    val profileId: String = "default",
    val groupId: String? = null, // Routine group assignment (local-only, v1)
    val updatedAt: Long? = null,
) {
    /**
     * Get all items (supersets + standalone exercises) in display order.
     */
    fun getItems(): List<RoutineItem> {
        val validSupersetIds = supersets.mapTo(mutableSetOf()) { it.id }
        val supersetItems = supersets.map { superset ->
            RoutineItem.SupersetItem(
                superset.copy(
                    exercises = exercises.filter { it.supersetId == superset.id }
                        .sortedBy { it.orderInSuperset },
                ),
            )
        }

        val standaloneItems = exercises
            .filter { it.supersetId == null || it.supersetId !in validSupersetIds }
            .map { RoutineItem.Single(it) }

        return (supersetItems + standaloneItems).sortedBy { it.orderIndex }
    }
}

/**
 * Domain model for an exercise within a routine
 *
 * @param weightPerCableKg Weight in kg per cable (machine tracks each cable independently)
 * @param supersetId Reference to parent Superset container (null if not in a superset)
 * @param orderInSuperset Position within the superset (0-based)
 */
data class RoutineExercise(
    val id: String,
    val exercise: Exercise,
    val orderIndex: Int,
    val setReps: List<Int?> = listOf(10, 10, 10),
    val weightPerCableKg: Float,
    // Optional per-set weights in kg per cable; when empty, fall back to weightPerCableKg
    val setWeightsPerCableKg: List<Float> = emptyList(),
    // Selected program mode for this exercise in routines
    val programMode: ProgramMode = ProgramMode.OldSchool,
    // Echo-specific configuration
    val eccentricLoad: EccentricLoad = EccentricLoad.LOAD_100,
    val echoLevel: EchoLevel = EchoLevel.HARDER,
    val progressionKg: Float = 0f,
    val setRestSeconds: List<Int> = emptyList(), // per-set rest times
    // Per-set echo level overrides; null entries fall back to exercise-level echoLevel
    val setEchoLevels: List<EchoLevel?> = emptyList(),
    // Optional duration in seconds for duration-based sets
    val duration: Int? = null,
    // Exercise-level AMRAP flag. Null setReps mark individual AMRAP sets. When this
    // is true and the last set still has a rep count, only that last set is AMRAP
    // (the editor's "last set AMRAP" flag). See isAmrapSet.
    val isAMRAP: Boolean = false,
    // Per Set Rest Time toggle - when true, each set has its own rest time; when false, single rest time applies to all sets
    val perSetRestTime: Boolean = false,
    // Stall detection toggle - when true, auto-stops set after 5s movement stall/de-load
    val stallDetectionEnabled: Boolean = true,
    // Offer a drop-set retry after stall failure (Issue #673). Default off.
    val dropSetEnabled: Boolean = false,
    // Per-cable kg floor for drop-set candidates; required when dropSetEnabled is true.
    val dropSetMinWeightKg: Float? = null,
    // Rep count timing - when to count working reps (TOP=concentric peak, BOTTOM=eccentric valley)
    val repCountTiming: RepCountTiming = RepCountTiming.TOP,
    // Stop at top (contracted position) — applies to fixed-rep sets only, not AMRAP/Just Lift
    val stopAtTop: Boolean = false,
    // Superset configuration (container model)
    val supersetId: String? = null, // Reference to parent Superset container
    val orderInSuperset: Int = 0, // Position within the superset
    // PR percentage scaling (Issue #57)
    val usePercentOfPR: Boolean = false, // Toggle: use % instead of absolute weight
    val weightPercentOfPR: Int = 80, // Percentage (e.g., 80 = 80%)
    val prTypeForScaling: PRType = PRType.MAX_WEIGHT, // Which PR type to scale from
    val setWeightsPercentOfPR: List<Int> = emptyList(), // Per-set percentages
    val scalingBasis: ScalingBasis? = null, // null = derive from prTypeForScaling (legacy/back-compat)
    // Variable warm-up sets (Phase 35C: Issue #30)
    // Each WarmupSet defines reps and a percentage of working weight.
    // Executed before working sets as separate BLE stop/start cycles.
    val warmupSets: List<WarmupSet> = emptyList(),
    // Local equipment rack defaults to preselect when this exercise opens Set Ready.
    val defaultRackItemIds: List<String> = emptyList(),
    // Per-item behavior overrides for equipment rack (Issues #521/#526).
    // Map of rackItemId -> RackItemBehavior. Items not in the map fall through
    // to the global RackItem.behavior. Serialized as JSON in the DB.
    val rackBehaviorOverrides: Map<String, RackItemBehavior> = emptyMap(),
    // Portal sync only: true when [duration] is known to be current (pulled on a build
    // that stores durations, or edited locally). Populated by the sync push reader;
    // false elsewhere. When false, a null duration is omitted from the push instead of
    // being sent as an explicit "clear".
    val durationSyncKnown: Boolean = false,
    // Runtime only: a launch modifier may deliberately shorten an editor-valid timed
    // duration below the editor minimum. This flag is never persisted or synced.
    val isLaunchAdjustedDuration: Boolean = false,
    // Runtime only: Active Recovery/Heavy Deload changed the launch prescription.
    // The session persists this provenance; the routine template remains untouched.
    val isLaunchAdjustedByRoutineModifier: Boolean = false,
    // Issue #1392 — per-exercise power-loss set-target config (REP_TARGET default;
    // POWER opt-in). Persisted in the additive PowerLossExerciseConfig table
    // (migration 65); absent row decodes to PowerLossConfig.DEFAULT (inert
    // REP_TARGET with nulls, never zeros) and never changes legacy routine
    // semantics. Strict readers never arm POWER from an unknown or excluded mode.
    val powerLoss: com.devil.phoenixproject.domain.powerloss.PowerLossConfig =
        com.devil.phoenixproject.domain.powerloss.PowerLossConfig.DEFAULT,
) {
    companion object {
        const val MIN_TIMED_DURATION_SECONDS = 10
        const val MAX_TIMED_DURATION_SECONDS = 300

        fun supportedTimedDurationSeconds(seconds: Int?): Int? =
            seconds?.takeIf { it in MIN_TIMED_DURATION_SECONDS..MAX_TIMED_DURATION_SECONDS }
    }

    /** Returns true if this exercise is part of a superset */
    val isInSuperset: Boolean get() = supersetId != null

    /** Duration accepted from stored/editor/sync data. */
    val supportedTimedDurationSeconds: Int?
        get() = supportedTimedDurationSeconds(duration)

    /** Duration accepted at execution, including a safe launch-time reduction. */
    val executionTimedDurationSeconds: Int?
        get() = if (isLaunchAdjustedDuration) {
            duration?.takeIf { it in 1..MAX_TIMED_DURATION_SECONDS }
        } else {
            supportedTimedDurationSeconds
        }

    // Computed property for backwards compatibility.
    // Always `setReps.size`; there is no separate working-set count to index against.
    val sets: Int get() = setReps.size
    val reps: Int get() = setReps.firstOrNull() ?: 10

    /**
     * Whether working set [setIndex] is AMRAP.
     *
     * A null [setReps] entry is AMRAP. The exercise-level [isAMRAP] flag is the
     * editor's "last set AMRAP" switch and applies only when [setIndex] is
     * [setReps]'s last index — the same rule routine execution uses.
     *
     * [sets] is `setReps.size`, so a `0 until sets` walk and `setReps.lastIndex`
     * name the same last working set (both are `-1` when [setReps] is empty).
     * An index outside [setReps] is AMRAP because [List.getOrNull] is null;
     * callers that only walk `0 until sets` never hit that case.
     */
    fun isAmrapSet(setIndex: Int): Boolean {
        val rawSetReps = setReps.getOrNull(setIndex)
        return rawSetReps == null || (isAMRAP && setIndex == setReps.lastIndex)
    }

    /** The resolved scaling baseline; derives from prTypeForScaling for legacy rows. */
    val effectiveScalingBasis: ScalingBasis
        get() = scalingBasis ?: ScalingBasis.fromPrType(prTypeForScaling)

    // Helper to get rest time for specific set (with fallback to 60s default)
    fun getRestForSet(setIndex: Int): Int = setRestSeconds.getOrNull(setIndex) ?: 60

    // Helper to get echo level for specific set (with fallback to exercise-level echoLevel)
    fun getEchoLevelForSet(setIndex: Int): EchoLevel = setEchoLevels.getOrNull(setIndex) ?: echoLevel

    /**
     * Resolve weight given current PR value.
     * If usePercentOfPR is true and a valid PR is provided, calculates weight as a percentage.
     * Otherwise falls back to the absolute weightPerCableKg value.
     *
     * @param currentPR The current PR value in kg (from PersonalRecord based on prTypeForScaling)
     * @return The resolved weight in kg, rounded to nearest 0.5kg increment
     */
    fun resolveWeight(currentPR: Float?): Float = if (usePercentOfPR && currentPR != null && currentPR > 0 && weightPercentOfPR > 0) {
        (currentPR * weightPercentOfPR / 100f).roundToHalfKg()
    } else {
        weightPerCableKg
    }

    /**
     * Resolve per-set weights given current PR value.
     * If usePercentOfPR is true, applies per-set percentages when available,
     * otherwise applies the base weightPercentOfPR to all sets.
     * Falls back to setWeightsPerCableKg (or weightPerCableKg if empty) when PR is unavailable.
     *
     * @param currentPR The current PR value in kg (from PersonalRecord based on prTypeForScaling)
     * @return List of resolved weights in kg, each rounded to nearest 0.5kg increment
     */
    fun resolveSetWeights(currentPR: Float?): List<Float> {
        if (usePercentOfPR && currentPR != null && currentPR > 0) {
            val percents = if (setWeightsPercentOfPR.isNotEmpty()) {
                List(sets) { index ->
                    setWeightsPercentOfPR.getOrNull(index) ?: weightPercentOfPR
                }
            } else {
                List(sets) { weightPercentOfPR }
            }
            return percents.map { percent ->
                if (percent > 0) (currentPR * percent / 100f).roundToHalfKg() else weightPerCableKg
            }
        }

        // F135: normalize to exactly `sets` entries. The percent path above
        // already returns List(sets); the explicit-weights fallback must too,
        // otherwise a stored setWeightsPerCableKg whose length != sets returns a
        // list that mismatches setReps downstream.
        return List(sets) { index -> setWeightsPerCableKg.getOrNull(index) ?: weightPerCableKg }
    }
}

// ==================== SUPERSET SUPPORT ====================

/**
 * Superset colors for visual distinction
 */
object SupersetColors {
    const val INDIGO = 0 // #6366F1
    const val PINK = 1 // #EC4899
    const val GREEN = 2 // #10B981
    const val AMBER = 3 // #F59E0B

    fun next(existingIndices: Set<Int>): Int {
        for (i in 0..3) {
            if (i !in existingIndices) return i
        }
        return existingIndices.size % 4
    }
}

/**
 * First-class superset container entity.
 * Represents a group of exercises performed back-to-back.
 */
data class Superset(
    val id: String,
    val routineId: String,
    val name: String,
    val colorIndex: Int = SupersetColors.INDIGO,
    val restBetweenSeconds: Int = 10,
    val orderIndex: Int = 0,
    val exercises: List<RoutineExercise> = emptyList(),
) {
    val exerciseCount: Int get() = exercises.size
}

/**
 * Generate a unique superset ID
 */
fun generateSupersetId(): String = "superset_${generateUUID()}"

/**
 * Sealed class representing an item in a routine's flat ordering.
 * Used for UI display where supersets and standalone exercises share ordering.
 */
sealed class RoutineItem {
    abstract val orderIndex: Int

    /** A single exercise not part of any superset */
    data class Single(val exercise: RoutineExercise) : RoutineItem() {
        override val orderIndex: Int get() = exercise.orderIndex
    }

    /** A superset container with exercises */
    data class SupersetItem(val superset: Superset) : RoutineItem() {
        override val orderIndex: Int get() = superset.orderIndex
    }
}
