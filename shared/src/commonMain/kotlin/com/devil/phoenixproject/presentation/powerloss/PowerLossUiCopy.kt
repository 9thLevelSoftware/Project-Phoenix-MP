package com.devil.phoenixproject.presentation.powerloss

import com.devil.phoenixproject.domain.powerloss.McpQualityReason
import com.devil.phoenixproject.domain.powerloss.PowerCable
import com.devil.phoenixproject.domain.powerloss.PowerLossConfig
import com.devil.phoenixproject.domain.powerloss.PowerLossFallbackReason

/**
 * Issue #1392 — canonical power-loss UI copy (P5), as localizable [PowerLossText].
 *
 * The wording lives in `composeResources` (`power_loss_*`, six locales); this object only picks
 * the key and its arguments. Copy contains no physiological, RPE or efficacy claims and no claim
 * that a cue was audibly played (spec §1).
 */
object PowerLossUiCopy {

    // ── Config section (ui-spec §3) ────────────────────────────────────────────
    val SECTION_HEADING = PowerLossCopy.SECTION_HEADING.text()
    val REP_TARGET_LABEL = PowerLossCopy.REP_TARGET_LABEL.text()
    val POWER_TARGET_LABEL = PowerLossCopy.POWER_TARGET_LABEL.text()
    val REP_HELPER = PowerLossCopy.REP_HELPER.text()
    val POWER_LEAD = PowerLossCopy.POWER_LEAD.text()
    val POWER_HELP = PowerLossCopy.POWER_HELP.text()
    val THRESHOLD_LABEL = PowerLossCopy.THRESHOLD_LABEL.text()
    val CUSTOM_THRESHOLD_LABEL = PowerLossCopy.CUSTOM_THRESHOLD_LABEL.text()
    val CUSTOM_THRESHOLD_HELPER = PowerLossCopy.CUSTOM_THRESHOLD_HELPER.text(
        PowerLossConfig.MIN_THRESHOLD_PERCENT,
        PowerLossConfig.MAX_THRESHOLD_PERCENT,
    )
    val CUSTOM_THRESHOLD_ERROR = PowerLossCopy.CUSTOM_THRESHOLD_ERROR.text(
        PowerLossConfig.MIN_THRESHOLD_PERCENT,
        PowerLossConfig.MAX_THRESHOLD_PERCENT,
    )
    val HIGH_THRESHOLD_TITLE = PowerLossCopy.HIGH_THRESHOLD_TITLE.text()

    /** The caution starts above this threshold (36–40 show it; 35 does not). */
    const val HIGH_THRESHOLD_CAUTION_ABOVE: Int = 35
    val HIGH_THRESHOLD_BODY = PowerLossCopy.HIGH_THRESHOLD_BODY.text(HIGH_THRESHOLD_CAUTION_ABOVE)
    val MAX_WORKING_REPS_LABEL = PowerLossCopy.MAX_WORKING_REPS_LABEL.text()
    val MAX_WORKING_REPS_HELPER = PowerLossCopy.MAX_WORKING_REPS_HELPER.text()

    /** Dynamic bound helper: `Enter 2–{maxAllowed} working reps.` (en dash). */
    fun maxWorkingRepsError(maxAllowed: Int): PowerLossText =
        PowerLossCopy.MAX_WORKING_REPS_ERROR.text(PowerLossConfig.MIN_MAX_WORKING_REPS, maxAllowed)

    val TWO_CONSECUTIVE_LABEL = PowerLossCopy.TWO_CONSECUTIVE_LABEL.text()
    val TWO_CONSECUTIVE_OFF_HELPER = PowerLossCopy.TWO_CONSECUTIVE_OFF_HELPER.text()

    /**
     * SD1-corrected helper: an unavailable attempt resets the streak only when the
     * observation has NEITHER trustworthy qualifying reason — not any null-MCP
     * observation (a trusted short-ROM observation may still qualify with missing power).
     */
    val TWO_CONSECUTIVE_ON_HELPER = PowerLossCopy.TWO_CONSECUTIVE_ON_HELPER.text()

