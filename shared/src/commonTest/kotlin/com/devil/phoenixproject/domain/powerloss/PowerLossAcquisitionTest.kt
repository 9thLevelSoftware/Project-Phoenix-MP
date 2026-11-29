package com.devil.phoenixproject.domain.powerloss

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PowerLossAcquisitionTest {
    private val key = RepKey(RunGeneration(), 1, false)
    private val both = setOf(Cable.A, Cable.B)
    private fun sample(tick: Int, a: Double, b: Double) = PairedSample(key, tick, Phase.CONCENTRIC,
        CableReading(10.0, a), CableReading(30.0, b))

    @Test
    fun meanUsesSimultaneousPairsAndSignedVelocity() {
        val samples = listOf(sample(1, 100.0, 300.0), sample(2, -100.0, 200.0),
            sample(3, 400.0, -200.0), sample(4, 9000.0, 9000.0).copy(phase = Phase.ECCENTRIC))
        assertEquals(65.4, checkNotNull(PowerLossAcquisition.meanWatts(key, samples, both)), 1e-10)
        assertEquals(16.35, checkNotNull(PowerLossAcquisition.meanWatts(key, samples, setOf(Cable.A))), 1e-10)
    }

    @Test
    fun absentInvalidAndNonliftingWindowsAreUnavailable() {
        val samples = (1..3).map { sample(it, 100.0, 200.0) }
        for (invalid in listOf(null, CableReading(Double.NaN, 200.0), CableReading(-1.0, 200.0),
                CableReading(1.0, Double.POSITIVE_INFINITY))) {
            assertNull(PowerLossAcquisition.meanWatts(key, samples.dropLast(1) + samples.last().copy(b = invalid), both))
        }
        assertNull(PowerLossAcquisition.meanWatts(key, samples.take(2), both))
        assertNull(PowerLossAcquisition.meanWatts(key, samples.map { it.copy(phase = Phase.ECCENTRIC) }, both))
        assertNull(PowerLossAcquisition.meanWatts(key, (1..3).map { sample(it, -100.0, -200.0) }, both))
    }

    @Test
    fun generationOrdinalAndOrderedTicksIdentifyTheWindow() {
        val samples = (1..3).map { sample(it, 100.0, 200.0) }
        assertNull(PowerLossAcquisition.meanWatts(key.copy(generation = RunGeneration()), samples, both))
        assertNull(PowerLossAcquisition.meanWatts(key.copy(ordinal = 2), samples, both))
        assertNull(PowerLossAcquisition.meanWatts(key, samples.reversed(), both))
        assertNull(PowerLossAcquisition.meanWatts(key, samples + samples.last(), both))
    }
}
