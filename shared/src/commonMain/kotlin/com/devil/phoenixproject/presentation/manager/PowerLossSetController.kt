package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.powerloss.AttemptPhase
import com.devil.phoenixproject.domain.powerloss.CableRom
import com.devil.phoenixproject.domain.powerloss.ConcentricAttempt
import com.devil.phoenixproject.domain.powerloss.ConcentricAttemptSegmenter
import com.devil.phoenixproject.domain.powerloss.ExecutionTargetPlan
import com.devil.phoenixproject.domain.powerloss.McpQualityReason
import com.devil.phoenixproject.domain.powerloss.PowerCable
import com.devil.phoenixproject.domain.powerloss.PowerLossAttemptRecord
import com.devil.phoenixproject.domain.powerloss.PowerLossConfig
import com.devil.phoenixproject.domain.powerloss.PowerLossDecision
import com.devil.phoenixproject.domain.powerloss.PowerLossFallbackReason
import com.devil.phoenixproject.domain.powerloss.PowerLossHudState
import com.devil.phoenixproject.domain.powerloss.PowerLossObservation
import com.devil.phoenixproject.domain.powerloss.PowerLossPolicy
import com.devil.phoenixproject.domain.powerloss.PowerLossPolicyState
import com.devil.phoenixproject.domain.powerloss.PowerLossSetEvidence
import com.devil.phoenixproject.domain.powerloss.PowerLossSetSummaryFacts
import com.devil.phoenixproject.domain.powerloss.PowerStopReason
import com.devil.phoenixproject.domain.powerloss.RawMonitorBatch
import com.devil.phoenixproject.domain.powerloss.SampleQualityMarkers
import com.devil.phoenixproject.domain.powerloss.TargetMode
import com.devil.phoenixproject.util.Constants
import com.devil.phoenixproject.util.WorkoutCommandValidator
import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock

/**
 * Issue #1392 — per-set power-loss policy runner.
 *
 * Owns one set's reducer state and its [ConcentricAttemptSegmenter]. The engine drains the
 * trainer's monitor read journal into [acceptMonitorBatch]; every sealed working attempt becomes
 * one [PowerLossObservation] and goes through [PowerLossPolicy] at seal time.
 *
 * Warm-up attempts neither tally nor trigger. Attempts on the warm-up boundary get a working
 * ordinal but no usable power or ROM, so they can never set the reference or qualify.
 *
 * The engine calls in from the monitor path, the rep path and teardown; a lock serializes them.
 */
internal class PowerLossSetController {

    private val lock = reentrantLock()
    private var state: PowerLossPolicyState = PowerLossPolicyState.INITIAL
    private var workingOrdinal = 0
    private val segmenter = ConcentricAttemptSegmenter()

    /** Active-cable mask frozen from the attempt that established the reference. */
    private var frozenMask: Set<PowerCable>? = null

    /** Near-limit cue latch (once per set). Backed by the reducer state too. */
    private var nearLimitCueEmitted = false

    // ===== Issue #1392 P3: deep-frozen evidence (immutable winner latch) =====

    /** Ordered per-attempt records for P4 evidence / P5 summary+history. */
    private val attemptRecords = mutableListOf<PowerLossAttemptRecord>()
    private var lastConfig: PowerLossConfig? = null
    private var frozenActiveCables: Set<PowerCable> = setOf(PowerCable.A, PowerCable.B)
    /** Immutable winning reason; latched once, never overwritten (SD2). */
    private var winnerReason: PowerStopReason? = null
    private var shortRomObserved = false
    private var powerLossObserved = false
    private var lossAtStop: Float? = null
    private var stoppedAtOrdinal: Int? = null

    fun reset(): Unit = lock.withLock {
        state = PowerLossPolicyState.INITIAL
        workingOrdinal = 0
        segmenter.reset()
        frozenMask = null
        nearLimitCueEmitted = false
        attemptRecords.clear()
        armedConfig = null
        lastConfig = null
        frozenActiveCables = setOf(PowerCable.A, PowerCable.B)
        winnerReason = null
        shortRomObserved = false
        powerLossObserved = false
        lossAtStop = null
        stoppedAtOrdinal = null
    }

