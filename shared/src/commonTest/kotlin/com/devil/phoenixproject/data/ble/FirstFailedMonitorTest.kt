package com.devil.phoenixproject.data.ble

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.*

class FirstFailedMonitorTest {
    @Test fun waitingReadKeepsLongestOverlapNotJustCurrentHolder() = runTest {
        var now = 0L
        val diagnostics = BleFirstLossDiagnostics { now }
        val a = diagnostics.beginAttempt()
        val queue = BleOperationQueue().also { it.attempt = a }
        val generation = Any(); val read = Any()
        val firstRelease = CompletableDeferred<Unit>()
        val secondRelease = CompletableDeferred<Unit>()
        a.monitor(generation)
        val first = launch(start = CoroutineStart.UNDISPATCHED) { queue.tracked(QueueHolder.HEURISTIC) { firstRelease.await() } }
        now = 1
        a.schedule(generation, read, a.readRevision(generation))
        val second = launch(start = CoroutineStart.UNDISPATCHED) { queue.tracked(QueueHolder.DIAGNOSTIC) { secondRelease.await() } }
        now = 21; firstRelease.complete(Unit); first.join()
        assertNull(withTimeoutOrNull(5) { queue.tracked(QueueHolder.MONITOR, read) { error("not admitted") } })
        now = 26; a.timeout(); a.freeze(read, null)
        secondRelease.complete(Unit); second.join()
        repeat(200) { a.error(IllegalArgumentException()); a.freeze(Any(), IllegalArgumentException()) }
        a.accept(a.snapshot(500)!!)
        val failure = diagnostics.export().single().firstFailedMonitor!!
        assertEquals(MonitorPhase.WAITING_ADMISSION, failure.phase)
        assertEquals("timeout", failure.kind)
        assertEquals(QueueHolder.HEURISTIC, failure.longestHolder)
        assertEquals(20L, failure.overlapMs)
        assertEquals(QueueHolder.DIAGNOSTIC, failure.ownerAtFailure)
    }

    @Test fun successfulInnerReturnSurvivesOuterTimeoutAndRelease() = runTest {
        val d = BleFirstLossDiagnostics { testScheduler.currentTime }; val a = d.beginAttempt()
        val q = BleOperationQueue().also { it.attempt = a }; val g = Any(); val t = Any()
        a.monitor(g)
        withTimeoutOrNull(5) {
            q.monitorRead(a, g, t, a.readRevision(g)) { byteArrayOf(1) }
            awaitCancellation()
        }
        a.timeout(); a.freeze(t, null); a.accept(a.snapshot(50)!!)
        val failed = d.latest()!!.firstFailedMonitor!!
        assertEquals(MonitorPhase.RETURNED_UNPUBLISHED, failed.phase)
        assertNotNull(failed.returnedUptimeMs); assertNull(failed.publishedUptimeMs)
    }

    @Test fun rejectedEmissionDoesNotCreateFailureAndSuccessClearsPreviousStreak() {
        val d = BleFirstLossDiagnostics { 10L }; val a = d.beginAttempt(); val g = Any(); val t = Any()
        a.monitor(g); a.schedule(g, t, a.readRevision(g)); a.timeout(); a.freeze(t, null)
        val next = Any(); a.schedule(g, next, a.readRevision(g)); a.enter(QueueHolder.MONITOR, next)
        a.returned(next); a.leave(); a.observedSuccess(next, 15); a.outcome(next, MetricOutcome.NOT_EMITTED); a.retire(next)
        assertNull(a.snapshot(16)!!.record.firstFailedMonitor)
        a.discardPending(); a.schedule(g, t, a.readRevision(g)); a.timeout(); a.freeze(t, null)
        val failure = a.snapshot(20)!!.record.firstFailedMonitor!!
        assertNull(failure.lastPublicationUptimeMs); assertEquals(10L, failure.lastSuccessUptimeMs)
        assertEquals("NOT_EMITTED", failure.progress?.marker)
    }

    @Test fun retiredReadCannotAdvanceNewReadAfterClearDisableOrReplacement() {
        for (reset in listOf("clear", "disable", "replace")) {
            val d = BleFirstLossDiagnostics { 7L }; val a = d.beginAttempt(); var g = Any(); val old = Any()
            a.monitor(g); val revision = a.readRevision(g); a.schedule(g, old, revision)
            when (reset) { "clear" -> d.clear(); "disable" -> { d.setEnabled(false); d.setEnabled(true) }; else -> { g = Any(); a.monitor(g) } }
            val t = Any(); a.schedule(g, t, a.readRevision(g)); a.returned(old); a.outcome(old, MetricOutcome.PUBLISHED); a.retire(old)
            a.timeout(); a.freeze(t, null); val f = a.snapshot(20)!!.record.firstFailedMonitor!!
            assertNull(f.returnedUptimeMs); assertNull(f.lastPublicationUptimeMs); assertNull(f.progress)
        }
    }

    @Test fun retryCannotInheritPreviousGateOrNativeBoundaries() {
        var now = 1L; val d = BleFirstLossDiagnostics { now++ }; val a = d.beginAttempt(); val first = Any(); val retry = Any()
        a.invocation(first); a.connected(first); a.enumerated(first); a.invocation(retry); a.gateReady(first); a.enumerated(first)
        a.connected(retry); a.loss(BleLossSource.PERIPHERAL, 100)
        val r = d.export().single(); val s = r.setup!!
        assertNull(r.firstFailedMonitor); assertNull(s.nativeDidConnectUptimeMs); assertNull(s.nativeDiscoveryCompleteUptimeMs)
        assertNull(s.servicesEnumeratedUptimeMs); assertNull(s.invocationToReadyMs); assertEquals(4L, s.invocationUptimeMs); assertEquals(5L, s.kableConnectedUptimeMs)
    }

    @Test fun absentOrContradictoryBoundariesAreUnknown() {
        for (contradictory in listOf(false, true)) {
            val d = BleFirstLossDiagnostics { 2L }; val a = d.beginAttempt(); val g = Any(); val t = Any()
            a.monitor(g)
            if (contradictory) { a.schedule(g, t, a.readRevision(g)); a.returned(t) }
            d.lifecycle("app_background"); a.timeout(); a.freeze(t, null); a.accept(a.snapshot(10)!!)
            val f = d.export().single().firstFailedMonitor!!
            assertEquals(MonitorPhase.UNKNOWN, f.phase); assertEquals(Observation("app_background", 2L), f.lifecycle)
        }
    }

    @Test fun unobservedHolderAcrossSettingsClearIsNotReportedAsOther() = runTest {
        val d = BleFirstLossDiagnostics { 1L }; val a = d.beginAttempt(); val g = Any(); val t = Any()
        val q = BleOperationQueue().also { it.attempt = a }; a.monitor(g)
        val release = CompletableDeferred<Unit>()
        val blocker = launch(start = CoroutineStart.UNDISPATCHED) { q.withLock { release.await() } }
        d.clear()
        withTimeoutOrNull(5) { q.monitorRead(a, g, t, a.readRevision(g)) { error("not admitted") } }
        a.timeout(); a.freeze(t, null); val failure = a.snapshot(10)!!.record.firstFailedMonitor!!
        assertEquals(MonitorPhase.UNKNOWN, failure.phase); assertNull(failure.longestHolder)
        release.complete(Unit); blocker.join()
    }
}
