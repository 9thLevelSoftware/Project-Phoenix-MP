package com.devil.phoenixproject.data.integration.intervals

import com.devil.phoenixproject.domain.model.WorkoutSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A staged completion replays from its journal payload. The payload must carry
 * [WorkoutSession.echoSettingsRecorded], or a replayed Echo set loses its level in exports.
 */
class CompletionJournalEchoSettingsTest {

    private fun write(recorded: Boolean) = PendingChildWrite(
        session = WorkoutSession(
            id = "session-echo",
            timestamp = 1_000L,
            mode = "Echo",
            echoLevel = 3,
            eccentricLoad = 130,
            echoSettingsRecorded = recorded,
            profileId = "p1",
        ),
        metrics = emptyList(),
        completedSet = null,
        repMetrics = emptyList(),
        repBiomechanics = emptyList(),
    )

    @Test
    fun recordedFlagSurvivesTheJournalRoundTrip() {
        val decoded = assertNotNull(CompletionJournalCodec.decode(CompletionJournalCodec.encode(write(true))))
        assertTrue(decoded.session.echoSettingsRecorded)
        assertEquals(3, decoded.session.echoLevel)
        assertEquals(130, decoded.session.eccentricLoad)

        val unrecorded = assertNotNull(CompletionJournalCodec.decode(CompletionJournalCodec.encode(write(false))))
        assertFalse(unrecorded.session.echoSettingsRecorded)
    }

    @Test
    fun journalWrittenBeforeTheFlagStillDecodesAsUnrecorded() {
        val current = CompletionJournalCodec.encode(write(true))
        val legacy = current.replace(",\"echoSettingsRecorded\":true", "")
        assertFalse(legacy.contains("echoSettingsRecorded"), "fixture must drop the field")
        val decoded = assertNotNull(CompletionJournalCodec.decode(legacy))
        assertFalse(decoded.session.echoSettingsRecorded)
        assertEquals(3, decoded.session.echoLevel)
    }
}
