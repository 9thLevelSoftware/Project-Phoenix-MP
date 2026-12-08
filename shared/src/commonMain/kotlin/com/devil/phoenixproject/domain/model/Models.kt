package com.devil.phoenixproject.domain.model

import com.devil.phoenixproject.domain.usecase.EchoAchievedLoadResolver
import kotlinx.serialization.Serializable

/**
 * Phoenix Hardware Model
 */
enum class PhoenixModel(val displayName: String) {
    VFormTrainer("V-Form Trainer"),
    TrainerPlus("Trainer+"),
    Unknown("Unknown Phoenix Device"),
}

/**
 * PR Type - distinguishes between weight-based and volume-based records
 */
enum class PRType {
    MAX_WEIGHT, // Highest weight in a single rep (strength PR)
    MAX_VOLUME, // Highest weight × reps in a single set (volume PR)
}

/**
 * Workout phase for phase-specific PR tracking (Issue #111).
 * Allows tracking separate PRs for concentric (lifting) vs eccentric (lowering) phases.
 */
enum class WorkoutPhase {
    COMBINED, // Traditional: overall peak (backward compatible default)
    CONCENTRIC, // Peak during lifting (velocity > 0)
    ECCENTRIC, // Peak during lowering (velocity < 0)
}

/**
 * Personal record for an exercise.
 *
 * [weightPerCableKg] is the per-cable display contract for PR load. [cableCount]
 * is retained for legacy metadata and analytics context; ordinary PR display must
 * not multiply by it.
 */
data class PersonalRecord(
    val id: Long = 0,
    val exerciseId: String,
    val exerciseName: String,
    val weightPerCableKg: Float,
    val reps: Int,
    val oneRepMax: Float,
    val timestamp: Long,
    val workoutMode: String,
    val prType: PRType = PRType.MAX_WEIGHT,
    val volume: Float,
    val phase: WorkoutPhase = WorkoutPhase.COMBINED,
    val profileId: String = "default",
    val cableCount: Int? = null,
    val uuid: String? = null,
    val updatedAt: Long? = null,
    val deletedAt: Long? = null,
)

/**
 * Connection state sealed class representing BLE connection states
 */
sealed class ConnectionState {
    object Disconnected : ConnectionState()
    object Scanning : ConnectionState()
    object Connecting : ConnectionState()
    data class Connected(
        val deviceName: String,
        val deviceAddress: String,
        val hardwareModel: PhoenixModel = PhoenixModel.Unknown,
    ) : ConnectionState()
    data class Error(val message: String, val throwable: Throwable? = null) : ConnectionState()
}

/**
 * Workout state sealed class representing workout execution states
 */
