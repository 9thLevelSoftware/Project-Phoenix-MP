package com.devil.phoenixproject.data.local

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.devil.phoenixproject.database.PhoenixDatabase
import com.devil.phoenixproject.testutil.readProjectFile
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.fail
import org.junit.Test

/**
 * SchemaParityTest -- the definitive CI safety net for schema convergence.
 *
 * Two tests prove that every path to the current schema version produces an
 * identical result:
 *
 * 1. A fresh install (Schema.create) must match an upgrade-from-v1 path
 *    (manual v1 + migrate 1->current + reconcileFullSchema).
 *
 * 2. Every intermediate version must upgrade cleanly to current with all
 *    manifest columns and indexes present after reconciliation.
 */
// Raw JdbcSqliteDriver with foreign keys OFF on purpose (unlike createTestDriver()): production
// runs migrations/reconciliation before it turns FKs on (Android onUpgrade before onOpen, iOS
// after reconcileFullSchema), so schema tests must model that FK-off window.
class SchemaParityTest {

    @Test
    fun `routine effort rating constraints match fresh migrated fallback and healed schemas`() {
        val fresh = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        PhoenixDatabase.Schema.create(fresh)
        val migrated = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(migrated, 73)
        PhoenixDatabase.Schema.migrate(migrated, 73, 74)
        val fallback = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        getMigrationStatements(73).forEach { fallback.execute(null, it, 0) }
        val healed = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        reconcileFullSchema(healed)

        for (driver in listOf(fresh, migrated, fallback, healed)) {
            try {
                assertEquals(mapOf("profile_id" to "TEXT", "routine_session_id" to "TEXT", "score" to "INTEGER"), getColumns(driver, "RoutineEffortRating"))
                assertEquals(listOf("profile_id", "routine_session_id", "score"), getNotNullColumns(driver, "RoutineEffortRating"))
                assertEquals(listOf("profile_id", "routine_session_id"), getPrimaryKeyColumns(driver, "RoutineEffortRating"))
                assertEquals(0, getForeignKeyCount(driver, "RoutineEffortRating"))
                fun insert(profile: String, run: String, score: String) = driver.execute(
                    null, "INSERT INTO RoutineEffortRating VALUES ($profile, $run, $score)", 0,
                )
                insert("'p1'", "'run1'", "6")
                insert("'p1'", "'run2'", "10")
                insert("'p2'", "'run1'", "7")
                assertFailsWith<Exception> { insert("'p1'", "'run1'", "8") }
                for (score in listOf("5", "11", "6.5", "NULL")) {
                    assertFailsWith<Exception> { insert("'p3'", "'run'", score) }
                }
                assertFailsWith<Exception> { insert("NULL", "'run'", "6") }
                assertFailsWith<Exception> { insert("'p3'", "NULL", "6") }
                assertEquals("3", queryScalar(driver, "SELECT COUNT(*) FROM RoutineEffortRating"))
            } finally {
                driver.close()
            }
        }
    }

    // ==================== TEST 1 ====================

    @Test
    fun `fresh install and full upgrade produce identical schemas`() {
        // Database A: canonical fresh install
        val freshDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        PhoenixDatabase.Schema.create(freshDriver)

        // Database B: v1 base -> migrate 1..27 with resilient fallback -> reconcile
        val upgradeDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildMinimalV1Schema(upgradeDriver)
        migrateWithResilience(upgradeDriver, 1, EXPECTED_SCHEMA_VERSION)
        reconcileFullSchema(upgradeDriver)

        // Compare tables (filter out migration temp/rebuild artifacts)
        val freshTables = getTables(freshDriver).filterNot { isTransientTable(it) }.sorted()
        val upgradeTables = getTables(upgradeDriver).filterNot { isTransientTable(it) }.sorted()

        val missingTables = freshTables - upgradeTables.toSet()
        val extraTables = upgradeTables - freshTables.toSet()

        if (missingTables.isNotEmpty() || extraTables.isNotEmpty()) {
            fail(
                buildString {
                    append("Table mismatch between fresh install and upgrade path.\n")
                    if (missingTables.isNotEmpty()) {
                        append("  Tables in fresh but MISSING from upgrade: $missingTables\n")
                    }
                    if (extraTables.isNotEmpty()) {
                        append("  Tables in upgrade but NOT in fresh: $extraTables\n")
                    }
                },
            )
        }

        // Compare columns for every table
        val columnDiffs = mutableListOf<String>()
        for (table in freshTables) {
            val freshCols = getColumns(freshDriver, table)
            val upgradeCols = getColumns(upgradeDriver, table)

            val missingCols = freshCols.keys - upgradeCols.keys
            val extraCols = upgradeCols.keys - freshCols.keys

            if (missingCols.isNotEmpty()) {
                columnDiffs += "  $table: columns in fresh but MISSING from upgrade: $missingCols"
            }
            if (extraCols.isNotEmpty()) {
                columnDiffs += "  $table: columns in upgrade but NOT in fresh: $extraCols"
            }
        }

        if (columnDiffs.isNotEmpty()) {
            fail("Column mismatch between fresh install and upgrade path:\n${columnDiffs.joinToString("\n")}")
        }

        // Compare indexes
        val freshIndexes = getIndexes(freshDriver).sorted()
        val upgradeIndexes = getIndexes(upgradeDriver).sorted()

        val missingIndexes = freshIndexes - upgradeIndexes.toSet()
        val extraIndexes = upgradeIndexes - freshIndexes.toSet()

        if (missingIndexes.isNotEmpty() || extraIndexes.isNotEmpty()) {
            fail(
                buildString {
                    append("Index mismatch between fresh install and upgrade path.\n")
                    if (missingIndexes.isNotEmpty()) {
                        append("  Indexes in fresh but MISSING from upgrade: $missingIndexes\n")
                    }
                    if (extraIndexes.isNotEmpty()) {
                        append("  Indexes in upgrade but NOT in fresh: $extraIndexes\n")
                    }
                },
            )
        }

        // Same names are not enough: a heal-only index (created by manifestIndexes on every
        // upgraded install) with the wrong columns or order would still match by name.
        val definitionDiffs = indexDefinitionDiffs(
            expected = getIndexDefinitions(freshDriver),
            actual = getIndexDefinitions(upgradeDriver),
        )
        if (definitionDiffs.isNotEmpty()) {
            fail("Index definitions differ between fresh install and upgrade path:\n${definitionDiffs.joinToString("\n")}")
        }
    }

    // ==================== TEST 2 ====================

    @Test
    fun `fresh and upgraded schemas create the shared completed-set latest-attempt view`() {
        fun normalizedViewSql(sql: String): String = sql
            .replace(Regex("(?i)CREATE\\s+VIEW\\s+IF\\s+NOT\\s+EXISTS"), "CREATE VIEW")
            .replace(Regex("\\s+"), " ")
            .trim()

        val freshDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        PhoenixDatabase.Schema.create(freshDriver)
        assertEquals(
            "CompletedSetLatestAttempt",
            queryScalar(
                freshDriver,
                "SELECT name FROM sqlite_master WHERE type = 'view' AND name = 'CompletedSetLatestAttempt'",
            ),
        )
        val freshDefinition = requireNotNull(
            queryScalar(
                freshDriver,
                "SELECT sql FROM sqlite_master WHERE type = 'view' AND name = 'CompletedSetLatestAttempt'",
            ),
        )

        val upgradedDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildMinimalV1Schema(upgradedDriver)
        migrateWithResilience(upgradedDriver, 1, EXPECTED_SCHEMA_VERSION)
        val migratedDefinition = requireNotNull(
            queryScalar(
                upgradedDriver,
                "SELECT sql FROM sqlite_master WHERE type = 'view' AND name = 'CompletedSetLatestAttempt'",
            ),
        )
        upgradedDriver.execute(identifier = null, sql = "DROP VIEW IF EXISTS CompletedSetLatestAttempt", parameters = 0)
        reconcileFullSchema(upgradedDriver)
        val healedDefinition = requireNotNull(
            queryScalar(
                upgradedDriver,
                "SELECT sql FROM sqlite_master WHERE type = 'view' AND name = 'CompletedSetLatestAttempt'",
            ),
        )

        assertEquals(normalizedViewSql(freshDefinition), normalizedViewSql(migratedDefinition))
        assertEquals(normalizedViewSql(freshDefinition), normalizedViewSql(healedDefinition))
    }

    @Test
    fun `every intermediate version upgrades cleanly with all manifest entries`() {
        val failures = mutableListOf<String>()
        val freshIndexDefinitions = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).let { fresh ->
            PhoenixDatabase.Schema.create(fresh)
            getIndexDefinitions(fresh).also { fresh.close() }
        }

        for (startVersion in 1L..EXPECTED_SCHEMA_VERSION - 1) {
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            try {
                buildSchemaAtVersion(driver, startVersion)
                if (startVersion < EXPECTED_SCHEMA_VERSION) {
                    migrateWithResilience(driver, startVersion, EXPECTED_SCHEMA_VERSION)
                }
                reconcileFullSchema(driver)

                // Verify all manifestColumns entries exist
                for (op in manifestColumns) {
                    if (!columnExistsInDriver(driver, op.table, op.column)) {
                        failures += "v$startVersion->v$EXPECTED_SCHEMA_VERSION: MISSING column ${op.table}.${op.column}"
                    }
                }

                // Verify all manifestIndexes entries exist, with the fresh-install definition
                for (op in manifestIndexes) {
                    if (!indexExistsInDriver(driver, op.name)) {
                        failures += "v$startVersion->v$EXPECTED_SCHEMA_VERSION: MISSING index ${op.name}"
                    }
                }
                for (op in manifestViews) {
                    if (!viewExists(driver, op.name)) {
                        failures += "v$startVersion->v$EXPECTED_SCHEMA_VERSION: MISSING view ${op.name}"
                    }
                }
                indexDefinitionDiffs(expected = freshIndexDefinitions, actual = getIndexDefinitions(driver))
                    .forEach { failures += "v$startVersion->v$EXPECTED_SCHEMA_VERSION: $it" }
            } catch (e: Exception) {
                failures += "v$startVersion->v$EXPECTED_SCHEMA_VERSION: EXCEPTION ${e::class.simpleName}: ${e.message}"
            } finally {
                try {
                    driver.close()
                } catch (_: Exception) {}
            }
        }

