package com.devil.phoenixproject.util

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import com.devil.phoenixproject.data.preferences.InMemoryPendingProfileDeletionStore
import com.devil.phoenixproject.data.preferences.SettingsProfileLocalSafetyStore
import com.devil.phoenixproject.data.repository.SqlDelightGamificationRepository
import com.devil.phoenixproject.data.repository.SqlDelightProfilePreferencesRepository
import com.devil.phoenixproject.data.repository.SqlDelightUserProfileRepository
import com.devil.phoenixproject.data.repository.SqlDelightWorkoutRepository
import com.devil.phoenixproject.data.sync.GoTrueAuthResponse
import com.devil.phoenixproject.data.sync.GoTrueUser
import com.devil.phoenixproject.data.sync.PortalTokenStorage
import com.devil.phoenixproject.database.PhoenixDatabase
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakePreferencesManager
import com.devil.phoenixproject.testutil.createTestDriver
import com.devil.phoenixproject.testutil.createTestSchema
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.devil.phoenixproject.testutil.seedExercise
import com.russhwolf.settings.MapSettings
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import org.junit.Test

/**
 * PR 22: backups are complete for user-authored data, fail loudly instead of exporting
 * empty sections, keep raw telemetry opt-in, and restore without leaving the sync engine
 * a wrong picture of what the portal already has. FK-on in-memory databases throughout.
 */
class DataBackupCompletenessTest {