sealed class WorkoutState {
    object Idle : WorkoutState()
    object Initializing : WorkoutState()
    data class Countdown(val secondsRemaining: Int) : WorkoutState()
    object Active : WorkoutState()
    data class SetSummary(
        val metrics: List<WorkoutMetric>,
        val peakLoadKgPerCable: Float,
        val avgLoadKgPerCable: Float,
        val repCount: Int,
        val durationMs: Long = 0L,
        val totalVolumeKg: Float = 0f,
        val cableCount: Int = 1,
        val displayMultiplier: Int = 1,
        val heaviestLiftKgPerCable: Float = 0f,
        val configuredWeightKgPerCable: Float = 0f,
        // Issue #1182: provenance for the Echo achieved load. This is the cable-aware peak
        // over ACCEPTED FINITE WORKING-WINDOW samples only - no warmup transients and no
        // compatibility fallback. `null` means no accepted working telemetry was captured,
        // which is the ONLY "unavailable" signal; a real measurement is kept even when it
        // happens to equal the configured metadata.
        val measuredWorkingPeakKgPerCable: Float? = null,
        val peakForceConcentricA: Float = 0f, // Peak during lifting (velocity > 0)
        val peakForceConcentricB: Float = 0f,
        val peakForceEccentricA: Float = 0f, // Peak during lowering (velocity < 0)
        val peakForceEccentricB: Float = 0f,
        val avgForceConcentricA: Float = 0f,
        val avgForceConcentricB: Float = 0f,
        val avgForceEccentricA: Float = 0f,
        val avgForceEccentricB: Float = 0f,
        val estimatedCalories: Float = 0f,
        // Echo Mode Phase-Aware Metrics
        val isEchoMode: Boolean = false,
        val warmupReps: Int = 0,
        val workingReps: Int = 0,
        val burnoutReps: Int = 0,
        val warmupAvgWeightKg: Float = 0f, // Average weight during warmup phase
        val workingAvgWeightKg: Float = 0f, // Average weight at peak (working phase)
        val burnoutAvgWeightKg: Float = 0f, // Average weight during burnout/eccentric phase
        val peakWeightKg: Float = 0f, // Highest weight achieved during set
        // Rep Quality Summary (null for Free tier or if scorer wasn't active)
        val qualitySummary: SetQualitySummary? = null,
        // Biomechanics Set Summary (null for Free tier or if no reps processed by engine)
        val biomechanicsSummary: BiomechanicsSetSummary? = null,
        // Persisted session metadata used by post-set actions such as Just Lift tagging.
        val sessionId: String? = null,
        val taggedExerciseId: String? = null,
        val taggedExerciseName: String? = null,
        val isAmrap: Boolean = false,
        // Issue #1392 — power-loss summary facts (null when POWER was not armed;
        // never fabricated). Rendered only with the SD6 completed/attempt clarification.
        val powerLoss: com.devil.phoenixproject.domain.powerloss.PowerLossSetSummaryFacts? = null,
    ) : WorkoutState()
    data class BodyweightRepEntry(
        val exerciseKey: String,
        val exerciseName: String,
        val plannedReps: Int,
        val currentSet: Int,
        val totalSets: Int,
        val bodyWeightKg: Float,
        val variants: List<BodyweightVariantOption>,
        val selectedVariant: BodyweightVariantOption,
    ) : WorkoutState()
    object Paused : WorkoutState()
    object Completed : WorkoutState()
    object RoutineComplete : WorkoutState()
    data class Error(val message: String) : WorkoutState()
    data class Resting(
        val restSecondsRemaining: Int,
        val nextExerciseName: String,
        val isLastExercise: Boolean,
        val currentSet: Int,
        val totalSets: Int,
        val isSupersetTransition: Boolean = false,
        val supersetLabel: String? = null,
        /** Index in the loaded routine of the exercise whose next set the rest screen configures. */
        val nextExerciseIndex: Int? = null,
    ) : WorkoutState()
}

/**
 * Routine flow state - manages the preview/setup flow before and after Active workout.
 * This is separate from WorkoutState to cleanly handle the new routine workflow.
 */
sealed class RoutineFlowState {
    /** Not in a routine flow (e.g., Just Lift, Single Exercise) */
    data object NotInRoutine : RoutineFlowState()

    /** Browsing routine exercises before starting (horizontal carousel) */
    data class Overview(
        val routine: Routine,
        val selectedExerciseIndex: Int = 0,
    ) : RoutineFlowState()

    /** Ready to start a specific set (focused view with adjustments) */
    data class SetReady(
        val exerciseIndex: Int,
        val setIndex: Int,
        val adjustedWeight: Float,
        val adjustedReps: Int,
        val adjustedProgressionKg: Float = 0f,
        val echoLevel: EchoLevel? = null,
        val eccentricLoadPercent: Int? = null,
    ) : RoutineFlowState()

    /** Routine completed - celebration screen */
    data class Complete(
        val routineName: String,
        val totalSets: Int,
        val totalExercises: Int,
        val totalDurationMs: Long,
    ) : RoutineFlowState()
}

/**
 * Identifies which screen launched the current routine flow.
 * Set when a routine is loaded; cleared only in exitRoutineFlow().
 * Used by routineExitDestination() to return the user to the correct screen.
 */
enum class RoutineLaunchOrigin {
    /** Routine was launched from the Daily Routines screen. */
    DAILY_ROUTINES,

    /** Routine was launched from the Training Cycles screen. */
    TRAINING_CYCLES,
}

/**
 * Program modes used by Phoenix workout setup.
 *
 * Non-Echo modes start with the 96-byte activation/config frame (command 0x04).
 * Echo uses its dedicated 0x4E packet.
 */
