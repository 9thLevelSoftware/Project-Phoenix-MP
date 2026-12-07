package com.devil.phoenixproject.domain.powerloss

import com.devil.phoenixproject.domain.model.ProgramMode

/**
 * Issue #1392 — power-loss autostop (VBT-style): configuration and execution target plan.
 *
 * Opt-in per-exercise POWER set termination. A set auto-ends when per-rep Mean
 * Concentric Power (MCP) drops [PowerLossConfig.thresholdPercent] below the best
 * valid working rep, or on a trusted short-ROM observation. See
 * `implementation-spec.md` §2 for the binding signoff decisions (SD1–SD8).
 *
 * Pure domain types only: no BLE, SQL, UI, or audio references.
 */

/** Per-exercise set-target mode. REP_TARGET preserves existing behavior. */
enum class TargetMode {
    /** Fixed rep target (existing behavior, default). */
    REP_TARGET,

    /** Power-loss autostop with mandatory max-reps backstop (opt-in). */
    POWER,
    ;

    companion object {
        /**
         * Strict reader: unknown persisted values resolve to null so callers can
         * fail safe (never arm POWER from an unknown enum — spec §7).
         */
        fun fromPersisted(value: String?): TargetMode? = entries.firstOrNull { it.name == value }
    }
}

/**
 * Per-exercise power-loss configuration (P2 domain type).
 *
 * @property targetMode REP_TARGET (default) or POWER (opt-in).
 * @property thresholdPercent Integer percent, valid range 5–40 (default 20).
 *   UI cautions 36–40; validation never silently clamps — [validated] returns null.
 * @property maxWorkingReps Mandatory backstop, min 2 (default 20). Not a product
 *   maximum; the protocol-specific byte bound is checked at plan derivation (SD4).
 * @property requireTwoConsecutive Optional 2-consecutive-qualifying-reps guard.
 * @property savedNominalReps The user's saved nominal rep target, preserved as-is.
 *   In POWER mode it is display-only and must never stop the set early (SD4).
 */
data class PowerLossConfig(
    val targetMode: TargetMode = TargetMode.REP_TARGET,
    val thresholdPercent: Int = 20,
    val maxWorkingReps: Int = 20,
    val requireTwoConsecutive: Boolean = false,
    val savedNominalReps: Int? = null,
) {
    /** Near-limit warning threshold: `threshold − 5`, floored at 0 (first positive loss at 5%). */
    val nearLimitLossPercent: Int
        get() = maxOf(0, thresholdPercent - NEAR_LIMIT_OFFSET_PERCENT)

    /** True when every field is in range. Strict: no silent clamping. */
    fun isValid(): Boolean =
        thresholdPercent in MIN_THRESHOLD_PERCENT..MAX_THRESHOLD_PERCENT &&
            maxWorkingReps >= MIN_MAX_WORKING_REPS &&
            (savedNominalReps == null || savedNominalReps >= 1)

    /** This config or null when any field is out of range. */
    fun validated(): PowerLossConfig? = takeIf { isValid() }

    /**
     * True when this config holds something the user set: a Power-loss target, or Rep-target
     * settings kept dormant for a later switch. A Rep target's saved rep count alone is not a
     * setting (the set's own reps are its target), so such a config is stored and exported as
     * the inert default: no config row, and the version 2 routine CSV older app versions read.
     */
    val carriesUserSettings: Boolean
        get() = targetMode == TargetMode.POWER || copy(savedNominalReps = null) != DEFAULT

    companion object {
        const val MIN_THRESHOLD_PERCENT = 5
        const val MAX_THRESHOLD_PERCENT = 40
        const val MIN_MAX_WORKING_REPS = 2
        const val NEAR_LIMIT_OFFSET_PERCENT = 5

        /** Default is inert: REP mode with defaults. */
        val DEFAULT = PowerLossConfig()
    }
}

/**
 * Protocol family for power-loss capability gating. V1 effective modes are
 * Old School, Pump, Echo, and Just Lift execution style; TUT / TUT Beast /
 * Eccentric-Only / timed / bodyweight are retained-but-inert (spec §1).
 */
enum class PowerLossProtocolFamily {
    OLD_SCHOOL,
    PUMP,
    ECHO,
    JUST_LIFT,
    /** TUT, TUT Beast, Eccentric-Only, timed, bodyweight, unknown. */
    UNSUPPORTED,
    ;

    val supportsPowerLoss: Boolean
        get() = this != UNSUPPORTED

    companion object {
        /**
         * Map a [ProgramMode] plus the Just Lift execution-style flag to the
         * protocol family. Just Lift is an execution style, not a ProgramMode —
         * but V1 effective modes are Old School / Pump / Echo only: a TUT,
         * TUT Beast or Eccentric-Only set stays excluded even in Just Lift
         * style, so POWER never arms from an excluded mode (spec §1/§7).
         */
        fun of(mode: ProgramMode, isJustLiftExecutionStyle: Boolean): PowerLossProtocolFamily {
            return when (mode) {
                ProgramMode.OldSchool -> if (isJustLiftExecutionStyle) JUST_LIFT else OLD_SCHOOL
                ProgramMode.Pump -> if (isJustLiftExecutionStyle) JUST_LIFT else PUMP
                ProgramMode.Echo -> if (isJustLiftExecutionStyle) JUST_LIFT else ECHO
                else -> UNSUPPORTED
            }
        }
    }
}

/**
 * Capability gate: POWER arms only when the protocol family is supported AND the trainer's
 * monitor packets carry signed per-cable firmware velocity (the current 26-byte layout).
 */
object PowerLossCapability {
    fun isEligible(
        protocolFamily: PowerLossProtocolFamily,
        signalAvailable: Boolean,
    ): Boolean = protocolFamily.supportsPowerLoss && signalAvailable
}

