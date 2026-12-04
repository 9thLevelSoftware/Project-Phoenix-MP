package com.devil.phoenixproject.domain.powerloss

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class PowerLossPolicyTest {
    private val run = RunGeneration()
    private val policy = PowerLossPolicy()
    private fun row(n: Int, watts: Double?, bMm: Double? = 100.0) =
        Observation(RepKey(run, n, false), watts, mapOf(Cable.A to 100.0, Cable.B to bMm))
    private val baseline = policy.observe(PolicyState(), row(1, 100.0)).state

    @Test
    fun capCannotStopFirstWorkingRepAndCountsAttemptsWithoutPower() {
        kotlin.test.assertFailsWith<IllegalArgumentException> { PowerLossPolicy(cap = 1) }
        val capped = PowerLossPolicy(requiredStreak = 2, cap = 2)
        val first = capped.observe(PolicyState(), row(1, null))
        assertNull(first.rep?.wouldStopReason)
        val second = capped.observe(first.state, row(2, null))
        assertEquals("Working rep cap: 2", second.rep?.wouldStopReason)
        assertNull(second.referenceAtDecision)
    }

    @Test
    fun warmupCannotChangeState() {
        val warmup = row(0, 500.0).copy(key = RepKey(run, 0, true))
        val result = policy.observe(PolicyState(), warmup)
        assertEquals(PolicyState(), result.state)
        assertNull(result.rep)
    }

    @Test
    fun decisionUsesPriorBestAndTiesKeepEarlierOrdinal() {
        val better = policy.observe(baseline, row(2, 125.0))
        assertEquals(1, better.referenceAtDecision)
        assertEquals(2, better.rep?.bestOrdinal)
        val tied = policy.observe(better.state, row(3, 125.0))
        assertEquals(2, tied.rep?.bestOrdinal)
        val justAboveThresholdWatts = policy.observe(tied.state, row(4, 100.0001))
        assertNull(justAboveThresholdWatts.rep?.wouldStopReason)
        val exact = policy.observe(justAboveThresholdWatts.state, row(5, 100.0))
        assertEquals("Power loss", exact.rep?.wouldStopReason)
        assertEquals(2, exact.referenceAtDecision)
    }

    @Test
    fun unknownRomCannotUpgradeAndEqualityIsNotShort() {
        val unknown = policy.observe(baseline, row(2, 110.0, bMm = null))
        assertEquals(1, unknown.rep?.bestOrdinal)
        val exact = policy.observe(unknown.state, row(3, 110.0, bMm = 85.0))
        assertNull(exact.rep?.wouldStopReason)
        assertEquals(3, exact.rep?.bestOrdinal)
    }

    @Test
    fun initialReferenceRequiresTrustedRangeOnEveryActiveCable() {
        for (unknown in listOf(null, Double.NaN, 0.0, -1.0)) {
            val first = policy.observe(PolicyState(), row(1, 300.0, unknown))
            assertNull(first.state.reference)
            assertNull(first.rep?.lossPercent)
            val trusted = policy.observe(first.state, row(2, 100.0))
            assertEquals(2, trusted.rep?.bestOrdinal)
            assertNull(trusted.rep?.wouldStopReason)
        }
    }

    @Test
    fun invalidPowerCannotQualifyButIndependentShortCableCan() {
        for (value in listOf(null, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val invalid = checkNotNull(policy.observe(baseline, row(2, value)).rep)
            assertNull(invalid.watts)
            assertNull(invalid.lossPercent)
            assertNull(invalid.wouldStopReason)
            assertFalse(invalid.warning)
            val short = policy.observe(baseline, row(2, value, bMm = 80.0))
            assertEquals("Short range: 80% of reference", short.rep?.wouldStopReason)
            assertEquals(1, short.referenceAtDecision)
        }
    }

    @Test
    fun mixedAdjacentReasonsQualifyAndShortWinsATie() {
        val two = PowerLossPolicy(requiredStreak = 2)
        val first = two.observe(baseline, row(2, 80.0))
        assertNull(first.rep?.wouldStopReason)
        val mixed = two.observe(first.state, row(3, null, bMm = 80.0))
        assertEquals("Short range: 80% of reference", mixed.rep?.wouldStopReason)
        val tied = two.observe(first.state, row(3, 80.0, bMm = 80.0))
        assertEquals("Short range: 80% of reference", tied.rep?.wouldStopReason)
        assertEquals(20.0, tied.rep?.lossPercent)
        assertEquals(1, tied.referenceAtDecision)
    }

    @Test
    fun nonqualifyingMissingSkippedAndNewBestBreakAdjacency() {
        val two = PowerLossPolicy(requiredStreak = 2)
        val first = two.observe(baseline, row(2, 75.0)).state
        for (gap in listOf(null, 99.0, 120.0)) {
            val reset = two.observe(first, row(3, gap))
            assertEquals(0, reset.state.streak)
            val next = two.observe(reset.state, row(4, 75.0))
            assertNull(next.rep?.wouldStopReason)
            assertEquals(1, next.state.streak)
            assertEquals(if (gap == 120.0) 3 else 1, next.referenceAtDecision)
        }
        assertEquals(1, two.observe(first, row(4, 75.0)).state.streak)
    }

    @Test
    fun warningIsOnceOnlyAndZeroLossNeverWarns() {
        val low = PowerLossPolicy(threshold = 5)
        assertFalse(checkNotNull(low.observe(baseline, row(2, 100.0)).rep).warning)
        val first = policy.observe(baseline, row(2, 85.0))
        assertEquals(true, first.rep?.warning)
        assertEquals(false, policy.observe(first.state, row(3, 84.0)).rep?.warning)
    }
}
