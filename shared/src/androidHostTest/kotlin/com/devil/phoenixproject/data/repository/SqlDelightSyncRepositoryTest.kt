package com.devil.phoenixproject.data.repository

import com.devil.phoenixproject.data.local.ExerciseImporter
import com.devil.phoenixproject.data.sync.PersonalRecordSyncDto
import com.devil.phoenixproject.data.sync.PortalSyncAdapter
import com.devil.phoenixproject.data.sync.PortalPullAdapter
import com.devil.phoenixproject.data.sync.PullPersonalRecordDto
import com.devil.phoenixproject.data.sync.PortalSyncPayload
import com.devil.phoenixproject.data.sync.PullCycleDayDto
import com.devil.phoenixproject.data.sync.PullRoutineDto
import com.devil.phoenixproject.data.sync.PullRoutineExerciseDto
import com.devil.phoenixproject.data.sync.PullTrainingCycleDto
import com.devil.phoenixproject.data.sync.RoutineSyncDto
import com.devil.phoenixproject.data.sync.PortalCycleProgressStateSyncDto
import com.devil.phoenixproject.data.sync.WorkoutSessionSyncDto
import com.devil.phoenixproject.data.sync.PulledWorkoutDeletionDto
import com.devil.phoenixproject.domain.model.PRType
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.CycleProgression
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.domain.model.WorkoutPhase
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.testutil.FakePreferencesManager
import com.devil.phoenixproject.testutil.FakeUserProfileRepository
import com.devil.phoenixproject.testutil.createTestDatabase
import com.devil.phoenixproject.testutil.seedExercise
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test

class SqlDelightSyncRepositoryTest {

    private lateinit var database: com.devil.phoenixproject.database.PhoenixDatabase
    private lateinit var userProfileRepository: FakeUserProfileRepository
    private lateinit var repository: SqlDelightSyncRepository

    @Before
    fun setup() {
        database = createTestDatabase()
        userProfileRepository = FakeUserProfileRepository()
        userProfileRepository.setActiveProfileForTest(id = "active-profile")
        repository = SqlDelightSyncRepository(database, userProfileRepository)
    }

    @Test
    fun `dirty workout snapshot expands full parent and concurrent edit survives ack`() = runTest {
        insertHistoricalSession(
            id = "component-a",
            timestamp = 100L,
            exerciseId = "bench",
            exerciseName = "Bench",
            workingReps = 5L,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "active-profile",
            routineSessionId = "portal-parent",
        )
        insertHistoricalSession(
            id = "component-b",
            timestamp = 101L,
            exerciseId = "row",
            exerciseName = "Row",
            workingReps = 5L,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "active-profile",
            routineSessionId = "portal-parent",
        )

        val initial = repository.getDirtyWorkoutSnapshot("active-profile")
        repository.acknowledgeWorkoutSnapshot(initial, setOf("portal-parent"))
        database.phoenixDatabaseQueries.markWorkoutComponentDirty("component-a")

        val inFlight = repository.getDirtyWorkoutSnapshot("active-profile")
        assertEquals(setOf("component-a", "component-b"), inFlight.sessions.mapTo(linkedSetOf()) { it.id })
        database.phoenixDatabaseQueries.markWorkoutComponentDirty("component-a")
        repository.acknowledgeWorkoutSnapshot(inFlight, setOf("portal-parent"))

        val componentA = database.phoenixDatabaseQueries.selectSessionById("component-a").executeAsOne()
        assertTrue(componentA.local_sync_generation > componentA.synced_sync_generation)
        val retry = repository.getDirtyWorkoutSnapshot("active-profile")
        assertEquals(setOf("component-a", "component-b"), retry.sessions.mapTo(linkedSetOf()) { it.id })
    }

    @Test
    fun `notes only local edit dirties complete workout parent`() = runTest {
        listOf("component-a" to "bench", "component-b" to "row").forEachIndexed { index, pair ->
            insertHistoricalSession(
                id = pair.first,
                timestamp = 100L + index,
                exerciseId = pair.second,
                exerciseName = pair.second,
                workingReps = 5L,
                peakConcentricA = null,
                peakConcentricB = null,
                peakEccentricA = null,
                peakEccentricB = null,
                profileId = "active-profile",
                routineSessionId = "portal-parent",
            )
        }
        repository.saveLocalSessionNotes("portal-parent", "snapshot notes", 150L)
        val inFlight = repository.getDirtyWorkoutSnapshot("active-profile")

        repository.saveLocalSessionNotes("portal-parent", "concurrent notes", 200L)
        repository.acknowledgeWorkoutSnapshot(inFlight, setOf("portal-parent"))

        assertEquals("snapshot notes", inFlight.sessionNotesByPortalId.getValue("portal-parent").notes)
        assertEquals(
            "concurrent notes",
            database.phoenixDatabaseQueries.getSessionNotes("portal-parent").executeAsOne().notes,
        )
        val retry = repository.getDirtyWorkoutSnapshot("active-profile")
        assertEquals(setOf("component-a", "component-b"), retry.sessions.mapTo(linkedSetOf()) { it.id })
    }

    /**
     * Issue #972: clearing a Just Lift label must make the session eligible for the
     * portal push again. The clear bumps local_sync_generation once, so a previously
     * acknowledged (clean) row shows up in the next dirty snapshot. This is the
     * portal-eligibility proof; no portal HTTP is asserted here.
     */
    @Test
    fun `clearing a Just Lift label re-dirties a synced session for the portal`() = runTest {
        insertHistoricalSession(
            id = "label-clear-just-lift",
            timestamp = 100L,
            exerciseId = "bench",
            exerciseName = "Bench Press",
            workingReps = 5L,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "active-profile",
        )
        repository.acknowledgeWorkoutSnapshot(
            repository.getDirtyWorkoutSnapshot("active-profile"),
            setOf("label-clear-just-lift"),
        )
        val synced = database.phoenixDatabaseQueries.selectSessionById("label-clear-just-lift").executeAsOne()
        assertEquals(
            synced.synced_sync_generation,
            synced.local_sync_generation,
            "Precondition: the acknowledged row is clean",
        )

        SqlDelightWorkoutRepository(
            database,
            SqlDelightExerciseRepository(database, ExerciseImporter(database), FakePreferencesManager()),
        ).clearSessionExerciseTag("label-clear-just-lift")

        assertTrue(
            repository.getDirtyWorkoutSnapshot("active-profile").sessions.any { it.id == "label-clear-just-lift" },
            "a cleared label must be pushed to the portal",
        )
    }

    @Test
    fun `a pulled session naming an archived legacy catalogue id is remapped onto its replacement`() = runTest {
        // An older client uploaded history under the pre-catalogue id; the pull stores it as-is
        // (findExerciseId resolves ids directly, archived or not). The merge must heal it.
        database.seedExercise("ZZ92N8QsBdp6HCh3", name = "Bench Press", archived = true)
        database.seedExercise("Barbell_Bench_Press_-_Medium_Grip", name = "Barbell Bench Press - Medium Grip")

        repository.mergeAllPullData(
            ownerUserId = "owner-1",
            workoutDeletions = emptyList(),
            sessions = listOf(
                WorkoutSession(
                    id = "pulled-legacy",
                    timestamp = 100L,
                    mode = "OldSchool",
                    reps = 5,
                    weightPerCableKg = 20f,
                    totalReps = 5,
                    workingReps = 5,
                    exerciseId = "ZZ92N8QsBdp6HCh3",
                    exerciseName = "Bench Press",
                    profileId = "active-profile",
                ),
            ),
            routines = emptyList(),
            cycles = emptyList(),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = emptyList(),
            lastSync = 0L,
            profileId = "active-profile",
        )

        assertEquals(
            "Barbell_Bench_Press_-_Medium_Grip",
            database.phoenixDatabaseQueries.selectSessionById("pulled-legacy").executeAsOne().exerciseId,
        )
        assertTrue(database.phoenixDatabaseQueries.selectArchivedStockExerciseIdsNeedingRemap().executeAsList().isEmpty())
        // The corrected projection is local only: a pulled, server-owned row is never pushed back.
        assertTrue(
            repository.getDirtyWorkoutSnapshot("active-profile").sessions.none { it.id == "pulled-legacy" },
            "remapping a pulled session must not queue it for push",
        )
    }

    @Test
    fun `a pulled legacy catalogue id resolves to its replacement on a fresh install`() = runTest {
        // Fresh install: the current catalogue only, no archived legacy row for a later remap.
        database.seedExercise("Barbell_Bench_Press_-_Medium_Grip", name = "Barbell Bench Press - Medium Grip")

        assertEquals(
            "Barbell_Bench_Press_-_Medium_Grip",
            repository.findExerciseId(name = "Bench Press", muscleGroup = null, exerciseId = "ZZ92N8QsBdp6HCh3"),
        )
        // Not in the explicit id map: only the reviewed name fallback (Rack Pull -> Rack Pulls),
        // the same one the remapper uses, can resolve it.
        database.seedExercise("Rack_Pulls", name = "Rack Pulls", muscleGroup = "Back")
        assertEquals(
            "Rack_Pulls",
            repository.findExerciseId(name = "Rack Pull", muscleGroup = null, exerciseId = "legacy-rack-pull"),
        )
        // An id this device still holds (archived legacy row) is kept for the remapper to merge.
        database.seedExercise("b5d0f3d1-994b-4589-9d2b-b3f36f1412c7", name = "Bench Press ", archived = true)
        assertEquals(
            "b5d0f3d1-994b-4589-9d2b-b3f36f1412c7",
            repository.findExerciseId(name = "Bench Press", muscleGroup = null, exerciseId = "b5d0f3d1-994b-4589-9d2b-b3f36f1412c7"),
        )
    }

