package com.devil.phoenixproject.domain.csv

import com.devil.phoenixproject.domain.model.AlternateDirection
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ExerciseAlternate
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.swappedTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The optional version 2 `alternates` column: parse with and without it, round-trip, resolve. */
class RoutineCsvAlternatesTest {
    private val rdl = Exercise(id = "Romanian_Deadlift", name = "Romanian Deadlift", muscleGroup = "Hamstrings")
    private val conventional = Exercise(id = "Barbell_Deadlift", name = "Barbell Deadlift", muscleGroup = "Lower Back")
    private val trapBar = Exercise(id = "Trap_Bar_Deadlift", name = "Trap Bar Deadlift", muscleGroup = "Quadriceps")
    private val goodMorning = Exercise(id = "Good_Morning", name = "Good Morning", muscleGroup = "Hamstrings")
    private val library = listOf(rdl, conventional, trapBar, goodMorning)

    private var nextId = 0
    private val planner = RoutineCsvImportPlanner(newId = { "id-${nextId++}" }, newSupersetId = { "ss-${nextId++}" })

    private fun routine(alternates: List<ExerciseAlternate>) = Routine(
        id = "legs",
        name = "Legs",
        exercises = listOf(
            RoutineExercise(
                id = "e1",
                exercise = rdl,
                orderIndex = 0,
                setReps = listOf(8, 8, 8),
                weightPerCableKg = 40f,
                setWeightsPerCableKg = listOf(40f, 40f, 40f),
                setRestSeconds = listOf(90, 90, 90),
                programMode = ProgramMode.Echo,
                alternates = alternates,
            ),
        ),
    )

    private fun parsed(text: String): List<RoutineCsvRoutineDraft> {
        val result = RoutineCsvCodec.parse(text)
        return assertIs<RoutineCsvParseResult.Parsed>(result, "issues: ${(result as? RoutineCsvParseResult.Invalid)?.issues}").routines
    }

    /** A hand-written version 2 row; [alternates] null leaves the column out entirely. */
    private fun v2File(alternates: String?): String {
        val header = if (alternates == null) RoutineCsvFormat.COLUMNS_V2 else RoutineCsvFormat.COLUMNS_V2_WITH_ALTERNATES
        val cells = listOf("", "Legs", "", "", "", "", "Romanian Deadlift", "0", "", "", "", "", "8|8|8", "40|40|40", "90", "ECHO", "false", "") +
            RoutineCsvFormat.COLUMNS_V2_ONLY.map { "" } + listOfNotNull(alternates)
        return listOf(RoutineCsvFormat.VERSION_V2_LINE, header.joinToString(","), cells.joinToString(",")).joinToString("\n")
    }

    @Test
    fun v2FileWithoutTheColumnStillParses() {
        val draft = parsed(v2File(alternates = null)).single().exercises.single()
        assertEquals(emptyList(), draft.alternates)
    }

    @Test
    fun v1FilesAreUnaffected() {
        val text = listOf(
            RoutineCsvFormat.VERSION_LINE,
            RoutineCsvFormat.COLUMNS.joinToString(","),
            ",Legs,,,,,Romanian Deadlift,0,,,,,8|8,40|40,90,,false",
        ).joinToString("\n")
        assertEquals(emptyList(), parsed(text).single().exercises.single().alternates)
    }

    @Test
    fun columnParsesDirectionsIdsNamesAndBareEntries() {
        val draft = parsed(v2File("\"easier:Good Morning|harder:Barbell_Deadlift| Trap Bar Deadlift |up:Unknown Lift||\""))
            .single().exercises.single()
        assertEquals(
            listOf(
                RoutineCsvAlternateDraft(AlternateDirection.EASIER, "Good Morning"),
                RoutineCsvAlternateDraft(AlternateDirection.HARDER, "Barbell_Deadlift"),
                RoutineCsvAlternateDraft(AlternateDirection.EQUIVALENT, "Trap Bar Deadlift"),
                RoutineCsvAlternateDraft(AlternateDirection.HARDER, "Unknown Lift"),
            ),
            draft.alternates,
        )
    }

    @Test
    fun anUnknownPrefixIsPartOfTheName() {
        val draft = parsed(v2File("Variation: Paused")).single().exercises.single()
        assertEquals(listOf(RoutineCsvAlternateDraft(AlternateDirection.EQUIVALENT, "Variation: Paused")), draft.alternates)
    }

