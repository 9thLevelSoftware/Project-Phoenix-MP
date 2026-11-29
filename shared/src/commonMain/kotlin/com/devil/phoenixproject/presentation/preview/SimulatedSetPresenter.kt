package com.devil.phoenixproject.presentation.preview

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.powerloss.PreviewRep
import com.devil.phoenixproject.domain.powerloss.PreviewScenario
import com.devil.phoenixproject.domain.powerloss.SimulatedSet

internal fun canSimulate(
    internalBuild: Boolean,
    connection: ConnectionState?,
    workout: WorkoutState?,
    routine: RoutineFlowState?,
): Boolean = internalBuild && connection == ConnectionState.Disconnected &&
    workout == WorkoutState.Idle && routine == RoutineFlowState.NotInRoutine

internal enum class PreviewPage { Home, Setup, Reps, Summary }

// Identity is the one-shot token for actions originating from this exact render.
internal class PreviewFrame(
    val page: PreviewPage = PreviewPage.Home,
    val scenario: PreviewScenario = PreviewScenario.POWER_LOSS,
    val rep: PreviewRep? = null,
)

/** Optional main-thread, preview-local playback only. The phone UI uses text rather than audio. */
internal interface PreviewCue {
    fun enqueue(callback: () -> Unit)
    fun play()
    fun cancel()
}

/** Screen-owned; all actions and optional cue callbacks run on the UI thread. */
internal class SimulatedSetPresenter(
    private val available: () -> Boolean,
    private val cue: PreviewCue? = null,
) {
    var frame by mutableStateOf(PreviewFrame())
        private set
    private var generation = 0L
    private var disposed = false
    private var fixture: SimulatedSet? = null

    private fun invalidate(next: PreviewFrame = PreviewFrame()) {
        generation++
        fixture = null
        frame = next
        cue?.cancel()
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        invalidate()
    }

    private fun accepts(from: PreviewFrame): Boolean {
        if (disposed || frame !== from) return false
        if (available()) return true
        invalidate()
        return false
    }

    fun open(from: PreviewFrame) {
        if (accepts(from) && from.page == PreviewPage.Home) invalidate(PreviewFrame(PreviewPage.Setup))
    }

    fun select(from: PreviewFrame, scenario: PreviewScenario) {
        if (accepts(from) && from.page != PreviewPage.Home) invalidate(PreviewFrame(PreviewPage.Setup, scenario))
    }

    fun leave(from: PreviewFrame) {
        if (accepts(from)) invalidate()
    }

    fun advance(from: PreviewFrame) {
        if (!accepts(from)) return
        when (from.page) {
            PreviewPage.Setup -> fixture = SimulatedSet(from.scenario)
            PreviewPage.Reps -> if (from.rep?.wouldStopReason != null) {
                invalidate(PreviewFrame(PreviewPage.Summary, from.scenario, from.rep))
                return
            }
            else -> return
        }
        val rep = fixture?.next() ?: run { invalidate(); return }
        val next = PreviewFrame(PreviewPage.Reps, from.scenario, rep)
        frame = next
        if (rep.warning && rep.watts != null && rep.lossPercent != null && cue != null) {
            val run = generation
            var delivered = false
            cue.enqueue {
                if (!delivered && generation == run && accepts(next)) {
                    delivered = true
                    cue.play()
                }
            }
        }
    }
}