    /** Config frozen at Start by [arm]; the monitor path evaluates against it only. */
    private var armedConfig: PowerLossConfig? = null

    /** Arms the controller for a POWER set so the HUD and evidence carry its config from Start. */
    fun arm(config: PowerLossConfig): Unit = lock.withLock {
        armedConfig = config
        lastConfig = config
    }

    /** The app observed the end of the warm-up at [hostNs] on the monitor journal's clock. */
    fun markWarmupComplete(hostNs: Long): Unit = lock.withLock {
        segmenter.markWarmupComplete(hostNs)
    }

    /** Whether [markWarmupComplete] has been recorded for this set. */
    val warmupMarked: Boolean get() = lock.withLock { segmenter.warmupObservedAtNs != null }

    /**
     * Segments one drained monitor slice and runs the policy on every working attempt it seals,
     * in order. Returns the decisions, one per working attempt. Once the policy has decided to
     * stop, later attempts are still recorded but decide nothing.
     */
    fun acceptMonitorBatch(
        plan: ExecutionTargetPlan,
        batch: RawMonitorBatch,
    ): List<PowerLossDecision> = lock.withLock {
        val config = armedConfig ?: return@withLock emptyList()
        segmenter.accept(batch).mapNotNull { attempt -> onAttempt(config, plan, attempt) }
    }

    private fun onAttempt(
        config: PowerLossConfig,
        plan: ExecutionTargetPlan,
        attempt: ConcentricAttempt,
    ): PowerLossDecision? {
        if (attempt.phase == AttemptPhase.WARMUP) return null
        workingOrdinal++
        val uncertain = attempt.phase == AttemptPhase.UNCERTAIN
        val mcp = attempt.mcp.mcpWatts?.takeIf { it > 0f && !uncertain }
        val mask = frozenMask ?: attempt.liftingCables.ifEmpty { attempt.engagedCables }
        val observation = PowerLossObservation(
            workingConcentricOrdinal = workingOrdinal,
            isWarmup = false,
            mcpWatts = mcp,
            romA = if (uncertain) CableRom.UNKNOWN else attempt.romAMm.toCableRom(),
            romB = if (uncertain) CableRom.UNKNOWN else attempt.romBMm.toCableRom(),
            activeCables = mask,
        )
        val referenceBefore = state.reference
        val decision = onObservation(
            config = config,
            plan = plan,
            observation = observation,
            facts = AttemptFacts(
                concentricDurationMs = attempt.concentricDurationMs,
                quality = attempt.quality.copy(
                    insufficientSamples = attempt.mcp.qualityReason == McpQualityReason.INSUFFICIENT_SAMPLES,
                    phaseUncertain = uncertain,
                ),
                unavailableReason = when {
                    uncertain -> McpQualityReason.WARMUP_BOUNDARY_UNCERTAIN
                    mcp == null -> attempt.mcp.qualityReason ?: McpQualityReason.PHASE_UNAVAILABLE
                    else -> null
                },
                measuredRomAMm = attempt.romAMm,
                measuredRomBMm = attempt.romBMm,
            ),
        )
        if (frozenMask == null && referenceBefore == null && state.reference != null) {
            frozenMask = mask
            frozenActiveCables = mask
        }
        return decision
    }

    /** Fixed facts about one attempt that the reducer does not carry. */
    internal data class AttemptFacts(
        val concentricDurationMs: Long? = null,
        val quality: SampleQualityMarkers = SampleQualityMarkers(),
        val unavailableReason: McpQualityReason? = null,
        val measuredRomAMm: Float? = null,
        val measuredRomBMm: Float? = null,
    )

    private var latestUnavailableReason: McpQualityReason? = null

