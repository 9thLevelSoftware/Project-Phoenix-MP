package com.devil.phoenixproject.domain.model

import com.devil.phoenixproject.util.roundToHalfKg

/**
 * Configuration for a single exercise in a template.
 * Captures mode selection and mode-specific settings.
 * Excludes reps/sets/rest as those are template-defined.
 */
data class ExerciseConfig(
    val exerciseName: String,
    val mode: ProgramMode = ProgramMode.OldSchool,

    // Weight (used by all cable modes except Echo)
    val weightPerCableKg: Float = 0f,

    // Eccentric-specific (EccentricOnly and Echo modes)
    val eccentricLoadPercent: Int = 100, // 100-150%

    // Echo-specific
    val echoLevel: EchoLevel = EchoLevel.HARDER,

    // True only when the USER explicitly changed the weight (ExerciseConfigModal).
    // Auto-filled defaults (fromTemplate's 1RM×0.70) must NOT pin the exercise to an
    // absolute weight — template exercises use live %-of-1RM resolution unless the
    // user deliberately overrides it. (#633 review)
    val userEditedWeight: Boolean = false,

    // Issue #1392 — per-exercise set-target mode (REP_TARGET default; POWER opt-in).
    // Pure domain config; default is inert. Never affects legacy routine semantics.
    val powerLoss: com.devil.phoenixproject.domain.powerloss.PowerLossConfig =
        com.devil.phoenixproject.domain.powerloss.PowerLossConfig.DEFAULT,
) {
    companion object {
        /**
         * Create default config for an exercise based on template suggestion.
         */
        fun fromTemplate(exerciseName: String, suggestedMode: ProgramMode?, oneRepMaxKg: Float? = null): ExerciseConfig {
            val mode = suggestedMode ?: ProgramMode.OldSchool
            // Default weight is 70% of 1RM if available
            // Keep confirmation aligned with runtime's nearest-half-kg policy.
            val weight = oneRepMaxKg?.let { (it * 0.70f).roundToHalfKg() } ?: 0f

            return ExerciseConfig(
                exerciseName = exerciseName,
                mode = mode,
                weightPerCableKg = weight,
            )
        }
    }
}