sealed class ProgramMode(val modeValue: Int, val displayName: String) {
    object OldSchool : ProgramMode(0, "Old School")
    object Pump : ProgramMode(2, "Pump")
    object TUT : ProgramMode(3, "TUT")
    object TUTBeast : ProgramMode(4, "TUT Beast")
    object EccentricOnly : ProgramMode(6, "Eccentric Only")
    object Echo : ProgramMode(10, "Echo")

    /**
     * Convert to SCREAMING_SNAKE wire format for portal sync.
     * This is the canonical format for mobile ↔ portal communication.
     */
    fun toSyncString(): String = when (this) {
        OldSchool -> "OLD_SCHOOL"
        Pump -> "PUMP"
        TUT -> "TUT"
        TUTBeast -> "TUT_BEAST"
        EccentricOnly -> "ECCENTRIC_ONLY"
        Echo -> "ECHO"
    }

    companion object {
        // Lazy: a companion property initializer runs before these objects exist.
        private val modes by lazy {
            listOf(OldSchool, Pump, TUT, TUTBeast, EccentricOnly, Echo)
        }

        /**
         * Stored workoutModeId for Just Lift and single-exercise defaults.
         * Unknown ids fall back to Old School.
         */
        fun fromModeValue(modeValue: Int): ProgramMode =
            modes.firstOrNull { it.modeValue == modeValue } ?: OldSchool

        /**
         * Parse SCREAMING_SNAKE wire format from portal sync.
         * Returns null if the string doesn't match any known mode.
         */
        fun fromSyncString(syncString: String): ProgramMode? = when (syncString) {
            "OLD_SCHOOL", "CLASSIC" -> OldSchool
            "PUMP" -> Pump
            "TUT" -> TUT
            "TUT_BEAST" -> TUTBeast
            "ECCENTRIC_ONLY" -> EccentricOnly
            "ECHO" -> Echo
            else -> null
        }

        /**
         * Parse display name (as stored in mobile DB) to ProgramMode.
         * Used for converting existing DB values during sync.
         */
        fun fromDisplayName(displayName: String): ProgramMode? = when (displayName) {
            "Old School" -> OldSchool
            "Pump" -> Pump
            "TUT" -> TUT
            "TUT Beast" -> TUTBeast
            "Eccentric Only" -> EccentricOnly
            "Echo" -> Echo
            else -> null
        }
    }
}

/**
 * WorkoutMode - Legacy sealed class for UI compatibility
 * Maps to ProgramMode for protocol usage
 */
sealed class WorkoutMode(val displayName: String) {
    object OldSchool : WorkoutMode("Old School")
    object Pump : WorkoutMode("Pump")
    object TUT : WorkoutMode("TUT")
    object TUTBeast : WorkoutMode("TUT Beast")
    object EccentricOnly : WorkoutMode("Eccentric Only")
    data class Echo(val level: EchoLevel) : WorkoutMode("Echo")

    /**
     * Convert WorkoutMode to ProgramMode
     */
    fun toProgramMode(): ProgramMode = when (this) {
        is OldSchool -> ProgramMode.OldSchool
        is Pump -> ProgramMode.Pump
        is TUT -> ProgramMode.TUT
        is TUTBeast -> ProgramMode.TUTBeast
        is EccentricOnly -> ProgramMode.EccentricOnly
        is Echo -> ProgramMode.Echo
    }
}

/**
 * Extension function to convert ProgramMode to WorkoutMode for UI compatibility
 */
fun ProgramMode.toWorkoutMode(echoLevel: EchoLevel = EchoLevel.HARDER): WorkoutMode = when (this) {
    ProgramMode.OldSchool -> WorkoutMode.OldSchool
    ProgramMode.Pump -> WorkoutMode.Pump
    ProgramMode.TUT -> WorkoutMode.TUT
    ProgramMode.TUTBeast -> WorkoutMode.TUTBeast
    ProgramMode.EccentricOnly -> WorkoutMode.EccentricOnly
    ProgramMode.Echo -> WorkoutMode.Echo(echoLevel)
}

/**
 * Echo mode difficulty levels
 */
enum class EchoLevel(val levelValue: Int, val displayName: String) {
    HARD(0, "Hard"),
    HARDER(1, "Harder"),
    HARDEST(2, "Hardest"),
    EPIC(3, "Epic"),
}

