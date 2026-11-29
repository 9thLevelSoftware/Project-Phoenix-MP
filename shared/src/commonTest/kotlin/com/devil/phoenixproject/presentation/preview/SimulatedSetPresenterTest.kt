package com.devil.phoenixproject.presentation.preview

import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.powerloss.PreviewScenario
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SimulatedSetPresenterTest {
    @Test
    fun onlyConfirmedInternalDisconnectedIdleHomeCanEnter() {
        val idle = WorkoutState.Idle
        val free = RoutineFlowState.NotInRoutine
        val off = ConnectionState.Disconnected
        assertTrue(canSimulate(true, off, idle, free))
        assertFalse(canSimulate(false, off, idle, free))
        for (connection in listOf(null, ConnectionState.Scanning, ConnectionState.Connecting,
            ConnectionState.Connected("Trainer", "address"), ConnectionState.Error("unavailable"))) {
            assertFalse(canSimulate(true, connection, idle, free))
        }
        for (workout in listOf(null, WorkoutState.Active, WorkoutState.Paused, WorkoutState.Initializing)) {
            assertFalse(canSimulate(true, off, workout, free))
        }
        assertFalse(canSimulate(true, off, idle, null))
    }

    // Deliberately hostile scheduler: cancellation can synchronously deliver stale work.
    private class Cues : PreviewCue {
        var pending: (() -> Unit)? = null
        var played = 0
        override fun enqueue(callback: () -> Unit) { pending = callback }
        override fun play() { played++ }
        override fun cancel() { pending?.invoke() }
    }

    @Test
    fun duplicateAndLateActionsCannotAdvanceOrPlayTwice() {
        val cues = Cues()
        val p = SimulatedSetPresenter({ true }, cues)
        p.open(p.frame)
        val start = p.frame
        p.advance(start)
        p.advance(start)
        assertEquals(1, p.frame.rep?.ordinal)
        p.advance(p.frame)
        p.advance(p.frame)
        assertTrue(p.frame.rep!!.warning)
        val warn = cues.pending!!
        warn(); warn()
        assertEquals(1, cues.played)
        p.advance(p.frame)
        assertTrue(p.frame.rep!!.wouldStopReason != null)
        p.advance(p.frame)
        assertEquals(PreviewPage.Summary, p.frame.page)
        assertEquals(4, p.frame.rep!!.ordinal)
        warn()
        assertEquals(1, cues.played)
    }

    @Test
    fun exitReselectDisposeAndLossOfAvailabilityRejectQueuedWork() {
        for (cause in listOf("leave", "replace", "dispose", "host change")) {
            var available = true
            val cues = Cues()
            val p = SimulatedSetPresenter({ available }, cues)
            p.open(p.frame)
            repeat(3) { p.advance(p.frame) }
            val old = p.frame
            val warn = cues.pending!!
            when (cause) {
                "replace" -> p.select(old, PreviewScenario.MISSING_POWER)
                "leave" -> p.leave(old)
                "dispose" -> p.dispose()
                else -> { available = false; warn(); available = true }
            }
            if (cause != "replace") {
                assertEquals(PreviewPage.Home, p.frame.page)
                p.open(p.frame)
            }
            warn(); p.advance(old); p.leave(old)
            assertEquals(0, cues.played, cause)
            assertEquals(if (cause == "dispose") PreviewPage.Home else PreviewPage.Setup, p.frame.page, cause)
            assertNull(p.frame.rep, cause)
        }
    }

    @Test
    fun missingSamplesShowNoLossOrCueAndEndForIndependentReason() {
        val cues = Cues()
        val p = SimulatedSetPresenter({ true }, cues)
        p.open(p.frame)
        p.select(p.frame, PreviewScenario.MISSING_POWER)
        repeat(4) { p.advance(p.frame) }
        val last = p.frame.rep!!
        assertNull(last.watts)
        assertNull(last.lossPercent)
        assertTrue(last.wouldStopReason != null)
        assertNull(cues.pending)
    }
}
