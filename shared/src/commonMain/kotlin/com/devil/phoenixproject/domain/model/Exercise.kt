package com.devil.phoenixproject.domain.model

/**
 * Exercise model - represents any exercise that can be performed on the Phoenix Trainer
 *
 * MIGRATION NOTE: This was converted from an enum to a data class to support the exercise library
 * with 100+ exercises instead of being limited to hardcoded values.
 *
 * NOTES:
 * - Phoenix cables only pull UPWARD from floor platform
 * - Compatible: Rows, presses, curls, squats, deadlifts, raises
 * - NOT compatible: Pulldowns, pushdowns (require overhead anchor)
 * - Machine tracks each cable independently (loadA, loadB, posA, posB)
 * - Weight is always specified as "per cable" in the BLE protocol
 */
enum class ExerciseCableIntent {
    SINGLE,
    DUAL,
    EITHER,
}

data class Exercise(
    val name: String,
    val muscleGroup: String,
    val muscleGroups: String = muscleGroup, // Comma-separated list of primary muscle groups (defaults to muscleGroup for backward compatibility)
    val equipment: String = "",
    val id: String? = null, // Optional exercise library ID (free-exercise-db slug, wger_<id>, or custom_<ts>) used to load demo images
    val isFavorite: Boolean = false, // Whether exercise is marked as favorite
    val isCustom: Boolean = false, // Whether exercise was created by user
    val timesPerformed: Int = 0, // Number of times this exercise has been performed
    val cableIntent: ExerciseCableIntent? = null, // Explicit single/dual cable metadata when known
    val displayName: String = name, // Disambiguated name from catalog; defaults to base name
    val mvtOverrideMs: Float? = null, // User-set Minimum Velocity Threshold override (m/s) for velocity-1RM
    /**
     * Explicit stored bodyweight classification (issue #635). Sourced from the catalog
     * (Exercise.isBodyweight column / bundled catalogue) or the RoutineExercise snapshot
     * (portal per-exercise toggle). Null = no explicit flag; derive from [hasCableAccessory]
     * (custom exercises and rows predating migration 39).
     */
    val isBodyweightOverride: Boolean? = null,
) {
    /**
     * Whether this exercise uses any cable accessory (handles, bar, rope, etc.).
     * Exercises with only non-cable equipment (e.g., bench) or no equipment are bodyweight.
     * Issue #1227: a custom-equipment `U_` token counts too (prefix rule only), so a later
     * save never rewrites the row to BODYWEIGHT. `usesUnifiedAttachment` deliberately does
     * NOT gain this rule — custom equipment is never a unified attachment (signoff B8).
     */
    val hasCableAccessory: Boolean
        get() = equipment.split(",").any {
            val token = it.trim().uppercase()
            token in CABLE_ACCESSORIES || token.startsWith("U_")
        }

    /**
     * Whether this is a bodyweight exercise.
     * Uses the explicit stored flag when present ([isBodyweightOverride]); falls back to
     * equipment derivation for custom exercises and pre-migration-39 rows. The derivation
     * alone is unreliable: catalog cable lifts can ship with an empty equipment list (#635).
     */
    val isBodyweight: Boolean
        get() = isBodyweightOverride ?: !hasCableAccessory

    /**
     * Preferred cable count for summary calculations when the exercise metadata is explicit.
     * Null means the caller should fall back to telemetry heuristics.
     */
    val preferredCableCount: Int?
        get() = when (cableIntent) {
            ExerciseCableIntent.SINGLE -> 1
            ExerciseCableIntent.DUAL -> 2
            ExerciseCableIntent.EITHER, null -> null
        }

    /** The catalog rope extension uses one pulley. This fallback is not a machine setup hint. */
    internal val summaryCableCountHint: Int?
        get() = preferredCableCount ?: if (!isCustom && id == "Triceps_Overhead_Extension_with_Rope") 1 else null

    /**
     * Whether this exercise uses a unified attachment (long bar or belt) connecting both cables.
     * Only BAR and BELT create a single combined load from both cables.
     * HANDLES, ROPE, SHORT_BAR, STRAPS are individual per-cable attachments.
     */
    val usesUnifiedAttachment: Boolean
        get() {
            val equipmentParts = equipment.split(",").map { it.trim().uppercase() }
            return equipmentParts.any {
                it == "BAR" || it == "BELT" || it == "BARBELL" || it == "E-Z CURL BAR"
            }
        }

    /**
     * Display multiplier for weight presentation.
     * Returns 2 only when exercise uses dual cables with a unified attachment (BAR/BELT).
     * Individual-handle dual exercises (e.g., bicep curls with HANDLES) return 1
     * because each arm lifts per-cable weight independently.
     * Null when cable intent is unknown (EITHER or null) -- let caller decide.
     */
    val displayMultiplier: Int?
        get() = when (cableIntent) {
            ExerciseCableIntent.SINGLE -> 1
            ExerciseCableIntent.DUAL -> if (usesUnifiedAttachment) 2 else 1
            ExerciseCableIntent.EITHER, null -> null
        }

    companion object {
        /** Equipment that implies a loaded/cable movement rather than bodyweight-only. */
        internal val CABLE_ACCESSORIES = setOf(
            "CABLE",
            "BARBELL",
            "DUMBBELL",
            "KETTLEBELLS",
            "MACHINE",
            "E-Z CURL BAR",
            "HANDLES",
            "BAR",
            "ROPE",
            "SHORT_BAR",
            "BELT",
            "STRAPS",
        )
    }
}

/**
 * Live HUD display multiplier for the narrow "two cables, one shared accessory" case.
 *
 * This intentionally fails closed to per-cable display unless the exercise metadata proves
 * both cables attach to a single unified accessory.
 */
fun Exercise?.liveUnifiedAccessoryDisplayMultiplier(): Int {
    val exercise = this ?: return 1
    return if (
        exercise.cableIntent == ExerciseCableIntent.DUAL &&
        exercise.usesUnifiedAttachment &&
        exercise.displayMultiplier == 2
    ) {
        2
    } else {
        1
    }
}

/**
 * Exercise categories for organization
 * Used primarily for filtering and grouping in the UI
 */
enum class ExerciseCategory(val displayName: String) {
    CHEST("Chest"),
    BACK("Back"),
    SHOULDERS("Shoulders"),
    BICEPS("Biceps"),
    TRICEPS("Triceps"),
    LEGS("Legs"),
    GLUTES("Glutes"),
    CORE("Core"),
    FULL_BODY("Full Body"),
}