/**
 * Eccentric load percentage for Echo mode
 * Machine hardware limit: 150% maximum
 */
enum class EccentricLoad(val percentage: Int, val displayName: String) {
    LOAD_0(0, "0%"),
    LOAD_50(50, "50%"),
    LOAD_75(75, "75%"),
    LOAD_100(100, "100%"),
    LOAD_110(110, "110%"),
    LOAD_120(120, "120%"),
    LOAD_130(130, "130%"),
    LOAD_140(140, "140%"),
    LOAD_150(150, "150%"),
    ;

    companion object {
        /** The load the trainer runs for [percent]; a tie goes to the lower load. */
        fun nearest(percent: Int): EccentricLoad = entries.minBy { kotlin.math.abs(it.percentage - percent) }
    }
}

/**
 * Weight unit preference
 */
@Serializable
enum class WeightUnit {
    KG,
    LB,
}

/**
 * Rep count timing mode - controls when the working rep number increments
 */
@Serializable
enum class RepCountTiming {
    TOP, // Count rep at concentric peak (top of lift) - what users expect
    BOTTOM, // Count rep at eccentric valley (bottom) - legacy machine behavior
}

/**
 * Workout parameters
 */
data class WorkoutParameters(
    val programMode: ProgramMode,
    val reps: Int,
    val weightPerCableKg: Float = 0f, // Only used for Program modes
    val activeRackItemIds: List<String> = emptyList(),
    val externalAddedLoadKg: Float = 0f,
    val counterweightKg: Float = 0f,
    val progressionRegressionKg: Float = 0f, // Positive = progression, negative = regression
    val isJustLift: Boolean = false,
    val useAutoStart: Boolean = false, // true for Just Lift, false for others
    val stopAtTop: Boolean = false, // false = stop at bottom (extended), true = stop at top (contracted)
    val warmupReps: Int = 3,
    val selectedExerciseId: String? = null,
    val isAMRAP: Boolean = false, // AMRAP (As Many Reps As Possible) - disables auto-stop
    /**
     * Per-cable kg of the most recent saved session for this exercise
     * (selectLastWeightForExercise), looked up when rest starts. The rest screen
     * prefers this over [weightPerCableKg] when the drop-set offer is built, and the
     * active-workout runtime snapshot persists it so a restored session keeps
     * the same value.
     */
    val lastUsedWeightKg: Float? = null,
    // F-059: nothing reads this any more. The field stays because the active-workout
    // runtime snapshot serialises it with ignoreUnknownKeys = false, so removing it
    // would make every runtime document written by an older build undecodable.
    val prWeightKg: Float? = null,
    val stallDetectionEnabled: Boolean = true, // Enable 5s stall/de-load auto-stop during active sets
    val repCountTiming: RepCountTiming = RepCountTiming.TOP, // When to count working reps (TOP=concentric peak, BOTTOM=eccentric valley)
    // Echo-specific settings (only used when programMode == ProgramMode.Echo)
    // Issue #553: prefer HARDER (1.25s @ 40 mm/s) for new Echo sessions.
    // HARD's stricter 1.0s @ 50 mm/s window can leave V-Form users stuck in
    // the firmware warm-up buffer when the machine never reports warm-up reps.
    val echoLevel: EchoLevel = EchoLevel.HARDER,
    val eccentricLoad: EccentricLoad = EccentricLoad.LOAD_100,
    // Just Lift rest timer (0 = off, 5-300 in 5s increments)
    val justLiftRestSeconds: Int = 0,
    // Issue #1392 — per-exercise set-target config copied into every generated
    // WorkoutParameters (integration-model §4). Default is inert REP_TARGET;
    // POWER arms only from explicit per-exercise config behind the capability gate.
    val powerLoss: com.devil.phoenixproject.domain.powerloss.PowerLossConfig =
        com.devil.phoenixproject.domain.powerloss.PowerLossConfig.DEFAULT,
) {
    /** True if this is an Echo workout */
    val isEchoMode: Boolean get() = programMode == ProgramMode.Echo

    /**
     * Issue #712 / F-070: the single answer to "does this set run without a rep target?".
     *
     * The PROGRAM packet writes the firmware's 0xFF unlimited sentinel into its reps field
     * for exactly these sets ([com.devil.phoenixproject.util.BlePacketFactory.createProgramParams]),
     * the execution lease marks them so the rep-notification freshness gate accepts the
     * machine's unlimited totals, and the engine's warm-up auto-end fallback applies only to
     * them. Those were separate expressions of one rule that could drift apart; all three
     * now read this one.
     */
    val usesUnlimitedRepTarget: Boolean get() = isJustLift || isAMRAP
}

