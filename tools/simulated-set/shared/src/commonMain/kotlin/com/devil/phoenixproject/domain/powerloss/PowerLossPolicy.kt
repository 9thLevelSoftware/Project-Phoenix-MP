package com.devil.phoenixproject.domain.powerloss

import kotlin.math.roundToInt

internal data class PolicyState(
    val reference: Observation? = null,
    val attempts: Int = 0,
    val lastOrdinal: Int? = null,
    val streak: Int = 0,
    val warned: Boolean = false,
    val terminal: Boolean = false,
)

internal data class PolicyStep(val state: PolicyState, val rep: PreviewRep?, val referenceAtDecision: Int?)

internal class PowerLossPolicy(
    private val threshold: Int = 20,
    private val requiredStreak: Int = 1,
    private val cap: Int = 20,
) {
    init {
        require(cap >= 2) { "The cap must allow at least two working reps" }
        require(requiredStreak in 1..2)
    }

    fun observe(state: PolicyState, observation: Observation): PolicyStep {
        val best = state.reference
        val priorOrdinal = best?.key?.ordinal
        if (state.terminal || observation.key.warmup) return PolicyStep(state, null, priorOrdinal)
        val ordinal = observation.key.ordinal
        val watts = observation.watts?.takeIf { it.isFinite() && it > 0 }
        val trustedRange = observation.romMm.isNotEmpty() && observation.romMm.values.all {
            it != null && it.isFinite() && it > 0
        }
        val loss = watts?.let { current -> best?.watts?.let { ((it - current) * 100 / it).coerceAtLeast(0.0) }
            ?: 0.0.takeIf { trustedRange } }
        val ratios = observation.romMm.map { (cable, mm) ->
            val referenceMm = best?.romMm?.get(cable)
            if (mm != null && mm.isFinite() && mm > 0 && referenceMm != null && referenceMm.isFinite() && referenceMm > 0) {
                mm / referenceMm
            } else null
        }
        val shortest = ratios.filterNotNull().minOrNull()?.takeIf { it < 0.85 }
        val qualified = shortest != null || (best != null && loss != null && loss >= threshold)
        val streak = if (!qualified) 0 else if (state.lastOrdinal == ordinal - 1) state.streak + 1 else 1
        val attempts = state.attempts + 1
        val reason = when {
            attempts >= cap -> "Working rep cap: $cap"
            streak < requiredStreak -> null
            shortest != null -> "Short range: ${(shortest * 100).roundToInt()}% of reference"
            else -> "Power loss"
        }
        val warning = reason == null && !state.warned && loss != null && loss > 0 && loss >= threshold - 5
        val newBest = if (watts != null && trustedRange && (best == null ||
                (watts > checkNotNull(best.watts) && ratios.isNotEmpty() && ratios.all { it != null && it >= 0.85 }))) {
            observation
        } else best
        val next = PolicyState(newBest, attempts, ordinal, streak, state.warned || warning, reason != null)
        return PolicyStep(next, PreviewRep(ordinal, watts, newBest?.key?.ordinal, loss, warning, reason),
            priorOrdinal ?: newBest?.key?.ordinal)
    }
}
