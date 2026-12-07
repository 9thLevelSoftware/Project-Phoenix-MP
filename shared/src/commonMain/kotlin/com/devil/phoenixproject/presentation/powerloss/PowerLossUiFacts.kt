package com.devil.phoenixproject.presentation.powerloss

import com.devil.phoenixproject.domain.powerloss.PowerLossHudState
import com.devil.phoenixproject.domain.powerloss.PowerLossSetSummaryFacts

/**
 * Issue #1392 — adapters from engine power-loss facts to the UI:
 *  - `WorkoutState.SetSummary.powerLoss: PowerLossSetSummaryFacts?` (frozen at set end), and
 *  - the coordinator's `powerLossHud: StateFlow<PowerLossHudState>` (live HUD facts).
 *
 * Everything else in presentation/powerloss renders strictly from these frozen domain facts.
 */
object PowerLossUiFacts {

    /** Summary facts for a set summary, or null for a set without a power-loss target. */
    fun summaryFacts(summaryPowerLoss: PowerLossSetSummaryFacts?): PowerLossSetSummaryFacts? =
        summaryPowerLoss

    /** Live HUD facts; a missing value renders as the inert (REP target) HUD. */
    fun hudFacts(engineHud: PowerLossHudState?): PowerLossHudState =
        engineHud ?: PowerLossHudState()
}