/**
 * Real-time workout metric data from the device
 *
 * Position values are in millimeters (mm), velocity in mm/s. Raw firmware values
 * are mm / mm-s (issue #1400 RCA §5a); the legacy /10 ingestion scaling is gone.
 */
data class WorkoutMetric(
    val timestamp: Long = currentTimeMillis(),
    val loadA: Float,
    val loadB: Float,
    val positionA: Float, // Position in mm (changed from Int in Issue #197)
    val positionB: Float, // Position in mm (changed from Int in Issue #197)
    val ticks: Long = 0L,
    val velocityA: Double = 0.0, // Firmware-provided velocity used for handle detection
    val velocityB: Double = 0.0, // Velocity for right handle detection (for single-handle exercises)
    val status: Int = 0, // Machine status flags (0x8000=Deload Occurred, 0x0040=Deload Warn)
    // Polar H10 intra-set synchronized telemetry & torso biomechanics (migration 59)
    val heartRateBpm: Int? = null,
    val rrIntervalMs: Float? = null,
    val torsoPitchDeg: Float? = null,
    val torsoRollDeg: Float? = null,
    val dynamicAccMg: Int? = null,
    val chestAccXMg: Int? = null,
    val chestAccYMg: Int? = null,
    val chestAccZMg: Int? = null,
) {
    val totalLoad: Float get() = loadA + loadB
}

/**
 * Movement phase during a rep - used for animated rep counter display
 */
enum class RepPhase {
    IDLE, // Between reps, not actively moving
    CONCENTRIC, // Lifting (moving to top of ROM)
    ECCENTRIC, // Lowering (moving to bottom of ROM)
}

/**
 * Rep count tracking
 */
data class RepCount(
    val warmupReps: Int = 0,
    val workingReps: Int = 0,
    val totalReps: Int = workingReps, // Exclude warm-up reps from total count
    val isWarmupComplete: Boolean = false,
    val hasPendingRep: Boolean = false, // True when at TOP (concentric peak), waiting for eccentric
    // Animation fields for Issue #163 animated rep counter
    val activeRepPhase: RepPhase = RepPhase.IDLE,
    val phaseProgress: Float = 0f, // 0.0 at start of phase, 1.0 at end (for animation)
)

/**
 * Rep event types
 */
enum class RepType {
    WARMUP_COMPLETED, // Warmup rep done (no pending animation for warmup)
    WORKING_PENDING, // At TOP during working - show grey number, waiting for eccentric
    WORKING_COMPLETED, // At BOTTOM during working - rep confirmed (colored)
    WARMUP_COMPLETE, // All warmup reps done
    WORKOUT_COMPLETE, // All working reps done
}

/**
 * Rep event data
 */
data class RepEvent(
    val type: RepType,
    val warmupCount: Int,
    val workingCount: Int,
    val timestamp: Long = currentTimeMillis(),
)

/**
 * Issue #611: Vulgar encouragement tier. STRONG is the default per the original
 * reporter request (closest match). MIX = random pick between MILD and STRONG
 * on every cue. DOMINATRIX is NOT a tier — it is a separate mode that overrides
 * the tier; the audio router handles the override, this enum only encodes the
 * vulgar intensity choice.
 */
@Serializable
enum class VulgarTier { MILD, STRONG, MIX }

/**
 * Haptic feedback event types for workout notifications
 *
 * Implemented as a sealed class to support parameterized variants (REP_COUNT_ANNOUNCED).
 */
sealed class HapticEvent {
    /** Light haptic + chirpchirp sound (more audible than original beep) */
    data object REP_COMPLETED : HapticEvent()

    /** Issue #100: Distinct sound on final working rep of a set — strong haptic + boopbeepbeep */
    data object FINAL_REP : HapticEvent()