    /**
     * Policy step + evidence capture for one sealed observation (P3 latch). [onAttempt] feeds
     * it from the monitor stream; fixtures drive the immutable winner latch directly. Both
     * qualification facts are persisted together (SD2); the winner is latched once and never
     * overwritten.
     */
    internal fun onObservation(
        config: PowerLossConfig,
        plan: ExecutionTargetPlan,
        observation: PowerLossObservation,
        facts: AttemptFacts? = null,
    ): PowerLossDecision = lock.withLock {
        val step = PowerLossPolicy.observe(state, observation, config, plan)
        state = step.state
        lastConfig = config
        if (!observation.isWarmup) {
            if (attemptRecords.isEmpty()) {
                frozenActiveCables = observation.activeCables
            }
            latestUnavailableReason = facts?.unavailableReason
                ?: if (observation.mcpWatts == null) McpQualityReason.PHASE_UNAVAILABLE else null
            attemptRecords += PowerLossAttemptRecord(
                workingConcentricOrdinal = step.record.workingConcentricOrdinal,
                completed = true,
                mcpWatts = step.record.mcpWatts,
                concentricDurationMs = facts?.concentricDurationMs,
                lossPercentAtDecision = step.record.lossPercentAtDecision,
                referenceWorkingOrdinal = step.record.referenceWorkingOrdinal,
                romAMm = observation.romA.romMm ?: facts?.measuredRomAMm,
                romBMm = observation.romB.romMm ?: facts?.measuredRomBMm,
                romAPercentOfReference = step.record.romAPercentOfReference,
                romBPercentOfReference = step.record.romBPercentOfReference,
                romTrustworthy = observation.romA.isTrusted || observation.romB.isTrusted,
                quality = facts?.quality ?: SampleQualityMarkers(),
                shortRom = step.record.shortRomQualified,
                powerLossQualified = step.record.powerLossQualified,
            )
            if (step.record.shortRomQualified) shortRomObserved = true
            if (step.record.powerLossQualified) powerLossObserved = true
        }
        if (step.decision is PowerLossDecision.Stop && winnerReason == null) {
            winnerReason = step.decision.reason
            lossAtStop = step.decision.lossPercentAtDecision
            stoppedAtOrdinal = step.record.workingConcentricOrdinal
        }
        step.decision
    }

    /** True until the once-per-set near-limit cue has been emitted. */
    fun consumeNearLimitCue(): Boolean = lock.withLock {
        if (nearLimitCueEmitted) return@withLock false
        nearLimitCueEmitted = true
        true
    }

    /**
     * The consumed cue was not delivered (another alert still held the speaker), so the policy
     * offers it again on the next attempt at or past the cue level.
     */
    fun releaseNearLimitCue(): Unit = lock.withLock {
        nearLimitCueEmitted = false
        if (!state.terminated) state = state.copy(nearLimitWarned = false)
    }

    /**
     * The set ended with [completionReason] (null for a reason the power-loss target does not
     * own, such as a manual stop). A stop the policy latched for a different reason lost the
     * one-winner race, so it is dropped and the summary and evidence follow the completion of
     * record. The attempts keep what they measured.
     */
    fun settleWinner(completionReason: PowerStopReason?): Unit = lock.withLock {
        if (winnerReason == null || winnerReason == completionReason) return@withLock
        winnerReason = null
        lossAtStop = null
        stoppedAtOrdinal = null
    }

    /**
     * Deep-frozen evidence for the exit snapshot / P4 companions (P3 latch).
     * Null when POWER was never armed (no config seen) — never fabricated.
     */
    fun buildEvidence(
        sessionId: String,
        setId: String,
        fallbackWinnerReason: PowerStopReason? = null,
        fallbackStoppedAtAttempt: Int? = null,
    ): PowerLossSetEvidence? = lock.withLock {
        val config = lastConfig ?: return@withLock null
        // SD2 latch is authoritative; the committed completion reason (SD4
        // machine-counter path) is the winner of record when no policy winner
        // latched — see buildSummaryFacts.
        val winner = winnerReason ?: fallbackWinnerReason
        if (attemptRecords.isEmpty() && winner == null) return@withLock null
        val reference = state.reference
        PowerLossSetEvidence(
            sessionId = sessionId,
            setId = setId,
            targetMode = config.targetMode,
            thresholdPercent = config.thresholdPercent,
            maxWorkingReps = config.maxWorkingReps,
            requireTwoConsecutive = config.requireTwoConsecutive,
            savedNominalReps = config.savedNominalReps,
            activeCables = frozenActiveCables,
            activeCableProvenance = if (frozenMask != null) {
                "concentric-rise:reference-attempt"
            } else {
                "concentric-rise:first-working-attempt"
            },
            referenceWorkingOrdinal = reference?.workingConcentricOrdinal,
            referenceMcpWatts = reference?.mcpWatts,
            referenceRomAMm = reference?.romA?.romMm,
            referenceRomBMm = reference?.romB?.romMm,
            triggerWorkingOrdinal = stoppedAtOrdinal
                ?: if (fallbackWinnerReason != null) fallbackStoppedAtAttempt else null,
            winnerReason = winner,
            shortRomObserved = shortRomObserved,
            powerLossObserved = powerLossObserved,
            lossPercentAtDecision = lossAtStop,
            attempts = attemptRecords.toList(),
        )
    }

