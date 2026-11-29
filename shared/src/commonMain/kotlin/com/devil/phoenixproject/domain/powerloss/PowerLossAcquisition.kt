package com.devil.phoenixproject.domain.powerloss

/** Mean of paired, sample-wise lift power. A missing active reading invalidates the window. */
internal object PowerLossAcquisition {
    fun meanWatts(key: RepKey, samples: List<PairedSample>, active: Set<Cable>): Double? {
        if (active.isEmpty() || samples.any { it.key != key }) return null
        if (samples.zipWithNext().any { (previous, next) -> next.tick <= previous.tick }) return null
        val lifting = samples.filter { it.phase == Phase.CONCENTRIC }
        if (lifting.size < 3) return null
        var total = 0.0
        for (sample in lifting) {
            var paired = 0.0
            for (cable in active) {
                val reading = (if (cable == Cable.A) sample.a else sample.b) ?: return null
                if (!reading.kg.isFinite() || reading.kg < 0 || !reading.mmPerSecond.isFinite()) return null
                paired += reading.kg * 9.81 * reading.mmPerSecond.coerceAtLeast(0.0)
            }
            total += paired / 1000.0
        }
        return (total / lifting.size).takeIf { it.isFinite() && it > 0 }
    }
}