    @Test
    fun tooManyAlternatesIsAnError() {
        val cell = (1..RoutineCsvFormat.MAX_ALTERNATES + 1).joinToString("|") { "easier:x$it" }
        val result = assertIs<RoutineCsvParseResult.Invalid>(RoutineCsvCodec.parse(v2File(cell)))
        assertTrue(result.issues.single().message.contains("alternates"))
    }

    @Test
    fun aDirectionWithNoExerciseIsAnError() {
        assertIs<RoutineCsvParseResult.Invalid>(RoutineCsvCodec.parse(v2File("easier:")))
    }

    @Test
    fun plannerResolvesAlternatesAndWarnsInsteadOfFailing() {
        val drafts = parsed(v2File("easier:Good Morning|harder:Barbell_Deadlift|up:Unknown Lift|same:Romanian Deadlift"))
        val plan = planner.plan(drafts, RoutineCsvImportMode.CREATE_NEW, "p1", emptyList(), emptyList(), library, nowMs = 1L)
        assertTrue(plan.canCommit, "issues: ${plan.issues}")
        val alternates = plan.writes.single().exercises.single().alternates
        assertEquals(
            listOf(
                ExerciseAlternate(goodMorning, AlternateDirection.EASIER),
                ExerciseAlternate(conventional, AlternateDirection.HARDER),
            ),
            alternates,
            "unknown skipped; the row's own exercise dropped",
        )
        assertEquals(1, plan.warnings.size)
        assertTrue(plan.warnings.single().message.contains("Unknown Lift"))
    }

    @Test
    fun exportWritesTheColumnOnlyWhenARoutineHasAlternates() {
        val without = assertIs<RoutineCsvExportResult.Exported>(RoutineCsvCodec.encode(routine(emptyList()), null, null))
        assertEquals(RoutineCsvFormat.COLUMNS_V2.joinToString(","), without.content.lines()[1].trim())
        assertFalse(without.content.contains(RoutineCsvFormat.COLUMN_ALTERNATES))

        val with = assertIs<RoutineCsvExportResult.Exported>(
            RoutineCsvCodec.encode(
                routine(listOf(ExerciseAlternate(goodMorning, AlternateDirection.EASIER), ExerciseAlternate(conventional, AlternateDirection.HARDER))),
                null,
                null,
            ),
        )
        assertEquals(RoutineCsvFormat.COLUMNS_V2_WITH_ALTERNATES.joinToString(","), with.content.lines()[1].trim())
        assertTrue(with.content.lines()[2].trim().endsWith("easier:Good_Morning|harder:Barbell_Deadlift"), with.content)
    }

    @Test
    fun alternatesRoundTripThroughExportAndImport() {
        val alternates = listOf(
            ExerciseAlternate(goodMorning, AlternateDirection.EASIER),
            ExerciseAlternate(conventional, AlternateDirection.HARDER),
            ExerciseAlternate(trapBar, AlternateDirection.EQUIVALENT),
        )
        val exported = assertIs<RoutineCsvExportResult.Exported>(RoutineCsvCodec.encode(routine(alternates), null, null))
        val plan = planner.plan(parsed(exported.content), RoutineCsvImportMode.CREATE_NEW, "p1", emptyList(), emptyList(), library, nowMs = 1L)
        assertTrue(plan.canCommit, "issues: ${plan.issues}")
        assertEquals(alternates, plan.writes.single().exercises.single().alternates)
        assertEquals(emptyList(), plan.warnings)
    }

    @Test
    fun aCustomAlternateTravelsByName() {
        val custom = Exercise(id = "custom_123", name = "My Cable Pull", muscleGroup = "Back", isCustom = true)
        val exported = assertIs<RoutineCsvExportResult.Exported>(
            RoutineCsvCodec.encode(routine(listOf(ExerciseAlternate(custom, AlternateDirection.EASIER))), null, null),
        )
        assertTrue(exported.content.lines()[2].trim().endsWith("easier:=My Cable Pull"), exported.content)
        val local = custom.copy(id = "custom_999")
        val plan = planner.plan(parsed(exported.content), RoutineCsvImportMode.CREATE_NEW, "p1", emptyList(), emptyList(), library + local, nowMs = 1L)
        assertEquals(listOf(ExerciseAlternate(local, AlternateDirection.EASIER)), plan.writes.single().exercises.single().alternates)
    }