/** Why a set saved with a power-loss target runs to its rep target instead. */
enum class PowerLossFallbackReason {
    /** The trainer has not reported monitor data with signed velocity. */
    SIGNAL_UNAVAILABLE,

    /** The workout mode or set type has no power-loss target (TUT, eccentric-only, timed, bodyweight). */
    MODE_NOT_SUPPORTED,

    /** The max-reps backstop does not fit this set's protocol frame. */
    PLAN_REJECTED,
}

/**
 * Protocol byte bounds for working-rep targets, supplied by the caller at plan
 * derivation. The Echo finite working-byte bound is taken from the accepted
 * target-plan validator's bound only — never hardcoded here (spec P2 stop rule).
 *
 * @property maxRepresentableWorkingReps Largest working-rep count the protocol
 *   frame can represent (e.g. PROGRAM: `254 − warmupSetCount`).
 * @property protocolIdentityFinite True when the protocol's rep target is finite;
 *   false for unlimited identities (Just Lift / AMRAP) which must stay unlimited
 *   under REP_TARGET (SD4).
 */
data class ProtocolRepBounds(
    val maxRepresentableWorkingReps: Int,
    val protocolIdentityFinite: Boolean,
)

/**
 * One immutable execution target plan derived before Start (SD4). The identical
 * effective target is propagated through packet/counter/freshness/validation/HUD
 * so firmware and app agree on the cap.
 *
 * @property targetMode Effective mode for this set.
 * @property nominalReps Saved nominal rep target; display-only in POWER mode.
 * @property maxWorkingReps Effective cap in POWER mode. Null under REP_TARGET
 *   with an unlimited protocol identity.
 * @property warmupSetCount Warmup bound preserved from the plan.
 * @property protocolIdentityFinite Finite/unlimited protocol identity preserved.
 * @property planValidatedAt Monotonic ms when the plan was derived (before Start).
 */
data class ExecutionTargetPlan(
    val targetMode: TargetMode,
    val nominalReps: Int?,
    val maxWorkingReps: Int?,
    val warmupSetCount: Int,
    val protocolIdentityFinite: Boolean,
    val planValidatedAt: Long,
) {
    /** Cap stops the set only in POWER mode and only with a finite cap. */
    fun capStopAtWorkingAttempt(workingAttemptOrdinal: Int): Boolean =
        targetMode == TargetMode.POWER &&
            maxWorkingReps != null &&
            workingAttemptOrdinal >= maxWorkingReps

    /**
     * The frozen effective working-rep target every consumer must share (SD4):
     * POWER's mandatory max-reps backstop (the cap the app stops at), or the REP
     * nominal. Null for unlimited identities under REP_TARGET (Just Lift / AMRAP
     * stay unlimited on the wire).
     */
    val effectiveWorkingReps: Int?
        get() = when (targetMode) {
            TargetMode.POWER -> maxWorkingReps
            TargetMode.REP_TARGET -> if (protocolIdentityFinite) nominalReps else null
        }

    companion object {
        /**
         * Derive the plan before Start. Rejects impossible plans by returning null:
         * - POWER requires a valid config and a finite representable bound of at
         *   least [PowerLossConfig.MIN_MAX_WORKING_REPS].
         * - REP_TARGET keeps the protocol identity: unlimited stays unlimited and
         *   never derives a cap from the nominal target (nominal-below-cap must
         *   never stop POWER early; equally a nominal never caps REP identity).
         */
        fun derive(
            config: PowerLossConfig,
            bounds: ProtocolRepBounds,
            warmupSetCount: Int,
            now: Long,
        ): ExecutionTargetPlan? {
            if (!config.isValid() || warmupSetCount < 0) return null
            return when (config.targetMode) {
                TargetMode.POWER -> {
                    // Mandatory finite backstop, checked against the protocol bound.
                    if (bounds.maxRepresentableWorkingReps < PowerLossConfig.MIN_MAX_WORKING_REPS) return null
                    if (config.maxWorkingReps > bounds.maxRepresentableWorkingReps) return null
                    ExecutionTargetPlan(
                        targetMode = TargetMode.POWER,
                        nominalReps = config.savedNominalReps,
                        maxWorkingReps = config.maxWorkingReps,
                        warmupSetCount = warmupSetCount,
                        // SD4: finite/unlimited protocol identity is preserved even in
                        // POWER. A genuine Just Lift / AMRAP hardware-unlimited identity
                        // keeps its 0xFF wire sentinel and is capped in-app; only finite
                        // identities encode the cap into the frame.
                        protocolIdentityFinite = bounds.protocolIdentityFinite,
                        planValidatedAt = now,
                    )
                }
                TargetMode.REP_TARGET -> {
                    val nominal = config.savedNominalReps
                    if (bounds.protocolIdentityFinite) {
                        if (nominal == null || nominal > bounds.maxRepresentableWorkingReps) return null
                        ExecutionTargetPlan(
                            targetMode = TargetMode.REP_TARGET,
                            nominalReps = nominal,
                            maxWorkingReps = null,
                            warmupSetCount = warmupSetCount,
                            protocolIdentityFinite = true,
                            planValidatedAt = now,
                        )
                    } else {
                        // Unlimited identity (Just Lift / AMRAP): stays unlimited.
                        ExecutionTargetPlan(
                            targetMode = TargetMode.REP_TARGET,
                            nominalReps = nominal,
                            maxWorkingReps = null,
                            warmupSetCount = warmupSetCount,
                            protocolIdentityFinite = false,
                            planValidatedAt = now,
                        )
                    }
                }
            }
        }
    }
}