    /** Short-ROM bound shown to the user (percent of the reference ROM). */
    const val SHORT_ROM_PERCENT: Int = 85
    val SHORT_ROM_SAFEGUARD = PowerLossCopy.SHORT_ROM_SAFEGUARD.text(SHORT_ROM_PERCENT)
    val SHORT_ROM_SAFEGUARD_HELP = PowerLossCopy.SHORT_ROM_SAFEGUARD_HELP.text()
    val ECHO_NOTE = PowerLossCopy.ECHO_NOTE.text()
    val NEAR_LIMIT_CUE_HELP = PowerLossCopy.NEAR_LIMIT_CUE_HELP.text()
    val LOCAL_DATA_DISCLOSURE = PowerLossCopy.LOCAL_DATA_DISCLOSURE.text()
    val POWER_ACTIVE_BADGE = PowerLossCopy.POWER_ACTIVE_BADGE.text()
    val MISSING = PowerLossCopy.MISSING.text()

    /** `Near-limit cue at {max(0, T−5)}% loss`; at 5% the baseline is not promised a beep. */
    fun nearLimitCueReadback(thresholdPercent: Int): PowerLossText {
        val cue = maxOf(0, thresholdPercent - 5)
        return if (cue == 0) {
            PowerLossCopy.NEAR_LIMIT_CUE_FIRST_POSITIVE.text()
        } else {
            PowerLossCopy.NEAR_LIMIT_CUE.text(cue)
        }
    }

    /** `Saved reps: 12` header fact (SD6). */
    fun savedRepsHeader(savedNominalReps: Int?): PowerLossText =
        PowerLossCopy.SAVED_REPS_HEADER.text(savedNominalReps ?: MISSING)

    /** `Saved rep target: 12 (not used for this set)` POWER readback. */
    fun savedRepReadback(savedNominalReps: Int?): PowerLossText =
        PowerLossCopy.SAVED_REP_READBACK.text(savedNominalReps ?: MISSING)

    // ── Draft/apply semantics (ui-spec §3) ─────────────────────────────────────
    val MODE_CONFIRMATION_TITLE = PowerLossCopy.MODE_CONFIRMATION_TITLE.text()
    val MODE_CONFIRMATION_BODY = PowerLossCopy.MODE_CONFIRMATION_BODY.text()
    val MODE_CONFIRMATION_CANCEL = PowerLossCopy.MODE_CONFIRMATION_CANCEL.text()
    val MODE_CONFIRMATION_CONFIRM = PowerLossCopy.MODE_CONFIRMATION_CONFIRM.text()
    val INCOMPATIBLE_SAVED_BANNER = PowerLossCopy.INCOMPATIBLE_SAVED_BANNER.text()
    val CAPABILITY_UNAVAILABLE = PowerLossCopy.CAPABILITY_UNAVAILABLE.text()
    val CAPABILITY_UNAVAILABLE_SECONDARY = PowerLossCopy.CAPABILITY_UNAVAILABLE_SECONDARY.text()
    val TARGET_LOCKED = PowerLossCopy.TARGET_LOCKED.text()
    val TARGET_LOCKED_SHORT = PowerLossCopy.TARGET_LOCKED_SHORT.text()

    // ── Active HUD (ui-spec §4) ────────────────────────────────────────────────
    val HUD_POWER_PANEL_LABEL = PowerLossCopy.HUD_POWER_PANEL_LABEL.text()
    val HUD_BELOW_TARGET = PowerLossCopy.HUD_BELOW_TARGET.text()
    val HUD_NEAR_LIMIT = PowerLossCopy.HUD_NEAR_LIMIT.text()
    val HUD_WARMUP = PowerLossCopy.HUD_WARMUP.text()
    val HUD_WARMUP_NOTE = PowerLossCopy.HUD_WARMUP_NOTE.text()
    val HUD_NO_BASELINE = PowerLossCopy.HUD_NO_BASELINE.text()
    val HUD_FIRST_ATTEMPT_NOTE = PowerLossCopy.HUD_FIRST_ATTEMPT_NOTE.text()
    val HUD_CAP_AND_STOP_ACTIVE = PowerLossCopy.HUD_CAP_AND_STOP_ACTIVE.text()
    val HUD_ROM_REFERENCE_LIMITED = PowerLossCopy.HUD_ROM_REFERENCE_LIMITED.text()
    val HUD_ROM_REFERENCE_LIMITED_NOTE = PowerLossCopy.HUD_ROM_REFERENCE_LIMITED_NOTE.text()
    val HUD_ENDING_SET = PowerLossCopy.HUD_ENDING_SET.text()
    val HUD_REFERENCE_RESET = PowerLossCopy.HUD_REFERENCE_RESET.text()
    val HUD_INTERRUPTED = PowerLossCopy.HUD_INTERRUPTED.text()
    val HUD_FALLBACK_TITLE = PowerLossCopy.HUD_FALLBACK_TITLE.text()

