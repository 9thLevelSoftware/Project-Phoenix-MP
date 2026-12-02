package com.devil.phoenixproject.domain.powerloss

/** One screen-owned replay. No clock, subscriptions, or shared state. */
class SimulatedSet(scenario: PreviewScenario) {
    private val generation = RunGeneration()
    private val policy = PowerLossPolicy(cap = if (scenario == PreviewScenario.MISSING_POWER) 4 else 20)
    private var state = PolicyState()
    private val windows = buildList {
        add(window(0, 1200, warmup = true))
        add(window(1, 900))
        add(window(2, 1000))
        when (scenario) {
            PreviewScenario.POWER_LOSS -> { add(window(3, 850)); add(window(4, 800)) }
            PreviewScenario.SHORT_RANGE -> { add(window(3, 850)); add(window(4, 1000, bRomMm = 160.0)) }
            PreviewScenario.MISSING_POWER -> {
                add(window(3, 850, missingPair = true, bRomMm = null))
                add(window(4, 800, missingPair = true, bRomMm = null))
            }
        }
    }.iterator()

    fun next(): PreviewRep? {
        while (!state.terminal && windows.hasNext()) {
            val w = windows.next()
            val watts = PowerLossAcquisition.meanWatts(w.key, w.samples, w.rom.keys)
            val step = policy.observe(state, Observation(w.key, watts, w.rom))
            state = step.state
            if (step.rep != null) return step.rep
        }
        return null
    }

    private data class Window(val key: RepKey, val samples: List<PairedSample>, val rom: Map<Cable, Double?>)

    private fun window(ordinal: Int, speed: Int, warmup: Boolean = false, missingPair: Boolean = false,
                       bRomMm: Double? = 200.0): Window {
        val key = RepKey(generation, ordinal, warmup)
        val speeds = listOf(speed - 100, speed, speed + 100, -1200)
        val samples = speeds.mapIndexed { i, velocity ->
            PairedSample(key, ordinal * 100 + i, if (i == speeds.lastIndex) Phase.ECCENTRIC else Phase.CONCENTRIC,
                CableReading(120.0 / 9.81, velocity.toDouble()),
                if (missingPair && i == 1) null else CableReading(130.0 / 9.81, velocity.toDouble()))
        }
        return Window(key, samples, mapOf(Cable.A to 200.0, Cable.B to bRomMm))
    }
}
