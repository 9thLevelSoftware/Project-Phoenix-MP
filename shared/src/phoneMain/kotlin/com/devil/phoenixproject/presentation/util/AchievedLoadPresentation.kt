package com.devil.phoenixproject.presentation.util

import com.devil.phoenixproject.domain.model.CompletedSet
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.model.effectiveHeaviestKgPerCable
import com.devil.phoenixproject.domain.usecase.EchoAchievedLoadResolver

/**
 * The single source of truth for how a load is rendered on the reporting surfaces
 * (Recent Sessions, Home, Set Summary, History) - issue #1182.
 *
 * Every surface used to format its own load inline, so "what does the user actually see?"
 * was only testable by rendering the composables. Extracting the decision here means the
 * exact rendered strings are unit-testable across kg/lb and measured/unavailable, and the
 * composables become dumb `Text(...)` call sites over these values.
 *
 * Binding display contract:
 *  - an Echo set shows the ACHIEVED measured peak per cable, never the configured seed;
 *  - an Echo set with no accepted measurement shows [LOAD_UNAVAILABLE] - never "0 kg lifted"
 *    and never a fallback to the configured weight;
 *  - a non-Echo set keeps its configured/set weight, which for a fixed-load set IS the
 *    achieved load and must not change.
 */
object AchievedLoadPresentation {

    /** The one wording used for "we have no measured load" everywhere. */
    const val LOAD_UNAVAILABLE = "Load unavailable"

    /**
     * Recent Sessions / quick-history row text - the primary load cell.
     *
     * [formatWeight] is the host's own weight formatter (unit conversion lives there), so the
     * value here stays per-cable and this layer never multiplies by a display multiplier.
     */
    fun sessionLoadText(
        session: WorkoutSession,
        weightUnit: WeightUnit,
        formatWeight: (Float, WeightUnit) -> String,
    ): String = EchoAchievedLoadResolver.primaryLoadKg(session)
        ?.let { formatWeight(it, weightUnit) }
        ?: LOAD_UNAVAILABLE

    /** Home "recent activity" secondary line: `9 reps • 176.4 lbs/cable` or `9 reps • Load unavailable`. */
    fun homeRecentActivityLine(session: WorkoutSession, weightUnit: WeightUnit): String {
        val reps = session.workingReps
        val achievedLoadKg = EchoAchievedLoadResolver.primaryLoadKg(session) ?: return "$reps reps • $LOAD_UNAVAILABLE"
        return "$reps reps • ${WeightDisplayFormatter.formatPerCableLoad(achievedLoadKg, weightUnit)}"
    }

    /** The Set Summary's primary weight stat: label, value and unit suffix. */
    data class SetSummaryPrimary(
        val label: String,
        val valueText: String,
        val unitText: String,
    )

    /**
     * Set Summary primary stat. Echo is explicitly labelled "Peak load" because it is a
     * measured peak; a fixed-load set keeps "Set Weight". The unit suffix disappears with the
     * value when there is no measurement, so an unavailable row never shows a stray "(lbs/cable)".
     *
     * The number uses [WeightDisplayFormatter.formatDisplayWeight], the same formatter as Home
     * and History: one decimal when the display value is fractional, a bare whole number otherwise.
     */
    fun setSummaryPrimary(summary: WorkoutState.SetSummary, weightUnit: WeightUnit): SetSummaryPrimary {
        val unitLabel = WeightDisplayFormatter.unitLabel(weightUnit)
        if (!summary.isEchoMode) {
            return SetSummaryPrimary(
                label = "Set Weight",
                valueText = WeightDisplayFormatter.formatDisplayWeight(
                    summary.configuredWeightKgPerCable,
                    weightUnit,
                ),
                unitText = "($unitLabel/cable)",
            )
        }
        val achievedEchoLoadKg = EchoAchievedLoadResolver.fromSummary(summary)
            ?: return SetSummaryPrimary(label = "Peak load", valueText = LOAD_UNAVAILABLE, unitText = "")
        return SetSummaryPrimary(
            label = "Peak load",
            valueText = WeightDisplayFormatter.formatDisplayWeight(achievedEchoLoadKg, weightUnit),
            unitText = "($unitLabel/cable)",
        )
    }

    /**
     * History completed-set row text: `9 x 176.4 lbs/cable`, or `9 x Load unavailable` for an
     * Echo set with no measurement. Echo rows resolve through the associated session at read time.
     */
    fun historySetText(
        set: CompletedSet,
        session: WorkoutSession,
        weightUnit: WeightUnit,
    ): String {
        val resolvedLoadKg = EchoAchievedLoadResolver.completedSetLoadKg(set, session)
            ?: return "${set.actualReps} x $LOAD_UNAVAILABLE"
        return "${set.actualReps} x ${WeightDisplayFormatter.formatPerCableLoad(resolvedLoadKg, weightUnit)}"
    }

    /**
     * History "Measured Peak" for one or more sessions of an exercise: the highest per-cable
     * peak, where an Echo session counts only its achieved measurement. [LOAD_UNAVAILABLE]
     * when no session has one.
     */
    fun historyMeasuredPeakText(sessions: List<WorkoutSession>, weightUnit: WeightUnit): String = sessions
        .mapNotNull { session ->
            if (EchoAchievedLoadResolver.isEcho(session)) {
                EchoAchievedLoadResolver.fromSession(session)
            } else {
                session.effectiveHeaviestKgPerCable()
            }
        }
        .maxOrNull()
        ?.let { WeightDisplayFormatter.formatPerCableLoad(it, weightUnit) }
        ?: LOAD_UNAVAILABLE

    /** PR celebration headline: `100 kg/cable × 8 reps`. */
    fun prCelebrationText(weightPerCableKg: Float, reps: Int, weightUnit: WeightUnit): String =
        "${WeightDisplayFormatter.formatPerCableLoad(weightPerCableKg, weightUnit)} × $reps reps"
}
