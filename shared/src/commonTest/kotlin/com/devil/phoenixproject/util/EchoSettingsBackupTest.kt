package com.devil.phoenixproject.util

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Restore marks Echo settings as recorded only when the backup actually carries them. */
class EchoSettingsBackupTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun session(extra: String) = json.decodeFromString(
        WorkoutSessionBackup.serializer(),
        """{"id":"s1","timestamp":1,"mode":"Echo","targetReps":8,"weightPerCableKg":20.0,""" +
            """"progressionKg":0.0,"duration":1000,"totalReps":8,"warmupReps":0,"workingReps":8,""" +
            """"isJustLift":false,"stopAtTop":false$extra}""",
    )

    @Test
    fun flagWithBothSettingsIsTrusted() {
        val backup = session(""","eccentricLoad":130,"echoLevel":3,"echoSettingsRecorded":true""")
        assertTrue(backup.hasTrustedEchoSettings())
    }

    @Test
    fun flagWithMissingSettingsIsNotTrusted() {
        val noLevel = session(""","eccentricLoad":130,"echoSettingsRecorded":true""")
        assertNull(noLevel.echoLevel)
        assertFalse(noLevel.hasTrustedEchoSettings())

        val noLoad = session(""","echoLevel":3,"echoSettingsRecorded":true""")
        assertNull(noLoad.eccentricLoad)
        assertFalse(noLoad.hasTrustedEchoSettings())

        val neither = session(""","echoSettingsRecorded":true""")
        assertFalse(neither.hasTrustedEchoSettings())
    }

    @Test
    fun clampedEccentricLoadIsNotTrusted() {
        val backup = session(""","eccentricLoad":400,"echoLevel":3,"echoSettingsRecorded":true""")
        assertFalse(backup.hasTrustedEchoSettings())
    }

    @Test
    fun echoLevelOutsideTheTrainersLevelsIsNotTrusted() {
        assertFalse(session(""","eccentricLoad":130,"echoLevel":99,"echoSettingsRecorded":true""").hasTrustedEchoSettings())
        assertFalse(session(""","eccentricLoad":130,"echoLevel":-1,"echoSettingsRecorded":true""").hasTrustedEchoSettings())
        assertFalse(session(""","eccentricLoad":130,"echoLevel":4,"echoSettingsRecorded":true""").hasTrustedEchoSettings())
        for (level in 0..3) {
            assertTrue(
                session(""","eccentricLoad":130,"echoLevel":$level,"echoSettingsRecorded":true""").hasTrustedEchoSettings(),
                "level $level",
            )
        }
    }

    @Test
    fun legacyBackupWithoutTheFlagIsNotTrusted() {
        val backup = session(""","eccentricLoad":130,"echoLevel":3""")
        assertFalse(backup.echoSettingsRecorded)
        assertFalse(backup.hasTrustedEchoSettings())
    }

    @Test
    fun exportedSessionRoundTripsTheSettings() {
        val backup = session(""","eccentricLoad":120,"echoLevel":2,"echoSettingsRecorded":true""")
        val decoded = json.decodeFromString(
            WorkoutSessionBackup.serializer(),
            json.encodeToString(WorkoutSessionBackup.serializer(), backup),
        )
        assertEquals(120, decoded.eccentricLoad)
        assertEquals(2, decoded.echoLevel)
        assertTrue(decoded.hasTrustedEchoSettings())
    }
}
