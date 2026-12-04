package com.devil.phoenixproject.data.integration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class WatchWorkoutTrackerTest {
    private class Session(val name: String)

    private class Harness(scope: CoroutineScope) {
        var clock = 1_000_000L
        val launched = mutableListOf<Long>()
        val sent = mutableListOf<Pair<String, WatchWorkoutMessage>>()
        val heartRates = mutableListOf<Int>()
        var heartRateEnded = 0
        val tracker = WatchWorkoutTracker<Session>(
            scope = scope,
            now = { clock },
            launch = { launched += it },
            send = { session, message -> sent += session.name to message },
            onHeartRate = { heartRates += it },
            onHeartRateEnded = { heartRateEnded++ },
        )

        fun started(id: Long) = WatchWorkoutMessage(workoutId = id, started = true)

        fun heartRate(id: Long, bpm: Double, ageMs: Long = 0L) =
            WatchWorkoutMessage(workoutId = id, heartRate = bpm, timeMs = clock - ageMs)

        fun ends() = sent.filter { it.second.end == true }.map { it.first to it.second.workoutId }
    }

    private fun TestScope.harness() = Harness(backgroundScope)

    // ---- Launch ----

    @Test
    fun eachPhoenixWorkoutLaunchesTheWatchOnceWithItsId() = runTest {
        val h = harness()

        h.tracker.workoutStarted(1L)
        h.tracker.workoutStarted(1L)

        assertEquals(listOf(1L), h.launched)
    }

    @Test
    fun endWorkoutThenAnImmediateNewWorkoutGivesTwoSeparateWatchWorkouts() = runTest {
        val h = harness()
        val first = Session("first")
        val second = Session("second")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(first, h.started(1L))

        h.tracker.workoutEnded(1L)
        h.tracker.workoutStarted(2L)
        h.tracker.receive(second, h.started(2L))
        h.tracker.receive(second, h.heartRate(2L, 120.0))

        assertEquals(listOf(1L, 2L), h.launched)
        assertEquals(listOf("first" to 1L), h.ends())
        assertEquals(listOf(120), h.heartRates)
    }

    @Test
    fun aNewWorkoutStartingWhileOneRunsEndsTheOldOneFirst() = runTest {
        val h = harness()
        val first = Session("first")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(first, h.started(1L))

        h.tracker.workoutStarted(2L)

        assertEquals(listOf("first" to 1L), h.ends())
        assertEquals(listOf(1L, 2L), h.launched)
    }

    // ---- End and resend ----

    @Test
    fun endingTheWorkoutTellsItsWatchSessionToEndWithItsId() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(7L)
        h.tracker.receive(watch, h.started(7L))

        h.tracker.workoutEnded(7L)
        h.tracker.workoutEnded(7L)

        assertEquals(listOf("watch" to 7L), h.ends())
    }

    @Test
    fun anEndForAnotherWorkoutIsIgnored() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(2L)
        h.tracker.receive(watch, h.started(2L))

        h.tracker.workoutEnded(1L)
        h.tracker.receive(watch, h.heartRate(2L, 100.0))

        assertTrue(h.ends().isEmpty())
        assertEquals(listOf(100), h.heartRates)
    }

    @Test
    fun aLostEndIsResentWhenTheWatchReattachesOrKeepsSending() = runTest {
        val h = harness()
        val watch = Session("watch")
        val reconnected = Session("reconnected")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))
        h.tracker.workoutEnded(1L) // this end never reaches the watch

        h.tracker.receive(watch, h.heartRate(1L, 130.0))
        h.tracker.receive(reconnected, h.heartRate(1L, 131.0))
        h.tracker.receive(reconnected, h.started(1L))

        assertEquals(
            listOf("watch" to 1L, "watch" to 1L, "reconnected" to 1L, "reconnected" to 1L),
            h.ends(),
        )
        assertTrue(h.heartRates.isEmpty())
    }

    @Test
    fun aWatchWorkoutThatStartsAfterPhoenixEndedIsEndedAtOnce() = runTest {
        val h = harness()
        val late = Session("late")
        h.tracker.workoutStarted(1L)
        h.tracker.workoutEnded(1L)

        h.tracker.receive(late, h.started(1L))

        assertEquals(listOf("late" to 1L), h.ends())
    }

    @Test
    fun aStaleReconnectDoesNotDisplaceTheCurrentWatchWorkout() = runTest {
        val h = harness()
        val old = Session("old")
        val current = Session("current")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(old, h.started(1L))
        h.tracker.workoutEnded(1L)
        h.tracker.workoutStarted(2L)
        h.tracker.receive(current, h.started(2L))

        h.tracker.receive(old, h.heartRate(1L, 140.0))
        h.tracker.receive(current, h.heartRate(2L, 110.0))
        h.tracker.workoutEnded(2L)

        assertEquals(listOf("old" to 1L, "old" to 1L, "current" to 2L), h.ends())
        assertEquals(listOf(110), h.heartRates)
    }

    @Test
    fun aDisconnectedSessionDoesNotReceiveTheEndButItsReconnectDoes() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))
        h.tracker.detach(watch)

        h.tracker.workoutEnded(1L)
        h.tracker.receive(watch, h.heartRate(1L, 99.0))

        assertEquals(listOf("watch" to 1L), h.ends())
    }

    @Test
    fun aWorkoutEndedWhileUnmirroredIsEndedAtOnceOnHandoffOrReconnect() = runTest {
        val h = harness()
        val watch = Session("watch")
        val reconnected = Session("reconnected")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))
        h.tracker.detach(watch) // out of reach: no mirror when Phoenix ends
        h.tracker.workoutEnded(1L)
        assertTrue(h.sent.isEmpty())

        h.tracker.handedOff(reconnected) // before it sends anything
        assertEquals(listOf("reconnected" to 1L), h.ends())

        // A later workout ended with its mirror is also resent to the next handoff: that send may have failed.
        val next = Session("next")
        h.tracker.workoutStarted(2L)
        h.tracker.receive(next, h.started(2L))
        h.tracker.workoutEnded(2L)
        h.tracker.handedOff(Session("later"))
        assertEquals(listOf("reconnected" to 1L, "next" to 2L, "later" to 1L, "later" to 2L), h.ends())
    }

    @Test
    fun anEndSentToTheMirrorIsReplayedWhenItReconnects() = runTest {
        val h = harness()
        val watch = Session("watch")
        val reconnected = Session("reconnected")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))

        h.tracker.workoutEnded(1L) // sent at once, but the send fails
        h.tracker.detach(watch)
        h.tracker.handedOff(reconnected) // before it sends anything

        assertEquals(listOf("watch" to 1L, "reconnected" to 1L), h.ends())
    }

    @Test
    fun replayedEndsAreBounded() = runTest {
        val h = harness()
        (1L..20L).forEach {
            h.tracker.workoutStarted(it)
            h.tracker.receive(Session("w$it"), h.started(it))
            h.tracker.workoutEnded(it)
        }
        h.sent.clear()

        h.tracker.handedOff(Session("later"))

        assertEquals((13L..20L).map { "later" to it }, h.ends())
    }

    @Test
    fun messagesWithoutAWorkoutIdAreIgnored() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)

        h.tracker.receive(watch, WatchWorkoutMessage(heartRate = 100.0, timeMs = h.clock))
        h.tracker.workoutEnded(1L)

        assertTrue(h.heartRates.isEmpty())
        assertTrue(h.sent.isEmpty())
    }

    // ---- Mirrored session lifetime ----

    @Test
    fun aMirroredSessionIsRetainedFromHandoffUntilItEnds() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)

        h.tracker.handedOff(watch) // before its first message
        assertTrue(h.tracker.isRetained(watch))
        h.tracker.receive(watch, h.started(1L))
        h.tracker.workoutEnded(1L)
        assertTrue(h.tracker.isRetained(watch), "kept until the session itself ends")

        h.tracker.detach(watch)
        assertFalse(h.tracker.isRetained(watch))
    }

    @Test
    fun aStaleSessionStaysRetainedUntilTheEndItWasSentTakesEffect() = runTest {
        val h = harness()
        val stale = Session("stale")
        h.tracker.workoutStarted(2L)

        h.tracker.handedOff(stale)
        h.tracker.receive(stale, h.started(1L))

        assertEquals(listOf("stale" to 1L), h.ends())
        assertTrue(h.tracker.isRetained(stale))
    }

    @Test
    fun retentionIsBoundedButNeverDropsTheCurrentMirror() = runTest {
        val h = harness()
        val current = Session("current")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(current, h.started(1L))

        val others = (1..20).map { Session("other$it") }
        others.forEach(h.tracker::handedOff)

        assertTrue(h.tracker.isRetained(current))
        assertTrue(h.tracker.isRetained(others.last()))
        assertFalse(h.tracker.isRetained(others.first()))
    }

    // ---- Heart rate ----

    @Test
    fun heartRateOfTheCurrentWorkoutIsForwarded() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.clock += 1_000

        h.tracker.receive(watch, h.heartRate(1L, 97.6))

        assertEquals(listOf(98), h.heartRates)
    }

    @Test
    fun delayedOrPreWorkoutHeartRateSamplesAreDropped() = runTest {
        val h = harness()
        val watch = Session("watch")
        val startMs = h.clock
        h.tracker.workoutStarted(1L)
        h.clock += 60_000

        h.tracker.receive(watch, h.heartRate(1L, 150.0, ageMs = WATCH_HR_MAX_AGE_MS + 1))
        h.tracker.receive(watch, WatchWorkoutMessage(workoutId = 1L, heartRate = 90.0, timeMs = startMs - 1))
        h.tracker.receive(watch, WatchWorkoutMessage(workoutId = 1L, heartRate = 91.0))
        h.tracker.receive(watch, h.heartRate(1L, 120.0, ageMs = 2_000))

        assertEquals(listOf(120), h.heartRates)
    }

    @Test
    fun theLiveWatchHeartRateExpiresWhenTheStreamGoesSilent() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.heartRate(1L, 100.0))

        advanceTimeBy(WATCH_HR_EXPIRY_MS - 1)
        runCurrent()
        assertEquals(0, h.heartRateEnded)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, h.heartRateEnded)
    }

    @Test
    fun heartRateClearsWhenTheWorkoutEndsOrTheWatchDisconnects() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.heartRate(1L, 100.0))

        h.tracker.detach(watch)
        assertEquals(1, h.heartRateEnded)
        h.tracker.workoutEnded(1L)
        assertEquals(2, h.heartRateEnded)
    }
}
