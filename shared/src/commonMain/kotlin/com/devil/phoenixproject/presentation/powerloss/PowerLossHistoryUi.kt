package com.devil.phoenixproject.presentation.powerloss

import com.devil.phoenixproject.domain.powerloss.McpQualityReason
import com.devil.phoenixproject.domain.powerloss.PowerCable
import com.devil.phoenixproject.domain.powerloss.PowerLossAttemptRecord
import com.devil.phoenixproject.domain.powerloss.PowerLossSetEvidence
import com.devil.phoenixproject.domain.powerloss.SampleQualityMarkers

/**
 * Issue #1392 — pure history / per-rep projection (P5, ui-spec §6).
 *
 * Compact core rows + expandable details (NOT the crowded wide table), text
 * best/trigger badges, screen-reader-friendly strings. Attempt-only rows (a
 * working attempt with no completed legacy rep) remain visible. Missing data
 * shows `—` with a reason — NEVER a fabricated zero.
 */
data class PowerLossAttemptRowUi(
    val ordinal: Int,
    val attemptLabel: PowerLossText,
    val mcpText: PowerLossText,
    val mcpMissingReason: PowerLossText?,
    val lossAtDecisionText: PowerLossText,
    val referenceAtDecisionText: PowerLossText,
    val romAText: PowerLossText,
    val romBText: PowerLossText,
    val concentricText: PowerLossText,
    /** Lowering power, or null when it was not measured (it is never shown as 0 W). */
    val eccentricText: PowerLossText?,
    val statusText: PowerLossText,
    val badges: List<PowerLossText>,
    /** Expandable detail lines (`label` to `value`). */
    val details: List<Pair<PowerLossText, PowerLossText>>,
) {
    /** Compact single-line core row (small screens; no horizontal scrolling). */
    val coreLine: PowerLossText
        get() = PowerLossText.Joined(listOf(attemptLabel, mcpText, lossAtDecisionText, statusText) + badges)

    /** Detail lines as `Label: value`. */
    val detailLines: List<PowerLossText>
        get() = details.map { (label, value) -> PowerLossUiCopy.detail(label, value) }
}

/** One set's per-attempt table (summary `Power details` and history expand). */
data class PowerLossRepTableUi(
    val caption: PowerLossText = PowerLossUiCopy.DETAILS_CAPTION,
    val rows: List<PowerLossAttemptRowUi>,
    val coreRows: List<PowerLossText>,
)

/**
 * Build the per-attempt rows from frozen evidence facts.
 *
 * Each historical loss is relative to its reference **at that decision**, never
 * recomputed against the final best; the first row's zero loss is relative to its
 * own decision-time reference (SD6).
 */
fun powerLossRepTable(
    attempts: List<PowerLossAttemptRecord>,
    triggerOrdinal: Int?,
    bestWorkingOrdinal: Int?,
    thresholdPercent: Int,
    nearLimitLossPercent: Int,
    activeCables: Set<PowerCable>,
): PowerLossRepTableUi {
    val rows = attempts.map { record ->
        attemptRow(
            record = record,
            triggerOrdinal = triggerOrdinal,
            bestWorkingOrdinal = bestWorkingOrdinal,
            nearLimitLossPercent = nearLimitLossPercent,
            activeCables = activeCables,
        )
    }
    return PowerLossRepTableUi(rows = rows, coreRows = rows.map { it.coreLine })
}

private fun attemptRow(
    record: PowerLossAttemptRecord,
    triggerOrdinal: Int?,
    bestWorkingOrdinal: Int?,
    nearLimitLossPercent: Int,
    activeCables: Set<PowerCable>,
): PowerLossAttemptRowUi {
    val loss = record.lossPercentAtDecision
    val mcpMissing = record.mcpWatts == null
    val qualityReason = record.quality.reasonText()
    val missing = PowerLossUiCopy.MISSING

    val badges = buildList {
        if (record.workingConcentricOrdinal == bestWorkingOrdinal) add(PowerLossUiCopy.BADGE_BEST)
        if (record.workingConcentricOrdinal == triggerOrdinal) add(PowerLossUiCopy.BADGE_TRIGGER)
        if (loss != null && loss > 0f && loss >= nearLimitLossPercent) add(PowerLossUiCopy.BADGE_NEAR_LIMIT)
        if (mcpMissing) add(PowerLossUiCopy.BADGE_INVALID)
    }

    val romAText = romCableText(record.romAMm, record.romAPercentOfReference, record.romTrustworthy, PowerCable.A in activeCables)
    val romBText = romCableText(record.romBMm, record.romBPercentOfReference, record.romTrustworthy, PowerCable.B in activeCables)
    val concentricText = record.concentricDurationMs?.let { PowerLossUiCopy.seconds(it) } ?: missing
    // Lowering power is shown only when it was measured; a measured zero stays 0 W.
    val eccentricText = record.eccentricPowerWatts?.let { PowerLossUiCopy.watts(it) }
    val referenceText = record.referenceWorkingOrdinal?.let { PowerLossCopy.REP_NUMBER.text(it) } ?: missing

    val details = buildList {
        add(PowerLossUiCopy.COL_REFERENCE to referenceText)
        add(PowerLossUiCopy.romColumn(PowerCable.A) to romAText)
        add(PowerLossUiCopy.romColumn(PowerCable.B) to romBText)
        add(PowerLossUiCopy.COL_CONCENTRIC to concentricText)
        if (eccentricText != null) add(PowerLossUiCopy.COL_ECCENTRIC to eccentricText)
        add(PowerLossUiCopy.COL_STATUS to statusText(record))
        if (qualityReason != null) add(PowerLossUiCopy.COL_QUALITY to qualityReason)
        if (record.shortRom) add(PowerLossUiCopy.COL_SHORT_ROM to PowerLossUiCopy.QUALIFIED_SHORT_ROM)
        if (record.powerLossQualified) add(PowerLossUiCopy.COL_POWER_LOSS to PowerLossUiCopy.QUALIFIED_AT_DECISION)
    }

    return PowerLossAttemptRowUi(
        ordinal = record.workingConcentricOrdinal,
        attemptLabel = PowerLossUiCopy.attemptLabel(record.workingConcentricOrdinal),
        mcpText = record.mcpWatts?.let { PowerLossUiCopy.watts(it) } ?: missing,
        mcpMissingReason = if (mcpMissing) qualityReason else null,
        lossAtDecisionText = loss?.let { PowerLossUiCopy.percent(displayPercent(it)) } ?: missing,
        referenceAtDecisionText = referenceText,
        romAText = romAText,
        romBText = romBText,
        concentricText = concentricText,
        eccentricText = eccentricText,
        statusText = statusText(record),
        badges = badges,
        details = details,
    )
}

