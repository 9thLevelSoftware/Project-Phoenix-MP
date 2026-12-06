package com.devil.phoenixproject.presentation.preview

import com.devil.phoenixproject.domain.powerloss.PreviewRep
import com.devil.phoenixproject.domain.powerloss.PreviewScenario
import com.devil.phoenixproject.domain.powerloss.SimulatedSet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class PreviewPage { Setup, Reps, Summary }

/** A private replay per run. Preparing duplicate actions never advances a shared iterator. */
internal class PreviewRun(val scenario: PreviewScenario) {
    val reps = generateSequence(SimulatedSet(scenario)::next).toList()
}

// Deliberately identity-based: frames from identical-looking runs are not interchangeable.
internal class PreviewFrame(
    val run: PreviewRun,
    val page: PreviewPage = PreviewPage.Setup,
    val rep: PreviewRep? = null,
) {
    val scenario get() = run.scenario
}

internal class SimulatedSetPresenter {
    private val current = MutableStateFlow<PreviewFrame?>(PreviewFrame(PreviewRun(PreviewScenario.POWER_LOSS)))
    val frames = current.asStateFlow()

    // null is terminal. Revocation needs no cooperation from already queued work.
    fun dispose() { current.value = null }

    fun select(from: PreviewFrame, scenario: PreviewScenario) {
        current.compareAndSet(from, PreviewFrame(PreviewRun(scenario)))
    }

    fun advance(from: PreviewFrame) { prepareAdvance(from)?.invoke() }

    /** The sole effect is publication, including the text cue. Never dispatch external playback.
     * Recheck the exact expected frame atomically with that effect, not just before scheduling it. */
    fun prepareAdvance(from: PreviewFrame): (() -> Boolean)? {
        if (current.value !== from || from.page == PreviewPage.Summary) return null
        val next = if (from.rep?.wouldStopReason != null) {
            PreviewFrame(from.run, PreviewPage.Summary, from.rep)
        } else {
            val rep = from.run.reps.getOrNull(from.rep?.ordinal ?: 0) ?: return null
            PreviewFrame(from.run, PreviewPage.Reps, rep)
        }
        return { current.compareAndSet(from, next) }
    }
}
