package com.devil.phoenixproject.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ExerciseAlternatesTest {
    private val rdl = Exercise(id = "Romanian_Deadlift", name = "Romanian Deadlift", muscleGroup = "Hamstrings", muscleGroups = "Hamstrings,Glutes,Lower Back")
    private val conventional = Exercise(id = "Barbell_Deadlift", name = "Barbell Deadlift", muscleGroup = "Lower Back", muscleGroups = "Lower Back,Glutes,Hamstrings")
    private val goodMorning = Exercise(id = "Good_Morning", name = "Good Morning", muscleGroup = "Hamstrings", muscleGroups = "Hamstrings,Lower Back")
    private val curl = Exercise(id = "Curl", name = "Bicep Curl", muscleGroup = "Biceps", muscleGroups = "Biceps")
    private val stiffLeg = Exercise(id = "Stiff_Leg_Deadlift", name = "Stiff-Legged Deadlift", muscleGroup = "Hamstrings", muscleGroups = "Hamstrings")

    private val routineExercise = RoutineExercise(
        id = "re-1",
        exercise = rdl,
        orderIndex = 0,
        setReps = listOf(8, 8, 8),
        weightPerCableKg = 40f,
        programMode = ProgramMode.Echo,
        echoLevel = EchoLevel.HARDEST,
        alternates = listOf(ExerciseAlternate(conventional, AlternateDirection.HARDER)),
    )

    @Test
    fun swapKeepsEverySetSettingAndRemembersThePrescribedExercise() {
        val swapped = routineExercise.swappedTo(conventional)
        assertEquals(conventional, swapped.exercise)
        assertEquals(rdl, swapped.swappedFrom)
        assertEquals(rdl, swapped.prescribedExercise)
        assertTrue(swapped.isSwapped)
        assertEquals(routineExercise.copy(exercise = conventional, swappedFrom = rdl), swapped)
    }

    @Test
    fun swappingAgainKeepsTheOriginalPrescribedExercise() {
        val twice = routineExercise.swappedTo(conventional).swappedTo(goodMorning)
        assertEquals(goodMorning, twice.exercise)
        assertEquals(rdl, twice.prescribedExercise)
    }

    @Test
    fun swapBackByNullOrByThePrescribedExercise() {
        val swapped = routineExercise.swappedTo(conventional)
        assertEquals(routineExercise, swapped.swappedTo(null))
        assertEquals(routineExercise, swapped.swappedTo(rdl.copy(isFavorite = true)))
        assertEquals(routineExercise, swapped.asPrescribed())
        assertSame(routineExercise, routineExercise.asPrescribed())
        assertFalse(swapped.asPrescribed().isSwapped)
    }

    @Test
    fun normalizeDropsSelfRepeatsAndExtras() {
        val many = (0 until 15).map { ExerciseAlternate(Exercise(id = "x$it", name = "X $it", muscleGroup = "")) }
        val input = listOf(
            ExerciseAlternate(rdl),
            ExerciseAlternate(conventional, AlternateDirection.HARDER),
            ExerciseAlternate(conventional.copy(name = "dup"), AlternateDirection.EASIER),
        ) + many
        val normalized = normalizeAlternates(rdl, input)
        assertEquals(MAX_ALTERNATES_PER_EXERCISE, normalized.size)
        assertEquals(ExerciseAlternate(conventional, AlternateDirection.HARDER), normalized.first())
        assertTrue(normalized.none { it.exercise.id == rdl.id })
    }

    @Test
    fun directionParsesTokensAndSynonyms() {
        assertEquals(AlternateDirection.EASIER, AlternateDirection.parse(" Easier "))
        assertEquals(AlternateDirection.EASIER, AlternateDirection.parse("down"))
        assertEquals(AlternateDirection.HARDER, AlternateDirection.parse("UP"))
        assertEquals(AlternateDirection.EQUIVALENT, AlternateDirection.parse("same"))
        assertEquals(AlternateDirection.EQUIVALENT, AlternateDirection.parse("EQUIVALENT"))
        assertNull(AlternateDirection.parse("sideways-ish"))
        AlternateDirection.entries.forEach { assertEquals(it, AlternateDirection.parse(it.csvToken)) }
    }

    @Test
    fun relatedSuggestsSameMovementAndMuscleFirst() {
        val suggestions = RelatedExercises.suggest(rdl, listOf(curl, goodMorning, conventional, stiffLeg, rdl))
        assertEquals(listOf(stiffLeg, conventional, goodMorning), suggestions, "deadlifts, then hamstring work; never the target or unrelated")
    }

    @Test
    fun relatedExcludesGivenAlternatesAndHonoursLimit() {
        val suggestions = RelatedExercises.suggest(rdl, listOf(goodMorning, conventional, stiffLeg), exclude = listOf(conventional), limit = 1)
        assertEquals(listOf(stiffLeg), suggestions)
    }

    @Test
    fun relatedIsEmptyWithoutMetadata() {
        assertEquals(emptyList(), RelatedExercises.suggest(Exercise(name = "", muscleGroup = ""), listOf(curl)))
    }

    @Test
    fun swapsKeepTheExerciseType() {
        val cable = routineExercise.copy(exercise = rdl.copy(equipment = "BAR"))
        assertTrue(cable.canSwapTo(conventional.copy(equipment = "BAR")))
        assertFalse(cable.canSwapTo(Exercise(id = "plank", name = "Plank", muscleGroup = "Core", isBodyweightOverride = true)))
        assertTrue(cable.swappedTo(conventional.copy(equipment = "BAR")).canSwapTo(rdl), "swapping back is always allowed")
    }
}