    /**
     * Restart/rebaseline entry (Issue #1392): hydrate persisted power-loss runtime
     * state after a process restart. The armed policy is NEVER resumed — the
     * accumulator, baseline and streak are reset here (rebaseline) and the
     * explanatory UX state comes back for display. This method issues NO machine
     * commands; the restore path never writes to the machine.
     */
    internal fun restoreFromSnapshot(
        snapshot: com.devil.phoenixproject.data.repository.RestoredPowerLossRuntimeSnapshot?,
    ): com.devil.phoenixproject.data.repository.PowerLossRestartRecoveryState {
        reset()
        return com.devil.phoenixproject.data.repository.PowerLossRestartRecovery.rebaselineOnRestart(snapshot)
    }

    /** Summary facts for `WorkoutState.SetSummary.powerLoss` (P5 renders with SD6 clarification). */
    fun buildSummaryFacts(
        completedRepCount: Int,
        fallbackWinnerReason: PowerStopReason? = null,
    ): PowerLossSetSummaryFacts? = lock.withLock {
        val config = lastConfig ?: return@withLock null
        // SD2: the latched policy winner is authoritative and never overwritten.
        // When the one-winner completion latch fired from the machine-counter
        // path (SD4 WORKOUT_COMPLETE → MAX_REPS_BACKSTOP) BEFORE the final rep's
        // metric evaluation could latch the policy winner, the committed
        // completion reason is the winner of record — the summary must not
        // silently degrade to the MANUAL variant and drop its headline.
        val winner = winnerReason ?: fallbackWinnerReason
        val stoppedAt = stoppedAtOrdinal
            ?: if (fallbackWinnerReason != null) completedRepCount else null
        PowerLossSetSummaryFacts(
            winnerReason = winner,
            thresholdPercent = config.thresholdPercent,
            maxWorkingReps = config.maxWorkingReps,
            requireTwoConsecutive = config.requireTwoConsecutive,
            stoppedAtWorkingAttempt = stoppedAt,
            completedRepCount = completedRepCount,
            lossPercentAtStop = lossAtStop,
            bestWorkingOrdinal = state.reference?.workingConcentricOrdinal,
            shortRomObserved = shortRomObserved,
            powerLossObserved = powerLossObserved,
            attempts = attemptRecords.toList(),
            savedNominalReps = config.savedNominalReps,
        )
    }

    /** Live HUD facts (P3 → P5 `WorkoutHud`). [endingSet] is the committed `Ending set…` state. */
    fun hudState(completedRepCount: Int, endingSet: Boolean): PowerLossHudState = lock.withLock {
        val config = lastConfig ?: PowerLossConfig.DEFAULT
        val lastAttempt = attemptRecords.lastOrNull()
        val lastValid = attemptRecords.lastOrNull { it.mcpWatts != null }
        PowerLossHudState(
            powerActive = lastConfig != null,
            thresholdPercent = config.thresholdPercent,
            nearLimitLossPercent = config.nearLimitLossPercent,
            maxWorkingReps = config.maxWorkingReps,
            savedNominalReps = config.savedNominalReps,
            currentAttemptOrdinal = workingOrdinal,
            completedRepCount = completedRepCount,
            referenceEstablished = state.reference != null,
            referenceWorkingOrdinal = state.reference?.workingConcentricOrdinal,
            lastLossPercent = lastAttempt?.lossPercentAtDecision,
            lastValidAttemptOrdinal = lastValid?.workingConcentricOrdinal,
            invalidPowerReason = if (lastAttempt != null && lastAttempt.mcpWatts == null) {
                latestUnavailableReason ?: McpQualityReason.PHASE_UNAVAILABLE
            } else {
                null
            },
            nearLimitCueEmitted = nearLimitCueEmitted,
            cableRomPercentOfReference = buildMap {
                lastAttempt?.romAPercentOfReference?.let { put(PowerCable.A, it) }
                lastAttempt?.romBPercentOfReference?.let { put(PowerCable.B, it) }
            },
            endingSet = endingSet,
            lastMcpWatts = lastValid?.mcpWatts,
            bestMcpWatts = state.reference?.mcpWatts,
            qualifyingCount = if (config.requireTwoConsecutive) state.consecutiveQualifyingCount else null,
            referenceRomUncertain = state.reference
                ?.let { !(it.romA.isUsableReference || it.romB.isUsableReference) } ?: false,
            warmupComplete = segmenter.warmupObservedAtNs != null || attemptRecords.isNotEmpty(),
        )
    }
}

