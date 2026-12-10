package com.devil.phoenixproject.data.integration.routinefeed

import com.devil.phoenixproject.data.repository.SqlDelightWorkoutRepository
import com.devil.phoenixproject.domain.csv.RoutineCsvFormat
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakeUserProfileRepository
import com.devil.phoenixproject.testutil.createTestDatabase
import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.datetime.LocalDate

class RoutineFeedDatabaseTest {
    @Test
    fun changedShaUpdatesSetsWithoutDuplicatingRoutineInSqlite() = runTest {
        val database = createTestDatabase()
        val exercises = FakeExerciseRepository().apply {
            addExercise(Exercise(id = "bench-id", name = "Bench Press", muscleGroup = "Chest", equipment = "BAR"))
        }
        database.phoenixDatabaseQueries.insertExercise(
            id = "bench-id", name = "Bench Press", displayName = null, description = null, created = 0L,
            muscleGroup = "Chest", muscleGroups = "Chest", muscles = null, equipment = "BAR", movement = null,
            sidedness = null, grip = null, gripWidth = null, minRepRange = null, popularity = 0.0, archived = 0L,
            isFavorite = 0L, isCustom = 0L, timesPerformed = 0L, lastPerformed = null, aliases = null,
            defaultCableConfig = "DOUBLE", one_rep_max_kg = null, mvtOverrideMs = null, isBodyweight = null,
        )
        database.phoenixDatabaseQueries.insertProfile("feed-profile", "Lifter", 0L, 1L, 1L)
        val workouts = SqlDelightWorkoutRepository(database, exercises)
        val profiles = FakeUserProfileRepository().apply { setActiveProfileForTest(id = "feed-profile") }
        var sha = "first"
        var reps = "8|8"
        var weights = "20|20"
        val client = RoutineFeedClient(MockEngine { request ->
            if (request.url.encodedPath.endsWith("/contents/feed")) {
                respond(
                    """[{"name":"Push.csv","path":"feed/Push.csv","type":"file","sha":"$sha"}]""",
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            } else {
                respond(
                    listOf(
                        RoutineCsvFormat.VERSION_LINE,
                        RoutineCsvFormat.COLUMNS.joinToString(","),
                        ",Push,,,,bench-id,Bench Press,0,,,,,$reps,$weights,90,OLD_SCHOOL,false,",
                    ).joinToString("\n"),
                )
            }
        })
        try {
            val sync = RoutineFeedSync(
                RoutineFeedConfig("owner/routines", "feed", "test-token"),
                client, workouts, exercises, profiles, MapSettings(),
            )
            sync.syncOnce()
            val originalId = workouts.getRoutineHeaders("feed-profile").single().id
            assertEquals(listOf(8, 8), workouts.getRoutineById(originalId)?.exercises?.single()?.setReps)
            sha = "second"
            reps = "12|10|8"
            weights = "25|25|25"

            sync.syncOnce()

            assertEquals(originalId, workouts.getRoutineHeaders("feed-profile").single().id)
            val stored = workouts.getRoutineById(originalId)!!.exercises.single()
            assertEquals(listOf(12, 10, 8), stored.setReps)
            assertEquals(listOf(25f, 25f, 25f), stored.setWeightsPerCableKg)
        } finally {
            client.close()
        }
    }

    @Test
    fun recordsTheFileDateForEachRoutineAndBackfillsOnce() = runTest {
        val database = createTestDatabase()
        val exercises = FakeExerciseRepository().apply {
            addExercise(Exercise(id = "bench-id", name = "Bench Press", muscleGroup = "Chest", equipment = "BAR"))
        }
        database.phoenixDatabaseQueries.insertExercise(
            id = "bench-id", name = "Bench Press", displayName = null, description = null, created = 0L,
            muscleGroup = "Chest", muscleGroups = "Chest", muscles = null, equipment = "BAR", movement = null,
            sidedness = null, grip = null, gripWidth = null, minRepRange = null, popularity = 0.0, archived = 0L,
            isFavorite = 0L, isCustom = 0L, timesPerformed = 0L, lastPerformed = null, aliases = null,
            defaultCableConfig = "DOUBLE", one_rep_max_kg = null, mvtOverrideMs = null, isBodyweight = null,
        )
        database.phoenixDatabaseQueries.insertProfile("feed-profile", "Lifter", 0L, 1L, 1L)
        val workouts = SqlDelightWorkoutRepository(database, exercises)
        val profiles = FakeUserProfileRepository().apply { setActiveProfileForTest(id = "feed-profile") }
        var fetches = 0
        val client = RoutineFeedClient(MockEngine { request ->
            if (request.url.encodedPath.endsWith("/contents/feed")) {
                respond(
                    """[{"name":"2026-12-09-full-body.csv","path":"feed/2026-12-09-full-body.csv","type":"file","sha":"a"},""" +
                        """{"name":"undated.csv","path":"feed/undated.csv","type":"file","sha":"b"}]""",
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            } else {
                fetches++
                val name = if (request.url.encodedPath.contains("full-body")) "Full Body (Dec 9)" else "Mine"
                respond(
                    listOf(
                        RoutineCsvFormat.VERSION_LINE,
                        RoutineCsvFormat.COLUMNS.joinToString(","),
                        ",$name,,,,bench-id,Bench Press,0,,,,,8|8,20|20,90,OLD_SCHOOL,false,",
                    ).joinToString("\n"),
                )
            }
        })
        val settings = MapSettings()
        val config = RoutineFeedConfig("owner/routines", "feed", "test-token")
        try {
            RoutineFeedSync(config, client, workouts, exercises, profiles, settings).syncOnce()
            val datedId = workouts.getRoutineHeaders("feed-profile").single { it.name == "Full Body (Dec 9)" }.id
            // Simulate a build from before scheduled dates: files imported, no dates recorded.
            settings.remove(RoutineFeedSync.DATES_KEY)
            settings.remove(RoutineFeedSync.DATED_KEY)

            val sync = RoutineFeedSync(config, client, workouts, exercises, profiles, settings)
            assertEquals(emptyMap(), sync.scheduledDates.value)
            sync.syncOnce()

            assertEquals(mapOf(datedId to LocalDate(2026, 12, 9)), sync.scheduledDates.value["feed-profile"])
            assertEquals(2, workouts.getRoutineHeaders("feed-profile").size, "the backfill only classifies; nothing is re-imported")

            fetches = 0
            sync.syncOnce()
            assertEquals(0, fetches, "the backfill runs once; unchanged files are not fetched again")
        } finally {
            client.close()
        }
    }

    @Test
    fun anUndatedFileOverwritingADatedRoutineClearsItsDate() = runTest {
        val database = createTestDatabase()
        val exercises = FakeExerciseRepository().apply {
            addExercise(Exercise(id = "bench-id", name = "Bench Press", muscleGroup = "Chest", equipment = "BAR"))
        }
        database.phoenixDatabaseQueries.insertExercise(
            id = "bench-id", name = "Bench Press", displayName = null, description = null, created = 0L,
            muscleGroup = "Chest", muscleGroups = "Chest", muscles = null, equipment = "BAR", movement = null,
            sidedness = null, grip = null, gripWidth = null, minRepRange = null, popularity = 0.0, archived = 0L,
            isFavorite = 0L, isCustom = 0L, timesPerformed = 0L, lastPerformed = null, aliases = null,
            defaultCableConfig = "DOUBLE", one_rep_max_kg = null, mvtOverrideMs = null, isBodyweight = null,
        )
        database.phoenixDatabaseQueries.insertProfile("feed-profile", "Lifter", 0L, 1L, 1L)
        val workouts = SqlDelightWorkoutRepository(database, exercises)
        val profiles = FakeUserProfileRepository().apply { setActiveProfileForTest(id = "feed-profile") }
        var fileName = "2026-12-09-push.csv"
        val client = RoutineFeedClient(MockEngine { request ->
            if (request.url.encodedPath.endsWith("/contents/feed")) {
                respond(
                    """[{"name":"$fileName","path":"feed/$fileName","type":"file","sha":"$fileName"}]""",
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            } else {
                respond(
                    listOf(
                        RoutineCsvFormat.VERSION_LINE,
                        RoutineCsvFormat.COLUMNS.joinToString(","),
                        ",Push,,,,bench-id,Bench Press,0,,,,,8|8,20|20,90,OLD_SCHOOL,false,",
                    ).joinToString("\n"),
                )
            }
        })
        try {
            val sync = RoutineFeedSync(RoutineFeedConfig("owner/routines", "feed", "test-token"), client, workouts, exercises, profiles, MapSettings())
            sync.syncOnce()
            assertEquals(1, sync.scheduledDates.value["feed-profile"]?.size)

            fileName = "push.csv"
            sync.syncOnce()

            assertEquals(emptyMap(), sync.scheduledDates.value["feed-profile"])
        } finally {
            client.close()
        }
    }

    @Test
    fun theBackfillNeverClearsADateAnImportJustSet() = runTest {
        val database = createTestDatabase()
        val exercises = FakeExerciseRepository().apply {
            addExercise(Exercise(id = "bench-id", name = "Bench Press", muscleGroup = "Chest", equipment = "BAR"))
        }
        database.phoenixDatabaseQueries.insertExercise(
            id = "bench-id", name = "Bench Press", displayName = null, description = null, created = 0L,
            muscleGroup = "Chest", muscleGroups = "Chest", muscles = null, equipment = "BAR", movement = null,
            sidedness = null, grip = null, gripWidth = null, minRepRange = null, popularity = 0.0, archived = 0L,
            isFavorite = 0L, isCustom = 0L, timesPerformed = 0L, lastPerformed = null, aliases = null,
            defaultCableConfig = "DOUBLE", one_rep_max_kg = null, mvtOverrideMs = null, isBodyweight = null,
        )
        database.phoenixDatabaseQueries.insertProfile("feed-profile", "Lifter", 0L, 1L, 1L)
        val workouts = SqlDelightWorkoutRepository(database, exercises)
        val profiles = FakeUserProfileRepository().apply { setActiveProfileForTest(id = "feed-profile") }
        val client = RoutineFeedClient(MockEngine { request ->
            if (request.url.encodedPath.endsWith("/contents/feed")) {
                respond(
                    """[{"name":"2026-12-09-push.csv","path":"feed/2026-12-09-push.csv","type":"file","sha":"new"},""" +
                        """{"name":"push.csv","path":"feed/push.csv","type":"file","sha":"old"}]""",
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            } else {
                respond(
                    listOf(
                        RoutineCsvFormat.VERSION_LINE,
                        RoutineCsvFormat.COLUMNS.joinToString(","),
                        ",Push,,,,bench-id,Bench Press,0,,,,,8|8,20|20,90,OLD_SCHOOL,false,",
                    ).joinToString("\n"),
                )
            }
        })
        try {
            // An older build imported push.csv; the dated file is new. Both write the routine "Push".
            val settings = MapSettings().apply {
                putString(RoutineFeedSync.SETTINGS_KEY, """{"feed-profile":{"feed/push.csv":"old"}}""")
                putString(RoutineFeedSync.CLASSIFIED_KEY, "feed-profile")
            }
            val sync = RoutineFeedSync(RoutineFeedConfig("owner/routines", "feed", "test-token"), client, workouts, exercises, profiles, settings)
            sync.syncOnce()

            val pushId = workouts.getRoutineHeaders("feed-profile").single().id
            assertEquals(mapOf(pushId to LocalDate(2026, 12, 9)), sync.scheduledDates.value["feed-profile"])
        } finally {
            client.close()
        }
    }

    @Test
    fun scheduledDateComesFromTheFileNamePrefix() {
        assertEquals(LocalDate(2026, 12, 9), RoutineFeedSync.scheduledDateOf("2026-12-09-full-body.csv"))
        assertNull(RoutineFeedSync.scheduledDateOf("full-body.csv"))
        assertNull(RoutineFeedSync.scheduledDateOf("2026-13-40-bad.csv"))
    }
}
