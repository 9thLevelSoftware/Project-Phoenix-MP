package com.devil.phoenixproject.domain.powerloss

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SimulatedSetTest {
    private fun replay(scenario: PreviewScenario): List<PreviewRep> {
        val runner = SimulatedSet(scenario)
        val reps = List(4) { checkNotNull(runner.next()) }
        assertNull(runner.next())
        assertNull(runner.next())
        return reps
    }

    @Test
    fun powerLossUsesWorkingRepsOnly() {
        val expected = listOf(
            PreviewRep(1, 225.0, 1, 0.0, false, null),
            PreviewRep(2, 250.0, 2, 0.0, false, null),
            PreviewRep(3, 212.5, 2, 15.0, true, null),
            PreviewRep(4, 200.0, 2, 20.0, false, "Power loss"),
        )
        repeat(2) { assertEquals(expected, replay(PreviewScenario.POWER_LOSS)) }
    }

    @Test
    fun shortRangeHasAnIndependentReason() {
        assertEquals(PreviewRep(4, 250.0, 2, 0.0, false, "Short range: 80% of reference"),
            replay(PreviewScenario.SHORT_RANGE).last())
    }

    @Test
    fun missingPairWithholdsPowerLossAndCueButNotCap() {
        val reps = replay(PreviewScenario.MISSING_POWER)
        assertEquals(PreviewRep(3, null, 2, null, false, null), reps[2])
        assertEquals(PreviewRep(4, null, 2, null, false, "Working rep cap: 4"), reps[3])
    }
}
