package com.devil.phoenixproject.data.repository

import app.cash.turbine.test
import com.devil.phoenixproject.data.local.ExerciseImporter
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakePreferencesManager
import com.devil.phoenixproject.testutil.createTestDatabase
import com.devil.phoenixproject.testutil.seedExercise
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test

class SqlDelightWorkoutRepositoryTest {

    private lateinit var database: com.devil.phoenixproject.database.PhoenixDatabase
    private lateinit var repository: SqlDelightWorkoutRepository

    @Before
    fun setup() {
        database = createTestDatabase()
        // Real exercise repository: the routine-exercise heal writes an exerciseId that
        // must exist in the Exercise table (FK), which a fake catalog cannot provide.
        val exerciseRepository = SqlDelightExerciseRepository(database, ExerciseImporter(database), FakePreferencesManager())
        repository = SqlDelightWorkoutRepository(database, exerciseRepository)
    }

    @Test
    fun `routine effort observer emits saved changes and deletion`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("default", "Default", 0L, 1L, 1L)
        repository.saveSession(createTestSession("observed-set").copy(routineSessionId = "observed-run"))
        database.phoenixDatabaseQueries.insertCompletedSet("observed-cs", "observed-set", null, null, 1, "STANDARD", 1, 8, 20.0, null, 0, 1, "UNKNOWN")
        repository.markRoutineWorkoutComplete("default", "observed-run", 2L)
        repository.observeRoutineEfforts("default").test {
            assertEquals(emptyMap(), awaitItem())
            assertTrue(repository.saveRoutineEffort("default", "observed-run", 6))
            assertEquals(mapOf("observed-run" to 6), awaitItem())
            assertTrue(repository.saveRoutineEffort("default", "observed-run", 10))
            assertEquals(mapOf("observed-run" to 10), awaitItem())
            repository.deleteSessionsByRoutineSessionId("default", "observed-run")
            assertEquals(emptyMap(), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `routine effort requires committed working set and is removed with group`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("default", "Default", 0L, 1L, 1L)
        repository.saveSession(createTestSession("effort-set").copy(routineSessionId = "effort-run"))
        assertEquals(false, repository.isRoutineEffortEligible("default", "effort-run"))
        assertEquals(false, repository.saveRoutineEffort("default", "effort-run", 6))
        database.phoenixDatabaseQueries.insertCompletedSet("cs-effort", "effort-set", null, null, 1, "STANDARD", 1, 8, 20.0, null, 0, 1, "UNKNOWN")
        assertEquals(false, repository.saveRoutineEffort("default", "effort-run", 6))
        repository.markRoutineWorkoutComplete("default", "effort-run", 2L)
        assertEquals(false, repository.saveRoutineEffort("other", "effort-run", 6))
        assertEquals(true, repository.saveRoutineEffort("default", "effort-run", 6))
        assertEquals(true, repository.saveRoutineEffort("default", "effort-run", 10))
        assertEquals(mapOf("effort-run" to 10), repository.getRoutineEfforts("default"))
        assertFailsWith<IllegalArgumentException> { repository.saveRoutineEffort("default", "effort-run", 5) }
        repository.deleteSessionsByRoutineSessionId("default", "effort-run")
        assertEquals(emptyMap(), repository.getRoutineEfforts("default"))
        assertEquals(false, repository.saveRoutineEffort("default", "effort-run", 6))
    }

    @Test
    fun `routine effort accepts expired timed working set but not stall or warmup`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("default", "Default", 0L, 1L, 1L)
        val q = database.phoenixDatabaseQueries
        for ((id, type, reason) in listOf(
            Triple("timed", "STANDARD", "TIMER_EXPIRED"),
            Triple("stall", "STANDARD", "STALL_FAILURE"),
            Triple("warmup", "WARMUP", "TIMER_EXPIRED"),
        )) {
            repository.saveSession(createTestSession(id).copy(routineSessionId = id, workingReps = 0, totalReps = 0))
            q.insertCompletedSet("cs-$id", id, null, null, 1, type, 1, 0, 20.0, null, 0, 1, reason)
            repository.markRoutineWorkoutComplete("default", id, 2L)
        }
        assertEquals(true, repository.isRoutineEffortEligible("default", "timed"))
        assertEquals(false, repository.isRoutineEffortEligible("default", "stall"))
        assertEquals(false, repository.isRoutineEffortEligible("default", "warmup"))
        assertEquals(listOf("timed"), repository.getHistoryVisibleSessions("default").first().map { it.id })
        assertEquals(listOf("timed"), q.selectSessionsByRoutineSessionId("default", "timed").executeAsList().map { it.id })
    }

    @Test
    fun `stopped set with reps is not working set evidence but does not veto another completed set`() = runTest {
        val q = database.phoenixDatabaseQueries
        q.insertProfile("default", "Default", 0L, 1L, 1L)
        repository.saveSession(createTestSession("partial").copy(routineSessionId = "run"))
        q.insertCompletedSet("stopped", "partial", null, null, 1, "STANDARD", 8, 3, 20.0, null, 0, 1, "USER_STOPPED")
        repository.markRoutineWorkoutComplete("default", "run", 2L)
        assertEquals(false, repository.isRoutineEffortEligible("default", "run"))
        assertEquals(false, repository.saveRoutineEffort("default", "run", 8))
        assertTrue(q.selectAllRoutineEffortRatings().executeAsList().isEmpty())

        q.insertCompletedSet("finished", "partial", null, null, 2, "STANDARD", 8, 8, 20.0, null, 0, 2, "TARGET_REPS_REACHED")
        assertTrue(repository.saveRoutineEffort("default", "run", 8))
    }

    // ========== Session CRUD Tests ==========

    @Test
    fun `saveSession persists session to database`() = runTest {
        val session = createTestSession(id = "test-session-001")

        repository.saveSession(session)

        val retrieved = repository.getSession("test-session-001")
        assertEquals("test-session-001", retrieved?.id)
        assertEquals(session.mode, retrieved?.mode)
        assertEquals(session.weightPerCableKg, retrieved?.weightPerCableKg)
    }