private fun statusText(record: PowerLossAttemptRecord): PowerLossText =
    if (record.completed) PowerLossUiCopy.STATUS_COMPLETED else PowerLossUiCopy.STATUS_PENDING

private fun romCableText(
    romMm: Float?,
    percentOfReference: Float?,
    trustworthy: Boolean,
    active: Boolean,
): PowerLossText = when {
    !active -> PowerLossUiCopy.CABLE_INACTIVE
    romMm == null -> PowerLossUiCopy.MISSING
    !trustworthy || percentOfReference == null ->
        joined(PowerLossUiCopy.millimeters(romMm), PowerLossUiCopy.ROM_UNTRUSTED)
    else -> joined(PowerLossUiCopy.millimeters(romMm), PowerLossUiCopy.romPercentOfReference(percentOfReference.toInt()))
}

/** Enumerable quality reason text for a missing metric (ui-spec quality vocabulary). */
internal fun SampleQualityMarkers.reasonText(): PowerLossText? {
    val reasons = buildList {
        if (gapBefore) add(PowerLossUiCopy.qualityReason(McpQualityReason.SAMPLE_GAP))
        if (stale) add(PowerLossUiCopy.qualityReason(McpQualityReason.STALE_DATA))
        if (rejected) add(PowerLossUiCopy.qualityReason(McpQualityReason.REJECTED_SAMPLE))
        if (clamped) add(PowerLossCopy.REASON_CLAMPED_SAMPLE.text())
        if (insufficientSamples) add(PowerLossUiCopy.qualityReason(McpQualityReason.INSUFFICIENT_SAMPLES))
        if (phaseUncertain) add(PowerLossUiCopy.qualityReason(McpQualityReason.WARMUP_BOUNDARY_UNCERTAIN))
        if (phaseUnavailable) add(PowerLossUiCopy.qualityReason(McpQualityReason.PHASE_UNAVAILABLE))
    }
    return if (reasons.isEmpty()) null else PowerLossText.Joined(reasons, PowerLossText.LIST)
}

/**
 * History projection for one or more sessions (grouped or single-session view).
 * Attempt-only rows — including a trigger-only row with no completed rep — stay
 * visible even without a legacy `RepMetric` row.
 */
data class PowerLossHistorySetUi(
    val sessionId: String,
    val setId: String,
    val headerLine: PowerLossText,
    val coreRows: List<PowerLossText>,
    val table: PowerLossRepTableUi,
    val triggerOnlyRows: List<PowerLossText>,
    val disclosure: PowerLossText = PowerLossUiCopy.SUMMARY_DISCLOSURE,
)

fun powerLossHistorySet(evidence: PowerLossSetEvidence): PowerLossHistorySetUi {
    val table = powerLossRepTable(
        attempts = evidence.attempts,
        triggerOrdinal = evidence.triggerWorkingOrdinal,
        bestWorkingOrdinal = evidence.attempts
            .filter { it.mcpWatts != null && !it.shortRom }
            .maxByOrNull { it.mcpWatts ?: 0f }
            ?.workingConcentricOrdinal,
        thresholdPercent = evidence.thresholdPercent,
        nearLimitLossPercent = maxOf(0, evidence.thresholdPercent - 5),
        activeCables = evidence.activeCables,
    )
    val triggerOnly = evidence.attempts
        .filter { !it.completed }
        .map { PowerLossUiCopy.triggerOnlyRow(it.workingConcentricOrdinal) }
    return PowerLossHistorySetUi(
        sessionId = evidence.sessionId,
        setId = evidence.setId,
        headerLine = PowerLossUiCopy.summaryConfigLine(
            thresholdPercent = evidence.thresholdPercent,
            maxWorkingReps = evidence.maxWorkingReps,
            requireTwoConsecutive = evidence.requireTwoConsecutive,
        ),
        coreRows = table.coreRows,
        table = table,
        triggerOnlyRows = triggerOnly,
    )
}
