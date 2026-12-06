package com.devil.phoenixproject.presentation.integrations

import com.devil.phoenixproject.data.integration.WatchCompanionState
import com.devil.phoenixproject.data.integration.fitnesshub.FitnessHubStatus
import com.devil.phoenixproject.data.integration.routinefeed.RoutineFeedError
import com.devil.phoenixproject.data.integration.routinefeed.RoutineFeedStatus
import com.devil.phoenixproject.domain.model.ConnectionStatus
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MyIntegrationsStatusTest {
    private val zone = TimeZone.of("America/Los_Angeles")
    private val now = at(2026, 12, 5, 15, 30)

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime(y, mo, d, h, mi).toInstant(zone).toEpochMilliseconds()

    @Test
    fun relativeTimes() {
        assertEquals("just now", MyIntegrationsStatus.whenText(now - 20_000, now, zone))
        assertEquals("12 min ago", MyIntegrationsStatus.whenText(now - 12 * 60_000, now, zone))
        assertEquals("today 9:05 AM", MyIntegrationsStatus.whenText(at(2026, 12, 5, 9, 5), now, zone))
        assertEquals("today 12:00 PM", MyIntegrationsStatus.whenText(at(2026, 12, 5, 12, 0), now, zone))
        assertEquals("yesterday 11:45 PM", MyIntegrationsStatus.whenText(at(2026, 12, 4, 23, 45), now, zone))
        assertEquals("Nov 28", MyIntegrationsStatus.whenText(at(2026, 11, 28, 7, 0), now, zone))
    }

    @Test
    fun fitnessHub() {
        fun line(s: FitnessHubStatus) = MyIntegrationsStatus.fitnessHub(s, now, zone)
        assertEquals(StatusLine("Not set up", StatusTone.NEUTRAL), line(FitnessHubStatus()))
        assertEquals(StatusLine("Not sent yet", StatusTone.NEUTRAL), line(FitnessHubStatus(configured = true)))
        assertEquals(
            StatusLine("Sent today 9:05 AM", StatusTone.OK),
            line(FitnessHubStatus(configured = true, lastSuccessMs = at(2026, 12, 5, 9, 5))),
        )
        // One miss stays quiet; two in a row show the error.
        val sent = FitnessHubStatus(configured = true, lastSuccessMs = at(2026, 12, 5, 9, 5), lastError = "Hub unreachable")
        assertEquals(StatusTone.OK, line(sent.copy(consecutiveFailures = 1)).tone)
        assertEquals(StatusLine("Failing: Hub unreachable", StatusTone.ERROR), line(sent.copy(consecutiveFailures = 2)))
        assertEquals("Sending…", line(sent.copy(sending = true)).text)
    }

    @Test
    fun routineFeed() {
        fun line(s: RoutineFeedStatus) = MyIntegrationsStatus.routineFeed(s, now, zone)
        val checked = RoutineFeedStatus(configured = true, lastCheckMs = now - 5 * 60_000)
        assertEquals("Not set up", line(RoutineFeedStatus()).text)
        assertEquals("Not checked yet", line(RoutineFeedStatus(configured = true)).text)
        assertEquals(StatusLine("Checked 5 min ago · up to date", StatusTone.OK), line(checked))
        assertEquals("Checked 5 min ago · 1 routine updated", line(checked.copy(routinesUpdated = 1)).text)
        assertEquals("Checked 5 min ago · 3 routines updated", line(checked.copy(routinesUpdated = 3)).text)
        assertEquals(
            StatusLine("Couldn't reach GitHub 5 min ago", StatusTone.WARNING),
            line(checked.copy(lastError = RoutineFeedError.OFFLINE_OR_GITHUB)),
        )
        assertEquals(StatusTone.ERROR, line(checked.copy(lastError = RoutineFeedError.CONFIGURATION)).tone)
        assertEquals("Checking…", line(checked.copy(syncing = true)).text)
        assertEquals(
            StatusLine("Checked 5 min ago · 1 file couldn't be imported", StatusTone.WARNING),
            line(checked.copy(routinesUpdated = 2, rejectedFiles = 1)),
        )
        assertEquals("Checked 5 min ago · 2 files couldn't be imported", line(checked.copy(rejectedFiles = 2)).text)
        // A failed check outranks an earlier rejection.
        assertEquals(StatusTone.ERROR, line(checked.copy(rejectedFiles = 1, lastError = RoutineFeedError.FAILED)).tone)
    }

    @Test
    fun health() {
        assertEquals("Off", MyIntegrationsStatus.health(null, null).text)
        assertEquals("Off", MyIntegrationsStatus.health(ConnectionStatus.DISCONNECTED, true).text)
        // Not "on" until the OS confirms write access.
        assertEquals("Checking…", MyIntegrationsStatus.health(ConnectionStatus.CONNECTED, null).text)
        assertEquals(StatusTone.OK, MyIntegrationsStatus.health(ConnectionStatus.CONNECTED, true).tone)
        assertEquals(StatusTone.WARNING, MyIntegrationsStatus.health(ConnectionStatus.CONNECTED, false).tone)
        assertEquals(StatusTone.WARNING, MyIntegrationsStatus.health(ConnectionStatus.ERROR, true).tone)
    }

    @Test
    fun watch() {
        assertNull(MyIntegrationsStatus.watch(WatchCompanionState.UNSUPPORTED))
        assertEquals("No watch paired", MyIntegrationsStatus.watch(WatchCompanionState.NO_WATCH)?.text)
        assertEquals(StatusTone.WARNING, MyIntegrationsStatus.watch(WatchCompanionState.UNAVAILABLE)?.tone)
        assertEquals(StatusTone.WARNING, MyIntegrationsStatus.watch(WatchCompanionState.APP_NOT_INSTALLED)?.tone)
        assertEquals(StatusTone.OK, MyIntegrationsStatus.watch(WatchCompanionState.READY)?.tone)
    }
}
