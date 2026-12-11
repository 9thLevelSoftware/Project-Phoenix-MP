package com.devil.phoenixproject.data.ble

import com.juul.kable.State
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

class ConnectAttemptTraceTest {
    @Test
    fun noStageUntilKableStartsLinkSetup() {
        val trace = ConnectAttemptTrace(startedAtMs = 1_000)
        trace.record(State.Disconnected(), 1_010)
        trace.record(State.Disconnecting, 1_020)
        assertNull(trace.furthest())
        assertEquals("link=-; services=-; observes=-; connected=-; elapsedMs=500", trace.describe(1_500))
    }

    @Test
    fun recordsFirstEntryIntoEachStageAndToleratesSkippedStages() {
        val trace = ConnectAttemptTrace(startedAtMs = 1_000)
        trace.record(State.Connecting.Bluetooth, 1_000)
        trace.record(State.Connecting.Bluetooth, 1_300)
        trace.record(State.Connecting.Services, 1_400)
        assertEquals(ConnectAttemptTrace.Stage.SERVICES, trace.furthest())

        // A conflated state flow can skip Observes; Connected is still the furthest stage.
        trace.record(State.Connected(CoroutineScope(Job())), 2_000)
        assertEquals(ConnectAttemptTrace.Stage.CONNECTED, trace.furthest())
        assertEquals(
            "link=+0ms; services=+400ms; observes=-; connected=+1000ms; elapsedMs=1200",
            trace.describe(2_200),
        )
    }
}