private fun Float?.toCableRom(): CableRom = if (this != null && this >= 0f) CableRom.trusted(this) else CableRom.UNKNOWN

/** Map a [PowerStopReason] onto the persisted [SetEndReason] vocabulary. */
internal fun PowerStopReason.toSetEndReason(): SetEndReason = when (this) {
    PowerStopReason.POWER_LOSS -> SetEndReason.POWER_LOSS
    PowerStopReason.SHORT_ROM -> SetEndReason.SHORT_ROM
    PowerStopReason.MAX_REPS_BACKSTOP -> SetEndReason.MAX_REPS_BACKSTOP
}

/**
 * Reverse map for the summary winner fallback: only end reasons inside the
 * power-policy vocabulary describe a power-policy winner. Manual, safety,
 * stall, timer and REP paths keep their own reason heading (null here).
 */
internal fun SetEndReason.toPowerStopReasonOrNull(): PowerStopReason? = when (this) {
    SetEndReason.POWER_LOSS -> PowerStopReason.POWER_LOSS
    SetEndReason.SHORT_ROM -> PowerStopReason.SHORT_ROM
    SetEndReason.MAX_REPS_BACKSTOP -> PowerStopReason.MAX_REPS_BACKSTOP
    else -> null
}

/**
 * Runtime settings for the active set's power-loss target (P3 seam). Defaults are
 * inert (REP_TARGET) — POWER arms only through explicit per-exercise config
 * behind the capability gate.
 */
internal data class PowerLossRuntimeSettings(
    val targetMode: com.devil.phoenixproject.domain.powerloss.TargetMode =
        com.devil.phoenixproject.domain.powerloss.TargetMode.REP_TARGET,
    val thresholdPercent: Int = 20,
    val maxWorkingReps: Int = 20,
    val requireTwoConsecutive: Boolean = false,
    val savedNominalReps: Int? = null,
    val protocolFamily: com.devil.phoenixproject.domain.powerloss.PowerLossProtocolFamily =
        com.devil.phoenixproject.domain.powerloss.PowerLossProtocolFamily.UNSUPPORTED,
    /** The trainer reports signed per-cable velocity (see [PowerLossControlSource]). */
    val signalAvailable: Boolean = false,
) {
    val powerActive: Boolean
        get() = targetMode == com.devil.phoenixproject.domain.powerloss.TargetMode.POWER &&
            com.devil.phoenixproject.domain.powerloss.PowerLossCapability.isEligible(
                protocolFamily = protocolFamily,
                signalAvailable = signalAvailable,
            )

    fun toConfig(): com.devil.phoenixproject.domain.powerloss.PowerLossConfig =
        com.devil.phoenixproject.domain.powerloss.PowerLossConfig(
            targetMode = targetMode,
            thresholdPercent = thresholdPercent,
            maxWorkingReps = maxWorkingReps,
            requireTwoConsecutive = requireTwoConsecutive,
            savedNominalReps = savedNominalReps,
        )
}

/**
 * Issue #1392: why a set saved with a power-loss target runs to its rep target, or null when it
 * runs POWER or was never configured for it. Variable warm-up sets are routine warm-ups, not the
 * configured working set, so they carry no reason.
 */