    @Test
    fun `a pulled routine exercise naming a retired catalogue id links to its replacement on a fresh install`() = runTest {
        // Fresh install: only replacement ids. One explicit mapping, one name-only mapping.
        database.seedExercise("Barbell_Bench_Press_-_Medium_Grip", name = "Barbell Bench Press - Medium Grip")
        database.seedExercise("Rack_Pulls", name = "Rack Pulls", muscleGroup = "Back")

        repository.mergePortalRoutines(
            routines = listOf(
                PullRoutineDto(
                    id = "routine-legacy-ids",
                    userId = "user",
                    name = "Old Client Routine",
                    updatedAt = 1_700_000_000_200,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = "rex-explicit",
                            routineId = "routine-legacy-ids",
                            name = "Bench Press",
                            muscleGroup = "Chest",
                            orderIndex = 0,
                            reps = 8,
                            weight = 25f,
                            exerciseId = "ZZ92N8QsBdp6HCh3",
                        ),
                        PullRoutineExerciseDto(
                            id = "rex-name-only",
                            routineId = "routine-legacy-ids",
                            name = "Rack Pull",
                            muscleGroup = "Back",
                            orderIndex = 1,
                            reps = 5,
                            weight = 60f,
                            exerciseId = "legacy-rack-pull",
                        ),
                    ),
                ),
            ),
            lastSync = 1_700_000_000_100,
            profileId = "active-profile",
        )

        val linked = database.phoenixDatabaseQueries
            .selectExercisesByRoutine("routine-legacy-ids")
            .executeAsList()
            .associate { it.id to it.exerciseId }
        assertEquals("Barbell_Bench_Press_-_Medium_Grip", linked["rex-explicit"])
        assertEquals("Rack_Pulls", linked["rex-name-only"])
    }

    @Test
    fun `remapping a locally recorded session queues the corrected id for push`() = runTest {
        database.seedExercise("ZZ92N8QsBdp6HCh3", name = "Bench Press", archived = true)
        database.seedExercise("Barbell_Bench_Press_-_Medium_Grip", name = "Barbell Bench Press - Medium Grip")
        insertHistoricalSession(
            id = "local-legacy",
            timestamp = 100L,
            exerciseId = "ZZ92N8QsBdp6HCh3",
            exerciseName = "Bench Press",
            workingReps = 5L,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "active-profile",
            routineSessionId = null,
        )
        repository.acknowledgeWorkoutSnapshot(repository.getDirtyWorkoutSnapshot("active-profile"), setOf("local-legacy"))
        assertTrue(repository.getDirtyWorkoutSnapshot("active-profile").sessions.isEmpty())

        com.devil.phoenixproject.data.local.LegacyCatalogueRemapper(database).remapIfNeeded()

        assertEquals(
            listOf("Barbell_Bench_Press_-_Medium_Grip"),
            repository.getDirtyWorkoutSnapshot("active-profile").sessions.map { it.exerciseId },
        )
    }

    @Test
    fun `whole workout tombstone removes soft deleted components and isolates other owner`() = runTest {
        val q = database.phoenixDatabaseQueries
        q.insertProfile("active-profile", "Active", 0L, 1L, 1L)
        q.insertProfile("other-profile", "Other", 1L, 1L, 0L)
        q.linkProfileToSupabase("owner-1", 1L, "active-profile")
        q.linkProfileToSupabase("owner-2", 1L, "other-profile")
        for ((id, owner) in listOf("live" to "active-profile", "soft" to "active-profile", "foreign" to "other-profile")) {
            insertHistoricalSession(id, 100L, "bench", "Bench", 5L, null, null, null, null, owner, routineSessionId = "parent")
        }
        q.softDeleteSession(1L, 1L, "soft")
        q.insertRoutineEffortIgnore("active-profile", "parent", 8L)
        q.insertRoutineEffortIgnore("other-profile", "parent", 9L)
        repository.mergeAllPullData(ownerUserId = "owner-1", workoutDeletions = listOf(PulledWorkoutDeletionDto(
            mutationId = "delete-group", profileId = "active-profile", scope = WorkoutDeletionScope.WORKOUT,
            portalSessionId = "parent", componentSessionId = null, deletedAt = "2026-09-20T12:00:00Z")),
            sessions = emptyList(), routines = emptyList(), cycles = emptyList(), badges = emptyList(),
            gamificationStats = null, personalRecords = emptyList(), lastSync = 0L, profileId = "active-profile")
        assertNull(q.selectSessionById("soft").executeAsOneOrNull())
        assertEquals(listOf("other-profile" to 9L), q.selectAllRoutineEffortRatings().executeAsList().map { it.profile_id to it.score })
    }

    @Test
    fun `claimed adoption refuses colliding owner run without losing either score`() = runTest {
        val q = database.phoenixDatabaseQueries
        q.insertProfile("source-profile", "Source", 1L, 1L, 0L)
        q.insertProfile("target-profile", "Target", 2L, 1L, 0L)
        q.linkProfileToSupabase("owner-a", 1L, "target-profile")
        q.insertLocalOwnershipClaimIfAbsent("owner-a", OwnershipEntityType.WORKOUT.name, "parent", "event", "source-profile", "target-profile", 10L)
        insertHistoricalSession("source", 100L, "bench", "Bench", 5L, null, null, null, null, "source-profile", routineSessionId = "parent")
        insertHistoricalSession("target", 100L, "bench", "Bench", 5L, null, null, null, null, "target-profile", routineSessionId = "parent")
        q.insertRoutineEffortIgnore("source-profile", "parent", 8L)
        q.insertRoutineEffortIgnore("target-profile", "parent", 9L)
        val incoming = WorkoutSession(id = "source", timestamp = 100L, mode = "OldSchool", reps = 5,
            weightPerCableKg = 20f, totalReps = 5, workingReps = 5, exerciseId = "bench", exerciseName = "Bench",
            routineSessionId = "parent", profileId = "source-profile")
        // The pull succeeds: the session moves as on main, and a rating collision keeps both scores.
        repository.mergeAllPullData(ownerUserId = "owner-a", workoutDeletions = emptyList(), sessions = listOf(incoming),
            routines = emptyList(), cycles = emptyList(), badges = emptyList(), gamificationStats = null,
            personalRecords = emptyList(), lastSync = 0L, profileId = "source-profile")
        assertEquals("target-profile", q.selectSessionById("source").executeAsOne().profile_id)
        assertEquals(setOf("source-profile" to 8L, "target-profile" to 9L), q.selectAllRoutineEffortRatings().executeAsList().map { it.profile_id to it.score }.toSet())
    }

    @Test
    fun `whole workout tombstone preserves same run rating belonging to another account`() = runTest {
        val q = database.phoenixDatabaseQueries
        q.insertProfile("active-profile", "Active", 0L, 1L, 1L)
        q.insertProfile("other-profile", "Other", 1L, 1L, 0L)
        q.linkProfileToSupabase("owner-1", 1L, "active-profile")
        q.linkProfileToSupabase("owner-2", 1L, "other-profile")
        for ((id, owner) in listOf("set-a" to "active-profile", "set-b" to "other-profile")) {
            insertHistoricalSession(id, 100L, "bench", "Bench", 5L, null, null, null, null, owner, routineSessionId = "parent")
            q.insertRoutineEffortIgnore(owner, "parent", if (owner == "active-profile") 8L else 9L)
        }
        repository.mergeAllPullData(ownerUserId = "owner-1", workoutDeletions = listOf(PulledWorkoutDeletionDto(
            mutationId = "delete-group", profileId = "active-profile", scope = WorkoutDeletionScope.WORKOUT,
            portalSessionId = "parent", componentSessionId = null, deletedAt = "2026-09-20T12:00:00Z")),
            sessions = emptyList(), routines = emptyList(), cycles = emptyList(), badges = emptyList(),
            gamificationStats = null, personalRecords = emptyList(), lastSync = 0L, profileId = "active-profile")
        assertNull(q.selectSessionById("set-a").executeAsOneOrNull())
        assertNotNull(q.selectSessionById("set-b").executeAsOneOrNull())
        assertEquals(listOf("other-profile" to 9L), q.selectAllRoutineEffortRatings().executeAsList().map { it.profile_id to it.score })
    }

    @Test
    fun `pulled component tombstones purge rating only after last group member`() = runTest {
        val q = database.phoenixDatabaseQueries
        q.insertProfile("active-profile", "Active", 0L, 1L, 1L)
        q.linkProfileToSupabase("owner-1", 1L, "active-profile")
        for (id in listOf("component-a", "component-b")) {
            insertHistoricalSession(id = id, timestamp = 100L, exerciseId = "bench", exerciseName = "Bench", workingReps = 5L, peakConcentricA = null, peakConcentricB = null, peakEccentricA = null, peakEccentricB = null, profileId = "active-profile", routineSessionId = "parent")
        }
        q.insertRoutineEffortIgnore("active-profile", "parent", 8L)
        suspend fun delete(id: String) = repository.mergeAllPullData(
            ownerUserId = "owner-1",
            workoutDeletions = listOf(PulledWorkoutDeletionDto(
                mutationId = "delete-$id", profileId = "active-profile", scope = WorkoutDeletionScope.COMPONENT,
                portalSessionId = "parent", componentSessionId = id, deletedAt = "2026-09-20T12:00:00Z",
            )),
            sessions = emptyList(), routines = emptyList(), cycles = emptyList(), badges = emptyList(),
            gamificationStats = null, personalRecords = emptyList(), lastSync = 0L, profileId = "active-profile",
        )
        delete("component-a")
        assertEquals(1, q.selectAllRoutineEffortRatings().executeAsList().size)
        delete("component-b")
        assertEquals(0, q.selectAllRoutineEffortRatings().executeAsList().size)
    }

    @Test
    fun `pulled workout tombstone is replay safe and blocks live resurrection`() = runTest {
        val deletion = PulledWorkoutDeletionDto(
            mutationId = "delete-1",
            profileId = "active-profile",
            scope = WorkoutDeletionScope.WORKOUT,
            portalSessionId = "portal-parent",
            deletedAt = "2026-09-20T12:00:00Z",
        )
        val staleLiveComponent = WorkoutSession(
            id = "component-a",
            timestamp = 100L,
            mode = "OldSchool",
            reps = 5,
            weightPerCableKg = 20f,
            totalReps = 5,
            workingReps = 5,
            exerciseId = "bench",
            exerciseName = "Bench",
            routineSessionId = "portal-parent",
            profileId = "active-profile",
        )

        repeat(2) {
            repository.mergeAllPullData(
                ownerUserId = "owner-1",
                workoutDeletions = listOf(deletion),
                sessions = listOf(staleLiveComponent),
                routines = emptyList(),
                cycles = emptyList(),
                badges = emptyList(),
                gamificationStats = null,
                personalRecords = emptyList(),
                lastSync = 0L,
                profileId = "active-profile",
            )
        }

        assertNull(database.phoenixDatabaseQueries.selectSessionById("component-a").executeAsOneOrNull())
        val retained = database.phoenixDatabaseQueries
            .selectWorkoutDeletionByMutationId("delete-1")
            .executeAsOne()
        assertEquals("owner-1", retained.owner_user_id)
        assertEquals("REMOTE", retained.source)

        assertFailsWith<IllegalStateException> {
            repository.mergeAllPullData(
                ownerUserId = "owner-1",
                workoutDeletions = listOf(deletion.copy(portalSessionId = "different-parent")),
                sessions = emptyList(),
                routines = emptyList(),
                cycles = emptyList(),
                badges = emptyList(),
                gamificationStats = null,
                personalRecords = emptyList(),
                lastSync = 0L,
                profileId = "active-profile",
            )
        }
    }

    @Test
    fun `account A workout tombstone retains ledger without deleting account B target`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("default", "Default", 0L, 1L, 1L)
        database.phoenixDatabaseQueries.linkProfileToSupabase("owner-b", 1L, "default")
        insertHistoricalSession(
            id = "foreign-component",
            timestamp = 100L,
            exerciseId = "bench",
            exerciseName = "Bench",
            workingReps = 5L,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "default",
            routineSessionId = "shared-parent",
        )

        repository.mergeAllPullData(
            ownerUserId = "owner-a",
            workoutDeletions = listOf(
                PulledWorkoutDeletionDto(
                    mutationId = "foreign-delete",
                    profileId = "default",
                    scope = WorkoutDeletionScope.WORKOUT,
                    portalSessionId = "shared-parent",
                    deletedAt = "2026-09-20T12:00:00Z",
                ),
            ),
            sessions = emptyList(),
            routines = emptyList(),
            cycles = emptyList(),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = emptyList(),
            lastSync = 0L,
            profileId = "default",
        )

        assertNotNull(database.phoenixDatabaseQueries.selectSessionById("foreign-component").executeAsOneOrNull())
        assertEquals(
            "owner-a",
            database.phoenixDatabaseQueries
                .selectWorkoutDeletionByMutationId("foreign-delete")
                .executeAsOne()
                .owner_user_id,
        )
    }

    @Test
    fun `component tombstone with mismatched portal parent does not delete target`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("default", "Default", 0L, 1L, 1L)
        database.phoenixDatabaseQueries.linkProfileToSupabase("owner-a", 1L, "default")
        insertHistoricalSession(
            id = "component-a",
            timestamp = 100L,
            exerciseId = "bench",
            exerciseName = "Bench",
            workingReps = 5L,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "default",
            routineSessionId = "actual-parent",
        )

        repository.mergeAllPullData(
            ownerUserId = "owner-a",
            workoutDeletions = listOf(
                PulledWorkoutDeletionDto(
                    mutationId = "wrong-parent-delete",
                    profileId = "default",
                    scope = WorkoutDeletionScope.COMPONENT,
                    portalSessionId = "different-parent",
                    componentSessionId = "component-a",
                    deletedAt = "2026-09-20T12:00:00Z",
                ),
            ),
            sessions = emptyList(),
            routines = emptyList(),
            cycles = emptyList(),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = emptyList(),
            lastSync = 0L,
            profileId = "default",
        )

        assertNotNull(database.phoenixDatabaseQueries.selectSessionById("component-a").executeAsOneOrNull())
        assertNotNull(
            database.phoenixDatabaseQueries
                .selectWorkoutDeletionByMutationId("wrong-parent-delete")
                .executeAsOneOrNull(),
        )
    }

    @Test
    fun `workout tombstone deletes only matching owner when portal parent collides`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("default", "Default", 0L, 1L, 1L)
        database.phoenixDatabaseQueries.linkProfileToSupabase("owner-a", 1L, "default")
        database.phoenixDatabaseQueries.insertProfile("profile-b", "B", 2L, 1L, 0L)
        database.phoenixDatabaseQueries.linkProfileToSupabase("owner-b", 1L, "profile-b")
        insertHistoricalSession(
            id = "component-owner-a",
            timestamp = 100L,
            exerciseId = "bench",
            exerciseName = "Bench",
            workingReps = 5L,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "default",
            routineSessionId = "shared-parent",
        )
        insertHistoricalSession(
            id = "component-owner-b",
            timestamp = 101L,
            exerciseId = "row",
            exerciseName = "Row",
            workingReps = 5L,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "profile-b",
            routineSessionId = "shared-parent",
        )

        repository.mergeAllPullData(
            ownerUserId = "owner-a",
            workoutDeletions = listOf(
                PulledWorkoutDeletionDto(
                    mutationId = "owner-a-workout-delete",
                    profileId = "default",
                    scope = WorkoutDeletionScope.WORKOUT,
                    portalSessionId = "shared-parent",
                    deletedAt = "2026-09-20T12:00:00Z",
                ),
            ),
            sessions = emptyList(),
            routines = emptyList(),
            cycles = emptyList(),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = emptyList(),
            lastSync = 0L,
            profileId = "default",
        )

        assertNull(database.phoenixDatabaseQueries.selectSessionById("component-owner-a").executeAsOneOrNull())
        assertNotNull(database.phoenixDatabaseQueries.selectSessionById("component-owner-b").executeAsOneOrNull())
    }

    @Test
    fun `component plus server derived workout tombstone removes final sibling and retains both ledgers`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("default", "Default", 0L, 1L, 1L)
        database.phoenixDatabaseQueries.linkProfileToSupabase("owner-a", 1L, "default")
        listOf("component-a" to "bench", "component-b" to "row").forEachIndexed { index, component ->
            insertHistoricalSession(
                id = component.first,
                timestamp = 100L + index,
                exerciseId = component.second,
                exerciseName = component.second,
                workingReps = 5L,
                peakConcentricA = null,
                peakConcentricB = null,
                peakEccentricA = null,
                peakEccentricB = null,
                profileId = "default",
                routineSessionId = "portal-parent",
            )
        }

        repository.mergeAllPullData(
            ownerUserId = "owner-a",
            workoutDeletions = listOf(
                PulledWorkoutDeletionDto(
                    mutationId = "component-delete",
                    profileId = "default",
                    scope = WorkoutDeletionScope.COMPONENT,
                    portalSessionId = "portal-parent",
                    componentSessionId = "component-a",
                    deletedAt = "2026-09-20T12:00:00Z",
                ),
                PulledWorkoutDeletionDto(
                    mutationId = "derived-workout-delete",
                    profileId = "default",
                    scope = WorkoutDeletionScope.WORKOUT,
                    portalSessionId = "portal-parent",
                    deletedAt = "2026-09-20T12:00:00Z",
                ),
            ),
            sessions = emptyList(),
            routines = emptyList(),
            cycles = emptyList(),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = emptyList(),
            lastSync = 0L,
            profileId = "default",
        )

        assertNull(database.phoenixDatabaseQueries.selectSessionById("component-a").executeAsOneOrNull())
        assertNull(database.phoenixDatabaseQueries.selectSessionById("component-b").executeAsOneOrNull())
        assertNotNull(
            database.phoenixDatabaseQueries
                .selectWorkoutDeletionByMutationId("component-delete")
                .executeAsOneOrNull(),
        )
        assertNotNull(
            database.phoenixDatabaseQueries
                .selectWorkoutDeletionByMutationId("derived-workout-delete")
                .executeAsOneOrNull(),
        )
    }

    @Test
    fun `retained claim moves local routine effort with adopted workout`() = runTest {
        val q = database.phoenixDatabaseQueries
        q.insertProfile("source-profile", "Source", 1L, 1L, 0L)
        q.insertProfile("target-profile", "Target", 2L, 1L, 0L)
        q.linkProfileToSupabase("owner-a", 1L, "target-profile")
        q.insertLocalOwnershipClaimIfAbsent("owner-a", OwnershipEntityType.WORKOUT.name, "portal-parent", "event", "source-profile", "target-profile", 10L)
        insertHistoricalSession("component-later", 100L, "bench", "Bench", 5L, null, null, null, null, "source-profile", routineSessionId = "portal-parent")
        q.insertRoutineEffortIgnore("source-profile", "portal-parent", 8L)
        val incoming = WorkoutSession(id = "component-later", timestamp = 100L, mode = "OldSchool", reps = 5,
            weightPerCableKg = 20f, totalReps = 5, workingReps = 5, exerciseId = "bench", exerciseName = "Bench",
            routineSessionId = "portal-parent", profileId = "source-profile")
        insertHistoricalSession("second", 101L, "bench", "Bench", 5L, null, null, null, null, "source-profile", routineSessionId = "portal-parent")
        // Independent pulls, with a previously unseen component arriving first. The
        // first projection must not occupy the destination and block the next pull.
        for (id in listOf("new-component", "component-later", "second", "component-later")) {
            repository.mergeAllPullData(ownerUserId = "owner-a", workoutDeletions = emptyList(), sessions = listOf(incoming.copy(id = id)),
                routines = emptyList(), cycles = emptyList(), badges = emptyList(), gamificationStats = null,
                personalRecords = emptyList(), lastSync = 0L, profileId = "source-profile")
            // Each claimed session moves with its own pull, as on main.
            assertEquals("target-profile", q.selectSessionById(id).executeAsOne().profile_id)
        }
        assertEquals(setOf("component-later", "second", "new-component"),
            q.selectAllSessionsForRoutineOwner("target-profile", "portal-parent").executeAsList().map { it.id }.toSet())
        // The rating follows only once the run has left the source profile (after "second").
        val ratings = q.selectAllRoutineEffortRatings().executeAsList()
        assertEquals(listOf("target-profile" to 8L), ratings.map { it.profile_id to it.score })
    }

    @Test
    fun `pull reconciles source rating when ownership event already moved the components`() = runTest {
        val q = database.phoenixDatabaseQueries
        q.insertProfile("source-profile", "Source", 1L, 1L, 0L)
        q.insertProfile("target-profile", "Target", 2L, 1L, 0L)
        q.linkProfileToSupabase("owner-a", 1L, "target-profile")
        q.insertLocalOwnershipClaimIfAbsent("owner-a", OwnershipEntityType.WORKOUT.name, "run", "event", "source-profile", "target-profile", 10L)
        insertHistoricalSession("moved", 100L, "bench", "Bench", 5L, null, null, null, null, "target-profile", routineSessionId = "run")
        q.insertRoutineEffortIgnore("source-profile", "run", 9L)
        val incoming = WorkoutSession(id = "moved", timestamp = 100L, mode = "OldSchool", reps = 5,
            weightPerCableKg = 20f, totalReps = 5, workingReps = 5, routineSessionId = "run")
        repository.mergeAllPullData(ownerUserId = "owner-a", workoutDeletions = emptyList(), sessions = listOf(incoming),
            routines = emptyList(), cycles = emptyList(), badges = emptyList(), gamificationStats = null,
            personalRecords = emptyList(), lastSync = 0L, profileId = "source-profile")
        assertEquals(listOf("target-profile" to 9L), q.selectAllRoutineEffortRatings().executeAsList().map { it.profile_id to it.score })
    }

    @Test
    fun `retained ownership claim routes a workout that arrives on a later pull`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("target-profile", "Recovered", 2L, 1L, 1L)
        database.phoenixDatabaseQueries.linkProfileToSupabase("owner-a", 1L, "target-profile")
        database.phoenixDatabaseQueries.insertLocalOwnershipClaimIfAbsent(
            ownerUserId = "owner-a",
            entityType = OwnershipEntityType.WORKOUT.name,
            entityId = "portal-parent",
            mutationId = "event-before-row",
            sourceProfileId = "source-profile",
            targetProfileId = "target-profile",
            transferredAt = 10L,
        )
        val incoming = WorkoutSession(
            id = "component-later",
            timestamp = 100L,
            mode = "OldSchool",
            reps = 5,
            weightPerCableKg = 20f,
            totalReps = 5,
            workingReps = 5,
            exerciseId = "bench",
            exerciseName = "Bench",
            routineSessionId = "portal-parent",
            profileId = "source-profile",
        )

        repository.mergeAllPullData(
            ownerUserId = "owner-a",
            workoutDeletions = emptyList(),
            sessions = listOf(incoming),
            routines = emptyList(),
            cycles = emptyList(),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = emptyList(),
            lastSync = 0L,
            profileId = "source-profile",
        )

        assertEquals(
            "target-profile",
            database.phoenixDatabaseQueries.selectSessionById("component-later").executeAsOne().profile_id,
        )
        assertEquals(
            "target-profile",
            database.phoenixDatabaseQueries.selectLocalOwnershipClaim(
                "owner-a",
                OwnershipEntityType.WORKOUT.name,
                "portal-parent",
            ).executeAsOne().target_profile_id,
        )
    }

    @Test
    fun `retained claims route later routine cycle state and personal record roots`() = runTest {
        val queries = database.phoenixDatabaseQueries
        queries.insertProfile("claimed-target", "Claimed", 3L, 1L, 0L)
        queries.linkProfileToSupabase("owner-a", 1L, "claimed-target")
        listOf(
            OwnershipEntityType.ROUTINE to "routine-later",
            OwnershipEntityType.CYCLE to "cycle-later",
            OwnershipEntityType.PERSONAL_RECORD to "pr-later",
        ).forEach { (type, id) ->
            queries.insertLocalOwnershipClaimIfAbsent(
                ownerUserId = "owner-a",
                entityType = type.name,
                entityId = id,
                mutationId = "claim-${type.name}",
                sourceProfileId = "default",
                targetProfileId = "claimed-target",
                transferredAt = 10L,
            )
        }

        repository.mergeAllPullData(
            ownerUserId = "owner-a",
            workoutDeletions = emptyList(),
            sessions = emptyList(),
            routines = listOf(PullRoutineDto(id = "routine-later", name = "Later routine", updatedAt = 20L)),
            cycles = listOf(
                PullTrainingCycleDto(
                    id = "cycle-later",
                    name = "Later cycle",
                    updatedAt = kotlin.time.Instant.fromEpochMilliseconds(20L).toString(),
                ),
            ),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = listOf(
                PersonalRecordSyncDto(
                    clientId = "pr-later",
                    exerciseId = "bench",
                    exerciseName = "Bench",
                    weight = 50f,
                    reps = 5,
                    oneRepMax = 56f,
                    achievedAt = 15L,
                    workoutMode = "OldSchool",
                    createdAt = 15L,
                    updatedAt = 20L,
                ),
            ),
            lastSync = 0L,
            profileId = "default",
        )

        assertEquals("claimed-target", queries.selectRoutineById("routine-later").executeAsOne().profile_id)
        assertEquals("claimed-target", queries.selectTrainingCycleById("cycle-later").executeAsOne().profile_id)
        assertEquals("claimed-target", queries.selectCycleSyncState("cycle-later").executeAsOne().profile_id)
        assertEquals(
            "claimed-target",
            queries.selectAllRecords("claimed-target").executeAsList().single { it.uuid == "pr-later" }.profile_id,
        )
    }

    @Test
    fun `retained ownership claim rejects a target bound to another account`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("foreign-target", "Foreign", 2L, 1L, 1L)
        database.phoenixDatabaseQueries.linkProfileToSupabase("owner-b", 1L, "foreign-target")
        database.phoenixDatabaseQueries.insertLocalOwnershipClaimIfAbsent(
            ownerUserId = "owner-a",
            entityType = OwnershipEntityType.WORKOUT.name,
            entityId = "portal-parent",
            mutationId = "foreign-target-event",
            sourceProfileId = "source-profile",
            targetProfileId = "foreign-target",
            transferredAt = 10L,
        )
        val incoming = WorkoutSession(
            id = "component-later",
            timestamp = 100L,
            mode = "OldSchool",
            reps = 5,
            weightPerCableKg = 20f,
            totalReps = 5,
            workingReps = 5,
            exerciseId = "bench",
            exerciseName = "Bench",
            routineSessionId = "portal-parent",
            profileId = "source-profile",
        )

        assertFailsWith<IllegalStateException> {
            repository.mergeAllPullData(
                ownerUserId = "owner-a",
                workoutDeletions = emptyList(),
                sessions = listOf(incoming),
                routines = emptyList(),
                cycles = emptyList(),
                badges = emptyList(),
                gamificationStats = null,
                personalRecords = emptyList(),
                lastSync = 0L,
                profileId = "source-profile",
            )
        }

        assertNull(database.phoenixDatabaseQueries.selectSessionById("component-later").executeAsOneOrNull())
    }

    @Test
    fun `mergeSessions uses active profile id`() = runTest {
        repository.mergeSessions(
            sessions = listOf(
                WorkoutSessionSyncDto(
                    clientId = "session-profile-b",
                    serverId = "server-session-profile-b",
                    timestamp = 1_700_000_000_000,
                    mode = "Old School",
                    targetReps = 8,
                    weightPerCableKg = 42.5f,
                    duration = 120,
                    totalReps = 24,
                    exerciseId = "bench",
                    exerciseName = "Bench Press",
                    createdAt = 1_700_000_000_000,
                    updatedAt = 1_700_000_000_100,
                ),
            ),
        )

        val session = database.phoenixDatabaseQueries
            .selectSessionById("session-profile-b")
            .executeAsOneOrNull()

        assertNotNull(session)
        assertEquals("active-profile", session.profile_id)
    }

    @Test
    fun `mergeSessions preserves local rack context for existing legacy server session`() = runTest {
        val rackItemsJson = """[{"id":"vest","name":"Weighted vest"}]"""
        insertHistoricalSession(
            id = "local-rack-session",
            timestamp = 1_700_000_000_000,
            exerciseId = "pull-up",
            exerciseName = "Pull Up",
            workingReps = 8,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "active-profile",
            externalAddedLoadKg = 12.5,
            counterweightKg = 3.0,
            rackItemsJson = rackItemsJson,
        )
        database.phoenixDatabaseQueries.updateSessionServerId("server-rack-session", "local-rack-session")

        repository.mergeSessions(
            sessions = listOf(
                WorkoutSessionSyncDto(
                    clientId = "remote-rack-session",
                    serverId = "server-rack-session",
                    timestamp = 1_700_000_000_100,
                    mode = "Old School",
                    targetReps = 10,
                    weightPerCableKg = 30f,
                    duration = 90,
                    totalReps = 10,
                    exerciseId = "pull-up",
                    exerciseName = "Pull Up",
                    createdAt = 1_700_000_000_100,
                    updatedAt = 1_700_000_000_200,
                ),
            ),
        )

        val session = database.phoenixDatabaseQueries
            .selectSessionById("local-rack-session")
            .executeAsOne()

        assertEquals(12.5, session.externalAddedLoadKg)
        assertEquals(3.0, session.counterweightKg)
        assertEquals(rackItemsJson, session.rackItemsJson)
        assertEquals(2L, session.display_multiplier)
    }

    @Test
    fun `mergeSessions updates portal origin without deleting metric children`() = runTest {
        repository.mergeSessions(listOf(syncSession("portal-child", updatedAt = 200L, duration = 20L)))
        database.phoenixDatabaseQueries.insertMetric(
            sessionId = "portal-child",
            timestamp = 10L,
            position = 1.0,
            positionB = null,
            velocity = null,
            velocityB = null,
            load = null,
            loadB = null,
            power = null,
            status = 0L,
        )

        repository.mergeSessions(listOf(syncSession("portal-child", updatedAt = 300L, duration = 30L)))

        val session = database.phoenixDatabaseQueries.selectSessionById("portal-child").executeAsOne()
        assertEquals(30L, session.duration)
        assertEquals(1, database.phoenixDatabaseQueries.selectMetricsBySession("portal-child").executeAsList().size)
    }

    @Test
    fun `mergeSessions rejects stale portal replay`() = runTest {
        repository.mergeSessions(listOf(syncSession("portal-stale", updatedAt = 300L, duration = 30L)))

        repository.mergeSessions(listOf(syncSession("portal-stale", updatedAt = 200L, duration = 20L)))

        val session = database.phoenixDatabaseQueries.selectSessionById("portal-stale").executeAsOne()
        assertEquals(30L, session.duration)
        assertEquals(300L, session.updatedAt)
    }

    @Test
    fun `mergeSessions preserves local origin capture and ownership`() = runTest {
        insertHistoricalSession(
            id = "local-capture",
            timestamp = 100L,
            exerciseId = "bench",
            exerciseName = "Bench Press",
            workingReps = 8,
            peakConcentricA = 42.0,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "active-profile",
        )
        database.phoenixDatabaseQueries.updateSessionTimestamp(250L, "local-capture")

        repository.mergeSessions(
            listOf(
                syncSession(
                    id = "local-capture",
                    updatedAt = 300L,
                    duration = 1L,
                    weightPerCableKg = 1f,
                ),
            ),
        )

        val session = database.phoenixDatabaseQueries.selectSessionById("local-capture").executeAsOne()
        assertEquals(60_000L, session.duration)
        assertEquals(20.0, session.weightPerCableKg)
        assertEquals(42.0, session.peakForceConcentricA)
        assertEquals("active-profile", session.profile_id)
        assertEquals(250L, session.updatedAt)
    }

    @Test
    fun `mergeSessions never resurrects a retained tombstone`() = runTest {
        repository.mergeSessions(
            listOf(syncSession("portal-deleted", updatedAt = 200L, duration = 20L, deletedAt = 190L)),
        )

        repository.mergeSessions(
            listOf(syncSession("portal-deleted", updatedAt = 300L, duration = 30L, deletedAt = null)),
        )

        val session = database.phoenixDatabaseQueries.selectSessionById("portal-deleted").executeAsOne()
        assertEquals(190L, session.deletedAt)
        assertEquals(20L, session.duration)
        assertEquals(200L, session.updatedAt)
    }

    @Test
    fun `mergePRs uses active profile id`() = runTest {
        repository.mergePRs(
            records = listOf(
                PersonalRecordSyncDto(
                    clientId = "pr-profile-b",
                    serverId = "server-pr-profile-b",
                    exerciseId = "deadlift",
                    exerciseName = "Deadlift",
                    weight = 85f,
                    reps = 5,
                    oneRepMax = 99.17f,
                    achievedAt = 1_700_000_000_000,
                    workoutMode = "Old School",
                    prType = PRType.MAX_WEIGHT.name,
                    volume = 425f,
                    createdAt = 1_700_000_000_000,
                    updatedAt = 1_700_000_000_100,
                ),
            ),
        )

        val profileRecord = database.phoenixDatabaseQueries.selectPR(
            exerciseId = "deadlift",
            workoutMode = "Old School",
            prType = PRType.MAX_WEIGHT.name,
            phase = "COMBINED",
            profileId = "active-profile",
        ).executeAsOneOrNull()

        assertNotNull(profileRecord)
        assertEquals("active-profile", profileRecord.profile_id)
    }

    @Test
    fun `getFullPRsModifiedSince preserves profile id and cable count`() = runTest {
        database.phoenixDatabaseQueries.insertRecord(
            exerciseId = "deadlift",
            exerciseName = "Deadlift",
            weight = 85.0,
            reps = 5L,
            oneRepMax = 99.17,
            achievedAt = 1_700_000_000_000L,
            workoutMode = "OldSchool",
            prType = PRType.MAX_WEIGHT.name,
            volume = 425.0,
            phase = WorkoutPhase.CONCENTRIC.name,
            profile_id = "active-profile",
            cable_count = 2L,
            uuid = null,
        )

        val records = repository.getFullPRsModifiedSince(0L, "active-profile")

        val record = assertNotNull(records.singleOrNull())
        assertEquals("active-profile", record.profileId)
        assertEquals(2, record.cableCount)
        assertEquals(WorkoutPhase.CONCENTRIC, record.phase)
    }

    @Test
    fun `mergePersonalRecords keeps a newer tombstone and rejects stale active replay`() = runTest {
        val prId = "12345678-1234-4abc-8def-1234567890cc"
        fun syncDto(updatedAt: Long, deletedAt: Long?, weight: Float = 85f) = PersonalRecordSyncDto(
            clientId = prId,
            serverId = prId,
            exerciseId = "deadlift",
            exerciseName = "Deadlift",
            weight = weight,
            reps = 5,
            oneRepMax = weight * 1.1667f,
            achievedAt = 1_700_000_000_000L,
            workoutMode = "Old School",
            prType = PRType.MAX_WEIGHT.name,
            volume = weight * 5,
            createdAt = 1_700_000_000_000L,
            updatedAt = updatedAt,
            deletedAt = deletedAt,
        )

        repository.mergePersonalRecords(listOf(syncDto(100L, null)), "active-profile")
        repository.mergePersonalRecords(listOf(syncDto(200L, 200L, weight = 0f)), "active-profile")
        repository.mergePersonalRecords(listOf(syncDto(150L, null)), "active-profile")

        val row = database.phoenixDatabaseQueries.selectAllRecordsSync().executeAsOne()
        assertEquals(200L, row.updatedAt)
        assertEquals(200L, row.deletedAt)
        assertEquals(85.0, row.weight)
        assertEquals(425.0, row.volume)
    }

    @Test
    fun `mergePersonalRecords lets a newer active update restore a tombstoned row`() = runTest {
        val prId = "12345678-1234-4abc-8def-1234567890ce"
        fun syncDto(weight: Float, updatedAt: Long, deletedAt: Long?) = PersonalRecordSyncDto(
            clientId = prId,
            serverId = prId,
            exerciseId = "deadlift",
            exerciseName = "Deadlift",
            weight = weight,
            reps = 5,
            oneRepMax = weight * 1.1667f,
            achievedAt = 1_700_000_000_000L,
            workoutMode = "Old School",
            prType = PRType.MAX_WEIGHT.name,
            volume = weight * 5,
            createdAt = 1_700_000_000_000L,
            updatedAt = updatedAt,
            deletedAt = deletedAt,
        )

        repository.mergePersonalRecords(listOf(syncDto(85f, 200L, 200L)), "active-profile")
        repository.mergePersonalRecords(listOf(syncDto(90f, 300L, null)), "active-profile")

        val row = database.phoenixDatabaseQueries.selectAllRecordsSync().executeAsOne()
        assertEquals(300L, row.updatedAt)
        assertNull(row.deletedAt)
        assertEquals(90.0, row.weight)
        assertEquals(450.0, row.volume)
    }

    @Test
    fun `mergePersonalRecords materializes a tombstone received before its active row`() = runTest {
        val prId = "12345678-1234-4abc-8def-1234567890cd"
        repository.mergePersonalRecords(
            listOf(
                PersonalRecordSyncDto(
                    clientId = prId,
                    serverId = prId,
                    exerciseId = "deadlift",
                    exerciseName = "Deadlift",
                    weight = 85f,
                    reps = 5,
                    oneRepMax = 99.17f,
                    achievedAt = 1_700_000_000_000L,
                    workoutMode = "Old School",
                    prType = PRType.MAX_WEIGHT.name,
                    volume = 425f,
                    createdAt = 1_700_000_000_000L,
                    updatedAt = 200L,
                    deletedAt = 200L,
                ),
            ),
            "active-profile",
        )

        val row = database.phoenixDatabaseQueries.selectAllRecordsSync().executeAsOne()
        assertEquals(prId, row.uuid)
        assertEquals(200L, row.updatedAt)
        assertEquals(200L, row.deletedAt)
    }

    @Test
    fun `mergePersonalRecords adopts server uuid on key match even when workoutMode differs`() = runTest {
        val serverUuid = "12345678-1234-4abc-8def-1234567890ab"
        database.phoenixDatabaseQueries.insertRecord(
            exerciseId = "deadlift",
            exerciseName = "Deadlift",
            weight = 85.0,
            reps = 5L,
            oneRepMax = 99.17,
            achievedAt = 1_700_000_000_000L,
            workoutMode = "Old School",
            prType = PRType.MAX_WEIGHT.name,
            volume = 425.0,
            phase = WorkoutPhase.COMBINED.name,
            profile_id = "active-profile",
            cable_count = 2L,
            uuid = null,
        )

        repository.mergePersonalRecords(
            records = listOf(
                PersonalRecordSyncDto(
                    clientId = serverUuid,
                    serverId = serverUuid,
                    exerciseId = "deadlift",
                    exerciseName = "Deadlift",
                    weight = 85f,
                    reps = 5,
                    oneRepMax = 99.17f,
                    achievedAt = 1_700_000_000_000L,
                    workoutMode = "MAX_WEIGHT",
                    prType = PRType.MAX_WEIGHT.name,
                    phase = WorkoutPhase.COMBINED.name,
                    volume = 425f,
                    cableCount = 2,
                    createdAt = 1_700_000_000_000L,
                    updatedAt = 1_700_000_000_100L,
                ),
            ),
            profileId = "active-profile",
        )

        val rows = database.phoenixDatabaseQueries
            .selectAllRecords(profileId = "active-profile")
            .executeAsList()

        assertEquals(1, rows.size, "UUID adoption should prevent a duplicate row when only workoutMode drifts")
        assertEquals(serverUuid, rows.single().uuid)
        assertEquals("Old School", rows.single().workoutMode)
    }

    @Test
    fun `mergePersonalRecords adopts server uuid onto one duplicate key candidate`() = runTest {
        val serverUuid = "13345678-1234-4abc-8def-1234567890ab"
        database.phoenixDatabaseQueries.insertRecord(
            exerciseId = "deadlift",
            exerciseName = "Deadlift",
            weight = 85.0,
            reps = 5L,
            oneRepMax = 99.17,
            achievedAt = 1_700_000_000_000L,
            workoutMode = "Old School",
            prType = PRType.MAX_WEIGHT.name,
            volume = 425.0,
            phase = WorkoutPhase.COMBINED.name,
            profile_id = "active-profile",
            cable_count = 2L,
            uuid = null,
        )
        database.phoenixDatabaseQueries.insertRecord(
            exerciseId = "deadlift",
            exerciseName = "Deadlift",
            weight = 85.0,
            reps = 5L,
            oneRepMax = 99.17,
            achievedAt = 1_700_000_000_000L,
            workoutMode = "Echo",
            prType = PRType.MAX_WEIGHT.name,
            volume = 425.0,
            phase = WorkoutPhase.COMBINED.name,
            profile_id = "active-profile",
            cable_count = 2L,
            uuid = null,
        )

        repository.mergePersonalRecords(
            records = listOf(
                PersonalRecordSyncDto(
                    clientId = serverUuid,
                    serverId = serverUuid,
                    exerciseId = "deadlift",
                    exerciseName = "Deadlift",
                    weight = 85f,
                    reps = 5,
                    oneRepMax = 99.17f,
                    achievedAt = 1_700_000_000_000L,
                    workoutMode = "MAX_WEIGHT",
                    prType = PRType.MAX_WEIGHT.name,
                    phase = WorkoutPhase.COMBINED.name,
                    volume = 425f,
                    cableCount = 2,
                    createdAt = 1_700_000_000_000L,
                    updatedAt = 1_700_000_000_100L,
                ),
            ),
            profileId = "active-profile",
        )

        val rows = database.phoenixDatabaseQueries
            .selectAllRecords(profileId = "active-profile")
            .executeAsList()

        assertEquals(2, rows.size, "Adoption should not stamp the server UUID onto multiple local candidates")
        assertEquals(1, rows.count { it.uuid == serverUuid })
        assertEquals(1, rows.count { it.uuid == null })
    }

    @Test
    fun `mergePersonalRecords inserts unknown server pr with server uuid`() = runTest {
        val serverUuid = "22345678-1234-4abc-8def-1234567890ab"

        repository.mergePersonalRecords(
            records = listOf(
                PersonalRecordSyncDto(
                    clientId = serverUuid,
                    serverId = serverUuid,
                    exerciseId = "deadlift",
                    exerciseName = "Deadlift",
                    weight = 90f,
                    reps = 3,
                    oneRepMax = 99.17f,
                    achievedAt = 1_700_000_000_500L,
                    workoutMode = "MAX_WEIGHT",
                    prType = PRType.MAX_WEIGHT.name,
                    phase = WorkoutPhase.COMBINED.name,
                    volume = 270f,
                    cableCount = 2,
                    createdAt = 1_700_000_000_500L,
                    updatedAt = 1_700_000_000_600L,
                ),
            ),
            profileId = "active-profile",
        )

        val row = database.phoenixDatabaseQueries
            .selectAllRecords(profileId = "active-profile")
            .executeAsList()
            .single()

        assertEquals(serverUuid, row.uuid)
    }

    @Test
    fun `mergePersonalRecords remerge is idempotent`() = runTest {
        val serverUuid = "32345678-1234-4abc-8def-1234567890ab"
        val dto = PersonalRecordSyncDto(
            clientId = serverUuid,
            serverId = serverUuid,
            exerciseId = "deadlift",
            exerciseName = "Deadlift",
            weight = 95f,
            reps = 2,
            oneRepMax = 99.17f,
            achievedAt = 1_700_000_001_000L,
            workoutMode = "MAX_WEIGHT",
            prType = PRType.MAX_WEIGHT.name,
            phase = WorkoutPhase.COMBINED.name,
            volume = 190f,
            cableCount = 2,
            createdAt = 1_700_000_001_000L,
            updatedAt = 1_700_000_001_100L,
        )

        repository.mergePersonalRecords(records = listOf(dto), profileId = "active-profile")
        repository.mergePersonalRecords(records = listOf(dto), profileId = "active-profile")

        val rows = database.phoenixDatabaseQueries
            .selectAllRecords(profileId = "active-profile")
            .executeAsList()

        assertEquals(1, rows.size, "Re-merging the same server PR must stay stable")
        assertEquals(serverUuid, rows.single().uuid)
    }

    @Test
    fun `getAllPersonalRecordIds returns canonical uuids only`() = runTest {
        val canonicalUuid = "42345678-1234-4abc-8def-1234567890ab"
        database.phoenixDatabaseQueries.insertRecord(
            exerciseId = "deadlift",
            exerciseName = "Deadlift",
            weight = 85.0,
            reps = 5L,
            oneRepMax = 99.17,
            achievedAt = 1_700_000_000_000L,
            workoutMode = "Old School",
            prType = PRType.MAX_WEIGHT.name,
            volume = 425.0,
            phase = WorkoutPhase.COMBINED.name,
            profile_id = "active-profile",
            cable_count = 2L,
            uuid = canonicalUuid,
        )
        database.phoenixDatabaseQueries.insertRecord(
            exerciseId = "deadlift",
            exerciseName = "Deadlift",
            weight = 80.0,
            reps = 6L,
            oneRepMax = 96.0,
            achievedAt = 1_700_000_000_100L,
            workoutMode = "Old School",
            prType = PRType.MAX_VOLUME.name,
            volume = 480.0,
            phase = WorkoutPhase.COMBINED.name,
            profile_id = "active-profile",
            cable_count = 2L,
            uuid = null,
        )

        assertEquals(listOf(canonicalUuid), repository.getAllPersonalRecordIds("active-profile"))
    }

    @Test
    fun `getKnownPortalSessionIds drops non-uuids and keeps stored spelling`() = runTest {
        val uppercase = "AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE"
        val lowercase = "12345678-1234-4234-8234-123456789abc"
        insertHistoricalSession(
            id = uppercase,
            timestamp = 300L,
            exerciseId = "bench",
            exerciseName = "Bench",
            workingReps = 5L,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "active-profile",
        )
        insertHistoricalSession(
            id = "opaque-row",
            timestamp = 200L,
            exerciseId = "row",
            exerciseName = "Row",
            workingReps = 5L,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "active-profile",
            routineSessionId = "cycle_routine_$lowercase",
        )
        insertHistoricalSession(
            id = "grouped-child",
            timestamp = 100L,
            exerciseId = "squat",
            exerciseName = "Squat",
            workingReps = 5L,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "active-profile",
            routineSessionId = lowercase,
        )

        assertEquals(
            listOf(uppercase, lowercase),
            repository.getKnownPortalSessionIds("active-profile"),
        )
    }

    @Test
    fun `getExerciseMuscleGroup resolves by id then name and is null for unknown`() = runTest {
        // Seed one catalog exercise. Positional args follow the insertExercise
        // column order: id, name, displayName, description, created, muscleGroup,
        // muscleGroups, muscles, equipment, movement, sidedness, grip, gripWidth,
        // minRepRange, popularity, archived, isFavorite, isCustom, timesPerformed,
        // lastPerformed, aliases, defaultCableConfig, one_rep_max_kg, mvtOverrideMs.
        database.phoenixDatabaseQueries.insertExercise(
            "bench-press",
            "Bench Press",
            "Bench Press",
            null,
            0L,
            "Chest",
            "Chest",
            null,
            "BAR",
            null,
            null,
            null,
            null,
            null,
            0.0,
            0L,
            0L,
            0L,
            0L,
            null,
            null,
            "DUAL",
            null,
            null,
            isBodyweight = null,
        )

        // Strategy 0: resolves by catalog id (unambiguous), ignoring name
        assertEquals("Chest", repository.getExerciseMuscleGroup("bench-press", "Mislabeled"))
        // Strategy 1: resolves by exact name when id is absent
        assertEquals("Chest", repository.getExerciseMuscleGroup(null, "Bench Press"))
        // Strategy 2: resolves case-insensitively by name
        assertEquals("Chest", repository.getExerciseMuscleGroup(null, "bench press"))
        // Miss: unknown exercise -> null so the caller defaults to "General"
        assertEquals(null, repository.getExerciseMuscleGroup("nope", "Totally Unknown"))
        // Miss: null/blank inputs -> null
        assertEquals(null, repository.getExerciseMuscleGroup(null, null))
    }

    @Test
    fun `findExerciseId and getExerciseMuscleGroup resolve a pre-rename name before an archived name match`() = runTest {
        // The renamed active catalogue row as the #857 importer overlay writes it, plus an
        // archived legacy row that still carries the pre-rename name under a stale muscle group.
        insertCatalogRow(id = "One_Leg_Barbell_Squat", name = "Bulgarian Split Squat", muscleGroup = "Legs", aliases = "One Leg Barbell Squat")
        insertCatalogRow(id = "arch-ols", name = "One Leg Barbell Squat", muscleGroup = "General", archived = 1L)

        // The archived exact-name row must not win the muscle-specific match over the renamed
        // active row's alias, or pulled sessions link to the obsolete identity (#857).
        assertEquals("One_Leg_Barbell_Squat", repository.findExerciseId("One Leg Barbell Squat", "General", null))
        assertEquals("One_Leg_Barbell_Squat", repository.findExerciseId("One Leg Barbell Squat", null, null))
        // Case-insensitive portal name variation resolves through the alias too.
        assertEquals("One_Leg_Barbell_Squat", repository.findExerciseId("one leg barbell squat", null, null))
        // Push-side lookup keeps the renamed row's muscle group instead of the archived row's
        // stale one, so a dirty legacy session does not upload muscle group "General".
        assertEquals("Legs", repository.getExerciseMuscleGroup(null, "One Leg Barbell Squat"))
        assertEquals("Legs", repository.getExerciseMuscleGroup(null, "Bulgarian Split Squat"))
        // A usable id stays authoritative over any name or alias match.
        assertEquals("arch-ols", repository.findExerciseId("One Leg Barbell Squat", "General", "arch-ols"))
        assertNull(repository.findExerciseId("Totally Unknown", null, null))
    }

    @Test
    fun `active custom exercise sharing the pre-rename name wins over the stock row alias`() = runTest {
        // #857 review follow-up: custom creation permits duplicate names, so an active custom row
        // named like the stock row's pre-rename name must win over that row's alias and over the
        // archived legacy row, or custom history and PRs reassociate with the stock exercise.
        insertCatalogRow(id = "One_Leg_Barbell_Squat", name = "Bulgarian Split Squat", muscleGroup = "Legs", aliases = "One Leg Barbell Squat")
        insertCatalogRow(id = "custom-1", name = "One Leg Barbell Squat", muscleGroup = "Back", isCustom = 1L)
        insertCatalogRow(id = "arch-ols", name = "One Leg Barbell Squat", muscleGroup = "General", archived = 1L)

        // Active name + muscle group match.
        assertEquals("custom-1", repository.findExerciseId("One Leg Barbell Squat", "Back", null))
        // Active exact-name match outranks the alias even without a muscle group.
        assertEquals("custom-1", repository.findExerciseId("One Leg Barbell Squat", null, null))
        // ... and outranks the archived name + muscle group match.
        assertEquals("custom-1", repository.findExerciseId("One Leg Barbell Squat", "General", null))
        // Push-side lookup keeps the custom row's muscle group, not the stock or archived one.
        assertEquals("Back", repository.getExerciseMuscleGroup(null, "One Leg Barbell Squat"))
        // The stock row stays reachable under its new name.
        assertEquals("One_Leg_Barbell_Squat", repository.findExerciseId("Bulgarian Split Squat", null, null))
        assertEquals("Legs", repository.getExerciseMuscleGroup(null, "Bulgarian Split Squat"))
    }

    @Test
    fun `muscle compatible alias beats a name only custom row in a different muscle group`() = runTest {
        // #857 review follow-up: a pull for the STOCK exercise with no usable id still carries the
        // pre-rename name plus the stock muscle group, while a custom row in a different group
        // shares that name. The muscle constraint must keep pointing stock history at the renamed
        // row instead of reassociating it with the custom exercise.
        insertCatalogRow(id = "One_Leg_Barbell_Squat", name = "Bulgarian Split Squat", muscleGroup = "Legs", aliases = "One Leg Barbell Squat")
        insertCatalogRow(id = "custom-1", name = "One Leg Barbell Squat", muscleGroup = "Back", isCustom = 1L)

        // Muscle-compatible alias (Legs) wins over the name-only custom row (Back).
        assertEquals("One_Leg_Barbell_Squat", repository.findExerciseId("One Leg Barbell Squat", "Legs", null))
        // The matching custom case stays handled by the name + muscle group strategy.
        assertEquals("custom-1", repository.findExerciseId("One Leg Barbell Squat", "Back", null))
        // Without a muscle group nothing disambiguates, so the active exact name wins.
        assertEquals("custom-1", repository.findExerciseId("One Leg Barbell Squat", null, null))
    }

    @Test
    fun `case variation of an active custom name beats the alias fallback`() = runTest {
        // #857 review follow-up: the active name queries were case-sensitive while the alias query
        // is case-insensitive, so a portal casing variation leaked past an active custom row to the
        // stock row's alias and reassociated its workouts and PRs.
        insertCatalogRow(id = "One_Leg_Barbell_Squat", name = "Bulgarian Split Squat", muscleGroup = "Legs", aliases = "One Leg Barbell Squat")
        insertCatalogRow(id = "custom-1", name = "One Leg Barbell Squat", muscleGroup = "Back", isCustom = 1L)

        // Casing variation with no muscle group: the active custom row wins over the alias.
        assertEquals("custom-1", repository.findExerciseId("one leg barbell squat", null, null))
        // With the custom row's muscle group, the active name + muscle strategy handles it.
        assertEquals("custom-1", repository.findExerciseId("ONE LEG BARBELL SQUAT", "back", null))
        // With the stock muscle group the muscle-compatible alias still honors the constraint.
        assertEquals("One_Leg_Barbell_Squat", repository.findExerciseId("one leg barbell squat", "legs", null))
        // Push-side lookup keeps the custom row's muscle group for the casing variation.
        assertEquals("Back", repository.getExerciseMuscleGroup(null, "one leg barbell squat"))
    }

    private fun insertCatalogRow(
        id: String,
        name: String,
        muscleGroup: String,
        aliases: String? = null,
        archived: Long = 0L,
        isCustom: Long = 0L,
    ) {
        // Positional args follow the insertExercise column order (see the test above).
        database.phoenixDatabaseQueries.insertExercise(
            id,
            name,
            name,
            null,
            0L,
            muscleGroup,
            muscleGroup,
            null,
            "BARBELL",
            null,
            null,
            null,
            null,
            null,
            0.0,
            archived,
            0L,
            isCustom,
            0L,
            null,
            aliases,
            "DOUBLE",
            null,
            null,
            isBodyweight = null,
        )
    }

    @Test
    fun `backfillPhaseSpecificPRs creates phase records and preserves better existing phase PRs`() = runTest {
        insertHistoricalSession(
            id = "historical-bicep-curl",
            timestamp = 1_700_000_000_000,
            exerciseId = "bicep-curl",
            exerciseName = "Bicep Curl",
            workingReps = 8,
            peakConcentricA = 20.0,
            peakConcentricB = 18.0,
            peakEccentricA = 42.0,
            peakEccentricB = 39.0,
            profileId = "active-profile",
        )
        val prRepository = SqlDelightPersonalRecordRepository(database)
        prRepository.updatePhaseSpecificPRs(
            exerciseId = "bicep-curl",
            workoutMode = "Old School",
            timestamp = 1_600_000_000_000,
            reps = 50,
            peakConcentricForceKg = 30f,
            peakEccentricForceKg = 0f,
            profileId = "active-profile",
            cableCount = 2,
        )

        val firstBackfill = repository.backfillPhaseSpecificPRs("active-profile")
        val secondBackfill = repository.backfillPhaseSpecificPRs(
            profileId = "active-profile",
            fromSessionTimestamp = firstBackfill.maxScannedSessionTimestamp ?: 0L,
        )

        assertEquals(2, firstBackfill.changedRows, "Only the missing eccentric weight and volume PRs should be created")
        assertEquals(1_700_000_000_000L, firstBackfill.maxScannedSessionTimestamp)
        assertEquals(0, secondBackfill.changedRows, "Backfill should be idempotent")
        val concentricWeight = database.phoenixDatabaseQueries.selectPR(
            exerciseId = "bicep-curl",
            workoutMode = "Old School",
            prType = PRType.MAX_WEIGHT.name,
            phase = WorkoutPhase.CONCENTRIC.name,
            profileId = "active-profile",
        ).executeAsOne()
        val concentricVolume = database.phoenixDatabaseQueries.selectPR(
            exerciseId = "bicep-curl",
            workoutMode = "Old School",
            prType = PRType.MAX_VOLUME.name,
            phase = WorkoutPhase.CONCENTRIC.name,
            profileId = "active-profile",
        ).executeAsOne()
        val eccentricWeight = database.phoenixDatabaseQueries.selectPR(
            exerciseId = "bicep-curl",
            workoutMode = "Old School",
            prType = PRType.MAX_WEIGHT.name,
            phase = WorkoutPhase.ECCENTRIC.name,
            profileId = "active-profile",
        ).executeAsOne()
        val eccentricVolume = database.phoenixDatabaseQueries.selectPR(
            exerciseId = "bicep-curl",
            workoutMode = "Old School",
            prType = PRType.MAX_VOLUME.name,
            phase = WorkoutPhase.ECCENTRIC.name,
            profileId = "active-profile",
        ).executeAsOne()

        assertEquals(30.0, concentricWeight.weight)
        assertEquals(1500.0, concentricVolume.volume)
        assertEquals(42.0, eccentricWeight.weight)
        assertEquals(336.0, eccentricVolume.volume)
    }

    /**
     * F-021: the lookup keys on the SESSION's start timestamp. The two fixture
     * sessions deliberately SHARE a start time, so only the profile filter can
     * exclude the other profile's row. The second lookup supplies the timestamp
     * the old code produced — the instant the set ENDED, 60 s later — and shows
     * it resolves to nothing, which is why a PR must carry its session's stamp.
     */
    @Test
    fun `findSessionIdsForPersonalRecords resolves sessions outside delta batch`() = runTest {
        val sessionStart = 1_700_000_000_000L
        insertHistoricalSession(
            id = "historical-bicep-curl",
            timestamp = sessionStart,
            exerciseId = "bicep-curl",
            exerciseName = "Bicep Curl",
            workingReps = 8,
            peakConcentricA = 20.0,
            peakConcentricB = 18.0,
            peakEccentricA = 42.0,
            peakEccentricB = 39.0,
            profileId = "active-profile",
        )
        insertHistoricalSession(
            id = "other-profile-session",
            timestamp = sessionStart,
            exerciseId = "bicep-curl",
            exerciseName = "Bicep Curl",
            workingReps = 8,
            peakConcentricA = 25.0,
            peakConcentricB = 23.0,
            peakEccentricA = 45.0,
            peakEccentricB = 41.0,
            profileId = "other-profile",
        )
        fun record(timestamp: Long) = PersonalRecord(
            exerciseId = "bicep-curl",
            exerciseName = "Bicep Curl",
            weightPerCableKg = 42f,
            reps = 8,
            oneRepMax = 42f,
            timestamp = timestamp,
            workoutMode = "OldSchool",
            prType = PRType.MAX_WEIGHT,
            volume = 336f,
            phase = WorkoutPhase.ECCENTRIC,
            profileId = "active-profile",
        )

        val sessionIds = repository.findSessionIdsForPersonalRecords(
            listOf(record(sessionStart)),
            "active-profile",
        )

        assertEquals(
            mapOf("bicep-curl:$sessionStart" to "historical-bicep-curl"),
            sessionIds,
            "A PR carrying its session's start timestamp resolves to that session, and never to another profile's",
        )
        assertEquals(
            emptyMap(),
            repository.findSessionIdsForPersonalRecords(
                listOf(record(sessionStart + 60_000L)),
                "active-profile",
            ),
            "A PR stamped when the set ENDED matches nothing — which is why the PR must carry the session's timestamp",
        )
    }


    /**
     * GitHub #853 (codex 4081208473, kilo 4081854459): a routine set is published
     * under its parent routineSessionId, so a historical PR earned in a routine must
     * resolve to that parent, not the local component id, or the pushed link
     * references no portal workout.
     */
    @Test
    fun `findSessionIdsForPersonalRecords resolves a routine set to its parent workout id`() = runTest {
        val sessionStart = 1_700_000_500_000L
        insertHistoricalSession(
            id = "routine-component-row",
            timestamp = sessionStart,
            exerciseId = "row",
            exerciseName = "Row",
            workingReps = 8,
            peakConcentricA = 20.0,
            peakConcentricB = 18.0,
            peakEccentricA = 42.0,
            peakEccentricB = 39.0,
            profileId = "active-profile",
            routineSessionId = "22222222-2222-4222-a222-222222222222",
        )
        insertHistoricalSession(
            id = "standalone-press",
            timestamp = sessionStart,
            exerciseId = "press",
            exerciseName = "Press",
            workingReps = 8,
            peakConcentricA = 20.0,
            peakConcentricB = 18.0,
            peakEccentricA = 42.0,
            peakEccentricB = 39.0,
            profileId = "active-profile",
        )
        fun record(exerciseId: String) = PersonalRecord(
            exerciseId = exerciseId,
            exerciseName = exerciseId,
            weightPerCableKg = 42f,
            reps = 8,
            oneRepMax = 42f,
            timestamp = sessionStart,
            workoutMode = "OldSchool",
            prType = PRType.MAX_WEIGHT,
            volume = 336f,
            phase = WorkoutPhase.COMBINED,
            profileId = "active-profile",
        )

        val sessionIds = repository.findSessionIdsForPersonalRecords(
            listOf(record("row"), record("press")),
            "active-profile",
        )

        assertEquals(
            mapOf(
                "row:$sessionStart" to "22222222-2222-4222-a222-222222222222",
                "press:$sessionStart" to "standalone-press",
            ),
            sessionIds,
            "A routine PR links to the parent workout id; a standalone PR to its own id",
        )
    }
    @Test
    fun `backfillPhaseSpecificPRs checkpoints even when no sessions have phase metrics`() = runTest {
        insertHistoricalSession(
            id = "no-phase-metrics",
            timestamp = 1_700_000_000_000L,
            exerciseId = "bicep-curl",
            exerciseName = "Bicep Curl",
            workingReps = 8,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "active-profile",
        )

        val backfill = repository.backfillPhaseSpecificPRs("active-profile")

        assertEquals(0, backfill.changedRows)
        assertEquals(
            1_700_000_000_000L,
            backfill.maxScannedSessionTimestamp,
            "A profile with no phase metrics should still advance the checkpoint",
        )
    }

    @Test
    fun `mergePortalRoutines preserves local rack defaults for matching routine exercises`() = runTest {
        database.phoenixDatabaseQueries.insertRoutine(
            id = "routine-rack-defaults",
            name = "Rack Defaults",
            description = "",
            createdAt = 1_700_000_000_000,
            lastUsed = null,
            useCount = 0,
            profile_id = "active-profile",
            groupId = null,
            deletedAt = null,
        )
        database.phoenixDatabaseQueries.insertRoutineExercise(
            id = "rex-rack-defaults",
            routineId = "routine-rack-defaults",
            exerciseName = "Bench Press",
            exerciseMuscleGroup = "Chest",
            exerciseEquipment = "Cable",
            exerciseDefaultCableConfig = "DOUBLE",
            exerciseId = null,
            cableConfig = "DOUBLE",
            orderIndex = 0,
            setReps = "8",
            weightPerCableKg = 20.0,
            setWeights = "",
            mode = "OldSchool",
            eccentricLoad = 100,
            echoLevel = 1,
            progressionKg = 0.0,
            restSeconds = 60,
            duration = null,
            setRestSeconds = "[]",
            perSetRestTime = 0,
            isAMRAP = 0,
            supersetId = null,
            orderInSuperset = 0,
            usePercentOfPR = 0,
            weightPercentOfPR = 80,
            prTypeForScaling = "MAX_WEIGHT",
            setWeightsPercentOfPR = null,
            stallDetectionEnabled = 1,
            stopAtTop = 0,
            repCountTiming = "TOP",
            setEchoLevels = "",
            warmupSets = "",
            defaultRackItemIds = """["vest"]""",
            rackBehaviorOverrides = "{}",
            scalingBasis = null,
            isBodyweight = null,
            dropSetEnabled = 0L,
            dropSetMinWeightKg = null,
        )

        repository.mergePortalRoutines(
            routines = listOf(
                PullRoutineDto(
                    id = "routine-rack-defaults",
                    userId = "user",
                    name = "Rack Defaults Remote",
                    updatedAt = 1_700_000_000_200,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = "rex-rack-defaults",
                            routineId = "routine-rack-defaults",
                            name = "Bench Press",
                            muscleGroup = "Chest",
                            orderIndex = 0,
                            reps = 8,
                            weight = 25f,
                        ),
                    ),
                ),
            ),
            lastSync = 1_700_000_000_100,
            profileId = "active-profile",
        )

        val exercise = database.phoenixDatabaseQueries
            .selectExercisesByRoutine("routine-rack-defaults")
            .executeAsList()
            .single()
        assertEquals("""["vest"]""", exercise.defaultRackItemIds)
    }

    @Test
    fun `mergePortalRoutines accepts supported durations and quarantines malformed present values`() = runTest {
        val portalRoutine = PullRoutineDto(
            id = "routine-duration-bounds",
            name = "Duration bounds",
            updatedAt = 1_700_000_000_200,
            exercises = listOf(
                PullRoutineExerciseDto(id = "duration-min", name = "Min", durationSeconds = 10),
                PullRoutineExerciseDto(id = "duration-max", name = "Max", durationSeconds = 300),
                PullRoutineExerciseDto(id = "duration-short", name = "Short", durationSeconds = 9),
                PullRoutineExerciseDto(id = "duration-long", name = "Long", durationSeconds = 301),
            ),
        )
        repository.mergePortalRoutines(
            routines = listOf(portalRoutine),
            lastSync = 1_700_000_000_100,
            profileId = "active-profile",
        )

        val rows = database.phoenixDatabaseQueries.selectExercisesByRoutine("routine-duration-bounds")
            .executeAsList().associateBy { it.id }
        assertEquals(10L, rows.getValue("duration-min").duration)
        assertEquals(300L, rows.getValue("duration-max").duration)
        assertEquals(1L, rows.getValue("duration-min").durationSyncKnown)
        assertEquals(1L, rows.getValue("duration-max").durationSyncKnown)
        assertNull(rows.getValue("duration-short").duration)
        assertNull(rows.getValue("duration-long").duration)
        assertEquals(2L, rows.getValue("duration-short").durationSyncKnown)
        assertEquals(2L, rows.getValue("duration-long").durationSyncKnown)
        assertEquals(emptyList(), repository.getRoutineIdsNeedingDurationBackfill("active-profile"))

        val outbound = repository.getFullRoutinesModifiedSince(0L, "active-profile").single()
        val wireExercises = PortalSyncAdapter.toPortalRoutine(outbound, "user").exercises.associateBy { it.id }
        assertNull(wireExercises.getValue("duration-short").durationSeconds)
        assertNull(wireExercises.getValue("duration-long").durationSeconds)

        // A repeated malformed full-pull response remains quarantined and does not restart backfill.
        repository.mergePortalRoutines(
            routines = listOf(portalRoutine),
            lastSync = 0L,
            profileId = "active-profile",
        )
        assertEquals(emptyList(), repository.getRoutineIdsNeedingDurationBackfill("active-profile"))

        // A later corrected value can replace quarantine even while the locally newer parent wins.
        repository.mergePortalRoutines(
            routines = listOf(
                portalRoutine.copy(
                    exercises = portalRoutine.exercises.map { exercise ->
                        when (exercise.id) {
                            "duration-short" -> exercise.copy(durationSeconds = 60)
                            "duration-long" -> exercise.copy(durationSeconds = 120)
                            else -> exercise
                        }
                    },
                ),
            ),
            lastSync = 0L,
            profileId = "active-profile",
        )
        val correctedRows = database.phoenixDatabaseQueries
            .selectExercisesByRoutine("routine-duration-bounds")
            .executeAsList()
            .associateBy { it.id }
        assertEquals(60L, correctedRows.getValue("duration-short").duration)
        assertEquals(120L, correctedRows.getValue("duration-long").duration)
        assertEquals(1L, correctedRows.getValue("duration-short").durationSyncKnown)
        assertEquals(1L, correctedRows.getValue("duration-long").durationSyncKnown)
    }

    @Test
    fun `legacy unknown duration makes its unchanged parent eligible without dirtying it`() = runTest {
        insertLocalRoutine("routine-duration-backfill")
        database.phoenixDatabaseQueries.updateRoutineById(
            name = "Local routine-duration-backfill",
            description = "",
            updatedAt = 100L,
            id = "routine-duration-backfill",
        )
        insertLocalRoutineExercise(
            id = "duration-backfill",
            routineId = "routine-duration-backfill",
            duration = 45,
            durationSyncKnown = 0,
        )

        val outbound = repository.getFullRoutinesModifiedSince(1_000L, "active-profile").single()

        assertEquals("routine-duration-backfill", outbound.id)
        assertEquals(45, outbound.exercises.single().duration)
        assertEquals(false, outbound.exercises.single().durationSyncKnown)
        assertEquals(
            "45",
            PortalSyncAdapter.toPortalRoutine(outbound, "user").exercises.single().durationSeconds?.content,
            "a supported legacy duration must be sent even while its backfill marker is unknown",
        )
        assertEquals(
            listOf("routine-duration-backfill"),
            repository.getRoutineIdsNeedingDurationBackfill("active-profile"),
        )
        assertEquals(
            100L,
            database.phoenixDatabaseQueries.selectRoutineById("routine-duration-backfill").executeAsOne().updatedAt,
            "backfill eligibility must not dirty the parent routine",
        )
    }

    @Test
    fun `local wins merge still hydrates only unknown portal durations`() = runTest {
        insertLocalRoutine("routine-duration-local-wins")
        database.phoenixDatabaseQueries.updateRoutineById(
            name = "Local name",
            description = "local description",
            updatedAt = 300L,
            id = "routine-duration-local-wins",
        )
        insertLocalRoutineExercise(
            id = "duration-value",
            routineId = "routine-duration-local-wins",
            duration = null,
            durationSyncKnown = 0,
        )
        insertLocalRoutineExercise(
            id = "duration-clear",
            routineId = "routine-duration-local-wins",
            duration = 30,
            durationSyncKnown = 0,
        )
        insertLocalRoutineExercise(
            id = "duration-null",
            routineId = "routine-duration-local-wins",
            duration = null,
            durationSyncKnown = 0,
        )

        repository.mergePortalRoutines(
            routines = listOf(
                PullRoutineDto(
                    id = "routine-duration-local-wins",
                    name = "Portal name",
                    updatedAt = 200L,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = "duration-value",
                            durationSeconds = 45,
                            durationSecondsPresent = true,
                        ),
                        PullRoutineExerciseDto(
                            id = "duration-clear",
                            durationSeconds = null,
                            durationSecondsPresent = true,
                        ),
                        PullRoutineExerciseDto(
                            id = "duration-null",
                            durationSeconds = null,
                            durationSecondsPresent = true,
                        ),
                    ),
                ),
            ),
            lastSync = 100L,
            profileId = "active-profile",
        )

        val routine = database.phoenixDatabaseQueries
            .selectRoutineById("routine-duration-local-wins")
            .executeAsOne()
        val rows = database.phoenixDatabaseQueries
            .selectExercisesByRoutine("routine-duration-local-wins")
            .executeAsList()
            .associateBy { it.id }
        assertEquals("Local name", routine.name)
        assertEquals("local description", routine.description)
        assertEquals(300L, routine.updatedAt)
        assertEquals(45L, rows.getValue("duration-value").duration)
        assertEquals(1L, rows.getValue("duration-value").durationSyncKnown)
        assertEquals(30L, rows.getValue("duration-clear").duration)
        assertEquals(0L, rows.getValue("duration-clear").durationSyncKnown)
        assertNull(rows.getValue("duration-null").duration)
        assertEquals(1L, rows.getValue("duration-null").durationSyncKnown)
    }

    @Test
    fun `LWW rejected duration backfill accepts the authoritative portal null`() = runTest {
        val routineId = "routine-duration-server-wins"
        val exerciseId = "duration-server-wins"
        insertLocalRoutine(routineId)
        database.phoenixDatabaseQueries.updateRoutineById(
            name = "Local edit",
            description = "",
            updatedAt = 300L,
            id = routineId,
        )
        insertLocalRoutineExercise(
            id = exerciseId,
            routineId = routineId,
            duration = 45,
            durationSyncKnown = 0,
        )

        repository.mergeAllPullData(
            sessions = emptyList(),
            routines = listOf(
                PullRoutineDto(
                    id = routineId,
                    name = "Portal edit",
                    updatedAt = 200L,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = exerciseId,
                            name = "Deadlift",
                            durationSeconds = null,
                            durationSecondsPresent = true,
                        ),
                    ),
                ),
            ),
            cycles = emptyList(),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = emptyList(),
            lastSync = 100L,
            profileId = "active-profile",
            serverWinsRoutineIds = setOf(routineId),
        )

        val routine = database.phoenixDatabaseQueries.selectRoutineById(routineId).executeAsOne()
        val exercise = database.phoenixDatabaseQueries.selectExercisesByRoutine(routineId).executeAsOne()
        assertEquals("Portal edit", routine.name)
        assertNull(exercise.duration, "a rejected push must converge to the portal's explicit null")
        assertEquals(1L, exercise.durationSyncKnown)
    }

    @Test
    fun `out of range portal duration preserves a supported local duration`() = runTest {
        insertLocalRoutine("routine-duration-preserve")
        insertLocalRoutineExercise(
            id = "duration-preserve",
            routineId = "routine-duration-preserve",
            duration = 45,
            durationSyncKnown = 0,
        )

        repository.mergePortalRoutines(
            routines = listOf(
                PullRoutineDto(
                    id = "routine-duration-preserve",
                    name = "Duration preserve",
                    updatedAt = 1_700_000_000_200,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = "duration-preserve",
                            name = "Deadlift",
                            durationSeconds = Int.MAX_VALUE,
                        ),
                    ),
                ),
            ),
            lastSync = 1_700_000_000_100,
            profileId = "active-profile",
        )

        val row = database.phoenixDatabaseQueries.selectExercisesByRoutine("routine-duration-preserve")
            .executeAsList().single()
        assertEquals(45L, row.duration)
        assertEquals(2L, row.durationSyncKnown)
        assertEquals(emptyList(), repository.getRoutineIdsNeedingDurationBackfill("active-profile"))
        val outbound = repository.getFullRoutinesModifiedSince(0L, "active-profile").single()
        assertEquals(
            "45",
            PortalSyncAdapter.toPortalRoutine(outbound, "user").exercises.single().durationSeconds?.content,
        )
    }

    @Test
    fun `mergePortalRoutines preserves local scalingBasis across portal pull`() = runTest {
        database.phoenixDatabaseQueries.insertRoutine(
            id = "routine-scaling-basis",
            name = "Scaling Basis",
            description = "",
            createdAt = 1_700_000_000_000,
            lastUsed = null,
            useCount = 0,
            profile_id = "active-profile",
            groupId = null,
            deletedAt = null,
        )
        database.phoenixDatabaseQueries.insertRoutineExercise(
            id = "rex-scaling-basis",
            routineId = "routine-scaling-basis",
            exerciseName = "Deadlift",
            exerciseMuscleGroup = "Back",
            exerciseEquipment = "Cable",
            exerciseDefaultCableConfig = "DOUBLE",
            exerciseId = null,
            cableConfig = "DOUBLE",
            orderIndex = 0,
            setReps = "5",
            weightPerCableKg = 60.0,
            setWeights = "",
            mode = "OldSchool",
            eccentricLoad = 100,
            echoLevel = 1,
            progressionKg = 0.0,
            restSeconds = 90,
            duration = null,
            setRestSeconds = "[]",
            perSetRestTime = 0,
            isAMRAP = 0,
            supersetId = null,
            orderInSuperset = 0,
            usePercentOfPR = 0,
            weightPercentOfPR = 80,
            prTypeForScaling = "MAX_WEIGHT",
            setWeightsPercentOfPR = null,
            stallDetectionEnabled = 1,
            stopAtTop = 0,
            repCountTiming = "TOP",
            setEchoLevels = "",
            warmupSets = "",
            defaultRackItemIds = "[]",
            rackBehaviorOverrides = "{}",
            scalingBasis = "ESTIMATED_1RM",
            isBodyweight = null,
            dropSetEnabled = 0L,
            dropSetMinWeightKg = null,
        )

        repository.mergePortalRoutines(
            routines = listOf(
                PullRoutineDto(
                    id = "routine-scaling-basis",
                    userId = "user",
                    name = "Scaling Basis Remote",
                    updatedAt = 1_700_000_000_200,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = "rex-scaling-basis",
                            routineId = "routine-scaling-basis",
                            name = "Deadlift",
                            muscleGroup = "Back",
                            orderIndex = 0,
                            reps = 5,
                            weight = 65f,
                        ),
                    ),
                ),
            ),
            lastSync = 1_700_000_000_100,
            profileId = "active-profile",
        )

        val exercise = database.phoenixDatabaseQueries
            .selectExercisesByRoutine("routine-scaling-basis")
            .executeAsList()
            .single()
        assertEquals("ESTIMATED_1RM", exercise.scalingBasis)
    }

    @Test
    fun `mergePortalRoutines preserves omitted drop set config and applies explicit false`() = runTest {
        database.phoenixDatabaseQueries.insertRoutine(
            id = "routine-drop-set",
            name = "Drop Set",
            description = "",
            createdAt = 1_700_000_000_000,
            lastUsed = null,
            useCount = 0,
            profile_id = "active-profile",
            groupId = null,
            deletedAt = null,
        )
        database.phoenixDatabaseQueries.insertRoutineExercise(
            id = "rex-drop-set",
            routineId = "routine-drop-set",
            exerciseName = "Bench Press",
            exerciseMuscleGroup = "Chest",
            exerciseEquipment = "Cable",
            exerciseDefaultCableConfig = "DOUBLE",
            exerciseId = null,
            cableConfig = "DOUBLE",
            orderIndex = 0,
            setReps = "8",
            weightPerCableKg = 20.0,
            setWeights = "",
            mode = "OldSchool",
            eccentricLoad = 100,
            echoLevel = 1,
            progressionKg = 0.0,
            restSeconds = 60,
            duration = null,
            setRestSeconds = "[]",
            perSetRestTime = 0,
            isAMRAP = 0,
            supersetId = null,
            orderInSuperset = 0,
            usePercentOfPR = 0,
            weightPercentOfPR = 80,
            prTypeForScaling = "MAX_WEIGHT",
            setWeightsPercentOfPR = null,
            stallDetectionEnabled = 1,
            stopAtTop = 0,
            repCountTiming = "TOP",
            setEchoLevels = "",
            warmupSets = "",
            defaultRackItemIds = "[]",
            rackBehaviorOverrides = "{}",
            scalingBasis = null,
            isBodyweight = null,
            dropSetEnabled = 1L,
            dropSetMinWeightKg = 8.0,
        )

        repository.mergePortalRoutines(
            routines = listOf(
                PullRoutineDto(
                    id = "routine-drop-set",
                    userId = "user",
                    name = "Drop Set Remote",
                    updatedAt = 1_700_000_000_200,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = "rex-drop-set",
                            routineId = "routine-drop-set",
                            name = "Bench Press",
                            muscleGroup = "Chest",
                            orderIndex = 0,
                            reps = 8,
                            weight = 20f,
                        ),
                    ),
                ),
            ),
            lastSync = 1_700_000_000_100,
            profileId = "active-profile",
        )

        val preserved = database.phoenixDatabaseQueries
            .selectExercisesByRoutine("routine-drop-set")
            .executeAsList()
            .single()
        assertEquals(1L, preserved.dropSetEnabled)
        assertEquals(8.0, preserved.dropSetMinWeightKg)

        val outbound = repository.getFullRoutinesModifiedSince(0L, "active-profile").single()
        val payload = PortalSyncPayload(
            deviceId = "device-1",
            platform = "android",
            lastSync = 0L,
            routines = listOf(PortalSyncAdapter.toPortalRoutine(outbound, "user")),
        )
        val serialized = kotlinx.serialization.json.Json.encodeToString(
            PortalSyncPayload.serializer(),
            payload,
        )
        assertTrue(serialized.contains("\"dropSetEnabled\":true"))
        assertTrue(serialized.contains("\"dropSetMinWeightKg\":8.0"))

        repository.mergePortalRoutines(
            routines = listOf(
                PullRoutineDto(
                    id = "routine-drop-set",
                    userId = "user",
                    name = "Drop Set Remote",
                    updatedAt = 1_700_000_000_300,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = "rex-drop-set",
                            routineId = "routine-drop-set",
                            name = "Bench Press",
                            muscleGroup = "Chest",
                            orderIndex = 0,
                            reps = 8,
                            weight = 20f,
                            dropSetEnabled = false,
                            dropSetMinWeightKg = null,
                        ),
                    ),
                ),
            ),
            lastSync = 1_700_000_000_200,
            profileId = "active-profile",
        )

        val disabled = database.phoenixDatabaseQueries
            .selectExercisesByRoutine("routine-drop-set")
            .executeAsList()
            .single()
        assertEquals(0L, disabled.dropSetEnabled)
        assertEquals(null, disabled.dropSetMinWeightKg)
    }

    @Test
    fun `pulling the same routine twice keeps local-only exercise settings and cycle links`() = runTest {
        val queries = database.phoenixDatabaseQueries
        insertLocalRoutine("routine-twice")
        insertLocalRoutineExercise(
            id = "rex-twice",
            routineId = "routine-twice",
            progressionKg = 2.5,
            prTypeForScaling = "MAX_VOLUME",
            setWeightsPercentOfPR = "[70,80,90]",
            scalingBasis = "ESTIMATED_1RM",
        )
        queries.insertPlannedSet("planned-twice", "rex-twice", 1, "STANDARD", 5, 60.0, null, 90)
        insertCycleDayFor("routine-twice")
        val portalRoutine = PullRoutineDto(
            id = "routine-twice",
            name = "Twice Remote",
            updatedAt = 1_700_000_000_200,
            exercises = listOf(
                PullRoutineExerciseDto(id = "rex-twice", routineId = "routine-twice", name = "Deadlift", reps = 5, weight = 65f, prPercentage = 80f),
            ),
        )

        repeat(2) {
            repository.mergeAllPullData(
                sessions = emptyList(),
                routines = listOf(portalRoutine),
                cycles = emptyList(),
                badges = emptyList(),
                gamificationStats = null,
                personalRecords = emptyList(),
                lastSync = 1_700_000_000_300,
                profileId = "active-profile",
            )
        }

        val exercise = queries.selectExercisesByRoutine("routine-twice").executeAsList().single()
        assertEquals(65.0, exercise.weightPerCableKg)
        assertEquals(2.5, exercise.progressionKg)
        assertEquals("MAX_VOLUME", exercise.prTypeForScaling)
        assertEquals("[70,80,90]", exercise.setWeightsPercentOfPR)
        assertEquals("ESTIMATED_1RM", exercise.scalingBasis)
        assertEquals("Twice Remote", queries.selectRoutineById("routine-twice").executeAsOne().name)
        assertEquals("routine-twice", queries.selectCycleDaysByCycle("cycle-link").executeAsList().single().routine_id)
        assertEquals(1, queries.selectPlannedSetsByRoutineExercise("rex-twice").executeAsList().size)
    }

    @Test
    fun `pull drops the local per-set percent list when the base percent of PR changed elsewhere`() = runTest {
        // Device A deloaded 80% -> 70% (its per-set list became [70,70,70]); the push only carries
        // the base %. Device B must not keep loading its stale [80,80,80] per-set list.
        insertLocalRoutine("routine-deload")
        insertLocalRoutineExercise(id = "rex-deload", routineId = "routine-deload", setWeightsPercentOfPR = "[80,80,80]")

        repository.mergePortalRoutines(
            routines = listOf(
                PullRoutineDto(
                    id = "routine-deload",
                    name = "Deload",
                    updatedAt = 1_700_000_000_200,
                    exercises = listOf(
                        PullRoutineExerciseDto(id = "rex-deload", routineId = "routine-deload", name = "Deadlift", reps = 5, prPercentage = 70f),
                    ),
                ),
            ),
            lastSync = 1_700_000_000_300,
            profileId = "active-profile",
        )

        val exercise = database.phoenixDatabaseQueries.selectExercisesByRoutine("routine-deload").executeAsList().single()
        assertEquals(1L, exercise.usePercentOfPR)
        assertEquals(70L, exercise.weightPercentOfPR)
        assertNull(exercise.setWeightsPercentOfPR)
    }

    @Test
    fun `pull diffs routine exercises by id and keeps local superset names`() = runTest {
        val queries = database.phoenixDatabaseQueries
        insertLocalRoutine("routine-diff")
        queries.insertSuperset("ss-kept", "routine-diff", "Arms finisher", 0, 45, 0)
        queries.insertSuperset("ss-dropped", "routine-diff", "Old pair", 1, 10, 1)
        insertLocalRoutineExercise(id = "rex-kept", routineId = "routine-diff", supersetId = "ss-kept")
        insertLocalRoutineExercise(id = "rex-removed", routineId = "routine-diff", supersetId = "ss-dropped")

        repository.mergePortalRoutines(
            routines = listOf(
                PullRoutineDto(
                    id = "routine-diff",
                    name = "Diff",
                    updatedAt = 1_700_000_000_200,
                    exercises = listOf(
                        PullRoutineExerciseDto(id = "rex-kept", routineId = "routine-diff", name = "Curl", supersetId = "ss-kept", supersetColor = "pink"),
                        PullRoutineExerciseDto(id = "rex-new", routineId = "routine-diff", name = "Row", orderIndex = 1),
                    ),
                ),
            ),
            lastSync = 1_700_000_000_300,
            profileId = "active-profile",
        )

        assertEquals(listOf("rex-kept", "rex-new"), queries.selectExercisesByRoutine("routine-diff").executeAsList().map { it.id })
        val superset = queries.selectSupersetsByRoutine("routine-diff").executeAsList().single()
        assertEquals("ss-kept", superset.id)
        assertEquals("Arms finisher", superset.name)
        assertEquals(45L, superset.restBetweenSeconds)
        assertEquals(1L, superset.colorIndex)
    }

    @Test
    fun `pull re-enabling percent of PR clears a per-set list stored while the mode was off`() = runTest {
        // A pull without prPercentage stores the fallback base 80 and turns the mode off; the
        // per-set list is kept but unused. Re-enabling at 80 must not revive that stale list.
        insertLocalRoutine("routine-reenable")
        insertLocalRoutineExercise(id = "rex-reenable", routineId = "routine-reenable", usePercentOfPR = 0, setWeightsPercentOfPR = "[90,90,90]")

        repository.mergePortalRoutines(
            routines = listOf(
                PullRoutineDto(
                    id = "routine-reenable",
                    name = "Re-enable",
                    updatedAt = 1_700_000_000_200,
                    exercises = listOf(
                        PullRoutineExerciseDto(id = "rex-reenable", routineId = "routine-reenable", name = "Deadlift", reps = 5, prPercentage = 80f),
                    ),
                ),
            ),
            lastSync = 1_700_000_000_300,
            profileId = "active-profile",
        )

        val exercise = database.phoenixDatabaseQueries.selectExercisesByRoutine("routine-reenable").executeAsList().single()
        assertEquals(1L, exercise.usePercentOfPR)
        assertEquals(80L, exercise.weightPercentOfPR)
        assertNull(exercise.setWeightsPercentOfPR)
    }

    @Test
    fun `pull leaves a locally soft-deleted routine deleted`() = runTest {
        val queries = database.phoenixDatabaseQueries
        insertLocalRoutine("routine-deleted")
        insertLocalRoutineExercise(id = "rex-deleted", routineId = "routine-deleted")
        // As production does: the tombstone stamps updatedAt = deletedAt, here older than lastSync
        // (a tombstone that was never pushed, e.g. deleted under another profile).
        queries.softDeleteRoutine(deletedAt = 1_700_000_000_050, updatedAt = 1_700_000_000_050, id = "routine-deleted")
        val portalRoutine = PullRoutineDto(
            id = "routine-deleted",
            name = "Resurrected?",
            updatedAt = 1_700_000_000_200,
            exercises = listOf(PullRoutineExerciseDto(id = "rex-deleted", routineId = "routine-deleted", name = "Deadlift", weight = 90f)),
        )

        repository.mergePortalRoutines(listOf(portalRoutine), lastSync = 1_700_000_000_300, profileId = "active-profile")
        repository.mergeAllPullData(
            sessions = emptyList(),
            routines = listOf(portalRoutine),
            cycles = emptyList(),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = emptyList(),
            lastSync = 1_700_000_000_300,
            profileId = "active-profile",
        )

        val routine = queries.selectRoutineById("routine-deleted").executeAsOne()
        assertEquals(1_700_000_000_050, routine.deletedAt)
        assertEquals("Local routine-deleted", routine.name)
        assertEquals(60.0, queries.selectExercisesByRoutine("routine-deleted").executeAsList().single().weightPerCableKg)
    }

    private fun insertLocalRoutine(id: String) {
        database.phoenixDatabaseQueries.insertRoutine(
            id = id,
            name = "Local $id",
            description = "",
            createdAt = 1_700_000_000_000,
            lastUsed = null,
            useCount = 0,
            profile_id = "active-profile",
            groupId = null,
            deletedAt = null,
        )
    }

    private fun insertCycleDayFor(routineId: String) {
        val queries = database.phoenixDatabaseQueries
        queries.insertTrainingCycle(
            "cycle-link",
            "Cycle",
            null,
            1_700_000_000_000,
            1,
            "active-profile",
            null,
            1,
            1_700_000_000_000,
        )
        queries.insertCycleDay("cycle-day-link", "cycle-link", 1, "Day 1", routineId, 0, null, null, null, null, null)
    }

    private fun insertLocalRoutineExercise(
        id: String,
        routineId: String,
        progressionKg: Double = 0.0,
        prTypeForScaling: String = "MAX_WEIGHT",
        setWeightsPercentOfPR: String? = null,
        scalingBasis: String? = null,
        supersetId: String? = null,
        usePercentOfPR: Long = 1,
        duration: Long? = null,
        durationSyncKnown: Long = 0,
    ) {
        database.phoenixDatabaseQueries.insertRoutineExercise(
            id = id,
            routineId = routineId,
            exerciseName = "Deadlift",
            exerciseMuscleGroup = "Back",
            exerciseEquipment = "Cable",
            exerciseDefaultCableConfig = "DOUBLE",
            exerciseId = null,
            cableConfig = "DOUBLE",
            orderIndex = 0,
            setReps = "5",
            weightPerCableKg = 60.0,
            setWeights = "",
            mode = "OldSchool",
            eccentricLoad = 100,
            echoLevel = 1,
            progressionKg = progressionKg,
            restSeconds = 90,
            duration = duration,
            setRestSeconds = "[]",
            perSetRestTime = 0,
            isAMRAP = 0,
            supersetId = supersetId,
            orderInSuperset = 0,
            usePercentOfPR = usePercentOfPR,
            weightPercentOfPR = 80,
            prTypeForScaling = prTypeForScaling,
            setWeightsPercentOfPR = setWeightsPercentOfPR,
            stallDetectionEnabled = 1,
            stopAtTop = 0,
            repCountTiming = "TOP",
            setEchoLevels = "",
            warmupSets = "",
            defaultRackItemIds = "[]",
            rackBehaviorOverrides = "{}",
            scalingBasis = scalingBasis,
            isBodyweight = null,
            dropSetEnabled = 0L,
            dropSetMinWeightKg = null,
        )
        database.phoenixDatabaseQueries.updateRoutineExerciseDurationSyncKnown(durationSyncKnown, id)
    }

    @Test
    fun `mergePortalRoutines stores isBodyweight flag without corrupting equipment`() = runTest {
        // #635 regression: the pull path used to write a "Bodyweight" sentinel string
        // into exerciseEquipment, which permanently poisoned classification because
        // snapshot Exercises re-derived isBodyweight from the equipment string.
        // Catalog cable lift with empty equipment and an explicit stored flag (Squat)
        database.phoenixDatabaseQueries.insertExercise(
            id = "legacy-squat",
            name = "Squat",
            displayName = "Squat",
            description = null,
            created = 0,
            muscleGroup = "LEGS",
            muscleGroups = "LEGS",
            muscles = null,
            equipment = "",
            movement = null,
            sidedness = null,
            grip = null,
            gripWidth = null,
            minRepRange = null,
            popularity = 0.0,
            archived = 0,
            isFavorite = 0,
            isCustom = 0,
            timesPerformed = 0,
            lastPerformed = null,
            aliases = null,
            defaultCableConfig = "DOUBLE",
            one_rep_max_kg = null,
            mvtOverrideMs = null,
            isBodyweight = 0,
        )
        repository.mergePortalRoutines(
            routines = listOf(
                PullRoutineDto(
                    id = "routine-635",
                    userId = "user",
                    name = "Bodyweight Flag Routine",
                    updatedAt = 1_700_000_000_200,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = "rex-635-bw",
                            routineId = "routine-635",
                            name = "Push Up",
                            muscleGroup = "Chest",
                            orderIndex = 0,
                            reps = 10,
                            weight = 0f,
                            isBodyweight = true,
                        ),
                        PullRoutineExerciseDto(
                            id = "rex-635-cable",
                            routineId = "routine-635",
                            name = "Bench Press",
                            muscleGroup = "Chest",
                            orderIndex = 1,
                            reps = 8,
                            weight = 40f,
                            isBodyweight = false,
                        ),
                        // Older Edge Function payloads omit the field entirely — the
                        // stored flag must stay NULL (derive from catalog equipment),
                        // never explicit cable.
                        PullRoutineExerciseDto(
                            id = "rex-635-omitted",
                            routineId = "routine-635",
                            name = "Plank",
                            muscleGroup = "Core",
                            orderIndex = 2,
                            reps = 1,
                            weight = 0f,
                        ),
                        // Omitted field + catalog exercise with an explicit stored flag:
                        // must inherit the catalog classification (Squat = cable), or the
                        // catalog-blind push snapshot re-derives bodyweight from the
                        // empty equipment string and re-poisons the portal.
                        PullRoutineExerciseDto(
                            id = "rex-635-omitted-catalog",
                            routineId = "routine-635",
                            name = "Squat",
                            muscleGroup = "LEGS",
                            exerciseId = "legacy-squat",
                            orderIndex = 3,
                            reps = 5,
                            weight = 60f,
                        ),
                    ),
                ),
            ),
            lastSync = 1_700_000_000_100,
            profileId = "active-profile",
        )

        val exercises = database.phoenixDatabaseQueries
            .selectExercisesByRoutine("routine-635")
            .executeAsList()
            .sortedBy { it.orderIndex }

        val bodyweightRow = exercises[0]
        assertEquals(1L, bodyweightRow.isBodyweight)
        // Equipment must never carry the legacy sentinel
        assertEquals("", bodyweightRow.exerciseEquipment)

        val cableRow = exercises[1]
        assertEquals(0L, cableRow.isBodyweight)
        assertEquals("", cableRow.exerciseEquipment)

        val omittedRow = exercises[2]
        assertEquals(null, omittedRow.isBodyweight)

        val omittedCatalogRow = exercises[3]
        assertEquals(0L, omittedCatalogRow.isBodyweight)
    }

    @Test
    fun `dirty workout snapshot maps persisted updatedAt for push LWW`() = runTest {
        val startedAt = 1_600_000_000_000L
        val lastEdit = 1_700_000_000_000L
        insertHistoricalSession(
            id = "session-domain-updated-at",
            timestamp = startedAt,
            exerciseId = "bench",
            exerciseName = "Bench Press",
            workingReps = 8,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "active-profile",
        )
        database.phoenixDatabaseQueries.updateSessionTimestamp(lastEdit, "session-domain-updated-at")

        val sessions = repository.getDirtyWorkoutSnapshot("active-profile").sessions
        val session = sessions.single { it.id == "session-domain-updated-at" }
        assertEquals(lastEdit, session.updatedAt)
    }

    @Test
    fun `mergeSessionNotes prefers newer incoming updatedAt over older local startedAt stamp`() = runTest {
        val startedAt = 1_700_000_000_000L
        val portalUpdatedAt = 1_704_067_200_000L
        database.phoenixDatabaseQueries.upsertSessionNotes(
            routineSessionId = "rs-notes-lww",
            notes = "local notes",
            updatedAt = startedAt,
        )

        repository.mergeSessionNotes(
            mapOf(
                "rs-notes-lww" to SessionNotesEntry(
                    notes = "newer portal notes",
                    updatedAtMillis = portalUpdatedAt,
                ),
            ),
        )

        val after = database.phoenixDatabaseQueries.getSessionNotes("rs-notes-lww").executeAsOne()
        assertEquals("newer portal notes", after.notes)
        assertEquals(portalUpdatedAt, after.updatedAt)
    }

    @Test
    fun `mergeSessionNotes rejects incoming startedAt that is older than local updatedAt`() = runTest {
        val startedAt = 1_700_000_000_000L
        val localUpdatedAt = 1_702_000_000_000L
        database.phoenixDatabaseQueries.upsertSessionNotes(
            routineSessionId = "rs-notes-local-newer",
            notes = "local notes edit",
            updatedAt = localUpdatedAt,
        )

        repository.mergeSessionNotes(
            mapOf(
                "rs-notes-local-newer" to SessionNotesEntry(
                    notes = "stale portal notes stamped from startedAt",
                    updatedAtMillis = startedAt,
                ),
            ),
        )

        val after = database.phoenixDatabaseQueries.getSessionNotes("rs-notes-local-newer").executeAsOne()
        assertEquals("local notes edit", after.notes)
        assertEquals(localUpdatedAt, after.updatedAt)
    }

    @Test
    fun `newer canonical cycle snapshots exact dirty aggregate before full overwrite`() = runTest {
        val cycleId = "cycle-atomic-draft"
        val cycleRepository = SqlDelightTrainingCycleRepository(database)
        cycleRepository.saveCycle(
            TrainingCycle.create(
                id = cycleId,
                name = "Local cycle",
                days = listOf(
                    CycleDay.create(
                        id = "local-day",
                        cycleId = cycleId,
                        dayNumber = 1,
                        name = "Local day",
                        echoLevel = EchoLevel.EPIC,
                        eccentricLoadPercent = 125,
                    ),
                ),
            ),
        )
        val initialProgress = cycleRepository.initializeProgress(cycleId)
        cycleRepository.updateCycleProgress(
            initialProgress.copy(
                currentDayNumber = 4,
                lastCompletedDate = 40L,
                lastAdvancedAt = 41L,
                completedDays = setOf(1, 3),
                missedDays = setOf(2),
                rotationCount = 2,
            ),
        )
        cycleRepository.saveCycleProgression(
            CycleProgression(
                cycleId = cycleId,
                frequencyCycles = 3,
                weightIncreasePercent = 2.5f,
                echoLevelIncrease = true,
                eccentricLoadIncreasePercent = 5,
            ),
        )
        val localUpdatedAt = assertNotNull(cycleRepository.getCycleById(cycleId)?.updatedAt)

        repository.mergeAllPullData(
            ownerUserId = "owner-a",
            workoutDeletions = emptyList(),
            sessions = emptyList(),
            routines = emptyList(),
            cycles = listOf(
                PullTrainingCycleDto(
                    id = cycleId,
                    name = "Server cycle",
                    updatedAt = kotlin.time.Instant.fromEpochMilliseconds(localUpdatedAt + 100L).toString(),
                    progressStatePresent = true,
                    progressState = PortalCycleProgressStateSyncDto(
                        currentDayNumber = 2,
                        cycleStartDate = 200L,
                        completedDays = listOf(1),
                        missedDays = emptyList(),
                        rotationCount = 7,
                    ),
                    days = listOf(
                        PullCycleDayDto(
                            id = "remote-day",
                            cycleId = cycleId,
                            dayNumber = 1,
                            notes = "Remote day",
                            echoLevelPresent = true,
                            echoLevel = EchoLevel.HARD.name,
                            eccentricLoadPercentPresent = true,
                            eccentricLoadPercent = 50,
                        ),
                    ),
                ),
            ),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = emptyList(),
            lastSync = 0L,
            profileId = "default",
        )

        val freshRepository = SqlDelightTrainingCycleRepository(database)
        val draft = freshRepository.getCycleConflictDrafts("default").single()
        assertEquals(EchoLevel.EPIC, draft.cycle.days.single().echoLevel)
        assertEquals(125, draft.cycle.days.single().eccentricLoadPercent)
        val recoveredId = assertNotNull(freshRepository.saveCycleDraftAsCopy(draft.id))
        assertEquals(setOf(1, 3), assertNotNull(freshRepository.getCycleProgress(recoveredId)).completedDays)
        assertEquals(3, assertNotNull(freshRepository.getCycleProgression(recoveredId)).frequencyCycles)

        assertEquals(EchoLevel.HARD, freshRepository.getCycleById(cycleId)?.days?.single()?.echoLevel)
        assertEquals(7, freshRepository.getCycleProgress(cycleId)?.rotationCount)
    }

    @Test
    fun `authoritative null progression clears while legacy omission preserves`() = runTest {
        val cycleId = "cycle-progression-clear"
        val cycleRepository = SqlDelightTrainingCycleRepository(database)
        cycleRepository.saveCycle(TrainingCycle.create(id = cycleId, name = "Local cycle"))
        cycleRepository.saveCycleProgression(
            CycleProgression(
                cycleId = cycleId,
                frequencyCycles = 3,
                weightIncreasePercent = 2.5f,
                echoLevelIncrease = true,
                eccentricLoadIncreasePercent = 5,
            ),
        )
        val localUpdatedAt = assertNotNull(cycleRepository.getCycleById(cycleId)?.updatedAt)

        repository.mergeAllPullData(
            ownerUserId = "owner-a",
            workoutDeletions = emptyList(),
            sessions = emptyList(),
            routines = emptyList(),
            cycles = listOf(
                PullTrainingCycleDto(
                    id = cycleId,
                    name = "Legacy portal cycle",
                    updatedAt = kotlin.time.Instant.fromEpochMilliseconds(localUpdatedAt + 100L).toString(),
                ),
            ),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = emptyList(),
            lastSync = 0L,
            profileId = "default",
        )

        assertNotNull(
            cycleRepository.getCycleProgression(cycleId),
            "A legacy pull without presence metadata must preserve local progression",
        )

        repository.mergeAllPullData(
            ownerUserId = "owner-a",
            workoutDeletions = emptyList(),
            sessions = emptyList(),
            routines = emptyList(),
            cycles = listOf(
                PullTrainingCycleDto(
                    id = cycleId,
                    name = "Canonical portal cycle",
                    updatedAt = kotlin.time.Instant.fromEpochMilliseconds(localUpdatedAt + 200L).toString(),
                    progressionSettingsPresent = true,
                    progressionSettings = null,
                ),
            ),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = emptyList(),
            lastSync = 0L,
            profileId = "default",
        )

        assertNull(cycleRepository.getCycleProgression(cycleId))
    }

    private fun syncSession(
        id: String,
        updatedAt: Long,
        duration: Long,
        weightPerCableKg: Float = 25f,
        deletedAt: Long? = null,
    ) = WorkoutSessionSyncDto(
        clientId = id,
        serverId = "server-$id",
        timestamp = 100L,
        mode = "OldSchool",
        targetReps = 8,
        weightPerCableKg = weightPerCableKg,
        duration = duration,
        totalReps = 8,
        exerciseId = "bench",
        exerciseName = "Bench Press",
        deletedAt = deletedAt,
        createdAt = 100L,
        updatedAt = updatedAt,
    )

    private fun gateSetup(sourceProfileId: String?) {
        val q = database.phoenixDatabaseQueries
        q.insertProfile("source-profile", "Source", 1L, 1L, 0L)
        q.insertProfile("local-profile", "Local", 3L, 1L, 1L)
        q.insertProfile("target-profile", "Target", 2L, 1L, 0L)
        q.linkProfileToSupabase("owner-a", 1L, "target-profile")
        q.linkProfileToSupabase("owner-a", 1L, "local-profile")
        q.insertLocalOwnershipClaimIfAbsent("owner-a", OwnershipEntityType.WORKOUT.name, "run", "event", sourceProfileId, "target-profile", 10L)
    }

    private suspend fun gatePull(vararg ids: String) = repository.mergeAllPullData(
        ownerUserId = "owner-a", workoutDeletions = emptyList(),
        sessions = ids.map { WorkoutSession(id = it, timestamp = 100L, mode = "OldSchool", reps = 5, weightPerCableKg = 20f,
            totalReps = 5, workingReps = 5, exerciseId = "bench", exerciseName = "Bench", routineSessionId = "run", profileId = "local-profile") },
        routines = emptyList(), cycles = emptyList(), badges = emptyList(), gamificationStats = null,
        personalRecords = emptyList(), lastSync = 0L, profileId = "local-profile")

    private fun gateRow(id: String, owner: String) =
        insertHistoricalSession(id, 100L, "bench", "Bench", 5L, null, null, null, null, owner, routineSessionId = "run")

    @Test
    fun `GATE A null source claim adopts row held by another local profile`() = runTest {
        gateSetup(null); gateRow("a", "local-profile")
        gatePull("a")
        assertEquals("target-profile", database.phoenixDatabaseQueries.selectSessionById("a").executeAsOne().profile_id)
    }

    @Test
    fun `GATE B claim source differs from the profile holding the row`() = runTest {
        gateSetup("source-profile"); gateRow("a", "local-profile")
        gatePull("a")
        assertEquals("target-profile", database.phoenixDatabaseQueries.selectSessionById("a").executeAsOne().profile_id)
    }

    @Test
    fun `GATE C unrated run split across source and target still pulls`() = runTest {
        gateSetup("source-profile"); gateRow("a", "target-profile"); gateRow("b", "source-profile")
        gatePull("a", "b")
        assertEquals("target-profile", database.phoenixDatabaseQueries.selectSessionById("b").executeAsOne().profile_id)
    }

    private fun insertHistoricalSession(
        id: String,
        timestamp: Long,
        exerciseId: String,
        exerciseName: String,
        workingReps: Long,
        peakConcentricA: Double?,
        peakConcentricB: Double?,
        peakEccentricA: Double?,
        peakEccentricB: Double?,
        profileId: String,
        externalAddedLoadKg: Double = 0.0,
        counterweightKg: Double = 0.0,
        rackItemsJson: String = "[]",
        routineSessionId: String? = null,
    ) {
        database.phoenixDatabaseQueries.insertSession(
            id = id,
            timestamp = timestamp,
            mode = "OldSchool",
            targetReps = workingReps,
            weightPerCableKg = 20.0,
            progressionKg = 0.0,
            duration = 60_000L,
            totalReps = workingReps,
            warmupReps = 0L,
            workingReps = workingReps,
            isJustLift = 0L,
            stopAtTop = 0L,
            eccentricLoad = 100L,
            echoLevel = 1L,
            exerciseId = exerciseId,
            exerciseName = exerciseName,
            routineSessionId = routineSessionId,
            routineName = null,
            safetyFlags = 0L,
            deloadWarningCount = 0L,
            romViolationCount = 0L,
            spotterActivations = 0L,
            peakForceConcentricA = peakConcentricA,
            peakForceConcentricB = peakConcentricB,
            peakForceEccentricA = peakEccentricA,
            peakForceEccentricB = peakEccentricB,
            avgForceConcentricA = null,
            avgForceConcentricB = null,
            avgForceEccentricA = null,
            avgForceEccentricB = null,
            heaviestLiftKg = null,
            totalVolumeKg = null,
            cableCount = 2L,
            estimatedCalories = null,
            warmupAvgWeightKg = null,
            workingAvgWeightKg = null,
            burnoutAvgWeightKg = null,
            peakWeightKg = null,
            rpe = null,
            routineId = null,
            avgMcvMmS = null,
            avgAsymmetryPercent = null,
            totalVelocityLossPercent = null,
            dominantSide = null,
            strengthProfile = null,
            formScore = null,
            profile_id = profileId,
            display_multiplier = 2L,
            externalAddedLoadKg = externalAddedLoadKg,
            counterweightKg = counterweightKg,
            rackItemsJson = rackItemsJson,
        )
    }

    // ===== Server-reported deletions (PR 16 deletedRoutineIds / deletedCycleIds) =====

    private suspend fun seedRoutineAndCycles() {
        database.phoenixDatabaseQueries.insertProfile(
            id = "active-profile",
            name = "Active",
            colorIndex = 0L,
            createdAt = 1_700_000_000_000,
            isActive = 1L,
        )
        database.phoenixDatabaseQueries.linkProfileToSupabase(
            supabase_user_id = "owner-user",
            last_auth_at = 1_700_000_000_000,
            id = "active-profile",
        )
        val queries = database.phoenixDatabaseQueries
        // CycleDay.routine_id has an enforced FK. Seed the local-only template
        // routines before the pulled cycle graph that references them.
        for (templateId in listOf("cycle_routine_only-y", "cycle_routine_shared")) {
            queries.insertRoutine(
                id = templateId,
                name = "Template $templateId",
                description = "",
                createdAt = 1_700_000_000_000,
                lastUsed = null,
                useCount = 0,
                profile_id = "active-profile",
                groupId = null,
                deletedAt = null,
            )
        }
        repository.mergeAllPullData(
            sessions = emptyList(),
            routines = listOf(
                PullRoutineDto(
                    id = "routine-x",
                    userId = "user",
                    name = "Deleted on portal",
                    updatedAt = 1_700_000_000_200,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = "rex-x-1",
                            routineId = "routine-x",
                            name = "Bench Press",
                            muscleGroup = "Chest",
                            orderIndex = 0,
                            reps = 8,
                            weight = 20f,
                        ),
                        PullRoutineExerciseDto(
                            id = "rex-x-2",
                            routineId = "routine-x",
                            name = "Row",
                            muscleGroup = "Back",
                            orderIndex = 1,
                            reps = 10,
                            weight = 15f,
                        ),
                    ),
                ),
                PullRoutineDto(
                    id = "local-legacy",
                    userId = "user",
                    name = "Legacy local id",
                    updatedAt = 1_700_000_000_200,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = "rex-legacy-1",
                            routineId = "local-legacy",
                            name = "Curl",
                            muscleGroup = "Arms",
                            orderIndex = 0,
                            reps = 12,
                            weight = 10f,
                        ),
                    ),
                ),
                PullRoutineDto(
                    id = "routine-keep",
                    userId = "user",
                    name = "Kept",
                    updatedAt = 1_700_000_000_200,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = "rex-keep-1",
                            routineId = "routine-keep",
                            name = "Squat",
                            muscleGroup = "Legs",
                            orderIndex = 0,
                            reps = 5,
                            weight = 40f,
                        ),
                    ),
                ),
            ),
            cycles = listOf(
                PullTrainingCycleDto(
                    id = "cycle-keep",
                    name = "Uses deleted routine",
                    days = listOf(
                        PullCycleDayDto(id = "day-keep-1", cycleId = "cycle-keep", dayNumber = 1, routineId = "routine-x"),
                        PullCycleDayDto(id = "day-keep-2", cycleId = "cycle-keep", dayNumber = 2, routineId = "routine-keep"),
                        PullCycleDayDto(id = "day-keep-3", cycleId = "cycle-keep", dayNumber = 3, routineId = "cycle_routine_shared"),
                    ),
                ),
                PullTrainingCycleDto(
                    id = "cycle-y",
                    name = "Deleted on portal",
                    progressionSettings = """{"frequencyCycles":"2"}""",
                    days = listOf(
                        PullCycleDayDto(id = "day-y-1", cycleId = "cycle-y", dayNumber = 1, routineId = "routine-keep"),
                        PullCycleDayDto(id = "day-y-2", cycleId = "cycle-y", dayNumber = 2, routineId = "cycle_routine_only-y"),
                        PullCycleDayDto(id = "day-y-3", cycleId = "cycle-y", dayNumber = 3, routineId = "cycle_routine_shared"),
                    ),
                ),
            ),
            badges = emptyList(),
            gamificationStats = null,
            personalRecords = emptyList(),
            lastSync = 1_700_000_000_100,
            profileId = "active-profile",
        )
        // Legacy row: local id differs from the id the server knows (serverId column).
        queries.updateRoutineServerId("routine-srv", "local-legacy")
        // Seed child rows (under PRAGMA foreign_keys = ON, deleting routine-x/cycle-y cascades
        // these as well as verifying explicit child cleanup in applyServerDeletions).
        queries.insertPlannedSet(
            id = "planned-x-1",
            routine_exercise_id = "rex-x-1",
            set_number = 1,
            set_type = "STANDARD",
            target_reps = 8,
            target_weight_kg = 20.0,
            target_rpe = null,
            rest_seconds = 60,
        )
        queries.insertSuperset(
            id = "superset-x",
            routineId = "routine-x",
            name = "Pair",
            colorIndex = 0,
            restBetweenSeconds = 10,
            orderIndex = 0,
        )
        database.phoenixDatabaseQueries.insertCycleProgress(
            id = "progress-y",
            cycle_id = "cycle-y",
            current_day_number = 1,
            last_completed_date = null,
            cycle_start_date = 1_700_000_000_000,
            last_advanced_at = null,
            completed_days = null,
            missed_days = null,
            rotation_count = 0,
        )
    }

    @Test
    fun `applyServerDeletions removes routine with exercises and cycle with children`() = runTest {
        seedRoutineAndCycles()
        val queries = database.phoenixDatabaseQueries
        assertEquals(2, queries.selectExercisesByRoutine("routine-x").executeAsList().size)
        assertEquals(1, queries.selectPlannedSetsByRoutineExercise("rex-x-1").executeAsList().size)
        assertEquals(1, queries.selectSupersetsByRoutine("routine-x").executeAsList().size)
        assertNotNull(queries.selectCycleProgressByCycle("cycle-y").executeAsOneOrNull())
        assertNotNull(queries.selectCycleProgression("cycle-y").executeAsOneOrNull())

        val result = repository.applyServerDeletions(
            ownerUserId = "owner-user",
            routineIds = listOf("routine-x", "never-held-routine"),
            cycleIds = listOf("cycle-y", "never-held-cycle"),
            lastSync = 1_700_000_000_300,
        )

        assertEquals(listOf("routine-x"), result.deletedRoutineIds)
        assertEquals(listOf("cycle-y"), result.deletedCycleIds)
        assertTrue(result.discardedRoutineEditIds.isEmpty())
        // cycle-y had a CycleProgress row -> reported as an in-progress cycle loss.
        assertEquals(listOf("cycle-y"), result.deletedActiveCycleIds)

        // Routine X and its exercises, planned sets and supersets are gone, with no
        // soft-delete tombstone left to push.
        assertNull(queries.selectRoutineById("routine-x").executeAsOneOrNull())
        assertTrue(queries.selectExercisesByRoutine("routine-x").executeAsList().isEmpty())
        assertTrue(queries.selectPlannedSetsByRoutineExercise("rex-x-1").executeAsList().isEmpty())
        assertTrue(queries.selectSupersetsByRoutine("routine-x").executeAsList().isEmpty())
        assertTrue(repository.getDeletedRoutineIdsSince(0L, "active-profile").isEmpty())

        // Cycle Y and its days/progress/progression are gone, no tombstone to push.
        assertNull(queries.selectTrainingCycleById("cycle-y").executeAsOneOrNull())
        assertTrue(queries.selectCycleDaysByCycle("cycle-y").executeAsList().isEmpty())
        assertNull(queries.selectCycleProgressByCycle("cycle-y").executeAsOneOrNull())
        assertNull(queries.selectCycleProgression("cycle-y").executeAsOneOrNull())
        assertTrue(repository.getDeletedCycleIdsSince(0L, "active-profile").isEmpty())

        // Unrelated routine untouched; the surviving cycle keeps its day with the reference nulled.
        assertEquals(1, queries.selectExercisesByRoutine("routine-keep").executeAsList().size)
        val keptDays = queries.selectCycleDaysByCycle("cycle-keep").executeAsList()
        assertEquals(3, keptDays.size)
        assertNull(keptDays.single { it.day_number == 1L }.routine_id)
        assertEquals("routine-keep", keptDays.single { it.day_number == 2L }.routine_id)

        // Template routine used only by the deleted cycle is removed; the one another
        // cycle still references stays.
        assertEquals(listOf("cycle_routine_only-y"), result.deletedTemplateRoutineIds)
        assertNull(queries.selectRoutineById("cycle_routine_only-y").executeAsOneOrNull())
        assertNotNull(queries.selectRoutineById("cycle_routine_shared").executeAsOneOrNull())
        assertEquals("cycle_routine_shared", keptDays.single { it.day_number == 3L }.routine_id)
    }

    @Test
    fun `applyServerDeletions matches legacy routine by serverId`() = runTest {
        seedRoutineAndCycles()
        val queries = database.phoenixDatabaseQueries

        val result = repository.applyServerDeletions(
            ownerUserId = "owner-user",
            routineIds = listOf("routine-srv"),
            cycleIds = emptyList(),
            lastSync = 1_700_000_000_300,
        )

        assertEquals(listOf("local-legacy"), result.deletedRoutineIds)
        assertNull(queries.selectRoutineById("local-legacy").executeAsOneOrNull())
        assertTrue(queries.selectExercisesByRoutine("local-legacy").executeAsList().isEmpty())
        assertNotNull(queries.selectRoutineById("routine-x").executeAsOneOrNull())
    }

    @Test
    fun `applyServerDeletions keeps workout history that names the deleted routine`() = runTest {
        seedRoutineAndCycles()
        insertHistoricalSession(
            id = "session-uses-routine-x",
            timestamp = 1_700_000_000_000,
            exerciseId = "bench",
            exerciseName = "Bench Press",
            workingReps = 8,
            peakConcentricA = null,
            peakConcentricB = null,
            peakEccentricA = null,
            peakEccentricB = null,
            profileId = "active-profile",
        )
        database.phoenixDatabaseQueries.updateSessionRoutineId("routine-x", "session-uses-routine-x")

        repository.applyServerDeletions(
            ownerUserId = "owner-user",
            routineIds = listOf("routine-x"),
            cycleIds = emptyList(),
            lastSync = 1_700_000_000_300,
        )

        val session = database.phoenixDatabaseQueries.selectSessionById("session-uses-routine-x").executeAsOneOrNull()
        assertNotNull(session, "Deleting a routine must never remove workout history")
    }

    @Test
    fun `applyServerDeletions does not classify discarded edits when lastSync is zero`() = runTest {
        seedRoutineAndCycles()

        val result = repository.applyServerDeletions(
            ownerUserId = "owner-user",
            routineIds = listOf("routine-x"),
            cycleIds = emptyList(),
            lastSync = 0L,
        )

        assertEquals(listOf("routine-x"), result.deletedRoutineIds)
        assertTrue(result.discardedRoutineEditIds.isEmpty())
    }

    @Test
    fun `applyServerDeletions reports inactive cycle edited after last sync without progress`() = runTest {
        seedRoutineAndCycles()
        val queries = database.phoenixDatabaseQueries
        queries.touchTrainingCycleUpdatedAt(
            updatedAt = 1_700_000_000_900,
            cycleId = "cycle-keep",
        )
        assertEquals(0L, queries.selectTrainingCycleById("cycle-keep").executeAsOne().is_active)
        assertNull(queries.selectCycleProgressByCycle("cycle-keep").executeAsOneOrNull())

        val result = repository.applyServerDeletions(
            ownerUserId = "owner-user",
            routineIds = emptyList(),
            cycleIds = listOf("cycle-keep"),
            lastSync = 1_700_000_000_500,
        )

        assertEquals(listOf("cycle-keep"), result.discardedCycleEditIds)
        assertTrue(result.deletedActiveCycleIds.isEmpty())
        assertNull(queries.selectTrainingCycleById("cycle-keep").executeAsOneOrNull())
    }

    @Test
    fun `applyServerDeletions with no ids changes nothing`() = runTest {
        seedRoutineAndCycles()
        val queries = database.phoenixDatabaseQueries

        val result = repository.applyServerDeletions(
            ownerUserId = "owner-user",
            routineIds = emptyList(),
            cycleIds = emptyList(),
            lastSync = 1_700_000_000_300,
        )

        assertTrue(result.deletedRoutineIds.isEmpty() && result.deletedCycleIds.isEmpty())
        assertNotNull(queries.selectRoutineById("routine-x").executeAsOneOrNull())
        assertEquals(2, queries.selectExercisesByRoutine("routine-x").executeAsList().size)
        assertNotNull(queries.selectTrainingCycleById("cycle-y").executeAsOneOrNull())
        assertEquals(
            "routine-x",
            queries.selectCycleDaysByCycle("cycle-keep").executeAsList().single { it.day_number == 1L }.routine_id,
        )
    }

    @Test
    fun `applyServerDeletions deletes routine with unsynced local edit and reports it`() = runTest {
        // updatedAt after lastSync = a local edit not yet pushed; delete still wins.
        seedRoutineAndCycles()
        database.phoenixDatabaseQueries.updateRoutineById(
            name = "Edited locally",
            description = "",
            updatedAt = 1_700_000_000_900,
            id = "routine-x",
        )

        val result = repository.applyServerDeletions(
            ownerUserId = "owner-user",
            routineIds = listOf("routine-x"),
            cycleIds = emptyList(),
            lastSync = 1_700_000_000_500,
        )

        assertEquals(listOf("routine-x"), result.discardedRoutineEditIds)
        assertNull(database.phoenixDatabaseQueries.selectRoutineById("routine-x").executeAsOneOrNull())
    }

    @Test
    fun `mergePRs does not resurrect tombstoned PR and preserves row id and serverId`() = runTest {
        val queries = database.phoenixDatabaseQueries
        queries.insertProfile("active-profile", "Active", 0L, 0L, 1L)
        queries.insertRecord(
            exerciseId = "deadlift",
            exerciseName = "Deadlift",
            weight = 100.0,
            reps = 5L,
            oneRepMax = 112.5,
            achievedAt = 1_000L,
            workoutMode = "Old School",
            prType = PRType.MAX_WEIGHT.name,
            volume = 500.0,
            phase = "COMBINED",
            profile_id = "active-profile",
            cable_count = 2L,
            uuid = "pr-uuid-1",
        )
        val seeded = queries.selectPRIncludingDeleted(
            "deadlift",
            "Old School",
            PRType.MAX_WEIGHT.name,
            "COMBINED",
            "active-profile",
        ).executeAsOne()
        // Stamp serverId before soft-deleting (updatePRFromMerge ignores deleted rows).
        queries.updatePRServerId(serverId = "srv-pr-1", id = seeded.id)
        queries.softDeletePRById(deletedAt = 4_000L, updatedAt = 5_000L, id = seeded.id, profileId = "active-profile")
        val preMerge = queries.selectPRIncludingDeleted(
            "deadlift",
            "Old School",
            PRType.MAX_WEIGHT.name,
            "COMBINED",
            "active-profile",
        ).executeAsOne()
        assertEquals("srv-pr-1", preMerge.serverId)
        assertEquals(4_000L, preMerge.deletedAt)

        repository.mergePRs(
            listOf(
                PersonalRecordSyncDto(
                    clientId = "pr-uuid-other",
                    serverId = "srv-pr-new",
                    exerciseId = "deadlift",
                    exerciseName = "Deadlift",
                    weight = 120f,
                    reps = 5,
                    oneRepMax = 135f,
                    achievedAt = 9_000L,
                    workoutMode = "Old School",
                    prType = PRType.MAX_WEIGHT.name,
                    volume = 600f,
                    createdAt = 1_000L,
                    updatedAt = 9_000L,
                    deletedAt = null,
                ),
            ),
        )

        val after = queries.selectPRIncludingDeleted(
            "deadlift",
            "Old School",
            PRType.MAX_WEIGHT.name,
            "COMBINED",
            "active-profile",
        ).executeAsOne()
        assertEquals(seeded.id, after.id)
        assertEquals("srv-pr-1", after.serverId)
        assertEquals("pr-uuid-1", after.uuid)
        assertEquals(4_000L, after.deletedAt)
        assertEquals(5_000L, after.updatedAt)
        assertEquals(100.0, after.weight)
    }

    @Test
    fun `mergePRs preserves id, serverId, uuid, and updatedAt on active PR when DTO omits metadata`() = runTest {
        val queries = database.phoenixDatabaseQueries
        queries.insertProfile("active-profile", "Active", 0L, 0L, 1L)
        queries.insertRecord(
            exerciseId = "squat",
            exerciseName = "Squat",
            weight = 100.0,
            reps = 5L,
            oneRepMax = 112.5,
            achievedAt = 1_000L,
            workoutMode = "Old School",
            prType = PRType.MAX_WEIGHT.name,
            volume = 500.0,
            phase = "COMBINED",
            profile_id = "active-profile",
            cable_count = 2L,
            uuid = "pr-uuid-active",
        )
        val seeded = queries.selectPRIncludingDeleted(
            "squat",
            "Old School",
            PRType.MAX_WEIGHT.name,
            "COMBINED",
            "active-profile",
        ).executeAsOne()
        queries.updatePRServerId(serverId = "srv-pr-1", id = seeded.id)
        queries.updatePRTimestamp(timestamp = 5_000L, ids = listOf(seeded.id), gatherStartedAt = 5_000L)

        // Legacy row with uuid == null to verify mergePRs handles idx_pr_uuid collisions safely.
        queries.insertRecord(
            exerciseId = "bench",
            exerciseName = "Bench",
            weight = 80.0,
            reps = 5L,
            oneRepMax = 90.0,
            achievedAt = 1_000L,
            workoutMode = "Old School",
            prType = PRType.MAX_WEIGHT.name,
            volume = 400.0,
            phase = "COMBINED",
            profile_id = "active-profile",
            cable_count = 2L,
            uuid = null,
        )

        repository.mergePRs(
            listOf(
                PersonalRecordSyncDto(
                    clientId = "pr-uuid-other",
                    serverId = null,
                    exerciseId = "squat",
                    exerciseName = "Squat",
                    weight = 120f,
                    reps = 5,
                    oneRepMax = 135f,
                    achievedAt = 9_000L,
                    workoutMode = "Old School",
                    prType = PRType.MAX_WEIGHT.name,
                    volume = 600f,
                    createdAt = 1_000L,
                    updatedAt = 0L,
                    deletedAt = null,
                ),
                // Collision against existing "pr-uuid-active" on a legacy uuid == null row.
                PersonalRecordSyncDto(
                    clientId = "pr-uuid-active",
                    serverId = "srv-pr-bench",
                    exerciseId = "bench",
                    exerciseName = "Bench",
                    weight = 85f,
                    reps = 5,
                    oneRepMax = 95.625f,
                    achievedAt = 9_100L,
                    workoutMode = "Old School",
                    prType = PRType.MAX_WEIGHT.name,
                    volume = 425f,
                    createdAt = 1_000L,
                    updatedAt = 9_100L,
                    deletedAt = null,
                ),
            ),
        )

        val afterNullMeta = queries.selectPRIncludingDeleted(
            "squat",
            "Old School",
            PRType.MAX_WEIGHT.name,
            "COMBINED",
            "active-profile",
        ).executeAsOne()
        assertEquals(seeded.id, afterNullMeta.id)
        assertEquals("srv-pr-1", afterNullMeta.serverId)
        assertEquals(5_000L, afterNullMeta.updatedAt)
        assertEquals("pr-uuid-active", afterNullMeta.uuid)
        assertNull(afterNullMeta.deletedAt)
        assertEquals(120.0, afterNullMeta.weight)

        val afterLegacyCollision = queries.selectPRIncludingDeleted(
            "bench",
            "Old School",
            PRType.MAX_WEIGHT.name,
            "COMBINED",
            "active-profile",
        ).executeAsOne()
        assertEquals(85.0, afterLegacyCollision.weight)
        assertEquals("srv-pr-bench", afterLegacyCollision.serverId)
        assertNull(afterLegacyCollision.uuid)

        // Subsequent merge with non-null serverId and positive updatedAt updates them while keeping id & uuid.
        repository.mergePRs(
            listOf(
                PersonalRecordSyncDto(
                    clientId = "pr-uuid-ignored",
                    serverId = "srv-pr-2",
                    exerciseId = "squat",
                    exerciseName = "Squat",
                    weight = 125f,
                    reps = 5,
                    oneRepMax = 140.625f,
                    achievedAt = 9_500L,
                    workoutMode = "Old School",
                    prType = PRType.MAX_WEIGHT.name,
                    volume = 625f,
                    createdAt = 1_000L,
                    updatedAt = 9_500L,
                    deletedAt = null,
                ),
            ),
        )

        val afterExplicitMeta = queries.selectPRIncludingDeleted(
            "squat",
            "Old School",
            PRType.MAX_WEIGHT.name,
            "COMBINED",
            "active-profile",
        ).executeAsOne()
        assertEquals(seeded.id, afterExplicitMeta.id)
        assertEquals("srv-pr-2", afterExplicitMeta.serverId)
        assertEquals(9_500L, afterExplicitMeta.updatedAt)
        assertEquals("pr-uuid-active", afterExplicitMeta.uuid)
        assertEquals(125.0, afterExplicitMeta.weight)
    }

    @Test
    fun `mergePersonalRecords replaces older colliding PR on idx_pr_unique without INSERT OR REPLACE`() = runTest {
        val queries = database.phoenixDatabaseQueries
        val localUuid = "11111111-1111-4111-8111-111111111111"
        val newerServerUuid = "22222222-2222-4222-8222-222222222222"
        queries.insertPRFromMergeIgnore(
            exerciseId = "bench-press",
            exerciseName = "Bench Press",
            weight = 50.0,
            reps = 10L,
            oneRepMax = 66.67,
            achievedAt = 1_700_000_000_000L,
            workoutMode = "Old School",
            prType = PRType.MAX_VOLUME.name,
            volume = 500.0,
            phase = WorkoutPhase.COMBINED.name,
            updatedAt = 1_000L,
            serverId = localUuid,
            deletedAt = null,
            profile_id = "active-profile",
            cable_count = 2L,
            uuid = localUuid,
        )
        val initialRowId = queries.selectPRIncludingDeleted(
            "bench-press", "Old School", PRType.MAX_VOLUME.name, WorkoutPhase.COMBINED.name, "active-profile",
        ).executeAsOne().id

        // Newer non-deleted PR arrives with different achievedAt and uuid on the same idx_pr_unique slot
        repository.mergePersonalRecords(
            records = listOf(
                PersonalRecordSyncDto(
                    clientId = newerServerUuid,
                    serverId = newerServerUuid,
                    exerciseId = "bench-press",
                    exerciseName = "Bench Press",
                    weight = 60f,
                    reps = 10,
                    oneRepMax = 80f,
                    achievedAt = 1_700_000_500_000L,
                    workoutMode = "Old School",
                    prType = PRType.MAX_VOLUME.name,
                    phase = WorkoutPhase.COMBINED.name,
                    volume = 600f,
                    cableCount = 2,
                    createdAt = 1_700_000_500_000L,
                    updatedAt = 2_000L,
                ),
            ),
            profileId = "active-profile",
        )

        val updated = queries.selectPRIncludingDeleted(
            "bench-press", "Old School", PRType.MAX_VOLUME.name, WorkoutPhase.COMBINED.name, "active-profile",
        ).executeAsOne()
        assertEquals(initialRowId, updated.id, "Row PK must be updated in place, not replaced")
        assertEquals(60.0, updated.weight)
        assertEquals(600.0, updated.volume)
        assertEquals(80.0, updated.oneRepMax)
        assertEquals(1_700_000_500_000L, updated.achievedAt)
        assertEquals(2_000L, updated.updatedAt)
        assertEquals(newerServerUuid, updated.uuid)

        // Older server PR must NOT overwrite newer local PR on the same slot
        repository.mergePersonalRecords(
            records = listOf(
                PersonalRecordSyncDto(
                    clientId = "33333333-3333-4333-8333-333333333333",
                    serverId = "33333333-3333-4333-8333-333333333333",
                    exerciseId = "bench-press",
                    exerciseName = "Bench Press",
                    weight = 40f,
                    reps = 10,
                    oneRepMax = 53.33f,
                    achievedAt = 1_699_000_000_000L,
                    workoutMode = "Old School",
                    prType = PRType.MAX_VOLUME.name,
                    phase = WorkoutPhase.COMBINED.name,
                    volume = 400f,
                    cableCount = 2,
                    createdAt = 1_699_000_000_000L,
                    updatedAt = 1_500L,
                ),
            ),
            profileId = "active-profile",
        )
        val afterStale = queries.selectPRIncludingDeleted(
            "bench-press", "Old School", PRType.MAX_VOLUME.name, WorkoutPhase.COMBINED.name, "active-profile",
        ).executeAsOne()
        assertEquals(60.0, afterStale.weight)
        assertEquals(2_000L, afterStale.updatedAt)
    }

    @Test
    fun `pull preserves dirty personal best for both matching and colliding remote UUIDs`() = runTest {
        val queries = database.phoenixDatabaseQueries
        for (sameUuid in listOf(true, false)) {
            val exerciseId = "dirty-pr-$sameUuid"
            val localUuid = "local-$sameUuid"
            queries.insertPRFromMergeIgnore(
                exerciseId, "Bench", 100.0, 5L, 112.5, 300L, "Pump", "MAX_WEIGHT", 500.0,
                "COMBINED", null, "server-before-lift", null, "active-profile", 2L, localUuid,
            )
            val before = queries.selectPersonalRecordByUuid(localUuid, "active-profile").executeAsOne()
            repository.mergePersonalRecords(
                listOf(
                    PersonalRecordSyncDto(
                        clientId = if (sameUuid) localUuid else "remote-$sameUuid",
                        serverId = "remote-server", exerciseId = exerciseId, exerciseName = "Bench",
                        weight = 80f, reps = 5, oneRepMax = 90f, achievedAt = 100L,
                        workoutMode = "Pump", prType = "MAX_WEIGHT", phase = "COMBINED", volume = 400f,
                        createdAt = 100L, updatedAt = 200L,
                    ),
                ),
                "active-profile",
            )
            assertEquals(before, queries.selectPersonalRecordByUuid(localUuid, "active-profile").executeAsOne())
            assertTrue(repository.getFullPRsModifiedSince(250L, "active-profile").any { it.uuid == localUuid })
        }
    }

    @Test
    fun `pull moves legacy record type mode by UUID before updating its canonical slot`() = runTest {
        val queries = database.phoenixDatabaseQueries
        for (hasTargetSlot in listOf(false, true)) {
            val exerciseId = "legacy-mode-$hasTargetSlot"
            val serverUuid = "legacy-server-$hasTargetSlot"
            queries.insertPRFromMergeIgnore(
                exerciseId, "Bench", 50.0, 5L, 56.25, 100L, "MAX_WEIGHT", "MAX_WEIGHT", 250.0,
                "COMBINED", 100L, serverUuid, null, "active-profile", 2L, serverUuid,
            )
            val sourceId = queries.selectPersonalRecordByUuid(serverUuid, "active-profile").executeAsOne().id
            if (hasTargetSlot) {
                queries.insertPRFromMergeIgnore(
                    exerciseId, "Bench", 40.0, 5L, 45.0, 50L, "Pump", "MAX_WEIGHT", 200.0,
                    "COMBINED", 50L, "other", null, "active-profile", 2L, "target-$hasTargetSlot",
                )
            }
            repository.mergePersonalRecords(
                listOf(
                    PersonalRecordSyncDto(
                        clientId = serverUuid, serverId = serverUuid, exerciseId = exerciseId,
                        exerciseName = "Bench", weight = 60f, reps = 5, oneRepMax = 67.5f, achievedAt = 200L,
                        workoutMode = "Pump", prType = "MAX_WEIGHT", phase = "COMBINED", volume = 300f,
                        createdAt = 100L, updatedAt = 200L,
                    ),
                ),
                "active-profile",
            )
            val rows = queries.selectPersonalRecordsByExerciseId(exerciseId).executeAsList()
            assertEquals(1, rows.size)
            assertEquals(sourceId, rows.single().id)
            assertEquals(serverUuid, rows.single().uuid)
            assertEquals("Pump", rows.single().workoutMode)
            assertEquals(60.0, rows.single().weight)
        }
    }

    @Test
    fun `pull never steals a dirty UUID in another mode with the same achieved time`() = runTest {
        val queries = database.phoenixDatabaseQueries
        queries.insertPRFromMergeIgnore(
            "dirty-other-mode", "Bench", 100.0, 5L, 112.5, 100L, "Echo", "MAX_WEIGHT", 500.0,
            "COMBINED", null, null, null, "active-profile", 2L, "dirty-echo-uuid",
        )
        val before = queries.selectPersonalRecordByUuid("dirty-echo-uuid", "active-profile").executeAsOne()
        repository.mergePersonalRecords(
            listOf(PersonalRecordSyncDto(
                clientId = "pump-server-uuid", serverId = "pump-server-uuid", exerciseId = "dirty-other-mode",
                exerciseName = "Bench", weight = 50f, reps = 5, oneRepMax = 56.25f, achievedAt = 100L,
                workoutMode = "Pump", prType = "MAX_WEIGHT", phase = "COMBINED", volume = 250f,
                createdAt = 100L, updatedAt = 200L,
            )),
            "active-profile",
        )
        assertEquals(before, queries.selectPersonalRecordByUuid("dirty-echo-uuid", "active-profile").executeAsOne())
        val incoming = queries.selectPersonalRecordByUuid("pump-server-uuid", "active-profile").executeAsOne()
        assertEquals("Pump", incoming.workoutMode)
        assertEquals(50.0, incoming.weight)
    }

    @Test
    fun `dirty UUID in a legacy mode preserves both rows when the canonical slot is occupied`() = runTest {
        val queries = database.phoenixDatabaseQueries
        queries.insertPRFromMergeIgnore(
            "dirty-legacy", "Bench", 100.0, 5L, 112.5, 300L, "MAX_WEIGHT", "MAX_WEIGHT", 500.0,
            "COMBINED", null, null, null, "active-profile", 2L, "dirty-legacy-uuid",
        )
        queries.insertPRFromMergeIgnore(
            "dirty-legacy", "Bench", 40.0, 5L, 45.0, 100L, "Pump", "MAX_WEIGHT", 200.0,
            "COMBINED", 100L, "canonical-server", null, "active-profile", 2L, "canonical-uuid",
        )
        val before = queries.selectPersonalRecordsByExerciseId("dirty-legacy").executeAsList()
        repository.mergePersonalRecords(
            listOf(PersonalRecordSyncDto(
                clientId = "dirty-legacy-uuid", serverId = "dirty-legacy-uuid", exerciseId = "dirty-legacy",
                exerciseName = "Bench", weight = 50f, reps = 5, oneRepMax = 56.25f, achievedAt = 100L,
                workoutMode = "Pump", prType = "MAX_WEIGHT", phase = "COMBINED", volume = 250f,
                createdAt = 100L, updatedAt = 200L,
            )),
            "active-profile",
        )
        assertEquals(before, queries.selectPersonalRecordsByExerciseId("dirty-legacy").executeAsList())
    }

    @Test
    fun `mode-less known UUID tombstone deletes only its own mode even beside a dirty fallback slot`() = runTest {
        val queries = database.phoenixDatabaseQueries
        for (fallbackUpdatedAt in listOf(null, 100L)) {
            val exerciseId = "mode-less-delete-$fallbackUpdatedAt"
            val pumpUuid = "pump-delete-$fallbackUpdatedAt"
            val oldSchoolUuid = "old-school-keep-$fallbackUpdatedAt"
            queries.insertPRFromMergeIgnore(
                exerciseId, "Bench", 80.0, 5L, 90.0, 100L, "Pump", "MAX_WEIGHT", 400.0,
                "COMBINED", 100L, pumpUuid, null, "active-profile", 2L, pumpUuid,
            )
            queries.insertPRFromMergeIgnore(
                exerciseId, "Bench", 100.0, 5L, 112.5, 100L, "Old School", "MAX_WEIGHT", 500.0,
                "COMBINED", fallbackUpdatedAt, oldSchoolUuid, null, "active-profile", 2L, oldSchoolUuid,
            )
            val pumpBefore = queries.selectPersonalRecordByUuid(pumpUuid, "active-profile").executeAsOne()
            val oldSchoolBefore = queries.selectPersonalRecordByUuid(oldSchoolUuid, "active-profile").executeAsOne()
            val tombstone = PortalPullAdapter.toPersonalRecordSyncDto(PullPersonalRecordDto(
                id = pumpUuid, exerciseId = exerciseId, recordType = "MAX_WEIGHT",
                updatedAt = "1970-01-01T00:00:00.200Z", deletedAt = "1970-01-01T00:00:00.200Z",
            ))
            repository.mergePersonalRecords(listOf(tombstone), "active-profile")
            assertEquals(oldSchoolBefore, queries.selectPersonalRecordByUuid(oldSchoolUuid, "active-profile").executeAsOne())
            assertEquals(
                pumpBefore.copy(deletedAt = 200L, updatedAt = 200L),
                queries.selectPersonalRecordByUuid(pumpUuid, "active-profile").executeAsOne(),
            )
            assertEquals(2, queries.selectPersonalRecordsByExerciseId(exerciseId).executeAsList().size)
        }
    }

    @Test
    fun `mode-less pull of a known UUID keeps its local mode and leaves the Old School slot alone`() = runTest {
        val queries = database.phoenixDatabaseQueries
        queries.insertPRFromMergeIgnore(
            "mode-less-known", "Bench", 80.0, 5L, 90.0, 100L, "Echo", "MAX_WEIGHT", 400.0,
            "COMBINED", 100L, "echo-uuid", null, "active-profile", 2L, "echo-uuid",
        )
        queries.insertPRFromMergeIgnore(
            "mode-less-known", "Bench", 100.0, 5L, 112.5, 100L, "Old School", "MAX_WEIGHT", 500.0,
            "COMBINED", 100L, "old-school-uuid", null, "active-profile", 2L, "old-school-uuid",
        )
        val oldSchoolBefore = queries.selectPersonalRecordByUuid("old-school-uuid", "active-profile").executeAsOne()
        val pulled = PortalPullAdapter.toPersonalRecordSyncDto(PullPersonalRecordDto(
            id = "echo-uuid", exerciseId = "mode-less-known", recordType = "MAX_WEIGHT",
            value = 90.0, weightKg = 90.0, reps = 5, workoutMode = null,
            achievedAt = "1970-01-01T00:00:00.200Z", updatedAt = "1970-01-01T00:00:00.200Z",
        ))
        assertFalse(pulled.workoutModeFromWire)

        repository.mergePersonalRecords(listOf(pulled), "active-profile")

        val echo = queries.selectPersonalRecordByUuid("echo-uuid", "active-profile").executeAsOne()
        assertEquals("Echo", echo.workoutMode)
        assertEquals(90.0, echo.weight)
        assertEquals(oldSchoolBefore, queries.selectPersonalRecordByUuid("old-school-uuid", "active-profile").executeAsOne())
        assertEquals(2, queries.selectPersonalRecordsByExerciseId("mode-less-known").executeAsList().size)
    }

    @Test
    fun `mode-less pull of an unknown UUID never overwrites an existing Old School slot`() = runTest {
        val queries = database.phoenixDatabaseQueries
        queries.insertPRFromMergeIgnore(
            "mode-less-unknown", "Bench", 100.0, 5L, 112.5, 100L, "Old School", "MAX_WEIGHT", 500.0,
            "COMBINED", 100L, "old-school-uuid-2", null, "active-profile", 2L, "old-school-uuid-2",
        )
        val oldSchoolBefore = queries.selectPersonalRecordByUuid("old-school-uuid-2", "active-profile").executeAsOne()
        fun modeLess(id: String, exerciseId: String) = PortalPullAdapter.toPersonalRecordSyncDto(PullPersonalRecordDto(
            id = id, exerciseId = exerciseId, recordType = "MAX_WEIGHT",
            value = 120.0, weightKg = 120.0, reps = 5, workoutMode = null,
            achievedAt = "1970-01-01T00:00:00.200Z", updatedAt = "1970-01-01T00:00:00.200Z",
        ))

        repository.mergePersonalRecords(
            listOf(modeLess("orphan-uuid", "mode-less-unknown"), modeLess("fresh-uuid", "mode-less-fresh")),
            "active-profile",
        )

        assertEquals(oldSchoolBefore, queries.selectPersonalRecordByUuid("old-school-uuid-2", "active-profile").executeAsOne())
        assertNull(queries.selectPersonalRecordByUuid("orphan-uuid", "active-profile").executeAsOneOrNull())
        // With nothing local to collide with, a mode-less record still lands under the fallback mode.
        val fresh = queries.selectPersonalRecordByUuid("fresh-uuid", "active-profile").executeAsOne()
        assertEquals("Old School", fresh.workoutMode)
        assertEquals(120.0, fresh.weight)
    }

    @Test
    fun `mergePortalRoutines falls back to exerciseEquipment for unknown exerciseId filters sentinels and round trips rackBehaviorOverrides`() = runTest {
        repository.mergePortalRoutines(
            routines = listOf(
                PullRoutineDto(
                    id = "routine-aud041",
                    userId = "user",
                    name = "Equipment Fallback Routine",
                    updatedAt = 1_700_000_000_200L,
                    exercises = listOf(
                        PullRoutineExerciseDto(
                            id = "rex-barbell",
                            routineId = "routine-aud041",
                            exerciseId = "unrecognized-catalog-id",
                            name = "Custom Barbell Row",
                            muscleGroup = "Back",
                            exerciseEquipment = "BARBELL",
                            rackBehaviorOverrides = """{"rack-1":"COUNTERWEIGHT"}""",
                            orderIndex = 0,
                            reps = 8,
                            weight = 40f,
                        ),
                        PullRoutineExerciseDto(
                            id = "rex-bw-sentinel",
                            routineId = "routine-aud041",
                            exerciseId = "unrecognized-bw-id",
                            name = "Pull Up",
                            muscleGroup = "Back",
                            exerciseEquipment = "Bodyweight",
                            orderIndex = 1,
                            reps = 10,
                            weight = 0f,
                        ),
                        PullRoutineExerciseDto(
                            id = "rex-cable-sentinel",
                            routineId = "routine-aud041",
                            exerciseId = "unrecognized-cable-id",
                            name = "Lat Pulldown",
                            muscleGroup = "Back",
                            exerciseEquipment = "Cable",
                            orderIndex = 2,
                            reps = 12,
                            weight = 35f,
                        ),
                    ),
                ),
            ),
            lastSync = 1_700_000_000_100L,
            profileId = "active-profile",
        )

        val rows = database.phoenixDatabaseQueries
            .selectExercisesByRoutine("routine-aud041")
            .executeAsList()
            .sortedBy { it.orderIndex }

        assertEquals("BARBELL", rows[0].exerciseEquipment)
        assertEquals("""{"rack-1":"COUNTERWEIGHT"}""", rows[0].rackBehaviorOverrides)
        assertEquals("", rows[1].exerciseEquipment)
        assertEquals("", rows[2].exerciseEquipment)
    }
}