    @Test
    fun `routine completion persists once and marks only that routines sets dirty`() = runTest {
        repository.saveSession(createTestSession("finished-set").copy(routineSessionId = "finished"))
        repository.saveSession(createTestSession("ongoing-set").copy(routineSessionId = "ongoing"))
        val queries = database.phoenixDatabaseQueries
        val before = queries.selectSessionById("finished-set").executeAsOne()
        assertNull(before.workout_completed_at_ms)

        val completedAtMs = before.timestamp + 60_000L
        repository.markRoutineWorkoutComplete("other-profile", "finished", completedAtMs)
        assertNull(repository.getSession("finished-set")?.workoutCompletedAtMs)
        repository.markRoutineWorkoutComplete("default", "finished", completedAtMs)
        repository.markRoutineWorkoutComplete("default", "finished", completedAtMs + 1L)

        val finished = queries.selectSessionById("finished-set").executeAsOne()
        assertEquals(completedAtMs, repository.getSession("finished-set")?.workoutCompletedAtMs)
        assertEquals(completedAtMs, finished.updatedAt)
        assertEquals(before.local_sync_generation + 1L, finished.local_sync_generation)
        assertNull(repository.getSession("ongoing-set")?.workoutCompletedAtMs)
    }

    @Test
    fun `getSession returns null for non-existent session`() = runTest {
        val result = repository.getSession("non-existent")
        assertNull(result)
    }

    @Test
    fun `deleteSession removes session from database`() = runTest {
        val session = createTestSession(id = "to-delete")
        repository.saveSession(session)

        repository.deleteSession("to-delete")

        val result = repository.getSession("to-delete")
        assertNull(result)
    }

    @Test
    fun `deleting one grouped component records component tombstone and keeps sibling`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("default", "Default", 0L, 1L, 1L)
        database.phoenixDatabaseQueries.linkProfileToSupabase("owner-1", 1L, "default")
        repository.saveSession(
            createTestSession("component-a").copy(routineSessionId = "portal-parent"),
        )
        repository.saveSession(
            createTestSession("component-b").copy(routineSessionId = "portal-parent"),
        )

        repository.deleteSession("component-a")