    /** Audio rep count announcement (1-25) - no haptic, just spoken number */
    data class REP_COUNT_ANNOUNCED(val repNumber: Int) : HapticEvent() {
        init {
            require(repNumber in 1..25) { "Rep number must be between 1 and 25" }
        }
    }

    /** Strong haptic + beepboop sound */
    data object WARMUP_COMPLETE : HapticEvent()

    /** Strong haptic + boopbeepbeep sound */
    data object WORKOUT_COMPLETE : HapticEvent()

    /** Light haptic + chirpchirp sound */
    data object WORKOUT_START : HapticEvent()

    /**
     * Issue #1356: Just Lift / Echo auto-start readiness cue. Short distinct non-speech
     * audio cue + haptic announcing the machine is ready for ROM reps after the
     * hold-to-start countdown completes and the cable workout activates. Emission is
     * gated by [com.devil.phoenixproject.presentation.manager.AutoStartReadyCuePolicy].
     */
    data object AUTO_START_READY : HapticEvent()

    /** Light haptic + chirpchirp sound */
    data object WORKOUT_END : HapticEvent()

    /** Strong haptic + restover sound near the end of the rest timer */
    data object REST_ENDING : HapticEvent()

    /** Strong haptic (no sound) */
    data object ERROR : HapticEvent()

    /** Easter egg celebration sound */
    data object DISCO_MODE_UNLOCKED : HapticEvent()

    /** Issue #611: Dominatrix easter-egg unlock celebration (whip crack SFX) */
    data object DOMINATRIX_MODE_UNLOCKED : HapticEvent()

    /** Strong haptic + random badge celebration sound */
    data object BADGE_EARNED : HapticEvent()

    /** Strong haptic + random PR celebration sound */
    data object PERSONAL_RECORD : HapticEvent()

    /**
     * Issue #313 / #1442: Velocity loss threshold reached while VBT auto-end is enabled —
     * strong haptic only (no audio cue, so it is never mistaken for FINAL_REP / set completion).
     */
    data object VELOCITY_THRESHOLD_REACHED : HapticEvent()

    /** Issue #1392: power-loss near-limit cue at max(0, threshold − 5)% loss — once per set */
    data object POWER_NEAR_LIMIT : HapticEvent()

    /** Issue #100: Distinct transition sound from warmup to working sets */
    data object WARMUP_TO_WORKING : HapticEvent()

    /** Issue #100: Countdown tick during last 10 seconds of rest timer */
    data class COUNTDOWN_TICK(val secondsRemaining: Int) : HapticEvent()

    /**
     * Issue #611: Spoken encouragement at VBT-detected failure. Audio-only (no
     * haptic). vulgarTier is the tier chosen by the user (STRONG default; MIX =
     * random MILD|STRONG on every cue). dominatrixMode overrides vulgarTier:
     * when true, router always plays from encouragementDominatrixCues.
     */
    data class VERBAL_ENCOURAGEMENT(
        val vulgarTier: VulgarTier,
        val dominatrixMode: Boolean,
        val vulgarMode: Boolean = true, // false = route to neutral pool only
    ) : HapticEvent()
}

/**
 * Workout session data (simplified for database storage)
 *
 * @property timestamp Session start time as Unix epoch milliseconds
 * @property duration Session duration in MILLISECONDS (not seconds!)
 *                    Computed as `currentTimeMillis() - startTime`
 * @property weightPerCableKg Machine/storage weight per cable in kilograms. Ordinary
 *                            selected-load displays should show this per-cable value.
 */
