package com.devil.phoenixproject.data.integration

import com.devil.phoenixproject.domain.model.WorkoutState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class WatchWorkoutTrackerTest {
    private class Session(val name: String)

    private class Harness(scope: TestScope) {
        var clock = 1_000L
        val sent = mutableListOf<Pair<String, WatchWorkoutMessage>>()
        val heartRates = mutableListOf<Int>()
        var heartRateEnded = 0
        val tracker = WatchWorkoutTracker<Session>(
            scope = scope,
            now = { clock },
            send = { session, message -> sent += session.name to message },
            onHeartRate = { heartRates += it },
            onHeartRateEnded = { heartRateEnded++ },
        )
    }

    @Test
    fun heartRateFromTheMirroredSessionIsForwardedWhilePhoenixRuns() = runTest {
        val h = Harness(this)
        val watch = Session("watch")
        h.tracker.start()
        h.tracker.attach(watch, startMs = 1_000L)

        h.tracker.receive(watch, WatchWorkoutMessage(heartRate = 97.6))

        assertEquals(listOf(98), h.heartRates)
    }

    @Test
    fun endingPhoenixAsksTheWatchToEndAndStopsHeartRate() = runTest {
        val h = Harness(this)
        val watch = Session("watch")
        h.tracker.start()
        h.tracker.attach(watch, startMs = 1_000L)

        h.tracker.end()
        h.tracker.receive(watch, WatchWorkoutMessage(heartRate = 120.0))

        assertEquals(listOf("watch" to WatchWorkoutMessage(end = true)), h.sent)
        assertEquals(1, h.heartRateEnded)
        assertTrue(h.heartRates.isEmpty())
    }

    @Test
    fun aWatchSessionArrivingAfterPhoenixEndedIsEndedImmediately() = runTest {
        val h = Harness(this)
        h.tracker.start()
        h.tracker.end()

        h.tracker.attach(Session("late"), startMs = 1_000L)

        assertEquals(listOf("late" to WatchWorkoutMessage(end = true)), h.sent)
    }

    @Test
    fun phoenixSkipsItsHealthWorkoutWhenTheWatchSavedOne() = runTest {
        val h = Harness(this)
        val watch = Session("watch")
        h.tracker.start()
        h.tracker.attach(watch, startMs = 1_000L)
        h.clock = 60_000L

        val covered = async { h.tracker.savedWorkoutCovers(startMs = 500L, endMs = 59_000L) }
        h.tracker.end()
        h.tracker.receive(watch, WatchWorkoutMessage(saved = true))

        assertTrue(covered.await())
    }

    @Test
    fun phoenixSavesItsHealthWorkoutWhenTheWatchEndsWithoutSaving() = runTest {
        val h = Harness(this)
        val watch = Session("watch")
        h.tracker.start()
        h.tracker.attach(watch, startMs = 1_000L)

        val covered = async { h.tracker.savedWorkoutCovers(startMs = 500L, endMs = 59_000L) }
        h.tracker.detach(watch)
        advanceTimeBy(WATCH_ENDED_GRACE_MS + 1)

        assertFalse(covered.await())
        assertEquals(1, h.heartRateEnded)
    }

    @Test
    fun phoenixSavesItsHealthWorkoutWhenTheWatchNeverReports() = runTest {
        val h = Harness(this)
        h.tracker.start()
        h.tracker.attach(Session("watch"), startMs = 1_000L)

        val covered = async { h.tracker.savedWorkoutCovers(startMs = 500L, endMs = 59_000L) }
        h.tracker.end()
        advanceTimeBy(WATCH_OUTCOME_TIMEOUT_MS + 1)

        assertFalse(covered.await())
    }

    @Test
    fun noWatchSessionMeansPhoenixSavesWithoutWaiting() = runTest {
        val h = Harness(this)

        assertFalse(h.tracker.savedWorkoutCovers(startMs = 0L, endMs = 10_000L))
    }

    @Test
    fun activityIgnoresShortGapsAndEndsOnRoutineComplete() = runTest {
        val inSession = MutableStateFlow(false)
        val state = MutableStateFlow<WorkoutState>(WorkoutState.Idle)
        val emitted = mutableListOf<Boolean>()
        val job = launch { watchWorkoutActivity(inSession, state).toList(emitted) }
        runCurrent()

        inSession.value = true
        runCurrent()
        inSession.value = false
        advanceTimeBy(WATCH_END_DEBOUNCE_MS - 1_000)
        inSession.value = true
        runCurrent()
        state.value = WorkoutState.RoutineComplete
        advanceTimeBy(WATCH_END_DEBOUNCE_MS + 1)

        assertEquals(listOf(true, false), emitted)
        job.cancel()
    }
}