        if (failures.isNotEmpty()) {
            fail(
                buildString {
                    append("Schema upgrade failures (${failures.size} issues):\n")
                    for (f in failures) {
                        append("  - $f\n")
                    }
                },
            )
        }
    }

    @Test
    fun `migration 32 deletes instructional tutorial videos and preserves demos`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 32)
        driver.execute(
            null,
            """
            INSERT INTO Exercise (
                id, name, displayName, description, created, muscleGroup, muscleGroups, muscles,
                equipment, movement, sidedness, grip, gripWidth, minRepRange, popularity, archived,
                isFavorite, isCustom, timesPerformed, lastPerformed, aliases, defaultCableConfig,
                one_rep_max_kg, updatedAt, serverId, deletedAt
            ) VALUES (
                'ex-1', 'Bench Press', 'Bench Press', '', 0, 'CHEST', 'CHEST', '',
                'BAR', '', '', '', '', 1, 0, 0,
                0, 0, 0, NULL, '', 'DOUBLE',
                NULL, NULL, NULL, NULL
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO ExerciseVideo (exerciseId, angle, videoUrl, thumbnailUrl, isTutorial)
            VALUES ('ex-1', 'front', 'https://example.com/demo.mp4', 'https://example.com/demo.jpg', 0)
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO ExerciseVideo (exerciseId, angle, videoUrl, thumbnailUrl, isTutorial)
            VALUES ('ex-1', 'tutorial', 'https://example.com/tutorial.mp4', 'https://example.com/tutorial.jpg', 1)
            """.trimIndent(),
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 32, 33)

        assertEquals(1L, countExerciseVideos(driver, isTutorial = false))
        assertEquals(0L, countExerciseVideos(driver, isTutorial = true))
    }

    @Test
    fun `migration 33 adds equipment rack session context defaults`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 33)

        assertEquals(false, columnExistsInDriver(driver, "WorkoutSession", "externalAddedLoadKg"))
        assertEquals(false, columnExistsInDriver(driver, "WorkoutSession", "counterweightKg"))
        assertEquals(false, columnExistsInDriver(driver, "WorkoutSession", "rackItemsJson"))

        driver.execute(
            null,
            """
            INSERT INTO WorkoutSession (
                id, timestamp, mode, targetReps, weightPerCableKg
            ) VALUES (
                'session-rack-defaults', 1, 'Old School', 10, 20.0
            )
            """.trimIndent(),
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 33, 34)

        assertEquals(true, columnExistsInDriver(driver, "WorkoutSession", "externalAddedLoadKg"))
        assertEquals(true, columnExistsInDriver(driver, "WorkoutSession", "counterweightKg"))
        assertEquals(true, columnExistsInDriver(driver, "WorkoutSession", "rackItemsJson"))

        var externalAddedLoadKg = ""
        var counterweightKg = ""
        var rackItemsJson = ""
        driver.executeQuery(
            identifier = null,
            sql = """
                SELECT
                    CAST(externalAddedLoadKg AS TEXT),
                    CAST(counterweightKg AS TEXT),
                    rackItemsJson
                FROM WorkoutSession
                WHERE id = 'session-rack-defaults'
            """.trimIndent(),
            mapper = { cursor ->
                if (cursor.next().value) {
                    externalAddedLoadKg = cursor.getString(0).orEmpty()
                    counterweightKg = cursor.getString(1).orEmpty()
                    rackItemsJson = cursor.getString(2).orEmpty()
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )

        assertEquals(0.0, externalAddedLoadKg.toDouble())
        assertEquals(0.0, counterweightKg.toDouble())
        assertEquals("[]", rackItemsJson)
    }

    @Test
    fun `migration 34 adds routine exercise rack default ids`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 34)

        assertEquals(false, columnExistsInDriver(driver, "RoutineExercise", "defaultRackItemIds"))
        driver.execute(
            null,
            "INSERT INTO Routine (id, name, createdAt) VALUES ('routine-rack-defaults', 'Rack Defaults', 1)",
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO RoutineExercise (
                id, routineId, exerciseName, exerciseMuscleGroup, orderIndex, weightPerCableKg
            ) VALUES (
                'rex-rack-defaults', 'routine-rack-defaults', 'Bench Press', 'Chest', 0, 20.0
            )
            """.trimIndent(),
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 34, 35)

        assertEquals(true, columnExistsInDriver(driver, "RoutineExercise", "defaultRackItemIds"))
        var defaultRackItemIds = ""
        driver.executeQuery(
            identifier = null,
            sql = "SELECT defaultRackItemIds FROM RoutineExercise WHERE id = 'rex-rack-defaults'",
            mapper = { cursor ->
                if (cursor.next().value) {
                    defaultRackItemIds = cursor.getString(0).orEmpty()
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        assertEquals("[]", defaultRackItemIds)
    }

    @Test
    fun `migration 35 adds routine exercise rack behavior overrides`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 35)

        assertEquals(false, columnExistsInDriver(driver, "RoutineExercise", "rackBehaviorOverrides"))
        driver.execute(
            null,
            "INSERT INTO Routine (id, name, createdAt) VALUES ('routine-rack-overrides', 'Rack Overrides', 1)",
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO RoutineExercise (
                id, routineId, exerciseName, exerciseMuscleGroup, orderIndex, weightPerCableKg
            ) VALUES (
                'rex-rack-overrides', 'routine-rack-overrides', 'Bench Press', 'Chest', 0, 20.0
            )
            """.trimIndent(),
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 35, 36)

        assertEquals(true, columnExistsInDriver(driver, "RoutineExercise", "rackBehaviorOverrides"))
        var rackBehaviorOverrides = ""
        driver.executeQuery(
            identifier = null,
            sql = "SELECT rackBehaviorOverrides FROM RoutineExercise WHERE id = 'rex-rack-overrides'",
            mapper = { cursor ->
                if (cursor.next().value) {
                    rackBehaviorOverrides = cursor.getString(0).orEmpty()
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        assertEquals("{}", rackBehaviorOverrides)
    }

    @Test
    fun `migration 39 adds isBodyweight columns and backfills catalog and sentinel rows`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 39)

        assertEquals(false, columnExistsInDriver(driver, "Exercise", "isBodyweight"))
        assertEquals(false, columnExistsInDriver(driver, "RoutineExercise", "isBodyweight"))

        // Squat: catalog cable lift shipping with empty equipment (#635)
        driver.execute(
            null,
            """
            INSERT INTO Exercise (
                id, name, created, muscleGroup, muscleGroups, equipment,
                popularity, archived, isFavorite, isCustom, timesPerformed, defaultCableConfig
            ) VALUES (
                'legacy-squat', 'Squat', 0, 'LEGS', 'LEGS', '',
                0, 0, 0, 0, 0, 'DOUBLE'
            )
            """.trimIndent(),
            0,
        )
        // Genuinely bodyweight catalog entry with empty equipment — must stay NULL (derived)
        driver.execute(
            null,
            """
            INSERT INTO Exercise (
                id, name, created, muscleGroup, muscleGroups, equipment,
                popularity, archived, isFavorite, isCustom, timesPerformed, defaultCableConfig
            ) VALUES (
                'legacy-plank', 'Plank', 0, 'CORE', 'CORE', '',
                0, 0, 0, 0, 0, 'DOUBLE'
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            "INSERT INTO Routine (id, name, createdAt) VALUES ('routine-635', 'BW Routine', 1)",
            0,
        )
        // Row carrying the legacy pull-sync sentinel
        driver.execute(
            null,
            """
            INSERT INTO RoutineExercise (
                id, routineId, exerciseName, exerciseMuscleGroup, exerciseEquipment, orderIndex, weightPerCableKg
            ) VALUES (
                'rex-sentinel', 'routine-635', 'Push Up', 'CHEST', 'Bodyweight', 0, 0.0
            )
            """.trimIndent(),
            0,
        )
        // Row referencing a known misclassified cable lift
        driver.execute(
            null,
            """
            INSERT INTO RoutineExercise (
                id, routineId, exerciseName, exerciseMuscleGroup, exerciseEquipment, exerciseId, orderIndex, weightPerCableKg
            ) VALUES (
                'rex-squat', 'routine-635', 'Squat', 'LEGS', '', 'legacy-squat', 1, 40.0
            )
            """.trimIndent(),
            0,
        )
        // Legacy name-only row (NULL exerciseId) for a known cable lift — the
        // loader heals these by name, so the backfill must catch them too
        driver.execute(
            null,
            """
            INSERT INTO RoutineExercise (
                id, routineId, exerciseName, exerciseMuscleGroup, exerciseEquipment, orderIndex, weightPerCableKg
            ) VALUES (
                'rex-squat-name-only', 'routine-635', 'Squat', 'LEGS', '', 2, 40.0
            )
            """.trimIndent(),
            0,
        )
        // Legacy name-only bodyweight row — must stay NULL (derived)
        driver.execute(
            null,
            """
            INSERT INTO RoutineExercise (
                id, routineId, exerciseName, exerciseMuscleGroup, exerciseEquipment, orderIndex, weightPerCableKg
            ) VALUES (
                'rex-plank-name-only', 'routine-635', 'Plank', 'CORE', '', 3, 0.0
            )
            """.trimIndent(),
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 39, 40)

        assertEquals(true, columnExistsInDriver(driver, "Exercise", "isBodyweight"))
        assertEquals(true, columnExistsInDriver(driver, "RoutineExercise", "isBodyweight"))

        // Squat backfilled to explicit cable (0); Plank untouched (NULL = derived)
        assertEquals("0", queryScalar(driver, "SELECT CAST(isBodyweight AS TEXT) FROM Exercise WHERE id = 'legacy-squat'"))
        assertEquals(null, queryScalar(driver, "SELECT CAST(isBodyweight AS TEXT) FROM Exercise WHERE id = 'legacy-plank'"))

        // Sentinel converted to explicit flag and cleared from equipment
        assertEquals("1", queryScalar(driver, "SELECT CAST(isBodyweight AS TEXT) FROM RoutineExercise WHERE id = 'rex-sentinel'"))
        assertEquals("", queryScalar(driver, "SELECT exerciseEquipment FROM RoutineExercise WHERE id = 'rex-sentinel'"))

        // Routine exercise referencing the misclassified cable lift force-corrected
        assertEquals("0", queryScalar(driver, "SELECT CAST(isBodyweight AS TEXT) FROM RoutineExercise WHERE id = 'rex-squat'"))

        // Name-only legacy row (NULL exerciseId) force-corrected by name;
        // name-only bodyweight row untouched (NULL = derived)
        assertEquals("0", queryScalar(driver, "SELECT CAST(isBodyweight AS TEXT) FROM RoutineExercise WHERE id = 'rex-squat-name-only'"))
        assertEquals(null, queryScalar(driver, "SELECT CAST(isBodyweight AS TEXT) FROM RoutineExercise WHERE id = 'rex-plank-name-only'"))
    }

    @Test
    fun `migration 39 backfill runs via resilient fallback when a column already exists`() {
        // #636 review (Codex P2): when Schema.migrate throws on a drifted DB
        // (e.g. isBodyweight already added by a heal), the resilient fallback must
        // still run 39.sqm's data backfills — reconciliation only adds columns,
        // it never re-runs data fixes.
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 39)

        // Simulate schema drift: the Exercise column already exists, so the
        // standard migrate path aborts on 39.sqm's first statement.
        driver.execute(null, "ALTER TABLE Exercise ADD COLUMN isBodyweight INTEGER", 0)

        driver.execute(
            null,
            """
            INSERT INTO Exercise (
                id, name, created, muscleGroup, muscleGroups, equipment,
                popularity, archived, isFavorite, isCustom, timesPerformed, defaultCableConfig
            ) VALUES (
                'legacy-squat', 'Squat', 0, 'LEGS', 'LEGS', '',
                0, 0, 0, 0, 0, 'DOUBLE'
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            "INSERT INTO Routine (id, name, createdAt) VALUES ('routine-635-resilient', 'BW', 1)",
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO RoutineExercise (
                id, routineId, exerciseName, exerciseMuscleGroup, exerciseEquipment, orderIndex, weightPerCableKg
            ) VALUES (
                'rex-sentinel-resilient', 'routine-635-resilient', 'Push Up', 'CHEST', 'Bodyweight', 0, 0.0
            )
            """.trimIndent(),
            0,
        )

        // Same path production takes: migrate throws (duplicate column) -> fallback.
        migrateWithResilience(driver, 39, 40)

        assertEquals(true, columnExistsInDriver(driver, "RoutineExercise", "isBodyweight"))
        assertEquals("0", queryScalar(driver, "SELECT CAST(isBodyweight AS TEXT) FROM Exercise WHERE id = 'legacy-squat'"))
        assertEquals("1", queryScalar(driver, "SELECT CAST(isBodyweight AS TEXT) FROM RoutineExercise WHERE id = 'rex-sentinel-resilient'"))
        assertEquals("", queryScalar(driver, "SELECT exerciseEquipment FROM RoutineExercise WHERE id = 'rex-sentinel-resilient'"))
    }

    @Test
    fun `migration 40 deletes personal record ghosts and backfills canonical uuids`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 40)

        driver.execute(
            null,
            """
            INSERT INTO PersonalRecord (
                exerciseId, exerciseName, weight, reps, oneRepMax, achievedAt,
                workoutMode, prType, volume, phase, cable_count
            ) VALUES (
                'bench', 'Bench Press', 100.0, 3, 110.0, 1700000000000,
                'MAX_WEIGHT', 'MAX_WEIGHT', 300.0, 'COMBINED', 2
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO PersonalRecord (
                exerciseId, exerciseName, weight, reps, oneRepMax, achievedAt,
                workoutMode, prType, volume, phase, cable_count
            ) VALUES (
                'bench-real', 'Bench Press', 105.0, 2, 112.0, 1700000000100,
                'Old School', 'MAX_WEIGHT', 210.0, 'COMBINED', 2
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO PersonalRecord (
                exerciseId, exerciseName, weight, reps, oneRepMax, achievedAt,
                workoutMode, prType, volume, phase, cable_count
            ) VALUES (
                'row-real-2', 'Row', 70.0, 8, 88.0, 1700000000200,
                'Just Lift', 'MAX_VOLUME', 560.0, 'COMBINED', 2
            )
            """.trimIndent(),
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 40, 41)

        assertEquals(true, columnExistsInDriver(driver, "PersonalRecord", "uuid"))
        assertEquals("2", queryScalar(driver, "SELECT CAST(COUNT(*) AS TEXT) FROM PersonalRecord"))
        assertEquals("0", queryScalar(driver, "SELECT CAST(COUNT(*) AS TEXT) FROM PersonalRecord WHERE workoutMode IN ('MAX_WEIGHT', 'MAX_VOLUME', '1RM')"))

        val uuids = mutableListOf<String>()
        driver.executeQuery(
            identifier = null,
            sql = "SELECT uuid FROM PersonalRecord ORDER BY achievedAt",
            mapper = { cursor ->
                while (cursor.next().value) {
                    uuids += cursor.getString(0).orEmpty()
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )

        assertEquals(2, uuids.size)
        assertEquals(2, uuids.toSet().size, "Each surviving PR should receive a distinct UUID")
        uuids.forEach { uuid ->
            assertEquals(true, CANONICAL_UUID_REGEX.matches(uuid), "Backfilled PR UUID must be canonical lowercase v4")
        }
    }

    @Test
    fun `migration 41 adds template and week columns to training cycles`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 41)

        assertEquals(false, columnExistsInDriver(driver, "TrainingCycle", "template_id"))
        assertEquals(false, columnExistsInDriver(driver, "TrainingCycle", "week_number"))

        driver.execute(
            null,
            """
            INSERT INTO TrainingCycle (
                id, name, description, created_at, is_active
            ) VALUES (
                'cycle-531', '5/3/1', NULL, 1700000000000, 1
            )
            """.trimIndent(),
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 41, 42)

        assertEquals(true, columnExistsInDriver(driver, "TrainingCycle", "template_id"))
        assertEquals(true, columnExistsInDriver(driver, "TrainingCycle", "week_number"))
        assertEquals("1", queryScalar(driver, "SELECT CAST(week_number AS TEXT) FROM TrainingCycle WHERE id = 'cycle-531'"))
        assertEquals(null, queryScalar(driver, "SELECT template_id FROM TrainingCycle WHERE id = 'cycle-531'"))
    }

    @Test
    fun `generated schema exposes expected version`() {
        assertEquals(EXPECTED_SCHEMA_VERSION, PhoenixDatabase.Schema.version)
    }

    @Test
    fun migration42To43AddsProfilePreferenceTablesAndSeedsProfiles() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 42)
        driver.execute(
            null,
            "INSERT INTO UserProfile(id,name,colorIndex,createdAt,isActive) VALUES('a','A',0,1,1)",
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 42, 43)

        assertEquals("1", queryScalar(driver, "SELECT CAST(COUNT(*) AS TEXT) FROM UserProfilePreferences WHERE profile_id = 'a'"))
        assertEquals("1", queryScalar(driver, "SELECT CAST(vbt_enabled AS TEXT) FROM UserProfilePreferences WHERE profile_id = 'a'"))
        assertEquals("0", queryScalar(driver, "SELECT CAST(legacy_migration_version AS TEXT) FROM UserProfilePreferences WHERE profile_id = 'a'"))
        assertEquals(true, getTables(driver).contains("PendingProfileLocalCleanup"))
        assertEquals(true, getTables(driver).contains("PendingProfileContextRecovery"))
    }

    @Test
    fun `resilient migration 42 fallback adds profile preference tables and seeds profiles`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 42)
        driver.execute(
            null,
            "INSERT INTO UserProfile(id,name,colorIndex,createdAt,isActive) VALUES('fallback','Fallback',0,1,1)",
            0,
        )

        applyMigrationResilient(driver, 42)

        assertEquals("1", queryScalar(driver, "SELECT CAST(COUNT(*) AS TEXT) FROM UserProfilePreferences WHERE profile_id = 'fallback'"))
        assertEquals("1", queryScalar(driver, "SELECT CAST(vbt_enabled AS TEXT) FROM UserProfilePreferences WHERE profile_id = 'fallback'"))
        assertEquals("0", queryScalar(driver, "SELECT CAST(legacy_migration_version AS TEXT) FROM UserProfilePreferences WHERE profile_id = 'fallback'"))
        assertEquals(true, getTables(driver).contains("PendingProfileLocalCleanup"))
        assertEquals(true, getTables(driver).contains("PendingProfileContextRecovery"))
    }

    @Test
    fun migration43To44ReplacesExerciseVideoWithExerciseImageAndArchivesStockRows() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 43)
        driver.execute(
            null,
            """
            INSERT INTO Exercise (
                id, name, displayName, description, created, muscleGroup, muscleGroups, muscles,
                equipment, movement, sidedness, grip, gripWidth, minRepRange, popularity, archived,
                isFavorite, isCustom, timesPerformed, lastPerformed, aliases, defaultCableConfig,
                one_rep_max_kg, updatedAt, serverId, deletedAt
            ) VALUES (
                'legacy-1', 'Squat', 'Squat', '', 0, 'Legs', 'Legs', '',
                'BAR', '', '', '', '', 1, 0, 0,
                0, 0, 0, NULL, '', 'DOUBLE',
                NULL, NULL, NULL, NULL
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO Exercise (
                id, name, displayName, description, created, muscleGroup, muscleGroups, muscles,
                equipment, movement, sidedness, grip, gripWidth, minRepRange, popularity, archived,
                isFavorite, isCustom, timesPerformed, lastPerformed, aliases, defaultCableConfig,
                one_rep_max_kg, updatedAt, serverId, deletedAt
            ) VALUES (
                'custom-1', 'My Lift', 'My Lift', '', 0, 'Chest', 'Chest', '',
                '', '', '', '', '', 1, 0, 0,
                0, 1, 0, NULL, '', 'EITHER',
                NULL, NULL, NULL, NULL
            )
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            """
            INSERT INTO ExerciseVideo (exerciseId, angle, videoUrl, thumbnailUrl, isTutorial)
            VALUES ('legacy-1', 'front', 'https://example.com/demo.mp4', 'https://example.com/demo.jpg', 0)
            """.trimIndent(),
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 43, 44)

        assertEquals(false, getTables(driver).contains("ExerciseVideo"))
        assertEquals(true, getTables(driver).contains("ExerciseImage"))
        assertEquals("1", queryScalar(driver, "SELECT CAST(archived AS TEXT) FROM Exercise WHERE id = 'legacy-1'"))
        assertEquals("0", queryScalar(driver, "SELECT CAST(archived AS TEXT) FROM Exercise WHERE id = 'custom-1'"))
    }

    @Test
    fun `resilient migration 43 fallback drops video table and archives stock rows`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 43)
        driver.execute(
            null,
            """
            INSERT INTO Exercise (
                id, name, displayName, description, created, muscleGroup, muscleGroups, muscles,
                equipment, movement, sidedness, grip, gripWidth, minRepRange, popularity, archived,
                isFavorite, isCustom, timesPerformed, lastPerformed, aliases, defaultCableConfig,
                one_rep_max_kg, updatedAt, serverId, deletedAt
            ) VALUES (
                'legacy-2', 'Squat', 'Squat', '', 0, 'Legs', 'Legs', '',
                'BAR', '', '', '', '', 1, 0, 0,
                0, 0, 0, NULL, '', 'DOUBLE',
                NULL, NULL, NULL, NULL
            )
            """.trimIndent(),
            0,
        )
        applyMigrationResilient(driver, 43)
        assertEquals(false, getTables(driver).contains("ExerciseVideo"))
        assertEquals(true, getTables(driver).contains("ExerciseImage"))
        assertEquals("1", queryScalar(driver, "SELECT CAST(archived AS TEXT) FROM Exercise WHERE id = 'legacy-2'"))
    }

    @Test
    fun `migration 44 to 45 adds set_end_reason column and preserves historical rows as UNKNOWN`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 44)

        // Create prerequisite rows using columns available at schema v44,
        // before migration 44 adds the reason column.
        driver.execute(null, "INSERT INTO UserProfile(id,name,colorIndex,createdAt,isActive) VALUES('u1','U1',0,1,1)", 0)
        driver.execute(null, "INSERT INTO Routine(id,name,createdAt) VALUES('r1','R1',1)", 0)
        driver.execute(null, "INSERT INTO RoutineExercise(id,routineId,exerciseName,exerciseMuscleGroup,orderIndex,weightPerCableKg) VALUES('re1','r1','Bench','Chest',0,40.0)", 0)
        driver.execute(null, "INSERT INTO WorkoutSession(id,timestamp,mode,targetReps,weightPerCableKg) VALUES('s1',1,'OldSchool',10,40.0)", 0)

        // Insert a CompletedSet before the new column exists.
        driver.execute(
            null,
            """
            INSERT INTO CompletedSet (id, session_id, set_number, set_type, actual_reps, actual_weight_kg, is_pr, completed_at)
            VALUES ('cs-pre-mig', 's1', 1, 'STANDARD', 8, 40.0, 0, 1000)
            """.trimIndent(),
            0,
        )

        // This test proves generated migration 44.sqm itself; resilient recovery
        // behavior is covered separately below.
        PhoenixDatabase.Schema.migrate(driver, 44, 45)

        assertEquals(true, columnExistsInDriver(driver, "CompletedSet", "set_end_reason"))

        // Pre-existing row must have the default value
        assertEquals("UNKNOWN", queryScalar(driver, "SELECT set_end_reason FROM CompletedSet WHERE id = 'cs-pre-mig'"))
    }

    @Test
    fun `resilient migration 44 fallback preserves an already-healed set_end_reason`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 44)

        // Simulate schema drift: column already added by heal
        driver.execute(null, "ALTER TABLE CompletedSet ADD COLUMN set_end_reason TEXT NOT NULL DEFAULT 'UNKNOWN'", 0)

        driver.execute(null, "INSERT INTO UserProfile(id,name,colorIndex,createdAt,isActive) VALUES('u1','U1',0,1,1)", 0)
        driver.execute(null, "INSERT INTO Routine(id,name,createdAt) VALUES('r1','R1',1)", 0)
        driver.execute(null, "INSERT INTO RoutineExercise(id,routineId,exerciseName,exerciseMuscleGroup,orderIndex,weightPerCableKg) VALUES('re1','r1','Bench','Chest',0,40.0)", 0)
        driver.execute(null, "INSERT INTO WorkoutSession(id,timestamp,mode,targetReps,weightPerCableKg) VALUES('s1',1,'OldSchool',10,40.0)", 0)
        driver.execute(
            null,
            """
            INSERT INTO CompletedSet (id, session_id, set_number, set_type, actual_reps, actual_weight_kg, is_pr, completed_at, set_end_reason)
            VALUES ('cs-resilient', 's1', 1, 'STANDARD', 8, 40.0, 0, 1000, 'STALL_FAILURE')
            """.trimIndent(),
            0,
        )

        // Resilient fallback should succeed even though the column already exists.
        applyMigrationResilient(driver, 44)

        assertEquals("STALL_FAILURE", queryScalar(driver, "SELECT set_end_reason FROM CompletedSet WHERE id = 'cs-resilient'"))
    }

    @Test
    fun `migration 45 to 46 adds attempt identity and active runtime while preserving historical defaults`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 45)
        driver.execute(null, "INSERT INTO UserProfile(id,name,colorIndex,createdAt,isActive) VALUES('u1','U1',0,1,1)", 0)
        driver.execute(null, "INSERT INTO Routine(id,name,createdAt) VALUES('r1','R1',1)", 0)
        driver.execute(null, "INSERT INTO RoutineExercise(id,routineId,exerciseName,exerciseMuscleGroup,orderIndex,weightPerCableKg) VALUES('re1','r1','Bench','Chest',0,40.0)", 0)
        driver.execute(null, "INSERT INTO WorkoutSession(id,timestamp,mode,targetReps,weightPerCableKg) VALUES('s1',1,'OldSchool',10,40.0)", 0)
        driver.execute(
            null,
            """
            INSERT INTO CompletedSet (id, session_id, set_number, set_type, actual_reps, actual_weight_kg, is_pr, completed_at, set_end_reason)
            VALUES ('cs-pre-attempt-identity', 's1', 0, 'STANDARD', 8, 40.0, 0, 1000, 'TARGET_REPS_REACHED')
            """.trimIndent(),
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 45, 46)

        assertEquals(true, columnExistsInDriver(driver, "CompletedSet", "routine_exercise_id"))
        assertEquals(true, columnExistsInDriver(driver, "CompletedSet", "attempt_number"))
        assertEquals(null, queryScalar(driver, "SELECT routine_exercise_id FROM CompletedSet WHERE id = 'cs-pre-attempt-identity'"))
        assertEquals("1", queryScalar(driver, "SELECT CAST(attempt_number AS TEXT) FROM CompletedSet WHERE id = 'cs-pre-attempt-identity'"))
        assertEquals(
            linkedMapOf(
                "profile_id" to "TEXT",
                "routine_session_id" to "TEXT",
                "document_version" to "INTEGER",
                "runtime_json" to "TEXT",
                "updated_at_epoch_ms" to "INTEGER",
            ),
            getColumns(driver, "ActiveWorkoutRuntime"),
        )
        assertEquals(
            listOf(
                "profile_id",
                "routine_session_id",
                "document_version",
                "runtime_json",
                "updated_at_epoch_ms",
            ),
            getNotNullColumns(driver, "ActiveWorkoutRuntime"),
        )
        assertEquals(
            listOf("profile_id", "routine_session_id"),
            getPrimaryKeyColumns(driver, "ActiveWorkoutRuntime"),
        )
        assertEquals(0, getForeignKeyCount(driver, "ActiveWorkoutRuntime"))
        assertEquals(emptyList(), getUserIndexes(driver, "ActiveWorkoutRuntime"))
    }

    @Test
    fun `resilient migration 45 independently converges every meaningful partial state`() {
        val scenarios = listOf(
            PartialMigration44State(
                name = "routine identity column already present and runtime missing",
                preAppliedSql = listOf("ALTER TABLE CompletedSet ADD COLUMN routine_exercise_id TEXT"),
                expectedSuccess = listOf(false, true, true),
            ),
            PartialMigration44State(
                name = "attempt column already present and runtime missing",
                preAppliedSql = listOf("ALTER TABLE CompletedSet ADD COLUMN attempt_number INTEGER NOT NULL DEFAULT 1"),
                expectedSuccess = listOf(true, false, true),
            ),
            PartialMigration44State(
                name = "both attempt identity columns already present and runtime missing",
                preAppliedSql = listOf(
                    "ALTER TABLE CompletedSet ADD COLUMN routine_exercise_id TEXT",
                    "ALTER TABLE CompletedSet ADD COLUMN attempt_number INTEGER NOT NULL DEFAULT 1",
                ),
                expectedSuccess = listOf(false, false, true),
            ),
            PartialMigration44State(
                name = "both attempt identity columns and runtime table already present",
                preAppliedSql = listOf(
                    "ALTER TABLE CompletedSet ADD COLUMN routine_exercise_id TEXT",
                    "ALTER TABLE CompletedSet ADD COLUMN attempt_number INTEGER NOT NULL DEFAULT 1",
                    CREATE_ACTIVE_RUNTIME_SQL,
                ),
                expectedSuccess = listOf(false, false, false),
            ),
        )

        scenarios.forEachIndexed { index, scenario ->
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            buildSchemaAtVersion(driver, 45)
            scenario.preAppliedSql.forEach { driver.execute(null, it, 0) }
            val completedSetId = "cs-resilient-45-$index"
            insertHistoricalCompletedSet(driver, completedSetId)

            val results = applyMigrationResilient(driver, 45)

            assertEquals(3, results.size, scenario.name)
            assertEquals(scenario.expectedSuccess, results.map { it.success }, scenario.name)
            assertEquals(listOf(true, true, true), results.map { it.recoverable }, scenario.name)
            assertEquals(null, queryScalar(driver, "SELECT routine_exercise_id FROM CompletedSet WHERE id = '$completedSetId'"), scenario.name)
            assertEquals("1", queryScalar(driver, "SELECT CAST(attempt_number AS TEXT) FROM CompletedSet WHERE id = '$completedSetId'"), scenario.name)
            assertActiveRuntimeShape(driver, scenario.name)
        }
    }

    @Test
    fun `migration 46 to 47 adds drop set configuration defaults`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 46)
        driver.execute(null, "INSERT INTO UserProfile(id,name,colorIndex,createdAt,isActive) VALUES('u1','U1',0,1,1)", 0)
        driver.execute(null, "INSERT INTO Routine(id,name,createdAt) VALUES('r1','R1',1)", 0)
        driver.execute(
            null,
            "INSERT INTO RoutineExercise(id,routineId,exerciseName,exerciseMuscleGroup,orderIndex,weightPerCableKg) VALUES('re1','r1','Bench','Chest',0,40.0)",
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 46, 47)

        assertEquals(true, columnExistsInDriver(driver, "RoutineExercise", "dropSetEnabled"))
        assertEquals(true, columnExistsInDriver(driver, "RoutineExercise", "dropSetMinWeightKg"))
        assertEquals("0", queryScalar(driver, "SELECT CAST(dropSetEnabled AS TEXT) FROM RoutineExercise WHERE id = 're1'"))
        assertEquals(null, queryScalar(driver, "SELECT CAST(dropSetMinWeightKg AS TEXT) FROM RoutineExercise WHERE id = 're1'"))
    }

    @Test
    fun `migration 52 to 53 adds nullable cycle server version`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 52)
        driver.execute(null, "INSERT INTO TrainingCycle(id,name,created_at) VALUES('c1','C1',1)", 0)

        PhoenixDatabase.Schema.migrate(driver, 52, 53)

        assertEquals(true, columnExistsInDriver(driver, "TrainingCycle", "server_updated_at"))
        assertEquals(null, queryScalar(driver, "SELECT server_updated_at FROM TrainingCycle WHERE id = 'c1'"))
    }

    @Test
    fun `resilient migration 52 fallback adds the cycle server version`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 52)

        applyMigrationResilient(driver, 52)

        assertEquals(true, columnExistsInDriver(driver, "TrainingCycle", "server_updated_at"))
    }

    @Test
    fun `MigrationStatements has one branch per version and mirrors every sqm ADD COLUMN`() {
        // Guard for parallel branches that add the same migration number: a merge that keeps
        // two `N ->` branches still compiles (duplicate when labels only warn), and the second
        // branch is silently unreachable on the resilient path.
        val source = readProjectFile("src/commonMain/kotlin/com/devil/phoenixproject/data/local/MigrationStatements.kt")
            ?: fail("MigrationStatements.kt not found")
        val labels = Regex("""(?m)^    (\d+) -> """).findAll(source).map { it.groupValues[1].toInt() }.toList()
        val duplicates = labels.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        assertEquals(emptySet(), duplicates, "Duplicate MigrationStatements version branches")

        val alter = Regex("""ALTER\s+TABLE\s+(\w+)\s+ADD\s+COLUMN\s+(\w+)""", RegexOption.IGNORE_CASE)
        val missing = mutableListOf<String>()
        for (version in 1 until EXPECTED_SCHEMA_VERSION.toInt()) {
            val sqm = readProjectFile("src/commonMain/sqldelight/com/devil/phoenixproject/database/migrations/$version.sqm")
                ?: continue
            val sqlOnly = sqm.lines().filterNot { it.trimStart().startsWith("--") }.joinToString(" ")
            val resilient = getMigrationStatements(version).flatMap { stmt ->
                alter.findAll(stmt).map { "${it.groupValues[1]}.${it.groupValues[2]}".lowercase() }
            }.toSet()
            alter.findAll(sqlOnly).forEach { m ->
                val key = "${m.groupValues[1]}.${m.groupValues[2]}".lowercase()
                if (key !in resilient && "v$version: $key" !in GRANDFATHERED_UNMIRRORED_SQM_COLUMNS) {
                    missing += "v$version: $key"
                }
            }
        }
        assertEquals(emptyList(), missing, "sqm ADD COLUMN not mirrored in MigrationStatements (resilient path)")
    }

    @Test
    fun `every manifest column exists after migrating from v1 without the heal pass`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, EXPECTED_SCHEMA_VERSION) // migrations only; no reconcileFullSchema

        val missing = manifestColumns
            .filterNot { columnExistsInDriver(driver, it.table, it.column) }
            .map { "${it.table}.${it.column}" }
            .filterNot { it in GRANDFATHERED_HEAL_ONLY_COLUMNS }

        assertEquals(emptyList(), missing, "Manifest columns only a heal op would add")
    }

    @Test
    fun `migration 47 and resilient fallback create the exact machine safety table`() {
        listOf("generated" to false, "fallback" to true).forEach { (scenario, fallback) ->
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            buildSchemaAtVersion(driver, 47)

            if (fallback) {
                val results = applyMigrationResilient(driver, 47)
                assertEquals(1, results.size, scenario)
                assertEquals(true, results.single().success, scenario)
            } else {
                PhoenixDatabase.Schema.migrate(driver, 47, 48)
            }

            assertEquals(
                linkedMapOf(
                    "trainer_address" to "TEXT",
                    "generation" to "INTEGER",
                    "document_version" to "INTEGER",
                    "hazard_json" to "TEXT",
                    "updated_at_epoch_ms" to "INTEGER",
                ),
                getColumns(driver, "MachineSafetyHazard"),
                scenario,
            )
            assertEquals(listOf("trainer_address"), getPrimaryKeyColumns(driver, "MachineSafetyHazard"), scenario)
        }
    }

    @Test
    fun `migration 48 adds conservative session origin and scoped baseline without consuming legacy value`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 48)
        driver.execute(null, "INSERT INTO UserProfile(id,name,colorIndex,createdAt,isActive) VALUES('profile-1','P1',0,1,1)", 0)
        driver.execute(
            null,
            """
            INSERT INTO Exercise (
                id, name, created, muscleGroup, muscleGroups, equipment, popularity, archived,
                isFavorite, isCustom, timesPerformed, defaultCableConfig, one_rep_max_kg
            ) VALUES ('exercise-1','Bench',0,'Chest','Chest','BAR',0,0,0,0,0,'DOUBLE',77.5)
            """.trimIndent(),
            0,
        )
        driver.execute(
            null,
            "INSERT INTO WorkoutSession(id,timestamp,mode,targetReps,weightPerCableKg) VALUES('session-1',1,'OldSchool',8,40.0)",
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 48, 49)

        assertEquals("0", queryScalar(driver, "SELECT CAST(portalOrigin AS TEXT) FROM WorkoutSession WHERE id = 'session-1'"))
        assertEquals("77.5", queryScalar(driver, "SELECT CAST(one_rep_max_kg AS TEXT) FROM Exercise WHERE id = 'exercise-1'"))
        assertEquals(
            linkedMapOf(
                "profile_id" to "TEXT",
                "exercise_id" to "TEXT",
                "one_rep_max_per_cable_kg" to "REAL",
                "updated_at" to "INTEGER",
                "revision" to "INTEGER",
            ),
            getColumns(driver, "ProfileExerciseBaseline"),
        )
        assertEquals(listOf("profile_id", "exercise_id"), getPrimaryKeyColumns(driver, "ProfileExerciseBaseline"))
        assertEquals(2, getForeignKeyCount(driver, "ProfileExerciseBaseline"))
        assertEquals(listOf("idx_profile_exercise_baseline_exercise"), getUserIndexes(driver, "ProfileExerciseBaseline"))
    }

    @Test
    fun `migration 49 adds durable recovery deletion and dirty generation state`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 49)
        driver.execute(
            null,
            "INSERT INTO WorkoutSession(id,timestamp,mode,targetReps,weightPerCableKg) VALUES('legacy-local',1,'OldSchool',8,40.0)",
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 49, 50)

        assertEquals("1", queryScalar(driver, "SELECT CAST(local_sync_generation AS TEXT) FROM WorkoutSession WHERE id='legacy-local'"))
        assertEquals("0", queryScalar(driver, "SELECT CAST(synced_sync_generation AS TEXT) FROM WorkoutSession WHERE id='legacy-local'"))
        assertEquals(
            listOf(
                "AppliedDataRepair",
                "AppliedOwnershipEvent",
                "OwnershipTransferOutbox",
                "PendingProfileRecovery",
                "WorkoutDeletion",
            ),
            listOf(
                "AppliedDataRepair",
                "AppliedOwnershipEvent",
                "OwnershipTransferOutbox",
                "PendingProfileRecovery",
                "WorkoutDeletion",
            ).filter { it in getTables(driver) },
        )
        assertEquals(
            listOf("owner_user_id", "mutation_id"),
            getPrimaryKeyColumns(driver, "AppliedOwnershipEvent"),
        )
        assertEquals(
            listOf("idx_workout_deletion_pending", "idx_workout_deletion_target"),
            getUserIndexes(driver, "WorkoutDeletion"),
        )

        driver.execute(
            null,
            "INSERT INTO PendingProfileRecovery(recovery_id,kind,source_key,source_profile_name,counts_json,discovered_at) VALUES('r1','PROFILE_DATA','unscoped','Unscoped','{}',1)",
            0,
        )
        assertEquals("unscoped", queryScalar(driver, "SELECT source_key FROM PendingProfileRecovery WHERE recovery_id='r1'"))
    }

    @Test
    fun `migration 50 backfills cycle clock and seeds durable dirty state`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 50)
        // profile_id is an authoritative reconciliation heal rather than a numbered
        // migration column. Model a database that has completed its prior-version open.
        assertEquals(
            ReconciliationStatus.CREATED,
            applyColumnHeal(
                driver,
                manifestColumns.first { it.table == "TrainingCycle" && it.column == "profile_id" },
            ).status,
        )
        driver.execute(
            null,
            "INSERT INTO TrainingCycle(id,name,created_at,is_active,profile_id) VALUES('legacy-cycle','Legacy',1234,0,'profile-1')",
            0,
        )

        PhoenixDatabase.Schema.migrate(driver, 50, 51)

        assertEquals("1234", queryScalar(driver, "SELECT CAST(updatedAt AS TEXT) FROM TrainingCycle WHERE id='legacy-cycle'"))
        assertEquals("1", queryScalar(driver, "SELECT CAST(dirty_generation AS TEXT) FROM CycleSyncState WHERE cycle_id='legacy-cycle'"))
        assertEquals("0", queryScalar(driver, "SELECT CAST(acknowledged_generation AS TEXT) FROM CycleSyncState WHERE cycle_id='legacy-cycle'"))
        assertEquals(null, queryScalar(driver, "SELECT account_id FROM CycleSyncState WHERE cycle_id='legacy-cycle'"))
        assertEquals(true, "CycleConflictDraft" in getTables(driver))
        assertEquals(
            listOf("idx_cycle_conflict_draft_profile_cycle"),
            getUserIndexes(driver, "CycleConflictDraft"),
        )
    }

    @Test
    fun `migration 50 resilient fallback heals legacy profile before seeding state`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 50)
        driver.execute(
            null,
            "INSERT INTO TrainingCycle(id,name,created_at,is_active) VALUES('unreconciled-cycle','Legacy',2468,0)",
            0,
        )

        val canonicalFailure = runCatching {
            PhoenixDatabase.Schema.migrate(driver, 50, 51)
        }.exceptionOrNull()
        assertTrue(canonicalFailure != null, "The unreconciled legacy shape must enter the resilient fallback")

        val fallback = applyMigrationResilient(driver, 50)
        assertTrue(
            fallback.none { !it.success && !it.recoverable },
            fallback.filter { !it.success }.joinToString { it.error.orEmpty() },
        )
        assertEquals(
            "default",
            queryScalar(driver, "SELECT profile_id FROM TrainingCycle WHERE id='unreconciled-cycle'"),
        )
        assertEquals(
            "2468",
            queryScalar(driver, "SELECT CAST(updatedAt AS TEXT) FROM TrainingCycle WHERE id='unreconciled-cycle'"),
        )
        assertEquals(
            "1",
            queryScalar(driver, "SELECT CAST(dirty_generation AS TEXT) FROM CycleSyncState WHERE cycle_id='unreconciled-cycle'"),
        )
    }

    @Test
    fun `migration 51 adds retained ownership claims without profile foreign keys`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 51)

        PhoenixDatabase.Schema.migrate(driver, 51, 52)

        assertEquals(
            listOf(
                "owner_user_id",
                "entity_type",
                "entity_id",
                "mutation_id",
                "source_profile_id",
                "target_profile_id",
                "transferred_at",
            ),
            getColumns(driver, "LocalOwnershipClaim").keys.toList(),
        )
        assertEquals(
            listOf("owner_user_id", "entity_type", "entity_id"),
            getPrimaryKeyColumns(driver, "LocalOwnershipClaim"),
        )
        assertEquals(0, getForeignKeyCount(driver, "LocalOwnershipClaim"))
        assertEquals(
            listOf("idx_local_ownership_claim_mutation"),
            getUserIndexes(driver, "LocalOwnershipClaim"),
        )
    }

    @Test
    fun `migration 53 and resilient fallback add duration sync knowledge conservatively`() {
        listOf("generated" to false, "fallback" to true).forEach { (scenario, fallback) ->
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            buildSchemaAtVersion(driver, 53)
            driver.execute(null, "INSERT INTO UserProfile(id,name,colorIndex,createdAt,isActive) VALUES('u1','U1',0,1,1)", 0)
            driver.execute(null, "INSERT INTO Routine(id,name,createdAt) VALUES('r1','R1',1)", 0)
            driver.execute(
                null,
                "INSERT INTO RoutineExercise(id,routineId,exerciseName,exerciseMuscleGroup,orderIndex,weightPerCableKg) VALUES('re1','r1','Plank','Core',0,0.0)",
                0,
            )

            if (fallback) {
                val results = applyMigrationResilient(driver, 53)
                assertEquals(1, results.size, scenario)
                assertEquals(true, results.single().success, scenario)
            } else {
                PhoenixDatabase.Schema.migrate(driver, 53, 54)
            }

            assertEquals(true, columnExistsInDriver(driver, "RoutineExercise", "durationSyncKnown"), scenario)
            assertEquals(
                "0",
                queryScalar(driver, "SELECT CAST(durationSyncKnown AS TEXT) FROM RoutineExercise WHERE id = 're1'"),
                scenario,
            )
        }
    }

    @Test
    fun `migration 55 indexes migration-guaranteed columns and the heal adds the profile-scoped ones`() {
        listOf("generated" to false, "fallback" to true).forEach { (scenario, fallback) ->
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            buildSchemaAtVersion(driver, 55) // migrations only: profile_id is still heal-only here
            assertEquals(false, columnExistsInDriver(driver, "WorkoutSession", "profile_id"), scenario)

            // Must succeed on an unreconciled install (onUpgrade runs before the heal): the
            // migration may not reference the heal-only WorkoutSession.profile_id.
            if (fallback) {
                val results = applyMigrationResilient(driver, 55)
                assertEquals(listOf(true, true), results.map { it.success }, scenario)
            } else {
                PhoenixDatabase.Schema.migrate(driver, 55, 56)
            }

            assertEquals(true, indexExistsInDriver(driver, "idx_session_routine_session"), scenario)
            assertEquals(true, indexExistsInDriver(driver, "idx_routine_exercise_exercise"), scenario)
            assertEquals(false, indexExistsInDriver(driver, "idx_session_profile_ts"), scenario)
            assertEquals(false, indexExistsInDriver(driver, "idx_session_exercise"), scenario)
            assertEquals(false, indexExistsInDriver(driver, "idx_session_exercise_profile_ts"), scenario)

            reconcileFullSchema(driver)

            assertEquals(true, indexExistsInDriver(driver, "idx_session_profile_ts"), scenario)
            assertEquals(true, indexExistsInDriver(driver, "idx_session_exercise"), scenario)
            assertEquals(true, indexExistsInDriver(driver, "idx_session_exercise_profile_ts"), scenario)
        }
    }

    @Test
    fun `migration 56 drops ExerciseSignature and its account-switch exclusion rows`() {
        listOf("generated" to false, "fallback" to true).forEach { (scenario, fallback) ->
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            buildSchemaAtVersion(driver, 56)
            assertEquals(true, getTables(driver).contains("ExerciseSignature"), scenario)
            driver.execute(
                null,
                """
                INSERT INTO ExerciseSignature (
                    exerciseId, romMm, durationMs, symmetryRatio, velocityProfile, cableConfig, createdAt, updatedAt
                ) VALUES ('legacy-ex', 1.0, 1, 1.0, '[]', 'DOUBLE', 1, 1)
                """.trimIndent(),
                0,
            )
            driver.execute(
                null,
                """
                INSERT INTO SyncExcludedEntity (portal_user_id, entity_type, entity_id) VALUES
                    ('user-a', 'EXERCISE_SIGNATURE', 'sig-1'),
                    ('user-a', 'REACHED_EXERCISE_SIGNATURE', 'sig-1'),
                    ('user-a', 'WORKOUT', 'keep-me')
                """.trimIndent(),
                0,
            )

            if (fallback) {
                val results = applyMigrationResilient(driver, 56)
                assertEquals(listOf(true, true), results.map { it.success }, scenario)
            } else {
                PhoenixDatabase.Schema.migrate(driver, 56, 57)
            }

            assertEquals(false, getTables(driver).contains("ExerciseSignature"), scenario)
            assertEquals(false, indexExistsInDriver(driver, "idx_exercise_signature_exercise"), scenario)
            assertEquals("0", queryScalar(driver, "SELECT CAST(COUNT(*) AS TEXT) FROM SyncExcludedEntity WHERE entity_type LIKE '%EXERCISE_SIGNATURE'"), scenario)
            assertEquals("keep-me", queryScalar(driver, "SELECT entity_id FROM SyncExcludedEntity WHERE entity_type = 'WORKOUT'"), scenario)

            reconcileFullSchema(driver)
            assertEquals(false, getTables(driver).contains("ExerciseSignature"), scenario)
            assertEquals(true, getTables(driver).contains("AssessmentResult"), scenario)
        }
    }

    @Test
    fun `migration 59 adds Polar tables and columns to MetricSample and WorkoutSession`() {
        listOf("generated" to false, "fallback" to true).forEach { (scenario, fallback) ->
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            buildSchemaAtVersion(driver, 59)
            assertEquals(false, getTables(driver).contains("PolarBeatSample"), scenario)
            assertEquals(false, getTables(driver).contains("PolarEcgSegment"), scenario)

            if (fallback) {
                val results = applyMigrationResilient(driver, 59)
                assertEquals(true, results.all { it.success }, scenario)
            } else {
                PhoenixDatabase.Schema.migrate(driver, 59, 60)
            }

            assertEquals(true, getTables(driver).contains("PolarBeatSample"), scenario)
            assertEquals(true, getTables(driver).contains("PolarEcgSegment"), scenario)
            assertEquals(true, columnExistsInDriver(driver, "MetricSample", "heartRateBpm"), scenario)
            assertEquals(true, columnExistsInDriver(driver, "MetricSample", "torsoPitchDeg"), scenario)
            assertEquals(true, columnExistsInDriver(driver, "MetricSample", "chestAccXMg"), scenario)
            assertEquals(true, columnExistsInDriver(driver, "WorkoutSession", "avgHeartRateBpm"), scenario)
            assertEquals(true, columnExistsInDriver(driver, "WorkoutSession", "maxTorsoPitchDeg"), scenario)
            assertEquals(true, columnExistsInDriver(driver, "WorkoutSession", "hrr60Bpm"), scenario)
        }
    }

    @Test
    fun `migration 66 drops retired direct-export tables and indexes safely even with foreign keys enabled`() {
        val retiredTables = listOf(
            "WorkoutCompletionJournalChild",
            "WorkoutCompletionJournal",
            "WorkoutCompletionReceipt",
            "IntervalsOutbox",
            "IntervalsExternalIdReservation",
            "IntervalsConnection",
        )
        val retiredIndexes = listOf(
            "idx_completion_journal_state",
            "idx_completion_journal_child_session",
            "idx_completion_receipt_external",
            "idx_intervals_outbox_due",
            "idx_intervals_outbox_lease",
        )
        listOf("generated" to false, "fallback" to true).forEach { (scenario, fallback) ->
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            buildSchemaAtVersion(driver, 66)
            retiredTables.forEach { table ->
                assertEquals(true, getTables(driver).contains(table), "$scenario pre-check $table")
            }
            driver.execute(null, "PRAGMA foreign_keys = ON", 0)
            driver.execute(
                null,
                """
                INSERT INTO WorkoutCompletionJournal (
                    profile_id, local_kind, completion_id, state, finish_reason, routine_title,
                    expected_session_count, expected_set_count, membership_digest,
                    start_epoch_ms, start_local_iso, time_zone_id, utc_offset_minutes,
                    completed_epoch_ms, eligible, resolved_athlete_id, connection_generation,
                    destination_digest, created_at, updated_at
                ) VALUES (
                    'default', 'ROUTINE', 'comp-1', 'REQUESTED', 'NORMAL_FINISH', 'Push',
                    1, 1, 'digest', 1000, '2026-11-19T10:00:00', 'UTC', 0,
                    2000, 1, 'ath-1', 1, 'dest', 1000, 1000
                )
                """.trimIndent(),
                0,
            )
            driver.execute(
                null,
                """
                INSERT INTO WorkoutCompletionJournalChild (
                    journal_profile_id, journal_local_kind, journal_completion_id,
                    child_key, child_kind, session_id, codec_version, replay_payload, committed
                ) VALUES (
                    'default', 'ROUTINE', 'comp-1', 'set-1', 'COMPLETED_SET', 'sess-1', 1, '{}', 0
                )
                """.trimIndent(),
                0,
            )

            if (fallback) {
                val results = applyMigrationResilient(driver, 66)
                assertEquals(true, results.all { it.success }, scenario)
            } else {
                PhoenixDatabase.Schema.migrate(driver, 66, 67)
            }

            retiredTables.forEach { table ->
                assertEquals(false, getTables(driver).contains(table), "$scenario migrated $table")
            }
            retiredIndexes.forEach { index ->
                assertEquals(false, indexExistsInDriver(driver, index), "$scenario migrated $index")
            }

            reconcileFullSchema(driver)
            retiredTables.forEach { table ->
                assertEquals(false, getTables(driver).contains(table), "$scenario healed $table")
            }
        }
    }

    // ==================== HELPERS ====================

    companion object {
        private const val EXPECTED_SCHEMA_VERSION = 74L

        /**
         * A database built the way every existing user gets it: minimal v1 schema, each
         * migration to the current version (resilient fallback included), then the post-open
         * heal. Foreign keys stay off, as in production's migration window.
         */
        internal fun upgradedAndHealedDriver(): JdbcSqliteDriver =
            JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { driver ->
                SchemaParityTest().buildSchemaAtVersion(driver, EXPECTED_SCHEMA_VERSION)
                reconcileFullSchema(driver)
            }

        /** Pre-existing gaps (v5 predates MigrationStatements parity). Do not add to this list. */
        private val GRANDFATHERED_UNMIRRORED_SQM_COLUMNS = setOf(
            "v5: userprofile.supabase_user_id",
            "v5: userprofile.subscription_status",
            "v5: userprofile.subscription_expires_at",
            "v5: userprofile.last_auth_at",
        )

        /**
         * Pre-existing columns that the minimal v1 fixture only gains via the heal pass.
         * Do not add to this list: a new column must come from a migration.
         */
        private val GRANDFATHERED_HEAL_ONLY_COLUMNS = setOf(
            "WorkoutSession.safetyFlags", "WorkoutSession.deloadWarningCount",
            "WorkoutSession.romViolationCount", "WorkoutSession.spotterActivations",
            "WorkoutSession.cableCount", "WorkoutSession.profile_id", "PersonalRecord.profile_id",
            "Routine.profile_id", "RoutineExercise.setEchoLevels", "RoutineExercise.warmupSets",
            "RoutineExercise.stallDetectionEnabled", "RoutineExercise.stopAtTop",
            "RoutineExercise.repCountTiming", "TrainingCycle.profile_id", "AssessmentResult.profile_id",
            "ProgressionEvent.profile_id", "StreakHistory.profile_id", "RpgAttributes.profile_id",
        )
        private val CREATE_ACTIVE_RUNTIME_SQL = """
            CREATE TABLE ActiveWorkoutRuntime (
                profile_id TEXT NOT NULL,
                routine_session_id TEXT NOT NULL,
                document_version INTEGER NOT NULL,
                runtime_json TEXT NOT NULL,
                updated_at_epoch_ms INTEGER NOT NULL,
                PRIMARY KEY (profile_id, routine_session_id)
            )
        """.trimIndent()
        private val CANONICAL_UUID_REGEX = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

        /**
         * Transient tables are intermediate artifacts of table-rebuild migrations
         * (e.g., migration 24 creates EarnedBadge_rebuild then renames it).
         * These may survive in the upgrade path if the resilient fallback runs
         * but are never present in a fresh install.
         */
        private val TRANSIENT_SUFFIXES = listOf("_rebuild", "_new", "_temp", "_v10")
    }

    private fun isTransientTable(name: String): Boolean = TRANSIENT_SUFFIXES.any { name.endsWith(it, ignoreCase = true) }

    /**
     * Build the schema at a specific version by starting at v1 and migrating
     * up with resilient fallback.
     */
    private fun buildSchemaAtVersion(driver: SqlDriver, targetVersion: Long) {
        buildMinimalV1Schema(driver)
        if (targetVersion > 1) {
            migrateWithResilience(driver, 1, targetVersion)
        }
    }

    /**
     * Migrate through each version step, falling back to applyMigrationResilient
     * when the standard SQLDelight migration throws (e.g. duplicate column).
     */
    private fun migrateWithResilience(driver: SqlDriver, from: Long, to: Long) {
        for (v in from until to) {
            try {
                PhoenixDatabase.Schema.migrate(driver, v, v + 1)
            } catch (_: Exception) {
                // Keyed by the .sqm file number (the version migrated FROM) — matches
                // the production DriverFactory callers.
                applyMigrationResilient(driver, v.toInt())
            }
        }
    }

    // ── SQLite introspection helpers ────────────────────────────────────

    private fun getTables(driver: SqlDriver): List<String> {
        val tables = mutableListOf<String>()
        driver.executeQuery(
            identifier = null,
            sql = "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'",
            mapper = { cursor ->
                while (cursor.next().value) {
                    tables += cursor.getString(0).orEmpty()
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        return tables
    }

    private fun getColumns(driver: SqlDriver, table: String): Map<String, String> {
        val columns = mutableMapOf<String, String>()
        driver.executeQuery(
            identifier = null,
            sql = "PRAGMA table_info($table)",
            mapper = { cursor ->
                while (cursor.next().value) {
                    val name = cursor.getString(1).orEmpty()
                    val type = cursor.getString(2).orEmpty()
                    columns[name] = type
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        return columns
    }

    private fun getPrimaryKeyColumns(driver: SqlDriver, table: String): List<String> {
        val columns = mutableListOf<Pair<Long, String>>()
        driver.executeQuery(
            null,
            "PRAGMA table_info($table)",
            { cursor ->
                while (cursor.next().value) {
                    val primaryKeyOrder = cursor.getLong(5) ?: 0L
                    if (primaryKeyOrder > 0) {
                        columns += primaryKeyOrder to cursor.getString(1).orEmpty()
                    }
                }
                QueryResult.Value(Unit)
            },
            0,
        )
        return columns.sortedBy { it.first }.map { it.second }
    }

    private fun getNotNullColumns(driver: SqlDriver, table: String): List<String> {
        val columns = mutableListOf<String>()
        driver.executeQuery(
            null,
            "PRAGMA table_info($table)",
            { cursor ->
                while (cursor.next().value) {
                    if (cursor.getLong(3) == 1L) columns += cursor.getString(1).orEmpty()
                }
                QueryResult.Value(Unit)
            },
            0,
        )
        return columns
    }

    private fun getForeignKeyCount(driver: SqlDriver, table: String): Int {
        var count = 0
        driver.executeQuery(
            null,
            "PRAGMA foreign_key_list($table)",
            { cursor ->
                while (cursor.next().value) count++
                QueryResult.Value(Unit)
            },
            0,
        )
        return count
    }

    private fun getUserIndexes(driver: SqlDriver, table: String): List<String> {
        val indexes = mutableListOf<String>()
        driver.executeQuery(
            null,
            "PRAGMA index_list($table)",
            { cursor ->
                while (cursor.next().value) {
                    val name = cursor.getString(1).orEmpty()
                    if (!name.startsWith("sqlite_")) indexes += name
                }
                QueryResult.Value(Unit)
            },
            0,
        )
        return indexes.sorted()
    }

    private fun insertHistoricalCompletedSet(driver: SqlDriver, id: String) {
        driver.execute(null, "INSERT INTO UserProfile(id,name,colorIndex,createdAt,isActive) VALUES('u-$id','U',0,1,1)", 0)
        driver.execute(null, "INSERT INTO Routine(id,name,createdAt) VALUES('r-$id','R',1)", 0)
        driver.execute(null, "INSERT INTO RoutineExercise(id,routineId,exerciseName,exerciseMuscleGroup,orderIndex,weightPerCableKg) VALUES('re-$id','r-$id','Bench','Chest',0,40.0)", 0)
        driver.execute(null, "INSERT INTO WorkoutSession(id,timestamp,mode,targetReps,weightPerCableKg) VALUES('s-$id',1,'OldSchool',10,40.0)", 0)
        driver.execute(
            null,
            """
            INSERT INTO CompletedSet (id, session_id, set_number, set_type, actual_reps, actual_weight_kg, is_pr, completed_at, set_end_reason)
            VALUES ('$id', 's-$id', 0, 'STANDARD', 8, 40.0, 0, 1000, 'TARGET_REPS_REACHED')
            """.trimIndent(),
            0,
        )
    }

    private fun assertActiveRuntimeShape(driver: SqlDriver, scenario: String) {
        assertEquals(
            linkedMapOf(
                "profile_id" to "TEXT",
                "routine_session_id" to "TEXT",
                "document_version" to "INTEGER",
                "runtime_json" to "TEXT",
                "updated_at_epoch_ms" to "INTEGER",
            ),
            getColumns(driver, "ActiveWorkoutRuntime"),
            scenario,
        )
        assertEquals(
            listOf(
                "profile_id",
                "routine_session_id",
                "document_version",
                "runtime_json",
                "updated_at_epoch_ms",
            ),
            getNotNullColumns(driver, "ActiveWorkoutRuntime"),
            scenario,
        )
        assertEquals(
            listOf("profile_id", "routine_session_id"),
            getPrimaryKeyColumns(driver, "ActiveWorkoutRuntime"),
            scenario,
        )
        assertEquals(0, getForeignKeyCount(driver, "ActiveWorkoutRuntime"), scenario)
        assertEquals(emptyList(), getUserIndexes(driver, "ActiveWorkoutRuntime"), scenario)
    }

    private data class PartialMigration44State(
        val name: String,
        val preAppliedSql: List<String>,
        val expectedSuccess: List<Boolean>,
    )

    private fun getIndexes(driver: SqlDriver): List<String> {
        val indexes = mutableListOf<String>()
        driver.executeQuery(
            identifier = null,
            sql = "SELECT name FROM sqlite_master WHERE type = 'index' AND name NOT LIKE 'sqlite_%'",
            mapper = { cursor ->
                while (cursor.next().value) {
                    indexes += cursor.getString(0).orEmpty()
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        return indexes
    }

    /**
     * Index name -> normalised definition: table, key columns in order with DESC/collation,
     * UNIQUE, and any partial-index WHERE clause. Built from PRAGMA index_xinfo so textual
     * differences (IF NOT EXISTS, spacing) do not matter but shape differences do.
     */
    private fun getIndexDefinitions(driver: SqlDriver): Map<String, String> {
        val rows = mutableListOf<Triple<String, String, String?>>()
        driver.executeQuery(
            identifier = null,
            sql = "SELECT name, tbl_name, sql FROM sqlite_master WHERE type = 'index' AND name NOT LIKE 'sqlite_%'",
            mapper = { cursor ->
                while (cursor.next().value) {
                    rows += Triple(cursor.getString(0).orEmpty(), cursor.getString(1).orEmpty(), cursor.getString(2))
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        return rows.associate { (name, table, sql) ->
            val columns = mutableListOf<String>()
            driver.executeQuery(
                identifier = null,
                sql = "PRAGMA index_xinfo('$name')",
                mapper = { cursor ->
                    while (cursor.next().value) {
                        // seqno, cid, name, desc, coll, key
                        if (cursor.getLong(5) != 1L) continue
                        val column = cursor.getString(2) ?: "<expr>"
                        val collation = cursor.getString(4)
                            ?.takeUnless { it.equals("BINARY", ignoreCase = true) }
                            ?.let { " COLLATE $it" }
                            .orEmpty()
                        val desc = if (cursor.getLong(3) == 1L) " DESC" else ""
                        columns += column + collation + desc
                    }
                    QueryResult.Value(Unit)
                },
                parameters = 0,
            )
            val normalised = sql.orEmpty().replace(Regex("""\s+"""), " ").trim()
            val unique = Regex("^CREATE UNIQUE", RegexOption.IGNORE_CASE).containsMatchIn(normalised)
            val where = Regex("""\)\s+WHERE\s+(.*)$""", RegexOption.IGNORE_CASE).find(normalised)
                ?.groupValues?.get(1)?.lowercase()
            name to buildString {
                append("$table(${columns.joinToString(", ")})")
                if (unique) append(" UNIQUE")
                if (where != null) append(" WHERE $where")
            }
        }
    }

    private fun indexDefinitionDiffs(expected: Map<String, String>, actual: Map<String, String>): List<String> =
        expected.mapNotNull { (name, definition) ->
            val found = actual[name] ?: return@mapNotNull null // missing indexes are reported by name
            if (found == definition) null else "index $name: expected $definition but was $found"
        }

    private fun columnExistsInDriver(driver: SqlDriver, table: String, column: String): Boolean {
        val columns = getColumns(driver, table)
        return columns.containsKey(column)
    }

    private fun indexExistsInDriver(driver: SqlDriver, indexName: String): Boolean {
        var exists = false
        driver.executeQuery(
            identifier = null,
            sql = "SELECT name FROM sqlite_master WHERE type = 'index' AND name = '$indexName'",
            mapper = { cursor ->
                exists = cursor.next().value
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        return exists
    }

    /** Returns the first column of the first row as a String, or null when NULL / no row. */
    private fun queryScalar(driver: SqlDriver, sql: String): String? {
        var value: String? = null
        driver.executeQuery(
            identifier = null,
            sql = sql,
            mapper = { cursor ->
                if (cursor.next().value) {
                    value = cursor.getString(0)
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        return value
    }

    private fun countExerciseVideos(driver: SqlDriver, isTutorial: Boolean): Long {
        var count = 0L
        driver.executeQuery(
            identifier = null,
            sql = "SELECT COUNT(*) FROM ExerciseVideo WHERE isTutorial = ${if (isTutorial) 1 else 0}",
            mapper = { cursor ->
                if (cursor.next().value) {
                    count = cursor.getLong(0) ?: 0L
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
        )
        return count
    }

    @Test
    fun `migration 68 deduplicates RpgAttributes and creates unique profile index across generated and fallback paths`() {
        listOf(false, true).forEach { fallback ->
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            buildSchemaAtVersion(driver, 68L)
            reconcileFullSchema(driver)
            driver.execute(null, "DROP INDEX IF EXISTS idx_rpg_attributes_profile", 0)
            driver.execute(null, "CREATE INDEX idx_rpg_attributes_profile ON RpgAttributes(profile_id)", 0)
            driver.execute(
                null,
                """
                INSERT INTO RpgAttributes(id, strength, lastComputed, profile_id)
                VALUES
                    (1, 10, 100, 'p1'),
                    (2, 20, 200, 'p1'),
                    (3, 30, 200, 'p2')
                """.trimIndent(),
                0,
            )

            if (fallback) {
                val results = applyMigrationResilient(driver, 68)
                assertEquals(true, results.all { it.success }, "fallback migration 68")
            } else {
                PhoenixDatabase.Schema.migrate(driver, 68, 69)
            }

            assertEquals("1", queryScalar(driver, "SELECT CAST(COUNT(*) AS TEXT) FROM RpgAttributes WHERE profile_id = 'p1'"))
            assertEquals("2", queryScalar(driver, "SELECT CAST(id AS TEXT) FROM RpgAttributes WHERE profile_id = 'p1'"))
            assertEquals("3", queryScalar(driver, "SELECT CAST(id AS TEXT) FROM RpgAttributes WHERE profile_id = 'p2'"))
            assertEquals(true, indexHasCanonicalShape(driver, manifestIndexes.first { it.name == "idx_rpg_attributes_profile" }))
        }
    }

    @Test
    fun `MigrationStatements 10 fallback preserves RoutineExercise FK parity and drops legacy v3 superset columns`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildSchemaAtVersion(driver, 10L)
        // Re-apply step 10 via resilient fallback directly over a pre-10 schema.
        val fallbackDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        buildMinimalV1Schema(fallbackDriver)
        migrateWithResilience(fallbackDriver, 1L, 10L)
        val results = applyMigrationResilient(fallbackDriver, 10)
        assertEquals(
            emptyList(),
            results.filter { !it.success && !it.recoverable },
            "Migration 10 fallback should have zero non-recoverable failures: $results",
        )
        for (v in 11L until EXPECTED_SCHEMA_VERSION) {
            migrateWithResilience(fallbackDriver, v, v + 1)
        }
        reconcileFullSchema(fallbackDriver)

        val columns = getColumns(fallbackDriver, "RoutineExercise").keys
        assertEquals(false, columns.contains("supersetGroupId"))
        assertEquals(false, columns.contains("supersetOrder"))
        assertEquals(false, columns.contains("supersetRestSeconds"))

        val fkTables = mutableSetOf<String>()
        fallbackDriver.executeQuery(
            null,
            "PRAGMA foreign_key_list(RoutineExercise)",
            { cursor ->
                while (cursor.next().value) {
                    fkTables += cursor.getString(2).orEmpty()
                }
                QueryResult.Value(Unit)
            },
            0,
        )
        assertEquals(setOf("Routine", "Exercise", "Superset"), fkTables)
    }
}

/**
 * Build the original v1 schema -- the 7 tables that existed before any
 * migrations. No foreign keys on RoutineExercise (those came in migration 3).
 */
internal fun buildMinimalV1Schema(
    driver: SqlDriver,
    includeWorkoutSessionRoutineId: Boolean = true,
) {
    driver.execute(
        null,
        """
        CREATE TABLE Exercise (
            id TEXT NOT NULL PRIMARY KEY,
            name TEXT NOT NULL,
            description TEXT NOT NULL DEFAULT '',
            created INTEGER NOT NULL DEFAULT 0,
            muscleGroup TEXT NOT NULL DEFAULT '',
            muscleGroups TEXT NOT NULL DEFAULT '[]',
            muscles TEXT NOT NULL DEFAULT '[]',
            equipment TEXT NOT NULL DEFAULT '',
            movement TEXT NOT NULL DEFAULT '',
            sidedness TEXT NOT NULL DEFAULT '',
            grip TEXT NOT NULL DEFAULT '',
            gripWidth TEXT NOT NULL DEFAULT '',
            minRepRange INTEGER NOT NULL DEFAULT 1,
            popularity INTEGER NOT NULL DEFAULT 0,
            archived INTEGER NOT NULL DEFAULT 0,
            isFavorite INTEGER NOT NULL DEFAULT 0,
            isCustom INTEGER NOT NULL DEFAULT 0,
            timesPerformed INTEGER NOT NULL DEFAULT 0,
            lastPerformed INTEGER,
            aliases TEXT NOT NULL DEFAULT '[]',
            defaultCableConfig TEXT NOT NULL DEFAULT 'DOUBLE'
        )
        """.trimIndent(),
        0,
    )

    driver.execute(
        null,
        """
        CREATE TABLE ExerciseVideo (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            exerciseId TEXT NOT NULL,
            angle TEXT NOT NULL DEFAULT '',
            videoUrl TEXT NOT NULL DEFAULT '',
            thumbnailUrl TEXT NOT NULL DEFAULT '',
            isTutorial INTEGER NOT NULL DEFAULT 0,
            FOREIGN KEY (exerciseId) REFERENCES Exercise(id) ON DELETE CASCADE
        )
        """.trimIndent(),
        0,
    )

    val routineIdColumn = if (includeWorkoutSessionRoutineId) ",\n            routineId TEXT" else ""
    driver.execute(
        null,
        """
        CREATE TABLE WorkoutSession (
            id TEXT NOT NULL PRIMARY KEY,
            timestamp INTEGER NOT NULL,
            mode TEXT NOT NULL,
            targetReps INTEGER NOT NULL,
            weightPerCableKg REAL NOT NULL,
            progressionKg REAL NOT NULL DEFAULT 0.0,
            duration INTEGER NOT NULL DEFAULT 0,
            totalReps INTEGER NOT NULL DEFAULT 0,
            warmupReps INTEGER NOT NULL DEFAULT 0,
            workingReps INTEGER NOT NULL DEFAULT 0,
            isJustLift INTEGER NOT NULL DEFAULT 0,
            stopAtTop INTEGER NOT NULL DEFAULT 0,
            eccentricLoad INTEGER NOT NULL DEFAULT 100,
            echoLevel INTEGER NOT NULL DEFAULT 1,
            exerciseId TEXT,
            exerciseName TEXT,
            routineSessionId TEXT,
            routineName TEXT$routineIdColumn
        )
        """.trimIndent(),
        0,
    )

    driver.execute(
        null,
        """
        CREATE TABLE MetricSample (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            sessionId TEXT NOT NULL,
            timestamp INTEGER NOT NULL,
            position REAL,
            positionB REAL,
            velocity REAL,
            velocityB REAL,
            load REAL,
            loadB REAL,
            power REAL,
            status INTEGER NOT NULL DEFAULT 0,
            FOREIGN KEY (sessionId) REFERENCES WorkoutSession(id) ON DELETE CASCADE
        )
        """.trimIndent(),
        0,
    )

    driver.execute(
        null,
        """
        CREATE TABLE PersonalRecord (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            exerciseId TEXT NOT NULL,
            exerciseName TEXT NOT NULL DEFAULT '',
            weight REAL NOT NULL DEFAULT 0.0,
            reps INTEGER NOT NULL DEFAULT 0,
            oneRepMax REAL NOT NULL DEFAULT 0.0,
            achievedAt INTEGER NOT NULL DEFAULT 0,
            workoutMode TEXT NOT NULL DEFAULT '',
            prType TEXT NOT NULL DEFAULT 'MAX_WEIGHT',
            volume REAL
        )
        """.trimIndent(),
        0,
    )

    driver.execute(
        null,
        """
        CREATE TABLE Routine (
            id TEXT NOT NULL PRIMARY KEY,
            name TEXT NOT NULL,
            description TEXT NOT NULL DEFAULT '',
            createdAt INTEGER NOT NULL DEFAULT 0,
            lastUsed INTEGER,
            useCount INTEGER NOT NULL DEFAULT 0
        )
        """.trimIndent(),
        0,
    )

    // No foreign keys in v1 RoutineExercise
    driver.execute(
        null,
        """
        CREATE TABLE RoutineExercise (
            id TEXT NOT NULL PRIMARY KEY,
            routineId TEXT NOT NULL,
            exerciseName TEXT NOT NULL,
            exerciseMuscleGroup TEXT NOT NULL DEFAULT '',
            exerciseEquipment TEXT NOT NULL DEFAULT '',
            exerciseDefaultCableConfig TEXT NOT NULL DEFAULT 'DOUBLE',
            exerciseId TEXT,
            cableConfig TEXT NOT NULL DEFAULT 'DOUBLE',
            orderIndex INTEGER NOT NULL,
            setReps TEXT NOT NULL DEFAULT '10,10,10',
            weightPerCableKg REAL NOT NULL DEFAULT 0.0,
            setWeights TEXT NOT NULL DEFAULT '',
            mode TEXT NOT NULL DEFAULT 'OldSchool',
            eccentricLoad INTEGER NOT NULL DEFAULT 100,
            echoLevel INTEGER NOT NULL DEFAULT 1,
            progressionKg REAL NOT NULL DEFAULT 0.0,
            restSeconds INTEGER NOT NULL DEFAULT 60,
            duration INTEGER,
            setRestSeconds TEXT NOT NULL DEFAULT '[]',
            perSetRestTime INTEGER NOT NULL DEFAULT 0,
            isAMRAP INTEGER NOT NULL DEFAULT 0
        )
        """.trimIndent(),
        0,
    )

    // Set user_version = 1
    driver.execute(null, "PRAGMA user_version = 1", 0)
}