data class WorkoutSession(
    val id: String = generateUUID(),
    val timestamp: Long = currentTimeMillis(),
    val mode: String = "OldSchool",
    val reps: Int = 10,
    val weightPerCableKg: Float = 10f,
    val progressionKg: Float = 0f,
    /** Duration in milliseconds. Divide by 1000 for seconds. */
    val duration: Long = 0,
    val totalReps: Int = 0,
    val warmupReps: Int = 0,
    val workingReps: Int = 0,
    val isJustLift: Boolean = false,
    val stopAtTop: Boolean = false,
    // Echo mode configuration
    val eccentricLoad: Int = 100, // Percentage (0, 50, 75, 100, 125, 150)
    val echoLevel: Int = 2, // 0=Hard, 1=Harder, 2=Hardest, 3=Epic
    // Exercise tracking
    val exerciseId: String? = null, // Exercise library ID for PR tracking
    val exerciseName: String? = null, // Exercise name for display (avoids DB lookups)
    // Routine tracking (for grouping sets from the same routine)
    val routineSessionId: String? = null, // Unique ID for this routine session
    val routineName: String? = null, // Name of the routine being performed
    val routineId: String? = null, // ID of the originating routine (direct FK, added in migration 12)
    /** True when a one-shot routine modifier was applied, or provenance is unknown. */
    val routineModifierApplied: Boolean = true,
    // Safety tracking (parity with parent repo v23)
    val safetyFlags: Int = 0,
    val deloadWarningCount: Int = 0,
    val romViolationCount: Int = 0,
    val spotterActivations: Int = 0,
    // Set Summary Metrics (added in v0.2.1)
    val peakForceConcentricA: Float? = null,
    val peakForceConcentricB: Float? = null,
    val peakForceEccentricA: Float? = null,
    val peakForceEccentricB: Float? = null,
    val avgForceConcentricA: Float? = null,
    val avgForceConcentricB: Float? = null,
    val avgForceEccentricA: Float? = null,
    val avgForceEccentricB: Float? = null,
    val heaviestLiftKg: Float? = null,
    val totalVolumeKg: Float? = null,
    val cableCount: Int? = null,
    val displayMultiplier: Int? = null,
    val externalAddedLoadKg: Float = 0f,
    val counterweightKg: Float = 0f,
    val rackItemsJson: String = "[]",
    val estimatedCalories: Float? = null,
    val warmupAvgWeightKg: Float? = null,
    val workingAvgWeightKg: Float? = null,
    val burnoutAvgWeightKg: Float? = null,
    val peakWeightKg: Float? = null,
    val rpe: Int? = null,
    // Biomechanics summary (added in v0.5.0 Phase 13)
    val avgMcvMmS: Float? = null,
    val avgAsymmetryPercent: Float? = null,
    val totalVelocityLossPercent: Float? = null,
    val dominantSide: String? = null,
    val strengthProfile: String? = null,
    // Form score (legacy DB column from migration 16, always null for new sessions)
    val formScore: Int? = null,
    // Profile scoping
    val profileId: String = "default",
    /** Domain last-edit epoch millis used as the portal LWW wire timestamp. */
    val updatedAt: Long? = null,
    /** Explicit finish of the portal workout, shared by all its routine sets. */
    val workoutCompletedAtMs: Long? = null,
    // Polar H10 cardiac & torso biomechanics summary (added in migration 59)
    val avgHeartRateBpm: Int? = null,
    val maxHeartRateBpm: Int? = null,
    val minHeartRateBpm: Int? = null,
    val avgRrIntervalMs: Float? = null,
    val rmssdMs: Float? = null,
    val hrr60Bpm: Int? = null,
    val hrr300Bpm: Int? = null,
    val maxTorsoPitchDeg: Float? = null,
    val maxTorsoRollDeg: Float? = null,
) {
    /** True if this session has detailed summary metrics (v0.2.1+) */
    val hasSummaryMetrics: Boolean
        get() = peakForceConcentricA != null || peakForceConcentricB != null

    /** True if this session has biomechanics data (v0.5.0+) */
    val hasBiomechanicsData: Boolean
        get() = avgMcvMmS != null
}

/**
 * Effective heaviest weight per cable for analytics/display.
 *
 * Uses measured summary data when available (v0.2.1+), otherwise falls back to
 * configured set weight for legacy sessions.
 */
fun WorkoutSession.effectiveHeaviestKgPerCable(): Float = heaviestLiftKg ?: weightPerCableKg

/**
 * Resolves the safe per-cable load for history, progression, and 1RM display.
 *
 * A finite positive recorded summary value is authoritative. Zero, negative, and non-finite
 * summary values fall back to the finite positive configured value. A deliberate zero is
 * preserved only when the caller supplies the canonical bodyweight classification and the
 * persisted rack context contains a positive counterweight. A WorkoutSession alone does not
 * persist that classification, so counterweight must never be treated as proof. Legacy sessions
 * have no summary value and therefore use their configured weight unchanged.
 */