    /** `Power-loss target • 20%` readback (never `9 / 12`). */
    fun hudTargetReadback(thresholdPercent: Int): PowerLossText =
        PowerLossCopy.HUD_TARGET_READBACK.text(thresholdPercent)

    /** `Max 20 working reps` readback; null when no finite cap applies. */
    fun hudCapReadback(maxWorkingReps: Int?): PowerLossText? =
        maxWorkingReps?.let { PowerLossCopy.HUD_CAP_READBACK.text(it) }

    /** `Target 20% • cue from 15%` (cue line is the near-limit threshold). */
    fun hudThresholdLine(thresholdPercent: Int, nearLimitLossPercent: Int): PowerLossText =
        PowerLossCopy.HUD_THRESHOLD_LINE.text(thresholdPercent, nearLimitLossPercent)

    /** `8 completed reps • attempt 9 not confirmed complete` (SD6 — completed from actualReps). */
    fun hudPendingLine(completedRepCount: Int, attemptOrdinal: Int): PowerLossText =
        PowerLossCopy.HUD_PENDING_LINE.text(completedRepCount, attemptOrdinal)

    /** `Working attempt 9 • lifting phase complete`. */
    fun hudCompletedAttemptLine(attemptOrdinal: Int): PowerLossText =
        PowerLossCopy.HUD_COMPLETED_ATTEMPT_LINE.text(attemptOrdinal)

    /** `Cable A: 82% of reference`. */
    fun cableRomFragment(cable: PowerCable, percentOfReference: Int): PowerLossText =
        PowerLossCopy.CABLE_ROM.text(cable.name, percentOfReference)

    /** `Power unavailable: sample gap.` */
    fun hudInvalidPower(reason: McpQualityReason): PowerLossText =
        PowerLossCopy.HUD_INVALID_POWER.text(qualityReason(reason))

    /** `Last valid: attempt 7`. */
    fun hudLastValid(attemptOrdinal: Int): PowerLossText = PowerLossCopy.HUD_LAST_VALID.text(attemptOrdinal)

    /** `Qualifying attempts: 1 of 2`. */
    fun hudQualifying(count: Int): PowerLossText = PowerLossCopy.HUD_QUALIFYING_COUNT.text(count, 2)

    /** `Latest lifting power: 237 W` or `Latest lifting power: —`. */
    fun hudLatestPower(latestWatts: Float?): PowerLossText =
        PowerLossCopy.HUD_LATEST_POWER.text(latestWatts?.let { watts(it) } ?: MISSING)

    /** `Best: rep 2 • 300 W` or `Best: —`. */
    fun hudBest(referenceOrdinal: Int?, bestWatts: Float?): PowerLossText {
        val value = if (referenceOrdinal != null && bestWatts != null) {
            joined(PowerLossCopy.REP_NUMBER.text(referenceOrdinal), watts(bestWatts))
        } else {
            MISSING
        }
        return PowerLossCopy.HUD_BEST.text(value)
    }

    /** `Short range of motion • Cable A: 82% of reference`. */
    fun hudShortRom(fragments: List<PowerLossText>): PowerLossText =
        PowerLossCopy.HUD_SHORT_ROM.text(PowerLossText.Joined(fragments))

    /** Why a set saved with a power-loss target runs to its rep target instead. */
    fun fallbackReason(reason: PowerLossFallbackReason): PowerLossText = when (reason) {
        PowerLossFallbackReason.SIGNAL_UNAVAILABLE -> PowerLossCopy.HUD_FALLBACK_SIGNAL_UNAVAILABLE.text()
        PowerLossFallbackReason.MODE_NOT_SUPPORTED -> PowerLossCopy.HUD_FALLBACK_MODE_NOT_SUPPORTED.text()
        PowerLossFallbackReason.PLAN_REJECTED -> PowerLossCopy.HUD_FALLBACK_PLAN_REJECTED.text()
    }

