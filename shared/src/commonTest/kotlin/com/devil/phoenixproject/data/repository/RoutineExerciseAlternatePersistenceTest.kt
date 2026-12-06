package com.devil.phoenixproject.data.repository

import com.devil.phoenixproject.domain.model.AlternateDirection
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ExerciseAlternate
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.swappedTo
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.createTestDatabase
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Migration 64: alternates persist with their routine exercise; a workout swap never does. */
class RoutineExerciseAlternatePersistenceTest {
    private val rdl = Exercise(id = "rdl", name = "Romanian Deadlift", muscleGroup = "Hamstrings", equipment = "BAR")
    private val conventional = Exercise(id = "dl", name = "Barbell Deadlift", muscleGroup = "Lower Back", equipment = "BAR")
    private val goodMorning = Exercise(id = "gm", name = "Good Morning", muscleGroup = "Hamstrings", equipment = "BAR")

    private fun setup(): Pair<SqlDelightWorkoutRepository, com.devil.phoenixproject.database.PhoenixDatabase> {
        val db = createTestDatabase()
        // RoutineExercise.exerciseId references the Exercise table, so the library rows exist there too.
        listOf(rdl, conventional, goodMorning).forEach { exercise ->
            if (db.phoenixDatabaseQueries.selectExerciseById(exercise.id!!).executeAsOneOrNull() != null) return@forEach
            db.phoenixDatabaseQueries.insertExercise(
                id = exercise.id!!,
                name = exercise.name,
                displayName = null,
                description = null,
                created = 0L,
                muscleGroup = exercise.muscleGroup,
                muscleGroups = exercise.muscleGroup,
                muscles = null,
                equipment = exercise.equipment,
                movement = null,
                sidedness = null,
                grip = null,
                gripWidth = null,
                minRepRange = null,
                popularity = 0.0,
                archived = 0L,
                isFavorite = 0L,
                isCustom = 0L,
                timesPerformed = 0L,
                lastPerformed = null,
                aliases = null,
                defaultCableConfig = "DOUBLE",
                one_rep_max_kg = null,
                mvtOverrideMs = null,
                isBodyweight = 0L,
            )
        }
        val exercises = FakeExerciseRepository().apply {
            addExercise(rdl)
            addExercise(conventional)
            addExercise(goodMorning)
        }
        return SqlDelightWorkoutRepository(db, exercises) to db
    }

    private val suffix = (1000..9999).random().toString()

    private fun routine(alternates: List<ExerciseAlternate>) = Routine(
        id = "11111111-2222-4333-8444-55555555$suffix",
        name = "Legs",
        profileId = "default",
        exercises = listOf(
            RoutineExercise(
                id = "aaaaaaaa-2222-4333-8444-55555555$suffix",
                exercise = rdl,
                orderIndex = 0,
                setReps = listOf(8, 8),
                weightPerCableKg = 40f,
                alternates = alternates,
            ),
        ),
    )

    @Test
    fun existingRoutinesLoadWithNoAlternates() = runTest {
        val (repo, _) = setup()
        repo.saveRoutine(routine(emptyList()))
        val loaded = assertNotNull(repo.getRoutineById(routine(emptyList()).id))
        assertEquals(emptyList(), loaded.exercises.single().alternates)
    }

    @Test
    fun alternatesSaveReloadEditAndRemove() = runTest {
        val (repo, db) = setup()
        val alternates = listOf(
            ExerciseAlternate(goodMorning, AlternateDirection.EASIER),
            ExerciseAlternate(conventional, AlternateDirection.HARDER),
        )
        repo.saveRoutine(routine(alternates))
        val loaded = assertNotNull(repo.getRoutineById(routine(alternates).id))
        assertEquals(alternates, loaded.exercises.single().alternates)

        // Edit: reorder and retag, then remove all.
        val edited = listOf(ExerciseAlternate(conventional, AlternateDirection.EQUIVALENT))
        repo.updateRoutine(loaded.copy(exercises = loaded.exercises.map { it.copy(alternates = edited) }))
        assertEquals(edited, assertNotNull(repo.getRoutineById(loaded.id)).exercises.single().alternates)

        repo.updateRoutine(loaded.copy(exercises = loaded.exercises.map { it.copy(alternates = emptyList()) }))
        assertEquals(emptyList(), assertNotNull(repo.getRoutineById(loaded.id)).exercises.single().alternates)
        assertEquals(0, db.phoenixDatabaseQueries.selectAllRoutineExerciseAlternates().executeAsList().filter { it.routineExerciseId.endsWith(suffix) }.size)
    }

    @Test
    fun deletingTheRoutineExerciseCascadesItsAlternates() = runTest {
        val (repo, db) = setup()
        val base = routine(listOf(ExerciseAlternate(conventional, AlternateDirection.HARDER)))
        repo.saveRoutine(base)
        assertEquals(1, db.phoenixDatabaseQueries.selectAllRoutineExerciseAlternates().executeAsList().filter { it.routineExerciseId.endsWith(suffix) }.size)
        repo.updateRoutine(base.copy(exercises = emptyList()))
        assertEquals(0, db.phoenixDatabaseQueries.selectAllRoutineExerciseAlternates().executeAsList().filter { it.routineExerciseId.endsWith(suffix) }.size)
    }

    @Test
    fun aWorkoutSwapIsNeverWrittenToTheTemplate() = runTest {
        val (repo, _) = setup()
        val base = routine(listOf(ExerciseAlternate(conventional, AlternateDirection.HARDER)))
        repo.saveRoutine(base)
        repo.updateRoutine(base.copy(exercises = base.exercises.map { it.swappedTo(conventional) }))
        val stored = assertNotNull(repo.getRoutineById(base.id)).exercises.single()
        assertEquals(rdl.id, stored.exercise.id)
        assertNull(stored.swappedFrom)
        assertEquals(listOf(ExerciseAlternate(conventional, AlternateDirection.HARDER)), stored.alternates)
    }

    @Test
    fun anAlternateMissingFromTheLibraryIsHiddenAndDuplicatesCollapse() = runTest {
        val (repo, db) = setup()
        val base = routine(
            listOf(
                ExerciseAlternate(Exercise(id = "gone", name = "Old Custom Lift", muscleGroup = ""), AlternateDirection.EASIER),
                ExerciseAlternate(conventional, AlternateDirection.HARDER),
                // Saved under a stale id: resolves by name to the same library exercise.
                ExerciseAlternate(conventional.copy(id = "stale"), AlternateDirection.EASIER),
            ),
        )
        repo.saveRoutine(base)
        assertEquals(3, db.phoenixDatabaseQueries.selectAllRoutineExerciseAlternates().executeAsList().count { it.routineExerciseId.endsWith(suffix) })
        val loaded = assertNotNull(repo.getRoutineById(base.id)).exercises.single().alternates
        assertEquals(listOf(ExerciseAlternate(conventional, AlternateDirection.HARDER)), loaded)
    }
}
