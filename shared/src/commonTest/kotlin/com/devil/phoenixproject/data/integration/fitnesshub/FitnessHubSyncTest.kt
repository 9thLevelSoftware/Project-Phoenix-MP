package com.devil.phoenixproject.data.integration.fitnesshub

import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.testutil.FakeUserProfileRepository
import com.devil.phoenixproject.testutil.FakeWorkoutRepository
import com.russhwolf.settings.MapSettings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import io.ktor.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FitnessHubSyncTest {
    @Test
    fun withoutConfigMakesNoHttpCalls() = runTest {
        val fixture = Fixture()
        fixture.sync(config = null).syncAutomatically()
        assertTrue(fixture.requests.isEmpty())
        assertEquals(false, fixture.sync(config = null).status.value.configured)
    }

    @Test
    fun firstSyncSendsFullHistoryThenOnlyWholeLastSevenPacificDays() = runTest {
        val fixture = Fixture()
        fixture.add("old", OLD_MS, "Squat")
        fixture.add("edge-before", BEFORE_WINDOW_MS, "Squat")
        fixture.add("edge-in", WINDOW_START_MS, "Bench Press")
        fixture.add("today", TODAY_MS, "RDL")

        fixture.sync().syncAutomatically()
        val first = fixture.bodies.single()
        assertEquals(listOf("Squat", "Squat", "Bench Press", "RDL").size, first.lines().size - 1)

        fixture.requests.clear()
        fixture.bodies.clear()
        fixture.sync().syncAutomatically()
        val rows = fixture.bodies.single().lines().drop(1)
        assertEquals(2, rows.size)
        assertTrue(rows[0].startsWith("2026-11-23 01:00:00,"), rows[0])
        assertTrue(rows[1].startsWith("2026-11-29 16:30:00,"), rows[1])
    }

    @Test
    fun requestUsesImportContractAndKeepsRecordedExerciseName() = runTest {
        val fixture = Fixture()
        fixture.add("today", TODAY_MS, "RDL")
        fixture.sync().syncAutomatically()
        val request = fixture.requests.single()
        assertEquals("/api/import/workouts", request.url.encodedPath)
        assertEquals("phoenix", request.url.parameters["source"])
        assertEquals("lb", request.url.parameters["unit"])
        assertEquals("Bearer test-token", request.headers["Authorization"])
        assertTrue(fixture.bodies.single().contains(",RDL,"))
        assertTrue(!fixture.bodies.single().contains("Deadlift"))
    }

    @Test
    fun failureCountsUpAndSuccessClearsItWithoutMarkingBackfillDone() = runTest {
        val fixture = Fixture()
        fixture.add("old", OLD_MS, "Squat")
        fixture.respondWith = HttpStatusCode.ServiceUnavailable
        fixture.sync().syncAutomatically()
        val sync = fixture.sync()
        sync.syncAutomatically()
        assertEquals(2, sync.status.value.consecutiveFailures)
        assertEquals(FitnessHubFailure.SERVER.message, sync.status.value.lastError)

        fixture.respondWith = HttpStatusCode.OK
        fixture.bodies.clear()
        sync.syncAutomatically()
        assertEquals(1, fixture.bodies.size, "the full history is retried until it lands once")
        assertEquals(0, sync.status.value.consecutiveFailures)
        assertNull(sync.status.value.lastError)
        assertNotNull(sync.status.value.lastSuccessMs)
    }

    @Test
    fun rejectedTokenSurfacesDedicatedMessage() = runTest {
        val fixture = Fixture()
        fixture.add("today", TODAY_MS, "Squat")
        fixture.respondWith = HttpStatusCode.Unauthorized
        val sync = fixture.sync()
        sync.syncAutomatically()
        assertEquals(FitnessHubFailure.REJECTED.message, sync.status.value.lastError)
    }

    @Test
    fun resendAllSendsEverythingAfterBackfill() = runTest {
        val fixture = Fixture()
        fixture.add("old", OLD_MS, "Squat")
        fixture.add("today", TODAY_MS, "Squat")
        val sync = fixture.sync()
        sync.syncAutomatically()
        fixture.bodies.clear()
        sync.resend(FitnessHubWindow.ALL)
        assertEquals(2, fixture.bodies.single().lines().size - 1)
        sync.resend(FitnessHubWindow.RECENT)
        assertEquals(1, fixture.bodies.last().lines().size - 1)
    }

    @Test
    fun emptyWindowSendsNothingAndDoesNotMarkBackfillDone() = runTest {
        val fixture = Fixture()
        val sync = fixture.sync()
        sync.syncAutomatically()
        assertTrue(fixture.requests.isEmpty())
        assertNull(sync.status.value.lastSuccessMs)

        fixture.add("restored", OLD_MS, "Squat")
        sync.syncAutomatically()
        assertEquals(1, fixture.bodies.size, "restored history still gets the full backfill")
    }

    @Test
    fun sessionsWithNoRepsAreNotSent() = runTest {
        val fixture = Fixture()
        fixture.add("stalled", TODAY_MS, "Squat", reps = 0)
        fixture.sync().syncAutomatically()
        assertTrue(fixture.requests.isEmpty())
    }

    @Test
    fun configNeedsHostAndTokenAndAddsHttpsScheme() {
        assertNull(FitnessHubConfig.from("", "t"))
        assertNull(FitnessHubConfig.from("host:8320", " "))
        assertEquals("https://host:8320", FitnessHubConfig.from("host:8320/", "t")?.baseUrl)
        assertEquals("http://host", FitnessHubConfig.from("http://host", "t")?.baseUrl)
    }

    private class Fixture {
        val settings = MapSettings()
        val workouts = FakeWorkoutRepository()
        val profiles = FakeUserProfileRepository().apply { setActiveProfileForTest() }
        val requests = mutableListOf<HttpRequestData>()
        val bodies = mutableListOf<String>()
        var respondWith = HttpStatusCode.OK
        private val client = FitnessHubClient(
            MockEngine { request ->
                requests += request
                bodies += (request.body as TextContent).text
                respond("""{"workouts":1}""", respondWith)
            },
        )

        suspend fun add(id: String, timestamp: Long, exercise: String, reps: Int = 5) = workouts.saveSession(
            WorkoutSession(
                id = id,
                timestamp = timestamp,
                mode = "OldSchool",
                reps = reps,
                weightPerCableKg = 50f,
                duration = 60_000L,
                totalReps = reps,
                warmupReps = 0,
                workingReps = reps,
                exerciseName = exercise,
            ),
        )

        fun sync(config: FitnessHubConfig? = FitnessHubConfig("https://hub.test", "test-token")) = FitnessHubSync(
            config = config,
            client = client,
            workoutRepository = workouts,
            userProfileRepository = profiles,
            settings = settings,
            nowMs = { NOW_MS },
        )
    }

    private companion object {
        const val NOW_MS = 1_796_000_400_000L // 2026-11-29 17:00 PST
        const val TODAY_MS = 1_795_998_600_000L // 2026-11-29 16:30 PST
        const val OLD_MS = 1_793_556_000_000L // 2026-11-01
        const val BEFORE_WINDOW_MS = 1_795_417_200_000L // 2026-11-22 23:00 PST
        const val WINDOW_START_MS = 1_795_424_400_000L // 2026-11-23 01:00 PST
    }
}