    /** Lower-case quality reason fragment (`sample gap`). */
    fun qualityReason(reason: McpQualityReason): PowerLossText = when (reason) {
        McpQualityReason.SAMPLE_GAP -> PowerLossCopy.REASON_SAMPLE_GAP
        McpQualityReason.STALE_DATA -> PowerLossCopy.REASON_STALE_DATA
        McpQualityReason.REJECTED_SAMPLE -> PowerLossCopy.REASON_REJECTED_SAMPLE
        McpQualityReason.BUFFER_OVERFLOW -> PowerLossCopy.REASON_BUFFER_OVERFLOW
        McpQualityReason.INSUFFICIENT_SAMPLES -> PowerLossCopy.REASON_INSUFFICIENT_SAMPLES
        McpQualityReason.PHASE_UNAVAILABLE -> PowerLossCopy.REASON_PHASE_UNAVAILABLE
        McpQualityReason.WARMUP_BOUNDARY_UNCERTAIN -> PowerLossCopy.REASON_WARMUP_BOUNDARY_UNCERTAIN
    }.text()

    // ── Units ─────────────────────────────────────────────────────────────────
    fun watts(value: Float): PowerLossText = PowerLossCopy.WATTS.text(value.toInt())
    fun percent(value: Int): PowerLossText = PowerLossCopy.PERCENT.text(value)
    fun millimeters(value: Float): PowerLossText = PowerLossCopy.MILLIMETERS.text(value.toInt())

    /** `1.2 s` (the resource carries the locale's decimal separator). */
    fun seconds(ms: Long): PowerLossText =
        PowerLossCopy.SECONDS_TENTHS.text((ms / 1000).toInt(), ((ms % 1000) / 100).toInt())

    /** `Label: value` (French spacing lives in the resource). */
    fun detail(label: PowerLossText, value: PowerLossText): PowerLossText = PowerLossCopy.DETAIL_PAIR.text(label, value)

    // ── Summary (ui-spec §6) ───────────────────────────────────────────────────
    /** SD6: the headline renders ONLY with this adjacent clarification. */
    fun summaryClarification(completedRepCount: Int, stoppedAtAttempt: Int?): PowerLossText =
        PowerLossCopy.SUMMARY_CLARIFICATION.text(completedRepCount, stoppedAtAttempt ?: MISSING)

    fun summaryConfigLine(thresholdPercent: Int, maxWorkingReps: Int?, requireTwoConsecutive: Boolean): PowerLossText =
        PowerLossCopy.SUMMARY_CONFIG_LINE.text(
            thresholdPercent,
            hudCapReadback(maxWorkingReps) ?: PowerLossCopy.SUMMARY_CAP_UNSET.text(),
            if (requireTwoConsecutive) PowerLossCopy.CONSECUTIVE_ON.text() else PowerLossCopy.CONSECUTIVE_OFF.text(),
        )

    val SUMMARY_HELP = PowerLossCopy.SUMMARY_HELP.text()
    val SUMMARY_UNAVAILABLE = PowerLossCopy.SUMMARY_UNAVAILABLE.text()
    val SUMMARY_MANUAL = PowerLossCopy.SUMMARY_MANUAL.text()
    val SUMMARY_DISCLOSURE = PowerLossCopy.SUMMARY_DISCLOSURE.text()

    /** `Stopped at rep 9 — 21% power loss (best: rep 2)` (display-rounded loss). */
    fun summaryPowerLossHeadline(stoppedAtAttempt: Int, lossPercentDisplay: Int, bestWorkingOrdinal: Int?): PowerLossText =
        if (bestWorkingOrdinal != null) {
            PowerLossCopy.SUMMARY_POWER_LOSS_HEADLINE.text(stoppedAtAttempt, lossPercentDisplay, bestWorkingOrdinal)
        } else {
            PowerLossCopy.SUMMARY_POWER_LOSS_HEADLINE_NO_BEST.text(stoppedAtAttempt, lossPercentDisplay)
        }