internal fun powerLossFallbackReasonFor(
    runtime: PowerLossRuntimeSettings,
    signalAvailable: Boolean,
    plan: ExecutionTargetPlan?,
    isBodyweight: Boolean,
    isTimedCable: Boolean,
    isVariableWarmupSet: Boolean,
): PowerLossFallbackReason? {
    if (runtime.targetMode != TargetMode.POWER || plan?.targetMode == TargetMode.POWER) return null
    return when {
        isVariableWarmupSet -> null
        !runtime.protocolFamily.supportsPowerLoss || isBodyweight || isTimedCable ->
            PowerLossFallbackReason.MODE_NOT_SUPPORTED
        !signalAvailable -> PowerLossFallbackReason.SIGNAL_UNAVAILABLE
        else -> PowerLossFallbackReason.PLAN_REJECTED
    }
}

/** Derive the protocol family for runtime gating from the mode + Just Lift style. */
internal fun protocolFamilyOf(mode: ProgramMode, isJustLift: Boolean) =
    com.devil.phoenixproject.domain.powerloss.PowerLossProtocolFamily.of(mode, isJustLift)

/** Issue #1392 (SD4): PROGRAM frame finite total-rep byte bound (working + warmup reps). */
internal const val PROGRAM_TOTAL_REP_BYTE_MAX: Int = WorkoutCommandValidator.MAX_FINITE_REP_BYTE

/**
 * Issue #1392: the largest max-reps cap every start path can carry. The PROGRAM frame's rep
 * byte holds the cap plus the warm-up reps forced onto every cable set, so editors bound the cap
 * with this and a saved cap never falls back to the rep target at set start.
 */
internal const val MAX_POWER_LOSS_CAP: Int = PROGRAM_TOTAL_REP_BYTE_MAX - Constants.DEFAULT_WARMUP_REPS

/**
 * Issue #1392 (P3 remainder) — derive the ONE frozen
 * [com.devil.phoenixproject.domain.powerloss.ExecutionTargetPlan] before
 * lease/packet/counter creation (SD4). Called exactly once per set start; every
 * consumer (packet byte, counter config, freshness gate, validation, HUD, power
 * policy) then reads the identical effective target from the lease.
 *
 * - PROGRAM bounds: `254 − warmupReps actually applied` at the packet/counter
 *   path (the firmware warmup buffer forced onto every cable command).
 * - Echo bounds: the accepted target-plan validator's finite rep-byte bound —
 *   never a guessed value.
 * - An impossible plan returns null: POWER does NOT arm and the set fails safe
 *   to inert REP behavior.
 * - Genuine Just Lift / AMRAP hardware-unlimited identity is preserved
 *   (0xFF sentinel semantics unchanged); the cap is enforced in-app there.
 * - Retained-but-inert paths (bodyweight, timed cable, variable warm-up sets)
 *   never arm POWER.
 */
internal fun deriveFrozenExecutionTargetPlan(
    runtime: PowerLossRuntimeSettings,
    isEchoMode: Boolean,
    isJustLift: Boolean,
    isAmrap: Boolean,
    isBodyweight: Boolean,
    isTimedCable: Boolean,
    isVariableWarmupSet: Boolean,
    warmupRepsApplied: Int,
    nowMs: Long,
): com.devil.phoenixproject.domain.powerloss.ExecutionTargetPlan? {
    val powerArms = runtime.powerActive && !isBodyweight && !isTimedCable && !isVariableWarmupSet
    val config = runtime.toConfig().let { current ->
        if (powerArms) current else current.copy(targetMode = TargetMode.REP_TARGET)
    }
    val maxRepresentableWorkingReps = if (isEchoMode) {
        // The Echo working-target byte is standalone; its finite bound is the
        // accepted validator's finite rep byte — never hardcoded here.
        WorkoutCommandValidator.MAX_FINITE_REP_BYTE
    } else {
        PROGRAM_TOTAL_REP_BYTE_MAX - warmupRepsApplied
    }
    return com.devil.phoenixproject.domain.powerloss.ExecutionTargetPlan.derive(
        config = config,
        bounds = com.devil.phoenixproject.domain.powerloss.ProtocolRepBounds(
            maxRepresentableWorkingReps = maxRepresentableWorkingReps,
            protocolIdentityFinite = !(isJustLift || isAmrap),
        ),
        warmupSetCount = warmupRepsApplied,
        now = nowMs,
    )
}
