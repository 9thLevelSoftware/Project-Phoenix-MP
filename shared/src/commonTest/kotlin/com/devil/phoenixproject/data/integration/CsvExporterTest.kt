package com.devil.phoenixproject.data.integration

import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CsvExporterTest {

    private val HEADER = "Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes"

    // -------------------------------------------------------------------------
    // generateStrongCsv — top-level contract
    // -------------------------------------------------------------------------

    @Test
    fun emptyList_returnsHeaderOnly() {
        val result = CsvExporter.generateStrongCsv(emptyList(), WeightUnit.KG)
        assertEquals(HEADER, result)
    }

    @Test
    fun singleSession_correctColumnsAndWeightMultiplier() {
        // Null cable count is a legacy dual-cable session: 10 kg/cable → 20 kg total.
        val session = WorkoutSession(
            id = "session-1",
            timestamp = 1_700_000_000_000L, // some fixed epoch ms
            mode = "OldSchool",
            reps = 10,
            weightPerCableKg = 10f,
            duration = 45L,
            totalReps = 10,
            warmupReps = 0,
            workingReps = 10,
            exerciseName = "Bench Press",
            cableCount = null,
        )

        val csv = CsvExporter.generateStrongCsv(listOf(session), WeightUnit.KG)
        val lines = csv.lines()

        assertEquals(HEADER, lines[0], "First line must be header")
        assertEquals(2, lines.size, "Should have header + 1 data row")

        val fields = lines[1].split(",")
        // Column 5 (index 5) = Weight
        assertEquals("20", fields[5], "Null cable count keeps the legacy dual-cable total of 20")
        // Column 6 = Reps
        assertEquals("10", fields[6])
        // Column 3 = Exercise Name
        assertEquals("Bench Press", fields[3])
        // Column 4 = Set Order
        assertEquals("1", fields[4])
    }

    @Test
    fun singleCableSession_exportsPerCableWeight() {
        val session = WorkoutSession(
            id = "s-single",
            timestamp = 1_700_000_000_000L,
            weightPerCableKg = 10f,
            totalReps = 8,
            exerciseName = "Reverse Lunge",
            cableCount = 1,
        )

        val csv = CsvExporter.generateStrongCsv(listOf(session), WeightUnit.KG)
        val fields = csv.lines()[1].split(",")
        assertEquals("10", fields[5], "Single-cable weight must not be doubled")
    }

    @Test
    fun recordedDualCableSession_exportsDoubledWeight() {
        val session = WorkoutSession(
            id = "s-dual",
            timestamp = 1_700_000_000_000L,
            weightPerCableKg = 10f,
            totalReps = 8,
            exerciseName = "Bench Press",
            cableCount = 2,
        )

        val csv = CsvExporter.generateStrongCsv(listOf(session), WeightUnit.KG)
        val fields = csv.lines()[1].split(",")
        assertEquals("20", fields[5], "Recorded dual-cable weight is per-cable × 2")
    }

    @Test
    fun weightConversion_toLbs() {
        // Null cable count: 10 kg per cable → 20 kg total → 20 * 2.20462 = 44.0924 lbs → "44.09"
        val session = WorkoutSession(
            id = "s1",
            timestamp = 1_700_000_000_000L,
            weightPerCableKg = 10f,
            exerciseName = "Squat",
            cableCount = null,
        )

        val csv = CsvExporter.generateStrongCsv(listOf(session), WeightUnit.LB)
        val fields = csv.lines()[1].split(",")
        // 10 * 2 * 2.20462 = 44.0924, formatted to 2dp trimmed = "44.09"
        assertEquals("44.09", fields[5])
    }

    // -------------------------------------------------------------------------
    // formatDuration
    // -------------------------------------------------------------------------

    @Test
    fun formatDuration_hoursAndMinutes() {
        assertEquals("1h 23m", CsvExporter.formatDuration(83 * 60L))
    }

    @Test
    fun formatDuration_minutesOnly() {
        assertEquals("45m", CsvExporter.formatDuration(45 * 60L))
    }

    @Test
    fun formatDuration_zero() {
        assertEquals("0m", CsvExporter.formatDuration(0L))
    }

    @Test
    fun formatDuration_negative_treatsAsZero() {
        assertEquals("0m", CsvExporter.formatDuration(-10L))
    }

    @Test
    fun formatDuration_exactOneHour() {
        assertEquals("1h 0m", CsvExporter.formatDuration(3600L))
    }

    // -------------------------------------------------------------------------
    // formatWeight
    // -------------------------------------------------------------------------

    @Test
    fun formatWeight_kg_nullCableCount_multipliesBy2() {
        // 5 kg per cable, legacy null cable count → 10 kg total
        assertEquals("10", CsvExporter.formatWeight(5f, WeightUnit.KG, cableCount = null))
    }

    @Test
    fun formatWeight_singleCable_doesNotDouble() {
        assertEquals("10", CsvExporter.formatWeight(10f, WeightUnit.KG, cableCount = 1))
    }

    @Test
    fun formatWeight_recordedDualCable_doubles() {
        assertEquals("20", CsvExporter.formatWeight(10f, WeightUnit.KG, cableCount = 2))
    }

    @Test
    fun formatWeight_singleCableLbs_convertsWithoutDoubling() {
        // 10 kg × 1 cable × 2.20462 = 22.0462 → truncated to "22.04"
        assertEquals("22.04", CsvExporter.formatWeight(10f, WeightUnit.LB, cableCount = 1))
    }

    @Test
    fun formatWeight_lb_convertsCorrectly() {
        // 10 kg per cable → 20 kg → 44.09 lbs
        val result = CsvExporter.formatWeight(10f, WeightUnit.LB)
        assertEquals("44.09", result)
    }

    @Test
    fun formatWeight_trimsTrailingZeros() {
        // 15 kg per cable → 30 kg → "30" (not "30.00")
        assertEquals("30", CsvExporter.formatWeight(15f, WeightUnit.KG))
    }

    @Test
    fun formatWeight_handlesDecimalResult() {
        // 2.5 kg per cable → 5 kg → "5"
        assertEquals("5", CsvExporter.formatWeight(2.5f, WeightUnit.KG))
    }

    // -------------------------------------------------------------------------
    // Routine grouping
    // -------------------------------------------------------------------------

    @Test
    fun routineGrouping_sameRoutineSessionId_groupedTogether() {
        val routineId = "routine-abc"
        val sessions = listOf(
            WorkoutSession(
                id = "s1",
                timestamp = 1_700_000_000_000L,
                weightPerCableKg = 10f,
                exerciseName = "Bench Press",
                routineSessionId = routineId,
                routineName = "Push Day",
            ),
            WorkoutSession(
                id = "s2",
                timestamp = 1_700_000_060_000L,
                weightPerCableKg = 20f,
                exerciseName = "Overhead Press",
                routineSessionId = routineId,
                routineName = "Push Day",
            ),
        )

        val csv = CsvExporter.generateStrongCsv(sessions, WeightUnit.KG)
        val lines = csv.lines()

        assertEquals(3, lines.size, "Header + 2 data rows")

        // Both rows should share the same Workout Name = "Push Day"
        val row1Fields = lines[1].split(",")
        val row2Fields = lines[2].split(",")

        assertEquals("Push Day", row1Fields[1], "Workout name should be routine name")
        assertEquals("Push Day", row2Fields[1], "Workout name should be routine name")

        // Different exercises → each gets set order 1
        assertEquals("1", row1Fields[4], "First exercise set order = 1")
        assertEquals("1", row2Fields[4], "Second (different) exercise set order = 1")
    }

    @Test
    fun routineGrouping_differentRoutineIds_separateGroups() {
        val sessions = listOf(
            WorkoutSession(
                id = "s1",
                timestamp = 1_700_000_000_000L,
                weightPerCableKg = 10f,
                exerciseName = "Bench Press",
                routineSessionId = "routine-1",
                routineName = "Push Day",
            ),
            WorkoutSession(
                id = "s2",
                timestamp = 1_700_100_000_000L,
                weightPerCableKg = 20f,
                exerciseName = "Squat",
                routineSessionId = "routine-2",
                routineName = "Leg Day",
            ),
        )

        val csv = CsvExporter.generateStrongCsv(sessions, WeightUnit.KG)
        val lines = csv.lines()
        assertEquals(3, lines.size)

        val row1Fields = lines[1].split(",")
        val row2Fields = lines[2].split(",")
        assertEquals("Push Day", row1Fields[1])
        assertEquals("Leg Day", row2Fields[1])
    }

    @Test
    fun routineGrouping_sameExerciseInRoutine_incrementsSetOrder() {
        val routineId = "routine-xyz"
        val sessions = listOf(
            WorkoutSession(
                id = "s1",
                timestamp = 1_700_000_000_000L,
                weightPerCableKg = 10f,
                exerciseName = "Bicep Curl",
                routineSessionId = routineId,
                routineName = "Arms",
            ),
            WorkoutSession(
                id = "s2",
                timestamp = 1_700_000_060_000L,
                weightPerCableKg = 12f,
                exerciseName = "Bicep Curl",
                routineSessionId = routineId,
                routineName = "Arms",
            ),
            WorkoutSession(
                id = "s3",
                timestamp = 1_700_000_120_000L,
                weightPerCableKg = 14f,
                exerciseName = "Bicep Curl",
                routineSessionId = routineId,
                routineName = "Arms",
            ),
        )

        val csv = CsvExporter.generateStrongCsv(sessions, WeightUnit.KG)
        val lines = csv.lines()
        assertEquals(4, lines.size)

        val setOrders = lines.drop(1).map { it.split(",")[4] }
        assertEquals(listOf("1", "2", "3"), setOrders, "Same exercise sets numbered 1, 2, 3")
    }

    @Test
    fun standaloneSession_usesExerciseNameAsWorkoutName() {
        val session = WorkoutSession(
            id = "s1",
            timestamp = 1_700_000_000_000L,
            weightPerCableKg = 10f,
            exerciseName = "Deadlift",
        )

        val csv = CsvExporter.generateStrongCsv(listOf(session), WeightUnit.KG)
        val fields = csv.lines()[1].split(",")
        assertEquals("Deadlift", fields[1], "Standalone uses exercise name as workout name")
    }

    // -------------------------------------------------------------------------
    // escapeCsvField
    // -------------------------------------------------------------------------

    @Test
    fun escapeCsvField_plainString_noQuotes() {
        assertEquals("Bench Press", CsvExporter.escapeCsvField("Bench Press"))
    }

    @Test
    fun escapeCsvField_containsComma_wrapsInQuotes() {
        assertEquals("\"Bench Press, Flat\"", CsvExporter.escapeCsvField("Bench Press, Flat"))
    }

    @Test
    fun escapeCsvField_containsQuote_doublesAndWraps() {
        assertEquals("\"He said \"\"hi\"\"\"", CsvExporter.escapeCsvField("He said \"hi\""))
    }

    @Test
    fun escapeCsvField_emptyString_noQuotes() {
        assertEquals("", CsvExporter.escapeCsvField(""))
    }

    @Test
    fun escapeCsvField_formulaPrefixes_neutralizedWithApostrophe() {
        assertEquals("'=1+1", CsvExporter.escapeCsvField("=1+1"))
        assertEquals("'+1", CsvExporter.escapeCsvField("+1"))
        assertEquals("'-1", CsvExporter.escapeCsvField("-1"))
        assertEquals("'@SUM(A1)", CsvExporter.escapeCsvField("@SUM(A1)"))
        // Prefix is applied before RFC 4180 quoting.
        assertEquals(
            "\"'=HYPERLINK(\"\"http://x\"\",\"\"y\"\")\"",
            CsvExporter.escapeCsvField("=HYPERLINK(\"http://x\",\"y\")"),
        )
        // Formula characters later in the text are harmless.
        assertEquals("Bench = Press", CsvExporter.escapeCsvField("Bench = Press"))
        // OWASP also lists leading tab and carriage return.
        assertEquals("'\t=1", CsvExporter.escapeCsvField("\t=1"))
        assertEquals("\"'\r=1\"", CsvExporter.escapeCsvField("\r=1"))
    }

    @Test
    fun unescapeFormulaGuard_reversesPrefix_only() {
        assertEquals("=HYPERLINK(1)", CsvExporter.unescapeFormulaGuard("'=HYPERLINK(1)"))
        assertEquals("-Row", CsvExporter.unescapeFormulaGuard("'-Row"))
        assertEquals("'Tis a name", CsvExporter.unescapeFormulaGuard("'Tis a name"))
        assertEquals("'", CsvExporter.unescapeFormulaGuard("'"))
        assertEquals("Bench", CsvExporter.unescapeFormulaGuard("Bench"))
    }

    @Test
    fun formulaName_exportedAsText_negativeWeightColumnUnchanged() {
        val session = WorkoutSession(
            id = "s1",
            timestamp = 1_700_000_000_000L,
            weightPerCableKg = -5f,
            totalReps = 3,
            exerciseName = "=HYPERLINK(1)",
        )

        val cols = CsvExporter.buildRow(session, setOrder = 1, weightUnit = WeightUnit.KG).split(",")

        assertEquals("'=HYPERLINK(1)", cols[1]) // Workout Name (standalone -> exercise name)
        assertEquals("'=HYPERLINK(1)", cols[3]) // Exercise Name
        assertEquals("-10", cols[5]) // Weight is numeric: not prefixed
        assertEquals("3", cols[6]) // Reps
    }

    // -------------------------------------------------------------------------
    // groupSessions
    // -------------------------------------------------------------------------

    @Test
    fun groupSessions_mixedRoutineAndStandalone() {
        val sessions = listOf(
            WorkoutSession(id = "s1", timestamp = 1000L, routineSessionId = "r1"),
            WorkoutSession(id = "s2", timestamp = 2000L, routineSessionId = "r1"),
            WorkoutSession(id = "s3", timestamp = 3000L, routineSessionId = null),
            WorkoutSession(id = "s4", timestamp = 4000L, routineSessionId = "r2"),
        )

        val groups = CsvExporter.groupSessions(sessions)

        // r1 group (2 sessions), s3 standalone, r2 group (1 session)
        assertEquals(3, groups.size, "Should have 3 groups: r1, s3, r2")
        assertEquals(2, groups["r1"]?.size, "r1 group should have 2 sessions")
        assertEquals(1, groups["s3"]?.size, "s3 standalone should have 1 session")
        assertEquals(1, groups["r2"]?.size, "r2 group should have 1 session")
    }

    // -------------------------------------------------------------------------
    // resolveWorkoutName
    // -------------------------------------------------------------------------

    @Test
    fun resolveWorkoutName_routineWithName_usesRoutineName() {
        val session = WorkoutSession(
            id = "s1",
            routineSessionId = "r1",
            routineName = "Push Day",
        )
        assertEquals("Push Day", CsvExporter.resolveWorkoutName(session))
    }

    @Test
    fun resolveWorkoutName_routineWithoutName_fallsBackToRoutine() {
        val session = WorkoutSession(
            id = "s1",
            routineSessionId = "r1",
            routineName = null,
        )
        assertEquals("Routine", CsvExporter.resolveWorkoutName(session))
    }

    @Test
    fun resolveWorkoutName_standalone_usesExerciseName() {
        val session = WorkoutSession(
            id = "s1",
            routineSessionId = null,
            exerciseName = "Squat",
        )
        assertEquals("Squat", CsvExporter.resolveWorkoutName(session))
    }

    @Test
    fun resolveWorkoutName_standalone_noExerciseName_fallsBackToWorkout() {
        val session = WorkoutSession(
            id = "s1",
            routineSessionId = null,
            exerciseName = null,
        )
        assertEquals("Workout", CsvExporter.resolveWorkoutName(session))
    }

    @Test
    fun formatTimestamp_usesRequestedZoneNotDeviceZone() {
        val ms = 1_795_998_600_000L // 2026-11-30T00:30:00Z
        assertEquals("2026-11-29 16:30:00", CsvExporter.formatTimestamp(ms, kotlinx.datetime.TimeZone.of("America/Los_Angeles")))
        assertEquals("2026-11-30 00:30:00", CsvExporter.formatTimestamp(ms, kotlinx.datetime.TimeZone.UTC))
    }
    @Test
    fun notes_echoSession_writesLevelAndEccentricLoad_quoted() {
        val session = WorkoutSession(
            id = "echo-1",
            timestamp = 1_700_000_000_000L,
            mode = "Echo",
            echoLevel = 0,
            eccentricLoad = 100,
            echoSettingsRecorded = true,
            totalReps = 8,
            workingReps = 8,
            exerciseName = "Bench Press",
        )
        assertEquals("Echo HARD, eccentric 100%", CsvExporter.formatSetNotes(session))
        val row = CsvExporter.buildRow(session, setOrder = 1, weightUnit = WeightUnit.KG)
        assertTrue(row.endsWith(",\"Echo HARD, eccentric 100%\","), row)
    }

    @Test
    fun notes_echoLevels_useEnumNames() {
        val base = WorkoutSession(id = "e", mode = "Echo", eccentricLoad = 125, echoSettingsRecorded = true)
        assertEquals("Echo HARDER, eccentric 125%", CsvExporter.formatSetNotes(base.copy(echoLevel = 1)))
        assertEquals("Echo HARDEST, eccentric 125%", CsvExporter.formatSetNotes(base.copy(echoLevel = 2)))
        assertEquals("Echo EPIC, eccentric 125%", CsvExporter.formatSetNotes(base.copy(echoLevel = 3)))
    }

    @Test
    fun notes_echoRowWithoutRecordedSettings_writesJustEcho() {
        // Saved before migration 66: echoLevel/eccentricLoad are defaults, not what ran.
        val legacy = WorkoutSession(
            id = "echo-old",
            timestamp = 1_700_000_000_000L,
            mode = "Echo",
            echoLevel = 2,
            eccentricLoad = 100,
            totalReps = 8,
            workingReps = 8,
            exerciseName = "Bench Press",
        )
        assertEquals("Echo", CsvExporter.formatSetNotes(legacy))
        val fields = CsvExporter.generateStrongCsv(listOf(legacy), WeightUnit.KG).lines()[1].split(",")
        assertEquals(11, fields.size)
        assertEquals("Echo", fields[9])
    }

    @Test
    fun notes_nonEchoModes_useDisplayName() {
        val base = WorkoutSession(id = "m")
        assertEquals("Old School", CsvExporter.formatSetNotes(base.copy(mode = "Old School")))
        assertEquals("Old School", CsvExporter.formatSetNotes(base.copy(mode = "OldSchool")))
        assertEquals("Old School", CsvExporter.formatSetNotes(base.copy(mode = "OLD_SCHOOL")))
        assertEquals("TUT Beast", CsvExporter.formatSetNotes(base.copy(mode = "TUTBeast")))
        assertEquals("Eccentric Only", CsvExporter.formatSetNotes(base.copy(mode = "ECCENTRIC_ONLY")))
        assertEquals("Pump", CsvExporter.formatSetNotes(base.copy(mode = "Pump")))
    }

    @Test
    fun notes_nonEchoRow_writesUnquotedModeInNotesColumn() {
        val session = WorkoutSession(
            id = "os-1",
            timestamp = 1_700_000_000_000L,
            mode = "Old School",
            totalReps = 10,
            weightPerCableKg = 10f,
            exerciseName = "Row",
        )
        val fields = CsvExporter.generateStrongCsv(listOf(session), WeightUnit.KG).lines()[1].split(",")
        assertEquals(11, fields.size)
        assertEquals("Old School", fields[9])
        assertEquals("", fields[10])
    }
}