    /** `Stopped at attempt 9 — short range of motion`. */
    fun summaryShortRomHeadline(stoppedAtAttempt: Int): PowerLossText =
        PowerLossCopy.SUMMARY_SHORT_ROM_HEADLINE.text(stoppedAtAttempt)

    /** `Stopped at 20 working reps — max-reps limit`. */
    fun summaryMaxRepsHeadline(maxWorkingReps: Int): PowerLossText =
        PowerLossCopy.SUMMARY_MAX_REPS_HEADLINE.text(maxWorkingReps)

    /** `Loss at stop: 18% (measured, not the stop cause).` */
    fun summaryLossAtStop(lossPercentDisplay: Int): PowerLossText =
        PowerLossCopy.SUMMARY_LOSS_AT_STOP.text(lossPercentDisplay)

    // ── History / per-rep details (ui-spec §6) ─────────────────────────────────
    val DETAILS_EXPAND_LABEL = PowerLossCopy.DETAILS_EXPAND_LABEL.text()
    val DETAILS_SHOW = PowerLossCopy.DETAILS_SHOW.text()
    val DETAILS_HIDE = PowerLossCopy.DETAILS_HIDE.text()
    val DETAILS_CAPTION = PowerLossCopy.DETAILS_CAPTION.text()
    val COL_LOSS = PowerLossCopy.COL_LOSS.text()
    val COL_REFERENCE = PowerLossCopy.COL_REFERENCE.text()
    val COL_CONCENTRIC = PowerLossCopy.COL_CONCENTRIC.text()
    val COL_ECCENTRIC = PowerLossCopy.COL_ECCENTRIC.text()
    val COL_STATUS = PowerLossCopy.COL_STATUS.text()
    val COL_QUALITY = PowerLossCopy.COL_QUALITY.text()
    val COL_SHORT_ROM = PowerLossCopy.COL_SHORT_ROM.text()
    val COL_POWER_LOSS = PowerLossCopy.COL_POWER_LOSS.text()
    val QUALIFIED_SHORT_ROM = PowerLossCopy.QUALIFIED_SHORT_ROM.text()
    val QUALIFIED_AT_DECISION = PowerLossCopy.QUALIFIED_AT_DECISION.text()
    val BADGE_BEST = PowerLossCopy.BADGE_BEST.text()
    val BADGE_TRIGGER = PowerLossCopy.BADGE_TRIGGER.text()
    val BADGE_NEAR_LIMIT = PowerLossCopy.BADGE_NEAR_LIMIT.text()
    val BADGE_INVALID = PowerLossCopy.BADGE_INVALID.text()
    val STATUS_COMPLETED = PowerLossCopy.STATUS_COMPLETED.text()
    val STATUS_PENDING = PowerLossCopy.STATUS_PENDING.text()
    val CABLE_INACTIVE = PowerLossCopy.CABLE_INACTIVE.text()
    val ROM_UNTRUSTED = PowerLossCopy.ROM_UNTRUSTED.text()

    fun attemptLabel(ordinal: Int): PowerLossText = PowerLossCopy.ATTEMPT_LABEL.text(ordinal)
    fun romColumn(cable: PowerCable): PowerLossText = PowerLossCopy.COL_ROM_CABLE.text(cable.name)
    fun romPercentOfReference(percent: Int): PowerLossText = PowerLossCopy.ROM_PERCENT_OF_REFERENCE.text(percent)
    fun triggerOnlyRow(ordinal: Int): PowerLossText = PowerLossCopy.TRIGGER_ONLY_ROW.text(ordinal)

    // ── Export (ui-spec §6) ────────────────────────────────────────────────────
    val EXPORT_ENTRY = PowerLossCopy.EXPORT_ENTRY.text()
    val LEGACY_EXPORT_TITLE = PowerLossCopy.LEGACY_EXPORT_TITLE.text()
    val LEGACY_EXPORT_DISCLOSURE = PowerLossCopy.LEGACY_EXPORT_DISCLOSURE.text()
    val LEGACY_EXPORT_CONTINUE = PowerLossCopy.LEGACY_EXPORT_CONTINUE.text()
}