    @Test
    fun aPipeInsideANameSurvivesTheRoundTrip() {
        val custom = Exercise(id = "custom_7", name = "Face Pull | Rope \\ v2", muscleGroup = "Back", isCustom = true)
        val exported = assertIs<RoutineCsvExportResult.Exported>(
            RoutineCsvCodec.encode(routine(listOf(ExerciseAlternate(custom, AlternateDirection.HARDER), ExerciseAlternate(goodMorning, AlternateDirection.EASIER))), null, null),
        )
        val draft = parsed(exported.content).single().exercises.single()
        assertEquals(
            listOf(
                RoutineCsvAlternateDraft(AlternateDirection.HARDER, "=Face Pull | Rope \\ v2"),
                RoutineCsvAlternateDraft(AlternateDirection.EASIER, "Good_Morning"),
            ),
            draft.alternates,
        )
    }

    @Test
    fun aCustomAlternateNamedLikeACatalogExerciseResolvesToTheCustomOne() {
        val custom = Exercise(id = "custom_42", name = "Good Morning", muscleGroup = "Hamstrings", isCustom = true)
        val exported = assertIs<RoutineCsvExportResult.Exported>(
            RoutineCsvCodec.encode(routine(listOf(ExerciseAlternate(custom, AlternateDirection.EASIER))), null, null),
        )
        val plan = planner.plan(parsed(exported.content), RoutineCsvImportMode.CREATE_NEW, "p1", emptyList(), emptyList(), library + custom, nowMs = 1L)
        assertEquals(listOf(ExerciseAlternate(custom, AlternateDirection.EASIER)), plan.writes.single().exercises.single().alternates)
        assertTrue(plan.warnings.single().message.contains("custom exercise"), "the choice is not silent")
    }

    @Test
    fun anAlternateOfTheOtherExerciseTypeIsSkippedWithAWarning() {
        // The fixtures here have no equipment (bodyweight); a barbell lift is a cable exercise.
        val cableLift = Exercise(id = "Cable_Lift", name = "Cable Lift", muscleGroup = "Back", equipment = "BAR")
        val drafts = parsed(v2File("harder:Cable_Lift|easier:Good Morning"))
        val plan = planner.plan(drafts, RoutineCsvImportMode.CREATE_NEW, "p1", emptyList(), emptyList(), library + cableLift, nowMs = 1L)
        assertTrue(plan.canCommit, "issues: ${plan.issues}")
        assertEquals(listOf(ExerciseAlternate(goodMorning, AlternateDirection.EASIER)), plan.writes.single().exercises.single().alternates)
        assertTrue(plan.warnings.single().message.contains("same type"))
    }

    @Test
    fun aCustomAlternateNamedLikeACatalogIdStaysTheCustomOne() {
        // A custom exercise whose name equals a catalog id ("Good_Morning").
        val custom = Exercise(id = "custom_9", name = "Good_Morning", muscleGroup = "Hamstrings", isCustom = true)
        val exported = assertIs<RoutineCsvExportResult.Exported>(
            RoutineCsvCodec.encode(routine(listOf(ExerciseAlternate(custom, AlternateDirection.EASIER))), null, null),
        )
        assertTrue(exported.content.lines()[2].trim().endsWith("easier:=Good_Morning"), exported.content)
        val plan = planner.plan(parsed(exported.content), RoutineCsvImportMode.CREATE_NEW, "p1", emptyList(), emptyList(), library + custom, nowMs = 1L)
        assertEquals(listOf(ExerciseAlternate(custom, AlternateDirection.EASIER)), plan.writes.single().exercises.single().alternates)
    }

    @Test
    fun aSwapMadeDuringAWorkoutIsNeverExported() {
        val base = routine(listOf(ExerciseAlternate(conventional, AlternateDirection.HARDER)))
        val swapped = base.copy(exercises = base.exercises.map { it.swappedTo(conventional) })
        val a = assertIs<RoutineCsvExportResult.Exported>(RoutineCsvCodec.encode(base, null, null))
        val b = assertIs<RoutineCsvExportResult.Exported>(RoutineCsvCodec.encode(swapped, null, null))
        assertEquals(a.content, b.content)
    }
}