        assertNull(repository.getSession("component-a"))
        assertNotNull(repository.getSession("component-b"))
        val deletion = database.phoenixDatabaseQueries
            .selectPendingWorkoutDeletionsForOwner("owner-1")
            .executeAsOne()
        assertEquals("COMPONENT", deletion.scope)
        assertEquals("portal-parent", deletion.portal_session_id)
        assertEquals("component-a", deletion.component_session_id)
    }

    @Test
    fun `deleting final grouped component records workout tombstone`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("default", "Default", 0L, 1L, 1L)
        database.phoenixDatabaseQueries.linkProfileToSupabase("owner-1", 1L, "default")
        repository.saveSession(
            createTestSession("component-only").copy(routineSessionId = "portal-parent"),
        )

        repository.deleteSession("component-only")

        val deletion = database.phoenixDatabaseQueries
            .selectPendingWorkoutDeletionsForOwner("owner-1")
            .executeAsOne()
        assertEquals("WORKOUT", deletion.scope)
        assertEquals("portal-parent", deletion.portal_session_id)
        assertNull(deletion.component_session_id)
    }

    @Test
    fun `internal discard hard deletes without durable tombstone`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("default", "Default", 0L, 1L, 1L)
        database.phoenixDatabaseQueries.linkProfileToSupabase("owner-1", 1L, "default")
        repository.saveSession(createTestSession("assessment-temp"))

        repository.discardSessionInternal("assessment-temp")

        assertNull(repository.getSession("assessment-temp"))
        assertTrue(
            database.phoenixDatabaseQueries
                .selectPendingWorkoutDeletionsForOwner("owner-1")
                .executeAsList()
                .isEmpty(),
        )
    }

    @Test
    fun `workout deletion acknowledgement is exact owner and retains ledger row`() = runTest {
        database.phoenixDatabaseQueries.insertProfile("default", "Default", 0L, 1L, 1L)
        database.phoenixDatabaseQueries.linkProfileToSupabase("owner-1", 1L, "default")
        repository.saveSession(createTestSession("delete-me"))
        repository.deleteSession("delete-me")
        val deletionRepository = SqlDelightWorkoutDeletionRepository(database)
        val mutation = deletionRepository.pendingForOwner("owner-1").single()

        deletionRepository.acknowledge("other-owner", setOf(mutation.mutationId), 10L)
        assertEquals(1, deletionRepository.pendingForOwner("owner-1").size)

        deletionRepository.acknowledge("owner-1", setOf(mutation.mutationId), 20L)
        assertTrue(deletionRepository.pendingForOwner("owner-1").isEmpty())
        val retained = database.phoenixDatabaseQueries
            .selectWorkoutDeletionByMutationId(mutation.mutationId)
            .executeAsOne()
        assertEquals(20L, retained.acknowledged_at)
    }

    @Test
    fun `getAllSessions returns all saved sessions`() = runTest {
        repository.saveSession(createTestSession(id = "session-1", timestamp = 1000))
        repository.saveSession(createTestSession(id = "session-2", timestamp = 2000))
        repository.saveSession(createTestSession(id = "session-3", timestamp = 3000))

        repository.getAllSessions("default").test {
            val sessions = awaitItem()
            assertEquals(3, sessions.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `getRecentSessions respects limit`() = runTest {
        repeat(5) { i ->
            repository.saveSession(
                createTestSession(
                    id = "session-$i",
                    timestamp =
                        i.toLong() * 1000,
                ),
            )
        }

        repository.getRecentSessions("default", 3).test {
            val sessions = awaitItem()
            assertEquals(3, sessions.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `recent completed sessions are profile exercise scoped newest first and limited`() = runTest {
        repository.saveSession(workoutSession("old", "a", "bench", 10L, workingReps = 5))
        repository.saveSession(workoutSession("total-only", "a", "bench", 20L, workingReps = 0, totalReps = 4))
        repository.saveSession(workoutSession("a-tie", "a", "bench", 30L, workingReps = 3))
        repository.saveSession(workoutSession("z-tie", "a", "bench", 30L, workingReps = 3))
        repository.saveSession(workoutSession("wrong-exercise", "a", "squat", 50L, workingReps = 5))
        repository.saveSession(workoutSession("wrong-profile", "b", "bench", 60L, workingReps = 5))
        repository.saveSession(workoutSession("zero", "a", "bench", 70L, workingReps = 0, totalReps = 0))
        repository.saveSession(workoutSession("deleted", "a", "bench", 80L, workingReps = 5))
        database.phoenixDatabaseQueries.softDeleteSession(
            id = "deleted",
            deletedAt = 81L,
            updatedAt = 81L,
        )

        val result = repository.getRecentCompletedSessionsForExercise(
            exerciseId = "bench",
            profileId = "a",
            limit = 3,
        )

        assertEquals(listOf("z-tie", "a-tie", "total-only"), result.map { it.id })
    }

    @Test
    fun `most recent completed exercise uses deterministic live eligible row`() = runTest {
        repository.saveSession(workoutSession("a-tie", "a", "bench", 30L, workingReps = 5))
        repository.saveSession(workoutSession("z-tie", "a", "squat", 30L, workingReps = 0, totalReps = 2))
        repository.saveSession(workoutSession("ghost", "a", "deadlift", 50L, workingReps = 0, totalReps = 0))
        repository.saveSession(workoutSession("blank-exercise", "a", " ", 55L, workingReps = 5))
        repository.saveSession(workoutSession("other-profile", "b", "row", 60L, workingReps = 5))
        repository.saveSession(workoutSession("deleted", "a", "press", 70L, workingReps = 5))
        database.phoenixDatabaseQueries.softDeleteSession(
            id = "deleted",
            deletedAt = 71L,
            updatedAt = 71L,
        )

        assertEquals("squat", repository.getMostRecentCompletedExerciseId("a"))
    }

    @Test
    fun `bounded reads reject blank ownership and limits outside one through five`() = runTest {
        assertFailsWith<IllegalArgumentException> {
            repository.getRecentCompletedSessionsForExercise(" ", "a", 1)
        }
        assertFailsWith<IllegalArgumentException> {
            repository.getRecentCompletedSessionsForExercise("bench", " ", 1)
        }
        listOf(0, -1, MAX_RECENT_EXERCISE_SESSIONS + 1).forEach { invalidLimit ->
            assertFailsWith<IllegalArgumentException> {
                repository.getRecentCompletedSessionsForExercise("bench", "a", invalidLimit)
            }
        }
        assertFailsWith<IllegalArgumentException> {
            repository.getMostRecentCompletedExerciseId(" ")
        }
    }

    @Test
    fun `deleteAllSessions removes all sessions`() = runTest {
        repository.saveSession(createTestSession(id = "session-1"))
        repository.saveSession(createTestSession(id = "session-2"))

        repository.deleteAllSessions("default")

        repository.getAllSessions("default").test {
            val sessions = awaitItem()
            assertTrue(sessions.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    // ========== Session Properties Tests ==========

    @Test
    fun `saveSession persists all fields correctly`() = runTest {
        val session = WorkoutSession(
            id = "full-session",
            timestamp = 1234567890L,
            mode = "Echo",
            reps = 12,
            weightPerCableKg = 35.5f,
            progressionKg = 2.5f,
            duration = 60000L,
            totalReps = 15,
            warmupReps = 3,
            workingReps = 12,
            isJustLift = true,
            stopAtTop = true,
            eccentricLoad = 120,
            echoLevel = 2,
            exerciseId = "bench-press",
            exerciseName = "Bench Press",
            routineSessionId = "routine-123",
            routineName = "Push Day",
            safetyFlags = 1,
            deloadWarningCount = 2,
            romViolationCount = 1,
            spotterActivations = 0,
            // Summary metrics
            peakForceConcentricA = 100f,
            peakForceConcentricB = 95f,
            peakForceEccentricA = 110f,
            peakForceEccentricB = 105f,
            avgForceConcentricA = 80f,
            avgForceConcentricB = 75f,
            avgForceEccentricA = 85f,
            avgForceEccentricB = 80f,
            heaviestLiftKg = 40f,
            totalVolumeKg = 1200f,
            estimatedCalories = 25f,
            warmupAvgWeightKg = 20f,
            workingAvgWeightKg = 35f,
            burnoutAvgWeightKg = 30f,
            peakWeightKg = 40f,
            rpe = 8,
        )

        repository.saveSession(session)

        val retrieved = repository.getSession("full-session")!!
        assertEquals(session.id, retrieved.id)
        assertEquals(session.timestamp, retrieved.timestamp)
        assertEquals(session.mode, retrieved.mode)
        assertEquals(session.reps, retrieved.reps)
        assertEquals(session.weightPerCableKg, retrieved.weightPerCableKg)
        assertEquals(session.progressionKg, retrieved.progressionKg)
        assertEquals(session.duration, retrieved.duration)
        assertEquals(session.totalReps, retrieved.totalReps)
        assertEquals(session.warmupReps, retrieved.warmupReps)
        assertEquals(session.workingReps, retrieved.workingReps)
        assertEquals(session.isJustLift, retrieved.isJustLift)
        assertEquals(session.stopAtTop, retrieved.stopAtTop)
        assertEquals(session.eccentricLoad, retrieved.eccentricLoad)
        assertEquals(session.echoLevel, retrieved.echoLevel)
        assertEquals(session.exerciseId, retrieved.exerciseId)
        assertEquals(session.exerciseName, retrieved.exerciseName)
        assertEquals(session.routineSessionId, retrieved.routineSessionId)
        assertEquals(session.routineName, retrieved.routineName)
        // Safety fields
        assertEquals(session.safetyFlags, retrieved.safetyFlags)
        assertEquals(session.deloadWarningCount, retrieved.deloadWarningCount)
        assertEquals(session.romViolationCount, retrieved.romViolationCount)
        assertEquals(session.spotterActivations, retrieved.spotterActivations)
        // Summary metrics
        assertEquals(session.peakForceConcentricA, retrieved.peakForceConcentricA)
        assertEquals(session.peakForceConcentricB, retrieved.peakForceConcentricB)
        assertEquals(session.rpe, retrieved.rpe)
    }

    @Test
    fun `getRoutineById heals missing exerciseId by resolving exercise name`() = runTest {
        database.seedExercise(id = "custom_bayesian_curl", name = "Bayesian Cable Curl", muscleGroup = "Biceps", equipment = "Cable", isCustom = true)

        val legacyRoutine = Routine(
            id = "routine-legacy",
            name = "Legacy Routine",
            exercises = listOf(
                RoutineExercise(
                    id = "re-1",
                    exercise = Exercise(
                        id = null,
                        name = "Bayesian Cable Curl",
                        muscleGroup = "Biceps",
                        equipment = "Cable",
                    ),
                    orderIndex = 0,
                    setReps = listOf(10),
                    weightPerCableKg = 12.5f,
                ),
            ),
        )
        repository.saveRoutine(legacyRoutine)

        val loaded = repository.getRoutineById("routine-legacy")
        assertNotNull(loaded)
        assertEquals("custom_bayesian_curl", loaded.exercises.first().exercise.id)

        // Verify DB self-heal so subsequent loads don't regress to null ID.
        val healedRow = database.phoenixDatabaseQueries.selectExercisesByRoutine("routine-legacy").executeAsOne()
        assertEquals("custom_bayesian_curl", healedRow.exerciseId)
    }

    @Test
    fun `getRoutineById keeps the exercise when the exerciseId heal write fails`() = runTest {
        // The catalog resolves the name to an id with no Exercise row, so the heal UPDATE
        // violates the RoutineExercise -> Exercise foreign key (F-083).
        val catalogWithoutRows = FakeExerciseRepository().apply {
            addExercise(Exercise(id = "catalog-only", name = "Bayesian Cable Curl", muscleGroup = "Biceps", equipment = "Cable"))
        }
        val healFailingRepository = SqlDelightWorkoutRepository(database, catalogWithoutRows)
        healFailingRepository.saveRoutine(
            Routine(
                id = "routine-heal-fails",
                name = "Heal Fails",
                exercises = listOf(
                    RoutineExercise(
                        id = "re-heal",
                        exercise = Exercise(id = null, name = "Bayesian Cable Curl", muscleGroup = "Biceps", equipment = "Cable"),
                        orderIndex = 0,
                        setReps = listOf(10),
                        weightPerCableKg = 12.5f,
                    ),
                ),
            ),
        )

        val loaded = healFailingRepository.getRoutineById("routine-heal-fails")

        assertNotNull(loaded)
        assertEquals(listOf("Bayesian Cable Curl"), loaded.exercises.map { it.exercise.name })
        assertNull(database.phoenixDatabaseQueries.selectExercisesByRoutine("routine-heal-fails").executeAsOne().exerciseId)
    }

    @Test
    fun `getRoutineById auto-creates custom exercise when exerciseId is null and findByName fails`() = runTest {
        // No exercise added to exerciseRepository — findByName will return null

        val routineWithNullId = Routine(
            id = "routine-null-ex",
            name = "Null Exercise Routine",
            exercises = listOf(
                RoutineExercise(
                    id = "re-null",
                    exercise = Exercise(
                        id = null,
                        name = "Bayesian Cable Curl",
                        muscleGroup = "Biceps",
                        equipment = "Cable",
                    ),
                    orderIndex = 0,
                    setReps = listOf(10),
                    weightPerCableKg = 12.5f,
                ),
            ),
        )
        repository.saveRoutine(routineWithNullId)

        val loaded = repository.getRoutineById("routine-null-ex")
        assertNotNull(loaded)
        val exercise = loaded.exercises.first().exercise

        // Exercise ID must NOT be null — it should have been auto-created
        assertNotNull(exercise.id, "Exercise ID should not be null after self-healing")
        assertEquals("Bayesian Cable Curl", exercise.name)

        // Verify DB was healed — subsequent loads should also have the ID
        val reloaded = repository.getRoutineById("routine-null-ex")
        assertNotNull(reloaded)
        assertEquals(exercise.id, reloaded!!.exercises.first().exercise.id)
    }

    @Test
    fun `unrelated routine save preserves quarantined portal duration state`() = runTest {
        database.seedExercise(id = "bench", name = "Bench Press", muscleGroup = "Chest")
        val routine = Routine(
            id = "routine-quarantined-duration",
            name = "Quarantined duration",
            exercises = listOf(
                RoutineExercise(
                    id = "re-quarantined-duration",
                    exercise = Exercise(
                        id = "bench",
                        name = "Bench Press",
                        muscleGroup = "Chest",
                    ),
                    orderIndex = 0,
                    setReps = listOf(10),
                    weightPerCableKg = 50f,
                    duration = null,
                ),
            ),
        )
        repository.saveRoutine(routine)
        database.phoenixDatabaseQueries.updateRoutineExerciseDurationSyncKnown(
            durationSyncKnown = 2L,
            id = "re-quarantined-duration",
        )

        repository.saveRoutine(routine.copy(name = "Renamed"))

        val row = database.phoenixDatabaseQueries
            .selectExercisesByRoutine("routine-quarantined-duration")
            .executeAsOne()
        assertNull(row.duration)
        assertEquals(2L, row.durationSyncKnown)
    }

    // ========== Profile ID Preservation Tests ==========

    @Test
    fun `getAllRoutines preserves profileId from database`() = runTest {
        val routine = Routine(
            id = "routine-profile-b",
            name = "Profile B Routine",
            exercises = listOf(
                RoutineExercise(
                    id = "re-1",
                    exercise = Exercise(
                        id = "bench",
                        name = "Bench Press",
                        muscleGroup = "Chest",
                    ),
                    orderIndex = 0,
                    setReps = listOf(10),
                    weightPerCableKg = 50f,
                ),
            ),
            profileId = "profile-b",
        )
        database.seedExercise(id = "bench", name = "Bench Press", muscleGroup = "Chest")
        repository.saveRoutine(routine)

        repository.getAllRoutines("profile-b").test {
            val routines = awaitItem()
            assertEquals(1, routines.size)
            assertEquals("profile-b", routines.first().profileId)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `saveRoutine on a routine used by a training cycle keeps the cycle day link`() = runTest {
        val routine = Routine(id = "routine-in-cycle", name = "Cycle Routine", exercises = emptyList())
        repository.saveRoutine(routine)
        val queries = database.phoenixDatabaseQueries
        queries.insertTrainingCycle("cycle-1", "Cycle", null, 1L, 1L, "default", null, 1L, 1L)
        queries.insertCycleDay("cycle-day-1", "cycle-1", 1L, "Day 1", "routine-in-cycle", 0L, null, null, null, null, null)

        repository.saveRoutine(routine.copy(name = "Cycle Routine Renamed"))

        assertEquals("routine-in-cycle", queries.selectCycleDaysByCycle("cycle-1").executeAsOne().routine_id)
        assertEquals("Cycle Routine Renamed", queries.selectRoutineById("routine-in-cycle").executeAsOne().name)
    }

    @Test
    fun `saveRoutine on a soft-deleted routine id keeps it deleted`() = runTest {
        val routine = Routine(id = "routine-tombstoned", name = "Tombstoned", exercises = emptyList())
        repository.saveRoutine(routine)
        database.phoenixDatabaseQueries.softDeleteRoutine(deletedAt = 5L, updatedAt = 5L, id = "routine-tombstoned")

        repository.saveRoutine(routine.copy(name = "Saved Again"))

        assertEquals(5L, database.phoenixDatabaseQueries.selectRoutineById("routine-tombstoned").executeAsOne().deletedAt)
    }

    @Test
    fun `getRoutineById preserves profileId from database`() = runTest {
        val routine = Routine(
            id = "routine-profile-c",
            name = "Profile C Routine",
            exercises = listOf(
                RoutineExercise(
                    id = "re-1",
                    exercise = Exercise(
                        id = "bench",
                        name = "Bench Press",
                        muscleGroup = "Chest",
                    ),
                    orderIndex = 0,
                    setReps = listOf(10),
                    weightPerCableKg = 50f,
                ),
            ),
            profileId = "profile-c",
        )
        database.seedExercise(id = "bench", name = "Bench Press", muscleGroup = "Chest")
        repository.saveRoutine(routine)

        val loaded = repository.getRoutineById("routine-profile-c")
        assertNotNull(loaded)
        assertEquals("profile-c", loaded.profileId)
    }

    // ========== Profile Cascade Reassignment Tests ==========

    @Test
    fun `routines survive profile deletion via reassignment`() = runTest {
        val routine = Routine(
            id = "routine-orphan",
            name = "Orphan Routine",
            exercises = emptyList(),
            profileId = "profile-to-delete",
        )
        repository.saveRoutine(routine)

        // Verify it's saved under profile-to-delete
        val rawBefore = database.phoenixDatabaseQueries
            .selectRoutineById("routine-orphan")
            .executeAsOneOrNull()
        assertEquals("profile-to-delete", rawBefore?.profile_id)

        // Simulate cascade reassignment (what deleteProfile does)
        database.phoenixDatabaseQueries.reassignRoutineProfile("default", "profile-to-delete")

        // Verify routine now belongs to default profile
        val rawAfter = database.phoenixDatabaseQueries
            .selectRoutineById("routine-orphan")
            .executeAsOneOrNull()
        assertEquals("default", rawAfter?.profile_id)

        // Verify it shows up in getAllRoutines for default profile
        repository.getAllRoutines("default").test {
            val routines = awaitItem()
            assertTrue(routines.any { it.id == "routine-orphan" })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `full profile history observes inserts and soft deletion beyond recent limit`() = runTest {
        repeat(21) { i ->
            repository.saveSession(workoutSession("volume-$i", "a", "bench", 1_000L + i, workingReps = 5)
                .copy(totalVolumeKg = 1f, routineSessionId = if (i == 0) "oldest" else null))
        }
        repository.saveSession(workoutSession("other-volume", "b", "bench", 2_000L, workingReps = 5).copy(totalVolumeKg = 100f))
        repository.getAllSessions("a").test {
            assertEquals(21.0, awaitItem().sumOf { it.totalVolumeKg!!.toDouble() })
            repository.saveSession(workoutSession("volume-new", "a", "bench", 3_000L, workingReps = 5)
                .copy(totalVolumeKg = 2f))
            assertEquals(23.0, awaitItem().sumOf { it.totalVolumeKg!!.toDouble() })
            database.phoenixDatabaseQueries.softDeleteSessionsByRoutineSessionId(1L, 1L, "oldest")
            var afterDelete = awaitItem()
            while (afterDelete.any { it.id == "volume-0" }) afterDelete = awaitItem()
            assertEquals(22.0, afterDelete.sumOf { it.totalVolumeKg!!.toDouble() })
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(100.0, repository.getAllSessions("b").first().sumOf { it.totalVolumeKg!!.toDouble() })
    }

    // ========== F-034: targeted history queries ==========

    @Test
    fun `last weight for an exercise is the newest visible session of that exercise and profile`() = runTest {
        repository.saveSession(workoutSession("a-old", "a", "bench", 10L, workingReps = 5).copy(weightPerCableKg = 30f))
        repository.saveSession(workoutSession("a-new", "a", "bench", 30L, workingReps = 5).copy(weightPerCableKg = 42.5f))
        // A sync tombstone: the row stays, soft-deleted (repository deletes are hard deletes).
        repository.saveSession(
            workoutSession("a-deleted", "a", "bench", 50L, workingReps = 5)
                .copy(weightPerCableKg = 99f, routineSessionId = "deleted-run"),
        )
        database.phoenixDatabaseQueries.softDeleteSessionsByRoutineSessionId(1L, 1L, "deleted-run")
        assertNotNull(database.phoenixDatabaseQueries.selectSessionById("a-deleted").executeAsOneOrNull()?.deletedAt)
        repository.saveSession(workoutSession("a-squat", "a", "squat", 60L, workingReps = 5).copy(weightPerCableKg = 77f))
        repository.saveSession(workoutSession("b-bench", "b", "bench", 70L, workingReps = 5).copy(weightPerCableKg = 88f))

        assertEquals(42.5f, repository.getLastWeightForExercise(profileId = "a", exerciseId = "bench"))
        assertEquals(77f, repository.getLastWeightForExercise(profileId = "a", exerciseId = "squat"))
        assertEquals(88f, repository.getLastWeightForExercise(profileId = "b", exerciseId = "bench"))
        assertNull(repository.getLastWeightForExercise(profileId = "a", exerciseId = "deadlift"))
        assertNull(repository.getLastWeightForExercise(profileId = "c", exerciseId = "bench"))
    }

    @Test
    fun `recent sessions are the head of the visible history and update on insert`() = runTest {
        repeat(25) { i -> repository.saveSession(workoutSession("s$i", "a", "bench", 1_000L + i, workingReps = 5)) }
        repository.saveSession(workoutSession("deleted-newest", "a", "bench", 9_000L, workingReps = 5).copy(routineSessionId = "deleted-run"))
        database.phoenixDatabaseQueries.softDeleteSessionsByRoutineSessionId(1L, 1L, "deleted-run")
        repository.saveSession(workoutSession("other-profile", "b", "bench", 9_500L, workingReps = 5))

        repository.getRecentSessions("a", 20).test {
            val first = awaitItem()
            val fullHistory = repository.getAllSessions("a").first()
            assertEquals(fullHistory.take(20).map { it.id }, first.map { it.id })
            assertEquals("s24", first.first().id)

            repository.saveSession(workoutSession("s-newest", "a", "bench", 10_000L, workingReps = 5))
            val updated = awaitItem()
            assertEquals(20, updated.size)
            assertEquals("s-newest", updated.first().id)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // ========== ISSUE #972: CLEARING A JUST LIFT EXERCISE LABEL ==========

    @Test
    fun `clearSessionExerciseTag writes SQL NULL and bumps the sync generation once`() = runTest {
        repository.saveSession(
            createTestSession(id = "clear-label-1").copy(
                exerciseId = "bench",
                exerciseName = "Bench Press",
                isJustLift = true,
                totalReps = 24,
                workingReps = 24,
            ),
        )
        val before = database.phoenixDatabaseQueries.selectSessionById("clear-label-1").executeAsOne()
        assertEquals("bench", before.exerciseId)

        repository.clearSessionExerciseTag("clear-label-1")

        val after = database.phoenixDatabaseQueries.selectSessionById("clear-label-1").executeAsOne()
        assertNull(after.exerciseId, "the label is SQL NULL, never a blank string")
        assertNull(after.exerciseName, "the label is SQL NULL, never a blank string")
        assertEquals(
            before.local_sync_generation + 1,
            after.local_sync_generation,
            "a clear bumps the generation exactly once (no markWorkoutComponentDirty on this path)",
        )
        assertNotNull(after.updatedAt, "the correction stamps updatedAt")
        assertEquals(before.totalReps, after.totalReps, "the lift is kept")
        assertEquals(before.workingReps, after.workingReps, "the lift is kept")
        assertEquals(before.mode, after.mode)
        assertNull(after.deletedAt, "a clear is not a deletion")
    }

    @Test
    fun `clearSessionExerciseTag bumps the generation for a portalOrigin row`() = runTest {
        repository.saveSession(
            createTestSession(id = "clear-label-portal").copy(
                exerciseId = "bench",
                exerciseName = "Bench Press",
                isJustLift = true,
            ),
        )
        // A row first materialized from a portal pull is server-owned
        // (portalOrigin = 1) and already synced clean.
        database.phoenixDatabaseQueries.restoreSessionSyncMarkers(
            portalOrigin = 1L,
            updatedAt = 1_000L,
            acknowledged = 1L,
            id = "clear-label-portal",
        )
        val before = database.phoenixDatabaseQueries.selectSessionById("clear-label-portal").executeAsOne()
        assertEquals(1L, before.portalOrigin)

        repository.clearSessionExerciseTag("clear-label-portal")

        val after = database.phoenixDatabaseQueries.selectSessionById("clear-label-portal").executeAsOne()
        assertNull(after.exerciseId)
        assertEquals(
            before.local_sync_generation + 1,
            after.local_sync_generation,
            "the clear bumps unconditionally, matching updateSessionExerciseTag (no portalOrigin CASE)",
        )
    }

    // ========== Helper Methods ==========

    private fun createTestSession(id: String = "test-session", timestamp: Long = System.currentTimeMillis()) = WorkoutSession(
        id = id,
        timestamp = timestamp,
        mode = "OldSchool",
        reps = 10,
        weightPerCableKg = 25f,
        totalReps = 10,
        workingReps = 10,
        exerciseId = "test-exercise",
        exerciseName = "Test Exercise",
    )

    private fun workoutSession(
        id: String,
        profileId: String,
        exerciseId: String,
        timestamp: Long,
        workingReps: Int,
        totalReps: Int = workingReps,
    ): WorkoutSession = WorkoutSession(
        id = id,
        timestamp = timestamp,
        mode = "OldSchool",
        reps = totalReps,
        weightPerCableKg = 40f,
        duration = 1_000L,
        totalReps = totalReps,
        workingReps = workingReps,
        exerciseId = exerciseId,
        exerciseName = exerciseId,
        profileId = profileId,
    )

    // ========== ISSUE #586: ROUTINE-TIME-ESTIMATION SQL ELIGIBILITY ==========

    /**
     * Issue #586 regression: `getAverageSetDurationMs` and `getSessionCountForExercise`
     * must use the same eligibility filter so the SQL count threshold and the SQL
     * average are derived from the same rows. Otherwise stale, sync-deleted,
     * zero-rep, or implausibly-long rows (wall-clock elapsed time written by
     * ActiveSessionEngine) can become the average and break routine time estimation.
     */
    @Test
    fun `getAverageSetDurationMs and getSessionCountForExercise ignore deleted zero-rep and implausibly-long rows`() = runTest {
        val exerciseId = "586-bench"
        val profileId = "default"

        // Plausible completed row (45s avg): eligible.
        repository.saveSession(
            createTestSession(id = "586-good-1", timestamp = 1000L)
                .copy(
                    exerciseId = exerciseId,
                    duration = 45_000L,
                    workingReps = 10,
                    profileId = profileId,
                ),
        )
        repository.saveSession(
            createTestSession(id = "586-good-2", timestamp = 2000L)
                .copy(
                    exerciseId = exerciseId,
                    duration = 60_000L,
                    workingReps = 12,
                    profileId = profileId,
                ),
        )
        repository.saveSession(
            createTestSession(id = "586-good-3", timestamp = 3000L)
                .copy(
                    exerciseId = exerciseId,
                    duration = 30_000L,
                    workingReps = 8,
                    profileId = profileId,
                ),
        )

        // Implausibly-long row (2 hours): wall-clock elapsed time, not a set.
        // Must be excluded by the SQL duration cap. To prove the *duration* is what
        // disqualifies this row, force totalReps/workingReps both to 0 so the new
        // (workingReps > 0 OR totalReps > 0) eligibility condition is also false.
        repository.saveSession(
            createTestSession(id = "586-corrupt-long", timestamp = 4000L)
                .copy(
                    exerciseId = exerciseId,
                    duration = 2L * 60L * 60L * 1000L, // 2 hours
                    totalReps = 0,
                    workingReps = 0,
                    profileId = profileId,
                ),
        )

        // Zero-working-rep row (canceled/warmup-only): must be excluded.
        // Also force totalReps = 0 so it is unambiguously a zero-rep row.
        repository.saveSession(
            createTestSession(id = "586-zero-rep", timestamp = 5000L)
                .copy(
                    exerciseId = exerciseId,
                    duration = 60_000L,
                    totalReps = 0,
                    workingReps = 0,
                    profileId = profileId,
                ),
        )

        // Sync-deleted row: must be excluded. Keep workingReps/totalReps at default
        // so deletion is the only thing disqualifying it.
        repository.saveSession(
            createTestSession(id = "586-deleted", timestamp = 6000L)
                .copy(
                    exerciseId = exerciseId,
                    duration = 60_000L,
                    profileId = profileId,
                ),
        )
        database.phoenixDatabaseQueries.softDeleteSession(
            id = "586-deleted",
            deletedAt = 6500L,
            updatedAt = 6500L,
        )

        // Different exercise — must not affect the average or count for `exerciseId`.
        repository.saveSession(
            createTestSession(id = "586-other-ex", timestamp = 7000L)
                .copy(
                    exerciseId = "other-exercise",
                    duration = 600_000L, // 10 minutes
                    workingReps = 10,
                    profileId = profileId,
                ),
        )

        // Different profile — must not affect this profile's average or count.
        repository.saveSession(
            createTestSession(id = "586-other-profile", timestamp = 8000L)
                .copy(
                    exerciseId = exerciseId,
                    duration = 600_000L, // 10 minutes
                    workingReps = 10,
                    profileId = "other-profile",
                ),
        )

        // Expected average over the 3 plausible rows: (45 + 60 + 30) / 3 = 45_000ms
        val expectedAvg = (45_000L + 60_000L + 30_000L) / 3L

        val avg = repository.getAverageSetDurationMs(exerciseId, profileId)
        val count = repository.getSessionCountForExercise(exerciseId, profileId)

        assertEquals(
            expectedAvg,
            avg,
            "Average must exclude implausibly-long, zero-rep, and sync-deleted rows",
        )
        assertEquals(
            3L,
            count,
            "Count must use the same eligibility filter as the average query",
        )
    }

    /**
     * Issue #586 boundary check: rows at exactly the 20-minute eligibility cap
     * (matching MAX_PLAUSIBLE_SET_DURATION_MS in the estimator) are still counted
     * and included in the average so the SQL filter and the estimator guard agree.
     */
    @Test
    fun `rows at exactly 20 minute duration are eligible for average and count`() = runTest {
        val exerciseId = "586-boundary"
        val profileId = "default"
        val boundaryMs = 20L * 60L * 1000L

        repository.saveSession(
            createTestSession(id = "586-b-1", timestamp = 1000L)
                .copy(exerciseId = exerciseId, duration = boundaryMs, workingReps = 10, profileId = profileId),
        )
        repository.saveSession(
            createTestSession(id = "586-b-2", timestamp = 2000L)
                .copy(exerciseId = exerciseId, duration = boundaryMs, workingReps = 10, profileId = profileId),
        )
        repository.saveSession(
            createTestSession(id = "586-b-3", timestamp = 3000L)
                .copy(exerciseId = exerciseId, duration = boundaryMs, workingReps = 10, profileId = profileId),
        )

        assertEquals(boundaryMs, repository.getAverageSetDurationMs(exerciseId, profileId))
        assertEquals(3L, repository.getSessionCountForExercise(exerciseId, profileId))
    }

    /**
     * Issue #586 boundary check: a row one millisecond above the 20-minute cap
     * must be excluded by the SQL filter even when its other fields look fine.
     */
    @Test
    fun `row one ms over 20 minute duration is excluded by SQL filter`() = runTest {
        val exerciseId = "586-over-boundary"
        val profileId = "default"

        repository.saveSession(
            createTestSession(id = "586-ob-1", timestamp = 1000L)
                .copy(
                    exerciseId = exerciseId,
                    duration = 20L * 60L * 1000L + 1L,
                    workingReps = 10,
                    profileId = profileId,
                ),
        )

        assertNull(
            repository.getAverageSetDurationMs(exerciseId, profileId),
            "A row one ms over the 20-minute cap must not contribute to the average",
        )
        assertEquals(
            0L,
            repository.getSessionCountForExercise(exerciseId, profileId),
            "An over-cap row must not be counted as a session",
        )
    }

    /**
     * Issue #586 follow-up: rows that only populate `totalReps` (with
     * `workingReps == 0`) are still treated as completed sets by the rest of the
     * schema (selectCompletedHealthExportCandidates, selectSessionsByRoutineSessionId,
     * selectSessionsForPhasePRBackfill). They must contribute to the historical
     * average and count for routine time estimation so imported, legacy, or tagged
     * JustLift sessions don't silently disappear from history.
     */
    @Test
    fun `totalReps-only rows are eligible for average and count`() = runTest {
        val exerciseId = "586-totalreps-only"
        val profileId = "default"

        // totalReps-only rows: workingReps == 0, but the row is completed.
        repository.saveSession(
            createTestSession(id = "586-tr-1", timestamp = 1000L)
                .copy(
                    exerciseId = exerciseId,
                    duration = 40_000L,
                    totalReps = 10,
                    workingReps = 0,
                    profileId = profileId,
                ),
        )
        repository.saveSession(
            createTestSession(id = "586-tr-2", timestamp = 2000L)
                .copy(
                    exerciseId = exerciseId,
                    duration = 50_000L,
                    totalReps = 12,
                    workingReps = 0,
                    profileId = profileId,
                ),
        )

        assertEquals(
            45_000L,
            repository.getAverageSetDurationMs(exerciseId, profileId),
            "totalReps-only rows must be included in the historical average",
        )
        assertEquals(
            2L,
            repository.getSessionCountForExercise(exerciseId, profileId),
            "totalReps-only rows must be counted as completed sessions",
        )

        // A row with both totalReps == 0 AND workingReps == 0 is a true zero-rep
        // row and must still be excluded.
        repository.saveSession(
            createTestSession(id = "586-zero-both", timestamp = 3000L)
                .copy(
                    exerciseId = exerciseId,
                    duration = 60_000L,
                    totalReps = 0,
                    workingReps = 0,
                    profileId = profileId,
                ),
        )

        assertEquals(
            45_000L,
            repository.getAverageSetDurationMs(exerciseId, profileId),
            "Rows with both totalReps == 0 and workingReps == 0 must not change the average",
        )
        assertEquals(
            2L,
            repository.getSessionCountForExercise(exerciseId, profileId),
            "Rows with both totalReps == 0 and workingReps == 0 must not be counted",
        )
    }

    @Test
    fun `getAllRoutines_rethrowsCancellationWhenExerciseLookupCancels`() = runTest {
        database.seedExercise("bench", name = "Bench Press")
        val routine = Routine(
            id = "routine-cancel-test",
            name = "Push",
            exercises = listOf(
                RoutineExercise(
                    id = "rex-cancel-1",
                    exercise = Exercise(id = "bench", name = "Bench Press", muscleGroup = "Chest"),
                    orderIndex = 0,
                    setReps = listOf(10),
                    weightPerCableKg = 40f,
                ),
            ),
            profileId = "default",
        )
        repository.saveRoutine(routine)

        val cancellingExerciseRepo = object : ExerciseRepository by FakeExerciseRepository() {
            override suspend fun getExerciseById(id: String): Exercise? =
                throw CancellationException("cancelled lookup")
        }
        val cancellingRepo = SqlDelightWorkoutRepository(database, cancellingExerciseRepo)

        assertFailsWith<CancellationException> {
            cancellingRepo.getAllRoutines("default").first()
        }
    }

    @Test
    fun `moveRoutineToProfile_clearsCrossProfileGroupAndCycleDay`() = runTest {
        val queries = database.phoenixDatabaseQueries
        queries.insertUserProfileIgnore("default", "Default", 0L, 1L, 1L)
        queries.insertUserProfileIgnore("profile-b", "Profile B", 1L, 2L, 0L)
        queries.insertRoutineGroup("group-a", "Group A", 0L, 1L, "default")
        queries.insertRoutineGroup("group-b", "Group B", 0L, 1L, "profile-b")

        val routine = Routine(
            id = "routine-move-1",
            name = "Move Me",
            exercises = emptyList(),
            profileId = "default",
            groupId = "group-a",
        )
        repository.saveRoutine(routine)
        queries.insertTrainingCycle("cycle-a", "Cycle A", null, 1L, 1L, "default", null, 1L, 1L)
        queries.insertTrainingCycle("cycle-b", "Cycle B", null, 1L, 1L, "profile-b", null, 1L, 1L)
        queries.insertCycleDay("day-a", "cycle-a", 1L, "Day A", "routine-move-1", 0L, null, null, null, null, null)
        queries.insertCycleDay("day-a2", "cycle-a", 2L, "Day A2", routine.id, 0L, null, null, null, null, null)
        queries.insertCycleSyncState("cycle-a", "default", "account-a", 4L, 4L, null, null)
        queries.insertCycleDay("day-b", "cycle-b", 1L, "Day B", "routine-move-1", 0L, null, null, null, null, null)

        repository.moveRoutineToProfile("routine-move-1", "profile-b")

        val moved = queries.selectRoutineById("routine-move-1").executeAsOne()
        assertEquals("profile-b", moved.profile_id)
        assertNull(moved.groupId, "Cross-profile groupId must be cleared on move")
        assertNull(queries.selectCycleDayById("day-a").executeAsOne().routine_id, "Source-profile CycleDay link must be cleared")
        assertEquals("routine-move-1", queries.selectCycleDayById("day-b").executeAsOne().routine_id, "Target-profile CycleDay link must be preserved")

        val sourceSync = queries.selectCycleSyncState("cycle-a").executeAsOne()
        assertEquals(5L, sourceSync.dirty_generation)
        assertEquals(4L, sourceSync.acknowledged_generation)
        assertEquals("account-a", sourceSync.account_id)
        assertTrue(queries.selectTrainingCycleById("cycle-a").executeAsOne().updatedAt!! > 1L)
        assertNull(queries.selectCycleSyncState("cycle-b").executeAsOneOrNull())

        // Moving again when the group belongs to the target profile preserves matching groupId.
        repository.moveRoutineToGroup("routine-move-1", "group-b")
        repository.moveRoutineToProfile("routine-move-1", "profile-b")
        assertEquals("group-b", queries.selectRoutineById("routine-move-1").executeAsOne().groupId)
        assertEquals(sourceSync, queries.selectCycleSyncState("cycle-a").executeAsOne())
    }
}
