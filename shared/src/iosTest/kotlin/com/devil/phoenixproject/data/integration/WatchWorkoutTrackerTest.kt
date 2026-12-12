package com.devil.phoenixproject.data.integration

import com.devil.phoenixproject.presentation.components.WatchLinkState
import com.devil.phoenixproject.presentation.manager.WATCH_SET_PROGRESS_VERSION
import com.devil.phoenixproject.presentation.manager.WatchRepCue
import com.devil.phoenixproject.presentation.manager.WatchSetPhase
import com.devil.phoenixproject.presentation.manager.WatchSetProgress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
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
        val automaticLaunches = mutableListOf<Int>()
        val sent = mutableListOf<Pair<String, WatchWorkoutMessage>>()
        val heartRates = mutableListOf<Int>()
        var heartRateEnded = 0
        var strapConnected = false
        val logs = mutableListOf<Pair<WatchLogLevel, String>>()
        val tracker = WatchWorkoutTracker<Session>(
            scope = scope,
            now = { clock },
            launch = { id, attempt, automatic ->
                launched += id
                if (automatic) automaticLaunches += attempt
            },
            send = { session, message -> sent += session.name to message },
            onHeartRate = {
                heartRates += it
                !strapConnected
            },
            onHeartRateEnded = { heartRateEnded++ },
            logLine = { level, message, _ -> logs += level to message },
        )

        fun warnings() = logs.filter { it.first == WatchLogLevel.WARNING }.map { it.second }

        fun started(id: Long, heartbeat: Boolean = true) = WatchWorkoutMessage(workoutId = id, started = true, heartbeat = heartbeat)

        fun heartRate(id: Long, bpm: Double, ageMs: Long = 0L) =
            WatchWorkoutMessage(workoutId = id, heartRate = bpm, timeMs = clock - ageMs)

        fun alive(id: Long) = WatchWorkoutMessage(workoutId = id, alive = true, heartbeat = true)

        fun endedOnWatch(id: Long, reason: String) = WatchWorkoutMessage(workoutId = id, endedOnWatch = reason)

        fun ends() = sent.filter { it.second.end == true }.map { it.first to it.second.workoutId }
    }

    private fun TestScope.harness() = Harness(backgroundScope)

    @Test
    fun repTapsGoOnlyToTheLiveMirrorAndNeverReplayWithProgress() = runTest {
        val h = harness()
        val watch = Session("watch")
        val next = Session("replacement")
        h.tracker.workoutStarted(1L)
        h.tracker.cueRep(WatchRepCue(1L, 100L))
        h.tracker.receive(watch, h.started(1L))
        h.tracker.cueRep(WatchRepCue(1L, 200L))
        h.tracker.receive(watch, h.alive(1L))
        h.tracker.detach(watch, "lost connection")
        h.tracker.cueRep(WatchRepCue(1L, 300L))
        h.tracker.receive(next, h.started(1L))
        h.tracker.cueRep(WatchRepCue(1L, 400L))
        h.tracker.workoutRecovering(1L, h.clock + 5000)
        h.tracker.cueRep(WatchRepCue(1L, 500L))
        h.tracker.workoutStarted(2L)
        h.tracker.receive(next, h.started(2L))
        h.tracker.cueRep(WatchRepCue(1L, 600L))
        h.tracker.cueRep(WatchRepCue(2L, 700L))

        assertEquals(
            listOf(
                "watch" to WatchWorkoutMessage(workoutId = 1L, repCueAtMs = 200L),
                "replacement" to WatchWorkoutMessage(workoutId = 1L, repCueAtMs = 400L),
                "replacement" to WatchWorkoutMessage(workoutId = 2L, repCueAtMs = 700L),
            ),
            h.sent.filter { it.second.repCueAtMs != null },
        )
    }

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
        h.tracker.detach(watch, "disconnected")

        h.tracker.workoutEnded(1L)
        h.tracker.receive(watch, h.heartRate(1L, 99.0)) // queued on the invalidated object: ignored
        assertTrue(h.ends().isEmpty())

        // HealthKit hands over a new object on reconnection.
        h.tracker.handedOff(Session("reconnected"))
        assertEquals(listOf("reconnected" to 1L), h.ends())
    }

    @Test
    fun aWorkoutEndedWhileUnmirroredIsEndedAtOnceOnHandoffOrReconnect() = runTest {
        val h = harness()
        val watch = Session("watch")
        val reconnected = Session("reconnected")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))
        h.tracker.detach(watch, "disconnected") // out of reach: no mirror when Phoenix ends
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
        h.tracker.detach(watch, "disconnected")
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

        h.tracker.detach(watch, "disconnected")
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
    fun aFreshSampleStampedBeforeThePhoneStartedTheWorkoutIsKept() = runTest {
        val h = harness()
        h.tracker.workoutStarted(1L)

        // The watch clock runs slightly behind the iPhone's.
        h.tracker.receive(Session("watch"), h.heartRate(1L, 88.0, ageMs = 500))

        assertEquals(listOf(88), h.heartRates)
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

        h.tracker.detach(watch, "disconnected")
        assertEquals(1, h.heartRateEnded)
        h.tracker.workoutEnded(1L)
        assertEquals(2, h.heartRateEnded)
    }

    // ---- Connection log and Connect watch ----

    @Test
    fun aWatchReportingAnotherWorkoutIdIsLoggedWithBothIdsAndEnded() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(5L)

        h.tracker.receive(watch, WatchWorkoutMessage(workoutId = 4L, started = true, lapLength = 4.0))
        h.tracker.receive(watch, h.heartRate(4L, 100.0))
        h.tracker.receive(watch, h.heartRate(4L, 101.0))

        assertEquals(listOf("watch" to 4L, "watch" to 4L, "watch" to 4L), h.ends())
        val mismatch = h.warnings().single()
        assertTrue("workout 4" in mismatch && "current workout is 5" in mismatch && "lapLength 4.0" in mismatch, mismatch)
        assertTrue(h.heartRates.isEmpty())
    }

    @Test
    fun onlyTheFirstHeartRateOfAWorkoutIsLogged() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))

        h.tracker.receive(watch, h.heartRate(1L, 100.0))
        h.tracker.receive(watch, h.heartRate(1L, 101.0))
        h.tracker.receive(watch, h.heartRate(1L, 102.0))

        assertEquals(1, h.logs.count { "heart rate" in it.second })
        assertEquals(listOf(100, 101, 102), h.heartRates)
    }

    @Test
    fun heartRateIgnoredForAConnectedStrapIsLogged() = runTest {
        val h = harness()
        h.strapConnected = true
        h.tracker.workoutStarted(1L)

        h.tracker.receive(Session("watch"), h.heartRate(1L, 100.0))

        assertTrue(h.logs.any { "strap is connected" in it.second })
    }

    @Test
    fun aWatchThatNeverRepliesIsLoggedAndShownAsFailed() = runTest {
        val h = harness()
        h.tracker.workoutStarted(1L)
        assertEquals(WatchLinkState.Connecting, h.tracker.state.value)

        advanceTimeBy(WATCH_REPLY_TIMEOUT_MS + 1)
        runCurrent()

        assertTrue(h.warnings().single().startsWith("No message from the Apple Watch for workout 1"))
        assertIs<WatchLinkState.Failed>(h.tracker.state.value)
    }

    @Test
    fun aReplyBeforeTheTimeoutConnectsAndLogsNoWarning() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))

        // The recording watch sends a heartbeat every 10 s.
        repeat(7) {
            advanceTimeBy(10_000)
            runCurrent()
            h.tracker.receive(watch, h.alive(1L))
        }

        assertEquals(WatchLinkState.Connected, h.tracker.state.value)
        assertTrue(h.warnings().isEmpty())
        assertEquals(listOf(1L), h.launched)
    }

    @Test
    fun connectWatchRelaunchesTheRunningWorkoutWithTheSameId() = runTest {
        val h = harness()
        assertFalse(h.tracker.relaunch(), "no workout: the caller starts one")

        h.tracker.workoutStarted(3L)
        h.tracker.launchFailed(3L, attempt = 1, reason = "not reachable")
        assertEquals(WatchLinkState.Failed("not reachable"), h.tracker.state.value)

        assertTrue(h.tracker.relaunch())
        assertEquals(listOf(3L, 3L), h.launched)
        assertEquals(WatchLinkState.Connecting, h.tracker.state.value)
        assertFalse(h.tracker.isCurrentAttempt(3L, 1), "the first launch is superseded")
        h.tracker.receive(Session("watch"), h.started(3L))
        assertEquals(WatchLinkState.Connected, h.tracker.state.value)
        h.tracker.launchFailed(3L, attempt = 1, reason = "late failure of the first launch")
        assertEquals(WatchLinkState.Connected, h.tracker.state.value)

        h.tracker.workoutEnded(3L)
        assertEquals(WatchLinkState.Idle, h.tracker.state.value)
    }

    @Test
    fun watchErrorsAreLoggedAndShown() = runTest {
        val h = harness()
        h.tracker.workoutStarted(1L)

        h.tracker.receive(Session("watch"), WatchWorkoutMessage(workoutId = 1L, watchError = "Workout collection failed to start"))

        assertTrue(h.warnings().any { "Workout collection failed to start" in it })
        assertEquals(WatchLinkState.Failed("Workout collection failed to start"), h.tracker.state.value)
    }

    @Test
    fun losingTheMirrorDuringAWorkoutIsLoggedAndShown() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))

        h.tracker.detach(watch, "disconnected: out of range")

        assertTrue(h.warnings().any { "disconnected: out of range" in it })
        assertIs<WatchLinkState.Failed>(h.tracker.state.value)
    }

    @Test
    fun aReusedIdIsNeverSentAQueuedEnd() = runTest {
        val h = harness()
        h.tracker.workoutStarted(1L)
        h.tracker.workoutEnded(1L)

        h.tracker.workoutStarted(1L)
        h.tracker.handedOff(Session("watch"))

        assertTrue(h.ends().isEmpty())
    }

    @Test
    fun aBufferedHeartRateCannotMarkAFailedLaunchConnected() = runTest {
        val h = harness()
        h.tracker.workoutStarted(1L)
        h.tracker.launchFailed(1L, attempt = 1, reason = "not reachable")

        h.tracker.receive(Session("watch"), h.heartRate(1L, 90.0, ageMs = WATCH_HR_MAX_AGE_MS + 1))

        assertIs<WatchLinkState.Failed>(h.tracker.state.value)
    }

    @Test
    fun aRecoveringWorkoutSendsItsDeadlineToTheWatchOncePerSession() = runTest {
        val h = harness()
        val watch = Session("watch")
        val reconnected = Session("reconnected")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))

        h.tracker.workoutRecovering(1L, endsAtMs = 5_000_000L)
        val recoveryStart = h.clock
        h.tracker.receive(watch, h.heartRate(1L, 120.0))
        h.clock += 45_000
        h.tracker.receive(reconnected, h.heartRate(1L, 118.0))
        h.tracker.workoutRecovering(2L, endsAtMs = 9L) // another workout: ignored

        val deadlines = h.sent.filter { it.second.endAtMs != null }.map { Triple(it.first, it.second.endAtMs, it.second.recoveryStartedAtMs) }
        // A watch reconnecting mid-recovery keeps counting from when the recovery began.
        assertEquals(listOf(Triple("watch", 5_000_000L, recoveryStart), Triple("reconnected", 5_000_000L, recoveryStart)), deadlines)
    }

    // ---- A watch workout lost mid-workout (2026-12-07: watch went idle between exercises, phone still said connected) ----

    /** Runs until the automatic relaunch is due. */
    private fun TestScope.afterRelaunchDelay() {
        advanceTimeBy(WATCH_AUTO_RELAUNCH_DELAY_MS + 1)
        runCurrent()
    }

    @Test
    fun aWatchThatGoesSilentMidWorkoutIsShownStoppedAndRelaunchedForTheSameWorkout() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))
        h.tracker.receive(watch, h.heartRate(1L, 120.0))

        // The watch workout stopped and HealthKit told the phone nothing.
        advanceTimeBy(WATCH_SILENCE_MS + 1)
        runCurrent()
        assertEquals(WatchLinkState.Failed("watch stopped responding"), h.tracker.state.value)
        assertTrue(h.warnings().any { "No message from the Apple Watch for workout 1" in it })
        assertEquals(listOf(1L), h.launched, "the relaunch waits in case the session is only reconnecting")

        afterRelaunchDelay()
        assertEquals(listOf(1L, 1L), h.launched, "the same Phoenix workout, not a new one")
        assertEquals(WatchLinkState.Connecting, h.tracker.state.value)

        val restarted = Session("restarted")
        h.tracker.handedOff(restarted)
        h.tracker.receive(restarted, h.started(1L))
        h.tracker.receive(restarted, h.heartRate(1L, 118.0))
        assertEquals(WatchLinkState.Connected, h.tracker.state.value)
        assertEquals(listOf(120, 118), h.heartRates)
        assertTrue(h.ends().isEmpty(), "nothing tells the watch to end: the workout is still running")
    }

    @Test
    fun aLateMessageFromAnEndedSessionDoesNotShowTheWatchConnected() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))

        h.tracker.detach(watch, "ended", final = true)
        // Sent before the watch stopped, delivered after the state change.
        h.tracker.receive(watch, h.heartRate(1L, 130.0))
        h.tracker.receive(watch, h.alive(1L))

        assertEquals(WatchLinkState.Failed("watch session ended"), h.tracker.state.value)
        assertTrue(h.heartRates.isEmpty())
        assertFalse(h.tracker.isRetained(watch))
        afterRelaunchDelay()
        assertEquals(listOf(1L, 1L), h.launched)
    }

    @Test
    fun aWatchThatEndsItsWorkoutItselfIsRelaunched() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))

        h.tracker.receive(watch, h.endedOnWatch(1L, "failed: session interrupted"))
        assertIs<WatchLinkState.Failed>(h.tracker.state.value)
        h.tracker.receive(watch, h.heartRate(1L, 125.0)) // its last sample, after the report
        assertIs<WatchLinkState.Failed>(h.tracker.state.value)

        afterRelaunchDelay()
        assertEquals(listOf(1L, 1L), h.launched)
    }

    @Test
    fun endingTheWorkoutOnTheWatchIsShownButNotUndone() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))

        h.tracker.receive(watch, h.endedOnWatch(1L, WATCH_ENDED_BY_USER))
        h.tracker.detach(watch, "ended", final = true)
        afterRelaunchDelay()

        assertEquals(WatchLinkState.Failed("ended on the watch"), h.tracker.state.value)
        assertEquals(listOf(1L), h.launched)
        assertTrue(h.tracker.relaunch(), "Retry still launches it")
        assertEquals(listOf(1L, 1L), h.launched)
    }

    @Test
    fun aSessionThatReconnectsBeforeTheRelaunchIsKept() = runTest {
        val h = harness()
        val watch = Session("watch")
        val reconnected = Session("reconnected")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))

        h.tracker.detach(watch, "disconnected: out of range")
        h.tracker.handedOff(reconnected)
        h.tracker.receive(reconnected, h.heartRate(1L, 110.0))
        afterRelaunchDelay()

        assertEquals(WatchLinkState.Connected, h.tracker.state.value)
        assertEquals(listOf(1L), h.launched)
    }

    @Test
    fun aQueuedSampleOnADisconnectedSessionDoesNotCancelTheRelaunch() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))

        h.tracker.detach(watch, "disconnected")
        h.tracker.receive(watch, h.heartRate(1L, 110.0))
        h.tracker.receive(watch, h.alive(1L))
        assertIs<WatchLinkState.Failed>(h.tracker.state.value)
        afterRelaunchDelay()
        assertEquals(listOf(1L, 1L), h.launched)

        // Even a delayed `started` on the invalidated object is ignored; HealthKit hands it over again on reconnection.
        h.tracker.receive(watch, h.started(1L))
        assertIs<WatchLinkState.Connecting>(h.tracker.state.value)
        h.tracker.handedOff(watch)
        h.tracker.receive(watch, h.started(1L))
        assertEquals(WatchLinkState.Connected, h.tracker.state.value)
    }

    @Test
    fun aLateUserEndFromTheOriginalSessionDoesNotStopTheReplacementsRelaunch() = runTest {
        val h = harness()
        val original = Session("original")
        val replacement = Session("replacement")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(original, h.started(1L))
        h.tracker.detach(original, "failed: interrupted", final = true)
        afterRelaunchDelay()
        h.tracker.handedOff(replacement)
        h.tracker.receive(replacement, h.started(1L))
        h.tracker.detach(replacement, "disconnected") // no mirror now

        h.tracker.receive(original, h.endedOnWatch(1L, WATCH_ENDED_BY_USER))
        afterRelaunchDelay()

        assertEquals(listOf(1L, 1L, 1L), h.launched, "the replacement is still relaunched")
    }

    @Test
    fun aHeartbeatTellsThePhoneTheWatchReportsItsStateWhenStartedWasLost() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, WatchWorkoutMessage(workoutId = 1L, alive = true, heartbeat = true))
        assertEquals(WatchLinkState.Connected, h.tracker.state.value)

        advanceTimeBy(WATCH_SILENCE_MS + 1)
        runCurrent()
        assertEquals(WatchLinkState.Failed("watch stopped responding"), h.tracker.state.value)
    }

    @Test
    fun theUsersEndReportedAfterTheSessionEndedStillCancelsTheRelaunch() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))

        h.tracker.detach(watch, "ended", final = true) // HealthKit's state change overtook the report
        h.tracker.receive(watch, h.endedOnWatch(1L, WATCH_ENDED_BY_USER))
        afterRelaunchDelay()

        assertEquals(WatchLinkState.Failed("ended on the watch"), h.tracker.state.value)
        assertEquals(listOf(1L), h.launched)
    }

    @Test
    fun theUsersEndCancelsARelaunchQueuedBySilence() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))
        advanceTimeBy(WATCH_SILENCE_MS + 1)
        runCurrent()

        h.tracker.receive(watch, h.endedOnWatch(1L, WATCH_ENDED_BY_USER))
        afterRelaunchDelay()

        assertEquals(listOf(1L), h.launched)
        assertEquals(WatchLinkState.Failed("ended on the watch"), h.tracker.state.value)
    }

    @Test
    fun aLateEndReportFromAnEarlierSessionLeavesTheReplacementRecording() = runTest {
        val h = harness()
        val old = Session("old")
        val replacement = Session("replacement")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(old, h.started(1L))
        h.tracker.detach(old, "failed: interrupted", final = true)
        afterRelaunchDelay()
        h.tracker.handedOff(replacement)
        h.tracker.receive(replacement, h.started(1L))

        h.tracker.receive(old, h.endedOnWatch(1L, "failed: interrupted"))

        assertEquals(WatchLinkState.Connected, h.tracker.state.value)
        // The replacement is still watched for silence.
        advanceTimeBy(WATCH_SILENCE_MS + 1)
        runCurrent()
        assertEquals(WatchLinkState.Failed("watch stopped responding"), h.tracker.state.value)
    }

    @Test
    fun relaunchesArePhoenixsOwnOnlyWhenAutomatic() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))
        h.tracker.detach(watch, "ended", final = true)
        afterRelaunchDelay()
        assertEquals(listOf(2), h.automaticLaunches)

        h.tracker.relaunch()
        assertEquals(listOf(2), h.automaticLaunches, "Retry is the user's")
    }

    @Test
    fun anAutomaticRelaunchStillWaitingForTheWatchIsDroppedWhenTheRecoveryStarts() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))
        h.tracker.detach(watch, "ended", final = true)
        afterRelaunchDelay()
        val automatic = h.automaticLaunches.single()
        assertTrue(h.tracker.isCurrentAttempt(1L, automatic))

        h.tracker.workoutRecovering(1L, endsAtMs = h.clock + 360_000L)

        assertFalse(h.tracker.isCurrentAttempt(1L, automatic), "checked again before the watch is launched")
        assertIs<WatchLinkState.Failed>(h.tracker.state.value)
    }

    @Test
    fun aRelaunchQueuedJustBeforeEndDoesNotFireDuringTheRecovery() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))
        h.tracker.detach(watch, "disconnected")

        h.tracker.workoutRecovering(1L, endsAtMs = h.clock + 360_000L)
        afterRelaunchDelay()

        assertEquals(listOf(1L), h.launched)
    }

    @Test
    fun anOlderWatchAppWithoutHeartbeatsIsNeitherTimedOutNorRelaunched() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L, heartbeat = false))

        advanceTimeBy(WATCH_SILENCE_MS * 3)
        runCurrent()
        assertEquals(WatchLinkState.Connected, h.tracker.state.value, "a heart-rate pause is not silence for it")

        h.tracker.detach(watch, "ended", final = true)
        afterRelaunchDelay()
        assertIs<WatchLinkState.Failed>(h.tracker.state.value)
        assertEquals(listOf(1L), h.launched, "it cannot say whether the user ended it: Retry only")
    }

    @Test
    fun automaticRelaunchesAreBoundedThenRetryIsOffered() = runTest {
        val h = harness()
        h.tracker.workoutStarted(1L)
        repeat(WATCH_AUTO_RELAUNCH_LIMIT + 1) { n ->
            val watch = Session("watch$n")
            h.tracker.receive(watch, h.started(1L))
            h.tracker.detach(watch, "failed: interrupted", final = true)
            afterRelaunchDelay()
        }

        assertEquals(1 + WATCH_AUTO_RELAUNCH_LIMIT, h.launched.size)
        assertIs<WatchLinkState.Failed>(h.tracker.state.value)
        assertTrue(h.warnings().any { "not relaunching automatically" in it })

        // Retry starts a fresh allowance.
        assertTrue(h.tracker.relaunch())
        val watch = Session("retried")
        h.tracker.receive(watch, h.started(1L))
        h.tracker.detach(watch, "ended", final = true)
        afterRelaunchDelay()
        assertEquals(3 + WATCH_AUTO_RELAUNCH_LIMIT, h.launched.size)
    }

    @Test
    fun aWatchLostDuringTheRecoveryIsNotRelaunched() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))
        h.tracker.workoutRecovering(1L, endsAtMs = h.clock + 360_000L)

        h.tracker.detach(watch, "ended", final = true)
        afterRelaunchDelay()

        assertIs<WatchLinkState.Failed>(h.tracker.state.value)
        assertEquals(listOf(1L), h.launched)
    }

    @Test
    fun endingThePhoenixWorkoutCancelsAPendingRelaunchAndTheSilenceWatch() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(1L)
        h.tracker.receive(watch, h.started(1L))
        h.tracker.detach(watch, "disconnected")

        h.tracker.workoutEnded(1L)
        advanceTimeBy(WATCH_SILENCE_MS + WATCH_AUTO_RELAUNCH_DELAY_MS)
        runCurrent()

        assertEquals(listOf(1L), h.launched)
        assertEquals(WatchLinkState.Idle, h.tracker.state.value)
    }

    // ---- Set progress ----

    private fun progress(reps: Int) =
        WatchSetProgress(v = WATCH_SET_PROGRESS_VERSION, phase = WatchSetPhase.LIFTING, exercise = "Bench Press", reps = reps)

    private fun Harness.progressSent() = sent.mapNotNull { (name, message) -> message.set?.let { Triple(name, message.workoutId, it.reps) } }

    @Test
    fun setProgressGoesToTheRecordingWatchAsItsOwnMessage() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(3L)
        h.tracker.receive(watch, h.started(3L))

        h.tracker.setProgress(progress(reps = 4))

        val message = h.sent.single { it.second.set != null }.second
        assertEquals(WatchWorkoutMessage(workoutId = 3L, set = progress(reps = 4), startedAtMs = 1_000_000L), message)
    }

    @Test
    fun setProgressBeforeTheWatchRecordsIsSentWhenItFirstSpeaksAndAgainWithEachHeartbeat() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.setProgress(progress(reps = 0))
        h.tracker.workoutStarted(3L)
        h.tracker.setProgress(progress(reps = 1))
        assertTrue(h.progressSent().isEmpty(), "no mirror yet")

        h.tracker.receive(watch, h.started(3L))
        h.tracker.receive(watch, h.heartRate(3L, 110.0))
        assertEquals(listOf(Triple("watch", 3L, 1)), h.progressSent(), "heart rate alone does not resend")

        h.tracker.receive(watch, h.alive(3L)) // a lost send is repaired within one heartbeat
        assertEquals(listOf(Triple("watch", 3L, 1), Triple("watch", 3L, 1)), h.progressSent())
    }

    @Test
    fun aRelaunchedOrReplacementWatchGetsTheLatestSetProgressAgain() = runTest {
        val h = harness()
        val first = Session("first")
        val second = Session("second")
        h.tracker.workoutStarted(3L)
        h.tracker.receive(first, h.started(3L))
        h.tracker.setProgress(progress(reps = 2))

        h.tracker.receive(first, h.started(3L)) // relaunched with the same id: its screen state is gone
        h.tracker.receive(second, h.started(3L))
        h.tracker.receive(second, h.heartRate(3L, 120.0))

        assertEquals(listOf(Triple("first", 3L, 2), Triple("first", 3L, 2), Triple("second", 3L, 2)), h.progressSent())
    }

    @Test
    fun setProgressIsNeverSentForAnEndedWorkout() = runTest {
        val h = harness()
        val watch = Session("watch")
        h.tracker.workoutStarted(3L)
        h.tracker.receive(watch, h.started(3L))
        h.tracker.workoutEnded(3L)

        h.tracker.setProgress(progress(reps = 5))
        h.tracker.receive(watch, h.alive(3L))

        assertTrue(h.progressSent().isEmpty())
    }

    @Test
    fun aNewWorkoutSendsTheCurrentSetProgressToItsWatch() = runTest {
        val h = harness()
        h.tracker.workoutStarted(3L)
        h.tracker.receive(Session("first"), h.started(3L))
        h.tracker.setProgress(progress(reps = 6))
        h.tracker.workoutEnded(3L)

        h.tracker.workoutStarted(4L)
        h.tracker.receive(Session("second"), h.started(4L))

        assertEquals(listOf(Triple("first", 3L, 6), Triple("second", 4L, 6)), h.progressSent())
    }
}