    private val testJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Test
    fun `legacy session adoption refuses occupied destination run`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.saveSession("moving", routineSessionId = "same-run")
        val legacy = testJson.decodeFromString<BackupData>(source.manager.exportToJson()).copy(version = 5)
        val target = Fixture()
        target.seedProfiles()
        target.saveSession("moving", routineSessionId = "same-run")
        target.queries.adoptSessionProfile("missing-profile", "moving")
        target.saveSession("existing", routineSessionId = "same-run")
        target.queries.insertRoutineEffortIgnore("missing-profile", "same-run", 8L)
        target.queries.insertRoutineEffortIgnore("default", "same-run", 9L)
        target.manager.importFromJson(testJson.encodeToString(legacy)).getOrThrow()
        assertEquals("missing-profile", target.queries.selectSessionById("moving").executeAsOne().profile_id)
        assertEquals(setOf("missing-profile" to 8L, "default" to 9L), target.queries.selectAllRoutineEffortRatings().executeAsList().map { it.profile_id to it.score }.toSet())
    }

    @Test
    fun `legacy restore maps rating owner with its session owner`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.saveSession("rated-session", routineSessionId = "rated-run")
        source.driver.execute(null, "INSERT INTO CompletedSet(id, session_id, set_number, actual_reps, actual_weight_kg, completed_at) VALUES ('set-1', 'rated-session', 1, 8, 30, 1234)", 0)
        source.queries.markRoutineWorkoutComplete(1234L, "default", "rated-run")
        val backup = testJson.decodeFromString<BackupData>(source.manager.exportToJson())
        val legacy = backup.copy(version = 5, data = backup.data.copy(
            workoutSessions = backup.data.workoutSessions.map { it.copy(profileId = "missing-profile") },
            routineEffortRatings = listOf(RoutineEffortRatingBackup("missing-profile", "rated-run", 8)),
        ))
        val target = Fixture()
        target.manager.importFromJson(testJson.encodeToString(legacy)).getOrThrow()
        assertEquals(8L, target.queries.selectVisibleRoutineEfforts("default").executeAsOne().score)
    }

    @Test
    fun `restore skips invalid orphan and wrong owner ratings without replacing local rating`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.saveSession("rated-session", routineSessionId = "rated-run")
        source.driver.execute(null, "INSERT INTO CompletedSet(id, session_id, set_number, actual_reps, actual_weight_kg, completed_at) VALUES ('set-1', 'rated-session', 1, 8, 30, 1234)", 0)
        source.queries.markRoutineWorkoutComplete(1234L, "default", "rated-run")
        val backup = testJson.decodeFromString<BackupData>(source.manager.exportToJson())
        val ratings = listOf(
            RoutineEffortRatingBackup("default", "rated-run", 8),
            RoutineEffortRatingBackup(PROFILE_B, "rated-run", 9),
            RoutineEffortRatingBackup("default", "missing", 7),
            RoutineEffortRatingBackup("default", "rated-run", 11),
        )
        val target = Fixture()
        target.manager.importFromJson(testJson.encodeToString(backup.copy(data = backup.data.copy(routineEffortRatings = ratings)))).getOrThrow()
        assertEquals(8L, target.queries.selectVisibleRoutineEfforts("default").executeAsOne().score)
        assertTrue(target.queries.selectVisibleRoutineEfforts(PROFILE_B).executeAsList().isEmpty())
        target.manager.importFromJson(testJson.encodeToString(backup.copy(data = backup.data.copy(
            routineEffortRatings = listOf(RoutineEffortRatingBackup("default", "rated-run", 10)),
        )))).getOrThrow()
        assertEquals(8L, target.queries.selectVisibleRoutineEfforts("default").executeAsOne().score)
    }

    @Test
    fun `routine backup includes qualifying sibling even when aggregate reps are zero`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.saveSession("qualifying", routineSessionId = "rated-run")
        source.driver.execute(null, "UPDATE WorkoutSession SET workingReps = 0, totalReps = 0 WHERE id = 'qualifying'", 0)
        source.driver.execute(null, "INSERT INTO CompletedSet(id, session_id, set_number, actual_reps, actual_weight_kg, completed_at) VALUES ('sibling-set', 'qualifying', 1, 8, 30, 1234)", 0)
        source.queries.markRoutineWorkoutComplete(1234L, "default", "rated-run")
        source.queries.insertRoutineEffortIgnore("default", "rated-run", 8L)
        val encoded = File(source.manager.exportRoutine("rated-run").getOrThrow()).readText()
        val target = Fixture()
        target.manager.importFromJson(encoded).getOrThrow()
        assertEquals(8L, target.queries.selectVisibleRoutineEfforts("default").executeAsOne().score)
    }

    @Test
    fun `session backup retains rating when qualifying set is in sibling`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.saveSession("selected", routineSessionId = "rated-run")
        source.saveSession("qualifying", routineSessionId = "rated-run")
        source.driver.execute(null, "INSERT INTO CompletedSet(id, session_id, set_number, actual_reps, actual_weight_kg, completed_at) VALUES ('sibling-set', 'qualifying', 1, 8, 30, 1234)", 0)
        source.queries.markRoutineWorkoutComplete(1234L, "default", "rated-run")
        source.queries.insertRoutineEffortIgnore("default", "rated-run", 8L)
        val encoded = File(source.manager.exportSession("selected").getOrThrow()).readText()
        val target = Fixture()
        target.manager.importFromJson(encoded).getOrThrow()
        assertEquals(8L, target.queries.selectVisibleRoutineEfforts("default").executeAsOne().score)
        assertNotNull(target.queries.selectSessionById("qualifying").executeAsOneOrNull())
    }

    @Test
    fun `routine effort and completion timestamp survive all backup paths`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.saveSession("rated-session", routineSessionId = "rated-run")
        source.driver.execute(null, "INSERT INTO CompletedSet(id, session_id, set_number, actual_reps, actual_weight_kg, completed_at) VALUES ('set-1', 'rated-session', 1, 8, 30, 1234)", 0)
        source.queries.markRoutineWorkoutComplete(1234L, "default", "rated-run")
        source.queries.insertRoutineEffortIgnore("default", "rated-run", 8L)

        val exports = listOf(
            source.manager.exportToJson(),
            File(source.manager.exportToCachePublic()).readText(),
            File(source.manager.exportSession("rated-session").getOrThrow()).readText(),
            File(source.manager.exportRoutine("rated-run").getOrThrow()).readText(),
        )
        for (encoded in exports) {
            val data = testJson.parseToJsonElement(encoded).jsonObject.getValue("data").jsonObject
            assertEquals(1, data.getValue("routineEffortRatings").jsonArray.size)
            assertEquals("1234", data.getValue("workoutSessions").jsonArray.single().jsonObject.getValue("workoutCompletedAtMs").toString())
            val target = Fixture()
            target.manager.importFromJson(encoded).getOrThrow()
            assertEquals(1234L, target.queries.selectSessionById("rated-session").executeAsOne().workout_completed_at_ms)
            assertEquals(8L, target.queries.selectVisibleRoutineEfforts("default").executeAsOne().score)
        }
    }

    @Test
    fun `completion timestamp is exported and old backups leave local completion unchanged`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.saveSession("completed", routineSessionId = "run")
        source.queries.markRoutineWorkoutComplete(1234L, "default", "run")
        val backup = testJson.decodeFromString<BackupData>(source.manager.exportToJson())
        assertEquals(1234L, backup.data.workoutSessions.single().workoutCompletedAtMs)
        val old = backup.copy(version = 8, data = backup.data.copy(
            workoutSessions = backup.data.workoutSessions.map { it.copy(workoutCompletedAtMs = null) },
        ))
        val result = source.manager.importFromJson(testJson.encodeToString(old)).getOrThrow()
        assertEquals(0, result.entitiesWithErrors)
        assertEquals(1234L, source.queries.selectSessionById("completed").executeAsOne().workout_completed_at_ms)
    }

    // ---- fresh-device round trip ----

    @Test
    fun `a routine on a custom exercise restores onto a fresh device with no exercise rows`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.database.seedExercise("custom-cable-fly", "Cable Fly", isCustom = true)
        source.saveRoutineOn("custom-cable-fly", progressionKg = 1f)

        val target = Fixture()
        assertEquals(null, target.queries.selectExerciseById("custom-cable-fly").executeAsOneOrNull())

        val result = target.manager.importFromJson(source.manager.exportToJson()).getOrThrow()

        assertEquals(0, result.entitiesWithErrors)
        assertEquals(1L, target.queries.selectExerciseById("custom-cable-fly").executeAsOne().isCustom)
        val restored = target.queries.selectRoutineExerciseById("routine-1-re").executeAsOne()
        assertEquals("custom-cable-fly", restored.exerciseId, "routine exercise must keep its custom exercise")
    }

    // ---- per-profile gamification stats ----

    @Test
    fun `two profiles export and restore their own gamification stats`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.insertStats(profileId = "default", totalWorkouts = 7)
        source.insertStats(profileId = PROFILE_B, totalWorkouts = 42)

        val exported = testJson.decodeFromString<BackupData>(source.manager.exportToJson())
        assertEquals(
            mapOf("default" to 7, PROFILE_B to 42),
            exported.data.gamificationStatsByProfile.associate { it.profileId to it.totalWorkouts },
        )
        val streamed = testJson.decodeFromString<BackupData>(File(source.manager.exportToCachePublic()).readText())
        assertEquals(2, streamed.data.gamificationStatsByProfile.size, "streaming export must carry both profiles")

        val target = Fixture()
        val restored = target.manager.importFromJson(source.manager.exportToJson()).getOrThrow()
        assertEquals(2, restored.gamificationStatsImported, "each profile's stats row counts")
        assertEquals(7L, target.queries.selectGamificationStats("default").executeAsOne().totalWorkouts)
        assertEquals(42L, target.queries.selectGamificationStats(PROFILE_B).executeAsOne().totalWorkouts)

        val again = target.manager.importFromJson(source.manager.exportToJson()).getOrThrow()
        assertEquals(2, again.gamificationStatsSkipped, "and each already-present row counts as present")
    }

    // ---- a table read failure fails the export ----

    @Test
    fun `a failed table read fails both exports instead of writing an empty section`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.driver.execute(null, "DROP TABLE StreakHistory", 0)

        assertFailsWith<Exception> { source.manager.exportToJson() }
        assertTrue(source.manager.exportToFile().isFailure, "streaming export must report failure")
    }

    // ---- progressionKg clamp ----

    @Test
    fun `an imported progression of 50 kg per rep is stored as 3`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.database.seedExercise("custom-row", "Row", isCustom = true)
        source.saveRoutineOn("custom-row", progressionKg = 1f)
        source.saveSession("session-1")

        val backup = testJson.decodeFromString<BackupData>(source.manager.exportToJson())
        val tampered = backup.copy(
            data = backup.data.copy(
                workoutSessions = backup.data.workoutSessions.map { it.copy(progressionKg = 50f) },
                routineExercises = backup.data.routineExercises.map { it.copy(progressionKg = 50f) },
            ),
        )

        val target = Fixture()
        target.manager.importFromJson(testJson.encodeToString(tampered)).getOrThrow()

        assertEquals(3.0, target.queries.selectSessionById("session-1").executeAsOne().progressionKg)
        assertEquals(3.0, target.queries.selectRoutineExerciseById("routine-1-re").executeAsOne().progressionKg)
    }

    // ---- raw telemetry is opt-in ----

    @Test
    fun `raw telemetry is left out of every export by default`() = runTest {
        val source = Fixture(includeRawTelemetry = false)
        source.seedProfiles()
        source.saveSession("session-1")
        source.insertMetric("session-1")

        val full = testJson.decodeFromString<BackupData>(source.manager.exportToJson())
        assertTrue(full.data.metricSamples.isEmpty())
        assertFalse(full.privacy.containsRawTelemetry)
        assertTrue("Does not include raw per-sample telemetry" in full.privacy.userFacingSummary)
        val streamed = testJson.decodeFromString<BackupData>(File(source.manager.exportToCachePublic()).readText())
        assertTrue(streamed.data.metricSamples.isEmpty())
        val auto = testJson.decodeFromString<BackupData>(File(source.manager.exportSession("session-1").getOrThrow()).readText())
        assertTrue(auto.data.metricSamples.isEmpty(), "auto backups follow the same default")
        assertEquals(1L, source.queries.countBackupMetricSamples().executeAsOne(), "samples stay on the phone")
    }

    @Test
    fun `opted-in raw telemetry is exported and round-trips`() = runTest {
        val source = Fixture(includeRawTelemetry = true)
        source.seedProfiles()
        source.saveSession("session-1")
        source.insertMetric("session-1")

        val exported = source.manager.exportToJson()
        val backup = testJson.decodeFromString<BackupData>(exported)
        assertEquals(1, backup.data.metricSamples.size)
        assertTrue(backup.privacy.containsRawTelemetry)

        val target = Fixture(includeRawTelemetry = false)
        val result = target.manager.importFromJson(exported).getOrThrow()
        assertEquals(1, result.metricsImported, "restore imports samples whenever the file has them")
    }

    // ---- session sync markers ----

    @Test
    fun `restored sessions keep their origin and stamp and only never-uploaded ones push`() = runTest {
        val source = Fixture(includeRawTelemetry = true)
        source.seedProfiles()
        source.saveSession("pulled-1")
        source.saveSession("synced-1")
        source.saveSession("unsynced-1")
        source.saveSession("edited-1")
        // Child restores re-dirty their session, so every marked row gets a child.
        listOf("pulled-1", "synced-1", "unsynced-1", "edited-1").forEach(source::insertMetric)
        source.queries.restoreSessionSyncMarkers(portalOrigin = 1L, updatedAt = 1_700_000_500_000L, acknowledged = 1L, id = "pulled-1")
        // Pushed and acknowledged, as the old phone's sync leaves it.
        source.queries.updateSessionTimestamp(1_700_000_600_000L, "synced-1")
        source.queries.markSessionSynced("synced-1")
        // Pushed and acknowledged, then re-tagged: the stamp stays but the edit is pending.
        source.queries.updateSessionTimestamp(1_700_000_600_000L, "edited-1")
        source.queries.markSessionSynced("edited-1")
        source.queries.updateSessionExerciseTag(null, "Front Squat", 1_700_000_700_000L, "edited-1")

        val target = Fixture()
        target.manager.importFromJson(source.manager.exportToJson()).getOrThrow()

        val pulled = target.queries.selectSessionById("pulled-1").executeAsOne()
        assertEquals(1L, pulled.portalOrigin)
        assertEquals(1_700_000_500_000L, pulled.updatedAt)
        assertFalse(pulled.local_sync_generation > pulled.synced_sync_generation, "a pulled row must never be re-pushed")

        // Stamped by the old device's push: the portal holds it with rep data the backup lacks.
        val synced = target.queries.selectSessionById("synced-1").executeAsOne()
        assertEquals(0L, synced.portalOrigin)
        assertEquals(1_700_000_600_000L, synced.updatedAt)
        assertFalse(synced.local_sync_generation > synced.synced_sync_generation, "a synced row must not be re-pushed")
        assertTrue(synced.synced_sync_generation > 0L, "and it counts as synced, not never-synced")

        val unsynced = target.queries.selectSessionById("unsynced-1").executeAsOne()
        assertEquals(null, unsynced.updatedAt)
        assertTrue(unsynced.local_sync_generation > unsynced.synced_sync_generation, "a never-uploaded row still pushes")

        // A stamp is not proof: an edit still pending at backup time must still upload.
        val edited = target.queries.selectSessionById("edited-1").executeAsOne()
        assertEquals(1_700_000_700_000L, edited.updatedAt)
        assertEquals("Front Squat", edited.exerciseName)
        assertTrue(edited.local_sync_generation > edited.synced_sync_generation, "a pending edit must not be marked synced")
    }

    // ---- stock exercise user fields ----

    @Test
    fun `favourites and MVT overrides on stock exercises survive a restore without overwriting local choices`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.database.seedExercise("stock-squat", "Squat")
        source.database.seedExercise("stock-press", "Press")
        source.queries.updateFavorite(1L, "stock-squat")
        source.driver.execute(null, "UPDATE Exercise SET mvtOverrideMs = 180.0 WHERE id = 'stock-press'", 0)

        val target = Fixture()
        target.database.seedExercise("stock-squat", "Squat")
        target.database.seedExercise("stock-press", "Press")
        target.driver.execute(null, "UPDATE Exercise SET mvtOverrideMs = 150.0 WHERE id = 'stock-press'", 0)

        val result = target.manager.importFromJson(source.manager.exportToJson()).getOrThrow()

        assertEquals(0, result.entitiesWithErrors)
        assertEquals(1L, target.queries.selectExerciseById("stock-squat").executeAsOne().isFavorite)
        assertEquals(150.0, target.queries.selectExerciseById("stock-press").executeAsOne().mvtOverrideMs, "local override wins")
    }

    // ---- polar telemetry completeness ----

    @Test
    fun `polar summaries always round trip and raw samples and ecg traces require export opt in`() = runTest {
        val source = Fixture(includeRawTelemetry = false)
        source.seedProfiles()
        source.database.seedExercise("bench", "Bench Press")
        source.saveSession("session-polar-1")
        source.queries.updateSessionPolarSummary(
            id = "session-polar-1",
            avgHeartRateBpm = 142L,
            maxHeartRateBpm = 168L,
            minHeartRateBpm = 95L,
            avgRrIntervalMs = 750.5,
            rmssdMs = 45.2,
            hrr60Bpm = 25L,
            hrr300Bpm = 50L,
            maxTorsoPitchDeg = 32.5,
            maxTorsoRollDeg = 15.1,
        )
        source.queries.insertMetric(
            sessionId = "session-polar-1",
            timestamp = 1_700_000_001_000L,
            position = 100.0,
            positionB = 100.0,
            velocity = 200.0,
            velocityB = 200.0,
            load = 25.0,
            loadB = 25.0,
            power = 50.0,
            status = 0L,
        )
        source.queries.insertMetricWithPolar(
            sessionId = "session-polar-1",
            timestamp = 1_700_000_002_000L,
            position = 100.0,
            positionB = 100.0,
            velocity = 200.0,
            velocityB = 200.0,
            load = 25.0,
            loadB = 25.0,
            power = 50.0,
            status = 0L,
            heartRateBpm = 145L,
            rrIntervalMs = 740.0,
            torsoPitchDeg = 30.0,
            torsoRollDeg = 12.0,
            dynamicAccMg = 150L,
            chestAccXMg = 100L,
            chestAccYMg = 200L,
            chestAccZMg = 950L,
        )
        // Polar beat sample
        source.queries.insertPolarBeatSample(
            sessionId = "session-polar-1",
            timestampMs = 1_700_000_002_500L,
            phase = "WORKING_SET",
            hrBpm = 145L,
            rrMs = 740.0,
            rmssdMs = 45.2,
            torsoPitchDeg = 30.0,
            torsoRollDeg = 12.0,
            dynamicAccMg = 150L,
        )
        // Polar ECG segment
        source.queries.insertPolarEcgSegment(
            sessionId = "session-polar-1",
            sensorTimestampNs = 1_000_000_000L,
            wallClockTimestampMs = 1_700_000_000_000L,
            phase = "WORKING_SET",
            samplesUvCsv = "100,105,110",
        )

        // Export (with includeRawTelemetry = false)
        val exportedJson = source.manager.exportToJson()
        val backupData = testJson.decodeFromString<BackupData>(exportedJson)

        assertEquals(0, backupData.data.polarBeatSamples.size)
        assertEquals(0, backupData.data.polarEcgSegments.size)
        assertEquals(0, backupData.data.metricSamples.size)

        val target = Fixture(includeRawTelemetry = false)
        val result = target.manager.importFromJson(exportedJson).getOrThrow()
        assertEquals(0, result.entitiesWithErrors)
        assertEquals(0, result.polarBeatSamplesImported)
        assertEquals(0, result.polarEcgSegmentsImported)

        // Verify target database has summary stats preserved
        val targetSession = target.queries.selectSessionById("session-polar-1").executeAsOne()
        assertEquals(142L, targetSession.avgHeartRateBpm)
        assertEquals(168L, targetSession.maxHeartRateBpm)
        assertEquals(95L, targetSession.minHeartRateBpm)
        assertEquals(45.2f, targetSession.rmssdMs?.toFloat())
        assertEquals(32.5f, targetSession.maxTorsoPitchDeg?.toFloat())

        val targetMetrics = target.queries.selectMetricsBySession("session-polar-1").executeAsList()
        assertEquals(0, targetMetrics.size)
        val targetBeats = target.queries.selectPolarBeatSamplesBySession("session-polar-1").executeAsList()
        assertEquals(0, targetBeats.size)
        val targetEcgs = target.queries.selectPolarEcgSegmentsBySession("session-polar-1").executeAsList()
        assertEquals(0, targetEcgs.size)

        // Export (with includeRawTelemetry = true)
        val sourceWithTelemetry = Fixture(includeRawTelemetry = true)
        sourceWithTelemetry.seedProfiles()
        sourceWithTelemetry.saveSession("session-polar-2")
        sourceWithTelemetry.queries.updateSessionPolarSummary(
            id = "session-polar-2",
            avgHeartRateBpm = 142L,
            maxHeartRateBpm = 168L,
            minHeartRateBpm = 95L,
            avgRrIntervalMs = 740.0,
            rmssdMs = 45.2,
            hrr60Bpm = 25L,
            hrr300Bpm = 50L,
            maxTorsoPitchDeg = 32.5,
            maxTorsoRollDeg = 12.0,
        )
        sourceWithTelemetry.insertMetric("session-polar-2")
        sourceWithTelemetry.queries.insertPolarBeatSample(
            sessionId = "session-polar-2",
            timestampMs = 1_000L,
            phase = "WORKING_SET",
            hrBpm = 145L,
            rrMs = 740.0,
            rmssdMs = 45.2,
            torsoPitchDeg = 32.5,
            torsoRollDeg = 12.0,
            dynamicAccMg = 150L,
        )
        sourceWithTelemetry.queries.insertPolarEcgSegment(
            sessionId = "session-polar-2",
            sensorTimestampNs = 1_000_000_000L,
            wallClockTimestampMs = 1_700_000_000_000L,
            phase = "WORKING_SET",
            samplesUvCsv = "100,105,110",
        )
        val fullJson = sourceWithTelemetry.manager.exportToJson()
        val fullData = testJson.decodeFromString<BackupData>(fullJson)
        assertEquals(1, fullData.data.polarBeatSamples.size)
        assertEquals(1, fullData.data.polarEcgSegments.size)
        assertEquals(1, fullData.data.metricSamples.size)

        val fullTarget = Fixture(includeRawTelemetry = false)
        val fullResult = fullTarget.manager.importFromJson(fullJson).getOrThrow()
        assertEquals(1, fullResult.polarBeatSamplesImported)
        assertEquals(1, fullResult.polarEcgSegmentsImported)
        assertEquals(1, fullTarget.queries.selectMetricsBySession("session-polar-2").executeAsList().size)
        assertEquals(1, fullTarget.queries.selectPolarBeatSamplesBySession("session-polar-2").executeAsList().size)
        assertEquals(1, fullTarget.queries.selectPolarEcgSegmentsBySession("session-polar-2").executeAsList().size)
    }

    @Test
    fun `polar restore skips exact duplicates and reports differing or cross session id conflicts`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.saveSession("polar-session-1")
        source.saveSession("polar-session-2")
        val beat = PolarBeatSampleBackup(
            id = 42L,
            sessionId = "polar-session-1",
            timestampMs = 1_700_000_002_500L,
            phase = "WORKING_SET",
            hrBpm = 145,
            rrMs = 740f,
            rmssdMs = 45.2f,
            torsoPitchDeg = 30f,
            torsoRollDeg = 12f,
            dynamicAccMg = 150,
        )
        val segment = PolarEcgSegmentBackup(
            id = 57L,
            sessionId = "polar-session-1",
            sensorTimestampNs = 1_000_000_000L,
            wallClockTimestampMs = 1_700_000_000_000L,
            phase = "WORKING_SET",
            samplesUvCsv = "100,105,110",
        )
        val exported = testJson.decodeFromString<BackupData>(source.manager.exportToJson())
        val backup = exported.copy(
            data = exported.data.copy(polarBeatSamples = listOf(beat), polarEcgSegments = listOf(segment)),
        )
        val target = Fixture()
        val encoded = testJson.encodeToString(backup)

        val imported = target.manager.importFromJson(encoded).getOrThrow()
        assertEquals(0, imported.entitiesWithErrors)
        assertEquals(1, imported.polarBeatSamplesImported)
        assertEquals(1, imported.polarEcgSegmentsImported)
        val originalBeat = target.queries.selectPolarBeatSampleById(beat.id).executeAsOne()
        val originalSegment = target.queries.selectPolarEcgSegmentById(segment.id).executeAsOne()

        val duplicate = target.manager.importFromJson(encoded).getOrThrow()
        assertEquals(0, duplicate.entitiesWithErrors)
        assertEquals(1, duplicate.polarBeatSamplesSkipped)
        assertEquals(1, duplicate.polarEcgSegmentsSkipped)
        assertEquals(0, duplicate.polarBeatSamplesImported)
        assertEquals(0, duplicate.polarEcgSegmentsImported)

        listOf(
            beat.copy(hrBpm = 146) to segment.copy(samplesUvCsv = "999"),
            beat.copy(sessionId = "polar-session-2") to segment.copy(sessionId = "polar-session-2"),
        ).forEach { (conflictingBeat, conflictingSegment) ->
            val conflicting = backup.copy(
                data = backup.data.copy(
                    polarBeatSamples = listOf(conflictingBeat),
                    polarEcgSegments = listOf(conflictingSegment),
                ),
            )
            val result = target.manager.importFromJson(testJson.encodeToString(conflicting)).getOrThrow()

            assertEquals(2, result.entitiesWithErrors)
            assertEquals(0, result.polarBeatSamplesSkipped)
            assertEquals(0, result.polarEcgSegmentsSkipped)
            assertEquals(0, result.polarBeatSamplesImported)
            assertEquals(0, result.polarEcgSegmentsImported)
            assertEquals(originalBeat, target.queries.selectPolarBeatSampleById(beat.id).executeAsOne())
            assertEquals(originalSegment, target.queries.selectPolarEcgSegmentById(segment.id).executeAsOne())
            assertTrue(target.queries.selectPolarBeatSamplesBySession("polar-session-2").executeAsList().isEmpty())
            assertTrue(target.queries.selectPolarEcgSegmentsBySession("polar-session-2").executeAsList().isEmpty())
        }
    }

    // ---- restore resets settings-held sync state ----

    @Test
    fun `a restore resets the restored profiles' sync cursors and one-shot work markers`() = runTest {
        val storage = PortalTokenStorage(MapSettings())
        storage.saveGoTrueAuth(
            GoTrueAuthResponse(
                accessToken = "access",
                tokenType = "bearer",
                expiresIn = 3600,
                expiresAt = currentTimeMillis() / 1000 + 3600,
                refreshToken = "refresh",
                user = GoTrueUser(id = "user-1", email = "user-1@example.com"),
            ),
        )
        storage.setPullCursor("user-1", PROFILE_B, 5_000L)
        storage.setRoutineGroupRepairCursor(PROFILE_B, 9_000L) // repair still in progress

        val source = Fixture()
        source.seedProfiles()
        source.saveSession("session-b", profileId = PROFILE_B, routineSessionId = "group-b")

        val preferences = FakePreferencesManager()
        preferences.setVelocityOneRepMaxBackfillDone(true)

        val target = Fixture(portalTokenStorage = storage, preferencesManager = preferences)
        target.manager.importFromJson(source.manager.exportToJson()).getOrThrow()

        assertEquals(0L, storage.getPullCursor("user-1", PROFILE_B), "next pull must be a full pull")
        assertEquals(9_000L, storage.getRoutineGroupRepairCursor(PROFILE_B), "the device's own repair keeps its progress")
        assertEquals(setOf("group-b"), storage.getRoutineGroupRepairHolds(PROFILE_B), "restored groups are held out of it")
        assertEquals(1, preferences.oneShotResetCount)
        assertFalse(preferences.preferencesFlow.value.velocityOneRepMaxBackfillDone, "backfill re-runs over restored sessions")
    }

    // ---- which row failures a restore may skip ----

    @Test
    fun `only malformed rows and constraint violations are skipped and everything else aborts the restore`() {
        assertTrue(isSkippableRestoreRowFailure(SerializationException("bad row")))
        assertTrue(isSkippableRestoreRowFailure(RuntimeException("wrapped", SerializationException("bad row"))))
        assertTrue(isSkippableRestoreRowFailure(IllegalStateException("[SQLITE_CONSTRAINT_FOREIGNKEY] FOREIGN KEY constraint failed")))
        // Android framework wording
        assertTrue(isSkippableRestoreRowFailure(IllegalStateException("UNIQUE constraint failed: Exercise.id (code 2067 SQLITE_CONSTRAINT_UNIQUE)")))
        assertFalse(isSkippableRestoreRowFailure(IllegalStateException("[SQLITE_FULL] database or disk is full")))
        assertFalse(isSkippableRestoreRowFailure(RuntimeException("wrapped", java.io.IOException("disk I/O error"))))
        assertFalse(isSkippableRestoreRowFailure(IllegalStateException("database disk image is malformed")))
        assertFalse(isSkippableRestoreRowFailure(NullPointerException()), "an unknown failure aborts, never silently skips")
        assertFalse(isSkippableRestoreRowFailure(IllegalStateException("unexpected driver state")))
        assertFalse(isSkippableRestoreRowFailure(kotlinx.coroutines.CancellationException("cancelled")))
    }

    @Test
    fun `a storage failure mid-restore aborts the restore while a constraint failure only skips the row`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.saveSession("session-1")
        val exported = source.manager.exportToJson()

        val diskFull = Fixture(failSessionInsertsWith = "[SQLITE_FULL] database or disk is full")
        assertTrue(diskFull.manager.importFromJson(exported).isFailure, "disk full must abort, not skip")

        val constraint = Fixture(failSessionInsertsWith = "[SQLITE_CONSTRAINT_CHECK] CHECK constraint failed")
        val skipped = constraint.manager.importFromJson(exported).getOrThrow()
        assertEquals(1, skipped.entitiesWithErrors, "a constraint failure skips only that row")

        val unexpected = Fixture(failSessionInsertsWith = "unexpected driver state")
        assertTrue(unexpected.manager.importFromJson(exported).isFailure, "an unknown failure aborts, never silently skips")
    }

    @Test
    fun `a restore that aborts after sessions committed leaves pulled rows pulled and clean and still resets sync state`() = runTest {
        val source = Fixture(includeRawTelemetry = true)
        source.seedProfiles()
        source.saveSession("pulled-1")
        source.insertMetric("pulled-1") // restoring this re-dirties the pulled row
        source.queries.insertStreakHistory(1_700_000_000_000L, 1_700_000_100_000L, 2L, profileId = "default")
        source.queries.restoreSessionSyncMarkers(portalOrigin = 1L, updatedAt = 1_700_000_500_000L, acknowledged = 1L, id = "pulled-1")
        val storage = PortalTokenStorage(MapSettings())
        storage.saveGoTrueAuth(
            GoTrueAuthResponse(
                accessToken = "access", tokenType = "bearer", expiresIn = 3600,
                expiresAt = currentTimeMillis() / 1000 + 3600, refreshToken = "refresh",
                user = GoTrueUser(id = "user-1", email = "user-1@example.com"),
            ),
        )
        storage.setPullCursor("user-1", "default", 5_000L)

        // The disk fills in a late section, after sessions and their samples committed.
        val target = Fixture(
            portalTokenStorage = storage,
            failSessionInsertsWith = "database or disk is full (code 13 SQLITE_FULL)",
            failInsertsInto = "StreakHistory",
        )
        assertTrue(target.manager.importFromJson(source.manager.exportToJson()).isFailure)

        val pulled = target.queries.selectSessionById("pulled-1").executeAsOne()
        assertEquals(1L, pulled.portalOrigin, "an aborted restore must not leave a pulled row looking local")
        assertFalse(pulled.local_sync_generation > pulled.synced_sync_generation, "nor dirty")
        assertEquals(0L, storage.getPullCursor("user-1", "default"), "committed rows still reset the pull cursor")
    }

    // ---- restore sync-state model, every path restore can write ----

    // ── Issue #1392: versioned optional power-loss sections (backup v7) ──────

    @Test
    fun `power loss companions and configs ride full streaming and session backups and restore additively`() = runTest {
        val source = Fixture(includeRawTelemetry = true)
        source.seedProfiles()
        source.saveRoutineOn("bench", 0f)
        source.saveSession("session-power-1")
        seedPowerLossState(source, "session-power-1", "routine-1-re")

        // Full export path.
        val exportedJson = source.manager.exportToJson()
        val backupData = testJson.decodeFromString<BackupData>(exportedJson)
        assertEquals(1, backupData.data.powerLossSetCompanions.size)
        assertEquals(1, backupData.data.powerLossObservationCompanions.size)
        assertEquals(1, backupData.data.powerLossExerciseConfigs.size)

        // Streaming export path writes the identical sections.
        val streamingData = testJson.decodeFromString<BackupData>(File(source.manager.exportToCachePublic()).readText())
        assertEquals(backupData.data.powerLossSetCompanions, streamingData.data.powerLossSetCompanions)
        assertEquals(backupData.data.powerLossObservationCompanions, streamingData.data.powerLossObservationCompanions)
        assertEquals(backupData.data.powerLossExerciseConfigs, streamingData.data.powerLossExerciseConfigs)

        // Session-scoped path carries the session's companions and its config.
        val sessionPath = source.manager.exportSession("session-power-1").getOrThrow()
        val sessionData = testJson.decodeFromString<BackupData>(File(sessionPath).readText())
        assertEquals(1, sessionData.data.powerLossSetCompanions.size)
        assertEquals(1, sessionData.data.powerLossObservationCompanions.size)
        assertEquals(1, sessionData.data.powerLossExerciseConfigs.size)

        // Restore onto a fresh device round-trips rows with nulls preserved —
        // a missing metric stays null, never a fabricated zero.
        val target = Fixture(includeRawTelemetry = true)
        val result = target.manager.importFromJson(exportedJson).getOrThrow()
        assertEquals(0, result.entitiesWithErrors)
        assertEquals(1, result.powerLossSetCompanionsImported)
        assertEquals(1, result.powerLossObservationCompanionsImported)
        assertEquals(1, result.powerLossExerciseConfigsImported)

        val restoredSet = target.queries.selectPowerLossSetCompanionsBySession("session-power-1").executeAsList().single()
        assertEquals(null, restoredSet.reference_rom_a_mm)
        assertEquals(312.5, restoredSet.reference_mcp_watts)
        val restoredAttempt = target.queries.selectPowerLossAttemptCompanionsBySession("session-power-1").executeAsList().single()
        assertEquals(null, restoredAttempt.mcp_watts)
        assertEquals(null, restoredAttempt.legacy_rep_index)
        assertEquals(0L, restoredAttempt.completed)
        val restoredConfig = target.queries
            .selectPowerLossExerciseConfigsByRoutineExerciseIds(listOf("routine-1-re"))
            .executeAsList()
            .single()
        assertEquals("POWER", restoredConfig.target_mode)
        assertEquals(12L, restoredConfig.saved_nominal_reps)

        // Restoring the same backup again is idempotent: duplicates are skipped,
        // nothing is double-written and nothing local is wiped.
        val second = target.manager.importFromJson(exportedJson).getOrThrow()
        assertEquals(0, second.entitiesWithErrors)
        assertEquals(1, second.powerLossSetCompanionsSkipped)
        assertEquals(1, second.powerLossObservationCompanionsSkipped)
        assertEquals(1, second.powerLossExerciseConfigsSkipped)
        assertEquals(1, target.queries.selectPowerLossSetCompanionsBySession("session-power-1").executeAsList().size)
    }

    @Test
    fun `power loss summary facts ride without raw telemetry while observation rows require opt in`() = runTest {
        val source = Fixture(includeRawTelemetry = false)
        source.seedProfiles()
        source.saveRoutineOn("bench", 0f)
        source.saveSession("session-power-summary")
        seedPowerLossState(source, "session-power-summary", "routine-1-re")

        val exported = testJson.decodeFromString<BackupData>(source.manager.exportToJson())

        // Aggregates/summary facts are retained even when the raw-telemetry
        // opt-in is OFF; raw per-attempt rows only ride opted-in exports.
        assertEquals(1, exported.data.powerLossSetCompanions.size)
        assertEquals(1, exported.data.powerLossExerciseConfigs.size)
        assertEquals(0, exported.data.powerLossObservationCompanions.size)
    }

    @Test
    fun `an old backup without power loss sections preserves local companion and config rows`() = runTest {
        val target = Fixture(includeRawTelemetry = true)
        target.seedProfiles()
        target.saveRoutineOn("bench", 0f)
        target.saveSession("session-power-keep")
        seedPowerLossState(target, "session-power-keep", "routine-1-re")

        // A pre-#1392 backup of the same device: no power-loss sections at all.
        val root = testJson.parseToJsonElement(target.manager.exportToJson()).jsonObject
        val strippedData = root.getValue("data").jsonObject -
            listOf("powerLossSetCompanions", "powerLossObservationCompanions", "powerLossExerciseConfigs")
        val oldJson = JsonObject(root + ("data" to JsonObject(strippedData))).toString()

        val result = target.manager.importFromJson(oldJson).getOrThrow()

        // An absent section is "nothing to add", never a wipe: local rows survive.
        assertEquals(0, result.powerLossSetCompanionsImported)
        assertEquals(1, target.queries.selectPowerLossSetCompanionsBySession("session-power-keep").executeAsList().size)
        assertEquals(1, target.queries.selectPowerLossAttemptCompanionsBySession("session-power-keep").executeAsList().size)
        assertEquals(
            1,
            target.queries.selectPowerLossExerciseConfigsByRoutineExerciseIds(listOf("routine-1-re")).executeAsList().size,
        )
    }

    @Test
    fun `power loss restore skips unknown row versions and unknown target enums without arming`() = runTest {
        val hostileJson = testJson.encodeToString(
            BackupData.serializer(),
            BackupData(
                version = CURRENT_BACKUP_VERSION,
                exportedAt = "2026-11-17T12:00:00Z",
                appVersion = "future",
                data = BackupContent(
                    powerLossSetCompanions = listOf(
                        PowerLossSetCompanionBackup(
                            formatVersion = 99,
                            sessionId = "session-x",
                            setId = "set-x",
                            targetMode = "POWER",
                            thresholdPercent = 25,
                            activeCables = "A,B",
                            activeCableProvenance = "future",
                            createdAt = 1L,
                        ),
                    ),
                    powerLossExerciseConfigs = listOf(
                        PowerLossExerciseConfigBackup(
                            routineExerciseId = "routine-1-re",
                            targetMode = "FUTURE_MODE",
                            thresholdPercent = 25,
                            updatedAt = 1L,
                        ),
                    ),
                ),
            ),
        )

        val target = Fixture(includeRawTelemetry = true)
        target.seedProfiles()
        val result = target.manager.importFromJson(hostileJson).getOrThrow()

        // Strict readers fail safe: unknown row versions and unknown target enums
        // are skipped with a warning — never crash, never arm POWER.
        assertEquals(0, result.entitiesWithErrors)
        assertEquals(1, result.powerLossSetCompanionsSkipped)
        assertEquals(1, result.powerLossExerciseConfigsSkipped)
        assertEquals(0, result.powerLossSetCompanionsImported)
        assertEquals(0, result.powerLossExerciseConfigsImported)
    }

    private fun seedPowerLossState(fixture: Fixture, sessionId: String, routineExerciseId: String) {
        // A completed set links the session to its routine exercise, so the
        // session-scoped backup path can scope per-exercise config rows to it.
        fixture.queries.insertCompletedSetIgnore(
            id = "$sessionId-completed-1",
            session_id = sessionId,
            planned_set_id = null,
            routine_exercise_id = routineExerciseId,
            set_number = 0L,
            set_type = "STANDARD",
            attempt_number = 1L,
            actual_reps = 8L,
            actual_weight_kg = 40.0,
            logged_rpe = null,
            is_pr = 0L,
            completed_at = 1_700_000_000_000L,
            set_end_reason = "POWER_LOSS",
        )
        fixture.queries.insertPowerLossSetCompanionIfAbsent(
            session_id = sessionId,
            set_id = "set-1",
            metric_version = 1L,
            target_mode = "POWER",
            threshold_percent = 25L,
            max_working_reps = 15L,
            require_two_consecutive = 1L,
            saved_nominal_reps = 12L,
            active_cables = "A,B",
            active_cable_provenance = "rep-metric-load-scan:first-working-attempt",
            reference_working_ordinal = 2L,
            reference_mcp_watts = 312.5,
            reference_rom_a_mm = null,
            reference_rom_b_mm = null,
            trigger_working_ordinal = 9L,
            winner_reason = "POWER_LOSS",
            short_rom_observed = 0L,
            power_loss_observed = 1L,
            loss_percent_at_decision = 21.5,
            created_at = 1_700_000_000_000L,
        )
        fixture.queries.insertPowerLossAttemptCompanionIfAbsent(
            session_id = sessionId,
            set_id = "set-1",
            working_concentric_ordinal = 9L,
            legacy_rep_index = null,
            completed = 0L,
            mcp_watts = null,
            eccentric_power_watts = null,
            concentric_duration_ms = null,
            eccentric_duration_ms = null,
            loss_percent_at_decision = 21.5,
            reference_working_ordinal = 2L,
            rom_a_mm = null,
            rom_b_mm = null,
            rom_a_percent_of_reference = null,
            rom_b_percent_of_reference = null,
            rom_trustworthy = 0L,
            quality = "",
            short_rom = 0L,
            power_loss_qualified = 1L,
        )
        fixture.queries.insertPowerLossExerciseConfigIfAbsent(
            routine_exercise_id = routineExerciseId,
            format_version = 1L,
            target_mode = "POWER",
            threshold_percent = 25L,
            max_working_reps = 15L,
            require_two_consecutive = 1L,
            saved_nominal_reps = 12L,
            updated_at = 1_700_000_000_000L,
        )
    }

    private data class SyncState(val portalOrigin: Long, val dirty: Boolean, val acknowledgedPush: Boolean, val updatedAt: Long?)

    private fun Fixture.syncState(id: String): SyncState {
        val row = queries.selectSessionById(id).executeAsOne()
        return SyncState(
            portalOrigin = row.portalOrigin,
            dirty = row.local_sync_generation > row.synced_sync_generation,
            acknowledgedPush = row.synced_sync_generation > 0L,
            updatedAt = row.updatedAt,
        )
    }

    @Test
    fun `every restore path leaves each session in the sync state its backup recorded`() = runTest {
        val t1 = 1_700_000_600_000L
        val t2 = 1_700_000_700_000L
        val source = Fixture(includeRawTelemetry = true)
        source.seedProfiles()
        listOf("local-never", "local-synced", "local-edited", "pulled-clean", "pulled-edited").forEach { id ->
            source.saveSession(id)
            source.insertMetric(id) // a child restore re-dirties its session; the markers must survive it
        }
        with(source.queries) {
            updateSessionTimestamp(t1, "local-synced"); markSessionSynced("local-synced")
            updateSessionTimestamp(t1, "local-edited"); markSessionSynced("local-edited")
            updateSessionExerciseTag(null, "Front Squat", t2, "local-edited")
            restoreSessionSyncMarkers(portalOrigin = 1L, updatedAt = t1, acknowledged = 1L, id = "pulled-clean")
            restoreSessionSyncMarkers(portalOrigin = 1L, updatedAt = t1, acknowledged = 1L, id = "pulled-edited")
            markWorkoutComponentDirty("pulled-edited") // edited on the phone after the pull
        }
        val full = source.manager.exportToJson()

        // Inserted rows: the restore reproduces exactly what the backup recorded.
        val inserted = Fixture()
        inserted.manager.importFromJson(full).getOrThrow()
        val expectedInserted = mapOf(
            "local-never" to SyncState(0L, dirty = true, acknowledgedPush = false, updatedAt = null),
            "local-synced" to SyncState(0L, dirty = false, acknowledgedPush = true, updatedAt = t1),
            "local-edited" to SyncState(0L, dirty = true, acknowledgedPush = false, updatedAt = t2),
            "pulled-clean" to SyncState(1L, dirty = false, acknowledgedPush = false, updatedAt = t1),
            "pulled-edited" to SyncState(1L, dirty = true, acknowledgedPush = false, updatedAt = t1),
        )
        expectedInserted.forEach { (id, expected) ->
            assertEquals(expected, inserted.syncState(id), "inserted $id")
        }

        // v6 file: no markers, so nothing is proven synced.
        val v6 = run {
            val root = testJson.parseToJsonElement(full).jsonObject
            val data = root.getValue("data").jsonObject
            val sessions = kotlinx.serialization.json.JsonArray(
                data.getValue("workoutSessions").jsonArray.map {
                    JsonObject(it.jsonObject - "updatedAt" - "portalOrigin" - "syncAcknowledged")
                },
            )
            JsonObject(root + ("version" to kotlinx.serialization.json.JsonPrimitive(6)) + ("data" to JsonObject(data + ("workoutSessions" to sessions)))).toString()
        }
        val legacy = Fixture()
        legacy.manager.importFromJson(v6).getOrThrow()
        listOf("local-never", "local-synced", "local-edited", "pulled-clean", "pulled-edited").forEach { id ->
            assertTrue(legacy.syncState(id).dirty, "v6 $id has no proof of sync and must upload")
        }

        // Matched rows: the target already holds the sessions (without their samples); the
        // restore adds the missing children. A dirty target row stays dirty. A clean one stays
        // clean only when the backup proves the portal already has those children
        // (acknowledged); otherwise the restored children reopen it for one upload.
        val backup = testJson.decodeFromString<BackupData>(full)
        val withoutSamples = testJson.encodeToString(backup.copy(data = backup.data.copy(metricSamples = emptyList())))
        val matched = Fixture()
        matched.manager.importFromJson(withoutSamples).getOrThrow()
        matched.queries.markWorkoutComponentDirty("pulled-clean") // edited on the target since: pending
        matched.queries.markSessionSynced("local-never") // the target uploaded it, parent only
        val before = expectedInserted.keys.associateWith { matched.syncState(it) }
        val result = matched.manager.importFromJson(full).getOrThrow()
        assertEquals(5, result.metricsImported, "every missing child restored")
        val expectedMatched = before + ("local-never" to before.getValue("local-never").copy(dirty = true))
        expectedMatched.forEach { (id, state) ->
            assertEquals(state, matched.syncState(id), "matched $id")
        }
        assertFalse(before.getValue("local-never").dirty)
        assertTrue(before.getValue("local-synced").let { !it.dirty && it.acknowledgedPush })
        assertTrue(before.getValue("pulled-clean").dirty)
    }

    // ---- PR 20: a permanently deleted profile never enters or leaves a backup ----

    @Test
    fun `a profile whose permanent delete is still pushing is left out of both exports`() = runTest {
        val pending = InMemoryPendingProfileDeletionStore()
        val source = Fixture(pendingProfileDeletionStore = pending)
        source.seedProfiles()
        source.saveSession("session-a")
        source.saveSession("session-b", profileId = PROFILE_B)
        source.saveRoutineOn("custom-row", progressionKg = 1f, profileId = PROFILE_B)
        listOf("default", PROFILE_B).forEach { profileId ->
            source.queries.insertPRFromMergeIgnore(
                "custom-row", "Custom Row", 30.0, 5L, 33.75, 100L, "Pump", "MAX_WEIGHT", 150.0,
                "COMBINED", 200L, null, 200L, profileId, 2L, "deleted-pr-$profileId",
            )
        }
        pending.add(PROFILE_B)

        listOf(
            testJson.decodeFromString<BackupData>(source.manager.exportToJson()),
            testJson.decodeFromString<BackupData>(File(source.manager.exportToCachePublic()).readText()),
        ).forEach { backup ->
            assertEquals(listOf("default"), backup.data.userProfiles.map { it.id })
            assertEquals(listOf("default"), backup.data.profilePreferences.map { it.profileId })
            assertEquals(listOf("session-a"), backup.data.workoutSessions.map { it.id })
            assertTrue(backup.data.routines.isEmpty() && backup.data.routineExercises.isEmpty())
            assertTrue(backup.data.personalRecords.isEmpty())
            assertEquals(listOf("default"), backup.data.personalRecordTombstones.map { it.profileId })
        }
    }

    @Test
    fun `restoring an older backup never brings back a permanently deleted profile`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.saveSession("session-a")
        source.saveSession("session-b", profileId = PROFILE_B)
        source.saveRoutineOn("custom-row", progressionKg = 1f, profileId = PROFILE_B)
        // B's standalone-workout note, and B's stats in the v1-v5 single-object shape.
        val exported = testJson.decodeFromString<BackupData>(source.manager.exportToJson())
        val olderBackup = testJson.encodeToString(
            exported.copy(
                data = exported.data.copy(
                    sessionNotes = listOf(SessionNotesBackup("session-b", "B's private note", 1L)),
                    gamificationStats = GamificationStatsBackup(totalWorkouts = 5, lastUpdated = 1L, profileId = PROFILE_B),
                    gamificationStatsByProfile = emptyList(),
                    personalRecordTombstones = listOf(
                        PersonalRecordBackup(
                            exerciseId = "custom-row", exerciseName = "Custom Row", weight = 30f, reps = 5,
                            oneRepMax = 33.75f, achievedAt = 100L, workoutMode = "Pump", profileId = PROFILE_B,
                            uuid = "deleted-profile-pr", deletedAt = 200L, updatedAt = 200L,
                        ),
                    ),
                ),
            ),
        )

        // Finalized delete: B's row is gone and only its scrubbed tombstone remains.
        val finalized = Fixture()
        finalized.seedProfiles()
        finalized.saveRoutineOn("custom-row", progressionKg = 1f, profileId = PROFILE_B)
        finalized.queries.softDeleteRoutine(1L, 1L, "routine-1")
        finalized.queries.scrubProfileTombstones(PROFILE_B) // PR 20's permanent-delete signature
        finalized.driver.execute(null, "DELETE FROM UserProfile WHERE id = '$PROFILE_B'", 0)
        // Still pushing: B's row is hidden and its id sits in the pending store.
        val pending = InMemoryPendingProfileDeletionStore().apply { add(PROFILE_B) }
        val pushing = Fixture(pendingProfileDeletionStore = pending)
        pushing.seedProfiles()

        listOf("finalized" to finalized, "pushing" to pushing).forEach { (case, target) ->
            val result = target.manager.importFromJson(olderBackup).getOrThrow()
            assertEquals(0, result.entitiesWithErrors, "$case: deleted rows are skipped, not failed")
            assertTrue(result.deletedProfileRowsSkipped > 0, "$case")
            assertEquals(null, target.queries.selectSessionById("session-b").executeAsOneOrNull(), "$case")
            assertTrue(target.queries.selectSessionById("session-a").executeAsOneOrNull() != null, "$case")
            assertEquals(null, target.queries.getSessionNotes("session-b").executeAsOneOrNull(), "$case: note dropped")
            assertEquals(null, target.queries.selectGamificationStats(PROFILE_B).executeAsOneOrNull(), "$case: stats dropped")
            assertNull(target.queries.selectPersonalRecordByUuid("deleted-profile-pr", PROFILE_B).executeAsOneOrNull())
        }
        assertEquals(null, finalized.queries.getProfileById(PROFILE_B).executeAsOneOrNull(), "no resurrected profile")
        assertEquals(1L, finalized.queries.selectRoutineById("routine-1").executeAsOne().deletedAt, "tombstone untouched")
    }

    @Test
    fun `a merged profile is not mistaken for a deleted one and its ownership transfer survives`() = runTest {
        // Merge of B into default: B's row goes, its workout deletion ledger stays, and an
        // ownership transfer tells the portal to move B's entities. Nothing is scrubbed.
        val source = Fixture()
        source.seedProfiles()
        with(source.queries) {
            insertWorkoutDeletion("mut-del", "user-1", PROFILE_B, "WORKOUT", "portal-b", null, 1L, "LOCAL")
            insertOwnershipTransferOutbox(
                "mut-transfer", "user-1", PROFILE_B, "default", "[\"portal-b\"]", "[]", "[]", "[]", 2L,
            )
        }
        source.driver.execute(null, "DELETE FROM UserProfile WHERE id = '$PROFILE_B'", 0)

        listOf(
            testJson.decodeFromString<BackupData>(source.manager.exportToJson()),
            testJson.decodeFromString<BackupData>(File(source.manager.exportToCachePublic()).readText()),
        ).forEach { backup ->
            assertEquals(listOf("mut-transfer"), backup.data.ownershipTransfers.map { it.mutationId })
            assertEquals(listOf("mut-del"), backup.data.workoutDeletions.map { it.mutationId })
        }

        val target = Fixture()
        target.queries.insertUserProfileIgnore("default", "Default", 0L, 1L, 1L)
        target.queries.insertDefaultProfilePreferences("default", 1L)
        val result = target.manager.importFromJson(source.manager.exportToJson()).getOrThrow()
        assertEquals(0, result.deletedProfileRowsSkipped)
        assertEquals(1, result.ownershipTransfersImported, "the pending transfer survives the restore")

        // Defence in depth: even a profile in the deleted set keeps its transfers.
        val filter = DeletedProfileBackupFilter(setOf(PROFILE_B))
        assertTrue(filter.keep("ownershipTransfers", """{"mutationId":"m","sourceProfileId":"$PROFILE_B","targetProfileId":"default"}"""))
        assertFalse(filter.keep("routines", """{"id":"r","profileId":"$PROFILE_B"}"""))
    }

    // ---- v1-v6 single-object gamification stats (the shipping app's format) ----

    @Test
    fun `a v6 backup restores its single gamification stats row`() = runTest {
        val target = Fixture()
        val result = target.manager.importFromJson(v6Backup(statsProfileId = "default", totalWorkouts = 9)).getOrThrow()

        assertEquals(1, result.gamificationStatsImported)
        val restored = target.queries.selectGamificationStats("default").executeAsOne()
        assertEquals(9L, restored.totalWorkouts)
        assertEquals(1_700_000_000_000L, restored.lastUpdated)
    }

    @Test
    fun `a v6 backup whose stats name a profile it does not carry is rejected and counted`() = runTest {
        val target = Fixture()
        val result = target.manager.importFromJson(v6Backup(statsProfileId = "ghost", totalWorkouts = 9)).getOrThrow()

        assertEquals(0, result.gamificationStatsImported)
        assertEquals(1, result.entitiesWithErrors)
        assertEquals(null, target.queries.selectGamificationStats("ghost").executeAsOneOrNull())
    }

    @Test
    fun `roundTrip_preservesRoutineAndPrSyncFields_prTombstones_customExerciseServerId_andRejectsOrphanNotes`() = runTest {
        val source = Fixture()
        source.seedProfiles()
        source.queries.insertExerciseIfAbsent(
            id = "custom-null-updated",
            name = "Custom Null Updated",
            displayName = null,
            description = null,
            created = 1L,
            muscleGroup = "Back",
            muscleGroups = "Back",
            muscles = null,
            equipment = "ROPE",
            movement = null,
            sidedness = null,
            grip = null,
            gripWidth = null,
            minRepRange = null,
            popularity = 0.0,
            archived = 0L,
            isFavorite = 0L,
            isCustom = 1L,
            timesPerformed = 0L,
            lastPerformed = null,
            aliases = null,
            defaultCableConfig = "DOUBLE",
            one_rep_max_kg = null,
            mvtOverrideMs = null,
            isBodyweight = null,
        )
        source.queries.restoreCustomExerciseSyncFields(
            updatedAt = null,
            serverId = "srv-custom-ex-1",
            deletedAt = 400L,
            id = "custom-null-updated",
        )
        source.queries.insertRoutineForBackup(
            id = "routine-synced",
            name = "Synced Routine",
            description = "Desc",
            createdAt = 10L,
            lastUsed = 20L,
            useCount = 3L,
            updatedAt = 100L,
            serverId = "srv-routine-1",
            deletedAt = null,
            profile_id = "default",
            groupId = null,
        )
        source.database.seedExercise("bench", "Bench Press")
        source.database.seedExercise("squat", "Squat")
        source.queries.insertPRFromMergeIgnore(
            exerciseId = "bench",
            exerciseName = "Bench Press",
            weight = 80.0,
            reps = 5L,
            oneRepMax = 93.33,
            achievedAt = 150L,
            workoutMode = "Old School",
            prType = "MAX_WEIGHT",
            volume = 400.0,
            phase = "COMBINED",
            updatedAt = 200L,
            serverId = "srv-pr-active",
            deletedAt = null,
            profile_id = "default",
            cable_count = 2L,
            uuid = "11111111-1111-4111-8111-111111111111",
        )
        source.queries.insertPRFromMergeIgnore(
            exerciseId = "squat",
            exerciseName = "Squat",
            weight = 100.0,
            reps = 3L,
            oneRepMax = 106.0,
            achievedAt = 160L,
            workoutMode = "Old School",
            prType = "MAX_WEIGHT",
            volume = 300.0,
            phase = "COMBINED",
            updatedAt = 300L,
            serverId = "srv-pr-deleted",
            deletedAt = 299L,
            profile_id = "default",
            cable_count = 2L,
            uuid = "22222222-2222-4222-8222-222222222222",
        )
        source.saveSession("live-routine-session-row", routineSessionId = "live-portal-routine")
        source.saveSession("live-standalone-session", routineSessionId = null)
        source.queries.upsertSessionNotes("live-portal-routine", "routine note", 500L)
        source.queries.upsertSessionNotes("live-standalone-session", "standalone note", 501L)

        val bufferedJson = source.manager.exportToJson()
        val streamingPath = source.manager.exportToCachePublic()
        val streamingJson = File(streamingPath).readText()
        File(streamingPath).delete()

        listOf(bufferedJson, streamingJson).forEach { exportedJson ->
            val envelope = testJson.decodeFromString<BackupData>(exportedJson)
            assertEquals(listOf("bench"), envelope.data.personalRecords.map { it.exerciseId })
            assertEquals(listOf("squat"), envelope.data.personalRecordTombstones.map { it.exerciseId })
            assertTrue(envelope.data.personalRecords.all { it.deletedAt == null }, "Older readers only see active PRs")
            val target = Fixture()
            target.database.seedExercise("bench", "Bench Press")
            target.database.seedExercise("squat", "Squat")

            val result = target.manager.importFromJson(exportedJson).getOrThrow()
            assertEquals(0, result.entitiesWithErrors)

            val restoredCustom = target.queries.selectExerciseById("custom-null-updated").executeAsOne()
            assertNull(restoredCustom.updatedAt)
            assertEquals("srv-custom-ex-1", restoredCustom.serverId)
            assertEquals(400L, restoredCustom.deletedAt)

            val restoredRoutine = target.queries.selectRoutineById("routine-synced").executeAsOne()
            assertEquals(100L, restoredRoutine.updatedAt)
            assertEquals("srv-routine-1", restoredRoutine.serverId)

            val activePr = target.queries.selectPersonalRecordsByExerciseId("bench").executeAsOne()
            assertEquals(200L, activePr.updatedAt)
            assertEquals("srv-pr-active", activePr.serverId)
            assertNull(activePr.deletedAt)

            val deletedPr = target.queries.selectPersonalRecordsByExerciseId("squat").executeAsOne()
            assertEquals(300L, deletedPr.updatedAt)
            assertEquals("srv-pr-deleted", deletedPr.serverId)
            assertEquals(299L, deletedPr.deletedAt)

            assertEquals("routine note", target.queries.getSessionNotes("live-portal-routine").executeAsOne().notes)
            assertEquals("standalone note", target.queries.getSessionNotes("live-standalone-session").executeAsOne().notes)

            val mixedEnvelope = envelope.copy(data = envelope.data.copy(
                personalRecords = envelope.data.personalRecords + envelope.data.personalRecordTombstones,
                personalRecordTombstones = emptyList(),
            ))
            val interimTarget = Fixture()
            interimTarget.database.seedExercise("bench", "Bench Press")
            interimTarget.database.seedExercise("squat", "Squat")
            val interimResult = interimTarget.manager.importFromJson(testJson.encodeToString(mixedEnvelope)).getOrThrow()
            assertEquals(0, interimResult.entitiesWithErrors)
            assertEquals(299L, interimTarget.queries.selectPersonalRecordsByExerciseId("squat").executeAsOne().deletedAt)
        }

        // Verify orphan SessionNotes (missing or soft-deleted parent WorkoutSession) are rejected and do not dirty.
        val orphanTarget = Fixture()
        orphanTarget.seedProfiles()
        orphanTarget.saveSession("soft-deleted-row", routineSessionId = "soft-deleted-portal")
        orphanTarget.queries.softDeleteSessionsByRoutineSessionId(1L, 1L, "soft-deleted-portal")
        val beforeGen = orphanTarget.queries.selectSessionById("soft-deleted-row").executeAsOne().local_sync_generation

        val orphanBackup = BackupData(
            version = CURRENT_BACKUP_VERSION,
            exportedAt = "2026-11-26T00:00:00Z",
            appVersion = "test",
            data = BackupContent(
                sessionNotes = listOf(
                    SessionNotesBackup("nonexistent-portal-id", "orphan note", 600L),
                    SessionNotesBackup("soft-deleted-portal", "deleted parent note", 601L),
                ),
            ),
        )
        val orphanResult = orphanTarget.manager.importFromJson(testJson.encodeToString(orphanBackup)).getOrThrow()
        assertEquals(0, orphanResult.sessionNotesImported)
        assertEquals(2, orphanResult.entitiesWithErrors)
        assertNull(orphanTarget.queries.getSessionNotes("nonexistent-portal-id").executeAsOneOrNull())
        assertNull(orphanTarget.queries.getSessionNotes("soft-deleted-portal").executeAsOneOrNull())
        assertEquals(
            beforeGen,
            orphanTarget.queries.selectSessionById("soft-deleted-row").executeAsOne().local_sync_generation,
        )
    }

    @Test
    fun `failed routineGroup import increments entitiesWithErrors without double-counting routineGroupsSkipped`() = runTest {
        val failingTarget = Fixture(
            failSessionInsertsWith = "SQLITE_CONSTRAINT constraint failed",
            failInsertsInto = "RoutineGroup",
        )
        failingTarget.seedProfiles()
        val payload = BackupData(
            version = CURRENT_BACKUP_VERSION,
            exportedAt = "2026-11-26T00:00:00Z",
            appVersion = "test",
            data = BackupContent(
                routineGroups = listOf(
                    RoutineGroupBackup(
                        id = "group-fail-1",
                        name = "Push Groups",
                        orderIndex = 0,
                        createdAt = 1_700_000_000_000L,
                        profileId = "default",
                    ),
                ),
            ),
        )

        val result = failingTarget.manager.importFromJson(testJson.encodeToString(payload)).getOrThrow()
        assertEquals(0, result.routineGroupsImported)
        assertEquals(0, result.routineGroupsSkipped)
        assertEquals(1, result.entitiesWithErrors)
    }

    /**
     * A v6 file as the shipping app writes it: a single `gamificationStats` object, and none
     * of the v7 sections. Built from a real export, then reshaped to the older wire format.
     */
    private suspend fun v6Backup(statsProfileId: String, totalWorkouts: Int): String {
        val source = Fixture()
        source.seedProfiles()
        val v7 = testJson.decodeFromString<BackupData>(source.manager.exportToJson())
        val v6 = v7.copy(
            version = 6,
            data = v7.data.copy(
                gamificationStats = GamificationStatsBackup(
                    totalWorkouts = totalWorkouts,
                    lastUpdated = 1_700_000_000_000L,
                    profileId = statsProfileId,
                ),
            ),
        )
        val root = testJson.parseToJsonElement(testJson.encodeToString(v6)).jsonObject
        val data = root.getValue("data").jsonObject
        val v6Data = JsonObject(data - "gamificationStatsByProfile" - "stockExerciseUserFields")
        return JsonObject(root + ("data" to v6Data)).toString()
    }

    // ---- fixtures ----

    /**
     * Fails every insert into [table] with [message], mirroring how a platform SQLite driver
     * reports it (Android: "database or disk is full (code 13 SQLITE_FULL)").
     */
    private class FailingSessionInsertDriver(
        private val delegate: SqlDriver,
        private val message: String?,
        private val table: String = "WorkoutSession",
    ) : SqlDriver by delegate {
        override fun execute(
            identifier: Int?,
            sql: String,
            parameters: Int,
            binders: (SqlPreparedStatement.() -> Unit)?,
        ): QueryResult<Long> {
            if (message != null && sql.contains("INTO $table")) throw IllegalStateException(message)
            return delegate.execute(identifier, sql, parameters, binders)
        }
    }

    private class Fixture(
        includeRawTelemetry: Boolean = false,
        portalTokenStorage: PortalTokenStorage? = null,
        preferencesManager: FakePreferencesManager? = null,
        failSessionInsertsWith: String? = null,
        failInsertsInto: String = "WorkoutSession",
        pendingProfileDeletionStore: InMemoryPendingProfileDeletionStore? = null,
    ) {
        val driver: SqlDriver = if (failSessionInsertsWith == null) {
            createTestDriver()
        } else {
            FailingSessionInsertDriver(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY), failSessionInsertsWith, failInsertsInto)
                .also(::createTestSchema)
        }
        val database = PhoenixDatabase(driver)
        val queries = database.phoenixDatabaseQueries
        private val workoutRepository = SqlDelightWorkoutRepository(database, FakeExerciseRepository())
        val manager = TestManager(database, includeRawTelemetry, portalTokenStorage, preferencesManager, pendingProfileDeletionStore)

        fun seedProfiles() {
            queries.insertUserProfileIgnore("default", "Default", 0L, 1L, 1L)
            queries.insertUserProfileIgnore(PROFILE_B, "B", 1L, 2L, 0L)
            queries.insertDefaultProfilePreferences("default", 1L)
            queries.insertDefaultProfilePreferences(PROFILE_B, 1L)
        }

        suspend fun saveRoutineOn(exerciseId: String, progressionKg: Float, profileId: String = "default") {
            database.seedExercise(exerciseId, exerciseId, isCustom = true)
            workoutRepository.saveRoutine(
                Routine(
                    id = "routine-1",
                    name = "Day",
                    profileId = profileId,
                    exercises = listOf(
                        RoutineExercise(
                            id = "routine-1-re",
                            exercise = Exercise(id = exerciseId, name = exerciseId, muscleGroup = "Chest"),
                            orderIndex = 0,
                            weightPerCableKg = 20f,
                            progressionKg = progressionKg,
                        ),
                    ),
                ),
            )
        }

        suspend fun saveSession(id: String, profileId: String = "default", routineSessionId: String? = null) {
            workoutRepository.saveSession(
                WorkoutSession(
                    id = id,
                    routineSessionId = routineSessionId,
                    routineName = routineSessionId?.let { "Day" },
                    timestamp = 1_700_000_000_000L,
                    mode = "OLD_SCHOOL",
                    reps = 8,
                    weightPerCableKg = 30f,
                    duration = 60_000L,
                    totalReps = 8,
                    workingReps = 8,
                    profileId = profileId,
                ),
            )
        }

        fun insertMetric(sessionId: String) {
            queries.insertMetric(sessionId, 1_700_000_000_100L, 0.5, null, 0.4, null, 30.0, null, 12.0, 0L)
        }

        fun insertStats(profileId: String, totalWorkouts: Long) {
            queries.upsertGamificationStats(
                totalWorkouts, 10L, 100L, 1L, 1L, 1L, 0L, null, null, 1_700_000_000_000L,
                profileId = profileId,
            )
        }
    }

    private class TestManager(
        database: PhoenixDatabase,
        override val includeRawTelemetryInBackups: Boolean,
        portalTokenStorage: PortalTokenStorage?,
        preferencesManager: FakePreferencesManager?,
        pendingProfileDeletionStore: InMemoryPendingProfileDeletionStore? = null,
    ) : BaseDataBackupManager(
        database,
        SqlDelightProfilePreferencesRepository(database),
        SqlDelightUserProfileRepository(
            database = database,
            profilePreferencesRepository = SqlDelightProfilePreferencesRepository(database),
            profileLocalSafetyStore = SettingsProfileLocalSafetyStore(MapSettings()),
            gamificationRepository = SqlDelightGamificationRepository(database),
        ),
        portalTokenStorage,
        preferencesManager,
        pendingProfileDeletionStore,
    ) {
        private val dir = kotlin.io.path.createTempDirectory("pr22-backups").toFile()

        suspend fun exportToCachePublic(): String = exportToCache()

        override fun createBackupWriter(): BackupJsonWriter =
            BackupJsonWriter(File.createTempFile("pr22-export-", ".json", dir).absolutePath)

        override suspend fun finalizeExport(tempFilePath: String): Result<String> = Result.success(tempFilePath)
        override suspend fun importFromFile(filePath: String): Result<ImportResult> = error("unused")
        override suspend fun shareBackup() = Unit
        override fun getSessionBackupDirectory(): String = dir.absolutePath
        override fun listBackupFileSizes(): List<Long> = emptyList()
        override fun openBackupFolder() = Unit
        override fun pruneOldBackups(keepCount: Int) = Unit
    }

    private companion object {
        const val PROFILE_B = "profile-b"
    }
}