fun WorkoutSession.displayHeaviestKgPerCable(isBodyweight: Boolean = false): Float {
    val measured = heaviestLiftKg
    if (measured != null && measured.isFinite()) {
        if (measured > 0f) return measured
        if (
            measured == 0f &&
            isBodyweight &&
            counterweightKg.isFinite() &&
            counterweightKg > 0f
        ) {
            return 0f
        }
    }
    return weightPerCableKg.takeIf { it.isFinite() && it > 0f } ?: 0f
}

/**
 * Legacy multiplier metadata for explicit total/compatibility paths.
 *
 * Ordinary saved-session load display stays per-cable.
 * Do not use this helper to format primary selected/heaviest load values.
 */
fun WorkoutSession.displayLoadMultiplier(): Int = displayMultiplier ?: cableCount ?: 1

/**
 * Effective total volume (kg) for analytics/display.
 *
 * Uses measured summary volume when available (v0.2.1+), otherwise falls back to
 * configuredWeightPerCable * cableCount * reps.
 *
 * Legacy rows may not have cableCount metadata; in those cases we default to 1 cable
 * to avoid overcounting historical volume.
 */
fun WorkoutSession.effectiveTotalVolumeKg(): Float = totalVolumeKg ?: (weightPerCableKg * ((if (cableCount == 2) 2 else 1).toFloat()) * totalReps)

/**
 * Convert WorkoutSession to SetSummary for display in history.
 * Returns null if session doesn't have summary metrics (pre-v0.2.1).
 */
fun WorkoutSession.toSetSummary(): WorkoutState.SetSummary? {
    if (!hasSummaryMetrics) return null

    return WorkoutState.SetSummary(
        metrics = emptyList(),
        peakLoadKgPerCable = 0f,
        avgLoadKgPerCable = 0f,
        repCount = totalReps,
        durationMs = duration,
        totalVolumeKg = effectiveTotalVolumeKg(),
        cableCount = cableCount ?: 1,
        displayMultiplier = displayMultiplier ?: cableCount ?: 1,
        heaviestLiftKgPerCable = effectiveHeaviestKgPerCable(),
        configuredWeightKgPerCable = weightPerCableKg,
        // Issue #1182: historical Echo summaries carry the same achieved-load provenance
        // as live ones, resolved at read time (no rewrite/backfill).
        measuredWorkingPeakKgPerCable = EchoAchievedLoadResolver.fromSession(this),
        peakForceConcentricA = peakForceConcentricA ?: 0f,
        peakForceConcentricB = peakForceConcentricB ?: 0f,
        peakForceEccentricA = peakForceEccentricA ?: 0f,
        peakForceEccentricB = peakForceEccentricB ?: 0f,
        avgForceConcentricA = avgForceConcentricA ?: 0f,
        avgForceConcentricB = avgForceConcentricB ?: 0f,
        avgForceEccentricA = avgForceEccentricA ?: 0f,
        avgForceEccentricB = avgForceEccentricB ?: 0f,
        estimatedCalories = estimatedCalories ?: 0f,
        isEchoMode = mode.contains("Echo", ignoreCase = true),
        warmupReps = warmupReps,
        workingReps = workingReps,
        burnoutReps = (totalReps - warmupReps - workingReps).coerceAtLeast(0),
        warmupAvgWeightKg = warmupAvgWeightKg ?: 0f,
        workingAvgWeightKg = workingAvgWeightKg ?: 0f,
        burnoutAvgWeightKg = burnoutAvgWeightKg ?: 0f,
        peakWeightKg = peakWeightKg ?: 0f,
        sessionId = id,
        taggedExerciseId = exerciseId,
        taggedExerciseName = exerciseName,
    )
}

expect fun generateUUID(): String

/**
 * PR Celebration Event - Triggered when user achieves a new Personal Record
 */
data class PRCelebrationEvent(
    val exerciseName: String,
    val weightPerCableKg: Float,
    val reps: Int,
    val workoutMode: String,
    val phaseLabel: String = "Combined",
    // A bodyweight PR's weight is effective body load, not a per-cable load
    val isBodyweight: Boolean = false,
)
