package com.devil.phoenixproject.data.local

import app.cash.sqldelight.db.SqlDriver

/**
 * Result of executing a single migration SQL statement during resilient fallback.
 */
internal data class MigrationStatementResult(
    val sql: String,
    val success: Boolean,
    val recoverable: Boolean = true,
    val error: String? = null,
)

/**
 * Execute all SQL statements for a migration version one-by-one, catching
 * "duplicate column" and "already exists" errors that indicate partially
 * applied migrations.
 *
 * This is the common-code replacement for the Android-only `applyMigrationResilient`
 * that was previously in `DriverFactory.android.kt`. Both Android and iOS can now
 * share the same resilient fallback logic.
 */
internal fun applyMigrationResilient(
    driver: SqlDriver,
    version: Int,
): List<MigrationStatementResult> {
    val statements = getMigrationStatements(version)
    return statements.map { sql ->
        try {
            driver.execute(identifier = null, sql = sql, parameters = 0)
            MigrationStatementResult(sql = sql, success = true)
        } catch (e: Exception) {
            val msg = (e.message ?: "").lowercase()
            val isRecoverable = msg.contains("duplicate column") ||
                msg.contains("already exists") ||
                "table .* already exists".toRegex().containsMatchIn(msg)
            MigrationStatementResult(
                sql = sql,
                success = false,
                recoverable = isRecoverable,
                error = e.message,
            )
        }
    }
}

internal fun isMissingSchemaTargetError(message: String?): Boolean {
    val normalized = message.orEmpty().lowercase()
    return normalized.contains("no such column") || normalized.contains("no such table")
}

private fun executeStepAtomic(driver: SqlDriver, stepTo: Long, migrateStep: () -> Unit) {
    val savepoint = "phoenix_migrate_step_$stepTo"
    driver.execute(identifier = null, sql = "SAVEPOINT \"$savepoint\"", parameters = 0)
    try {
        migrateStep()
        driver.execute(identifier = null, sql = "RELEASE \"$savepoint\"", parameters = 0)
    } catch (t: Throwable) {
        runCatching { driver.execute(identifier = null, sql = "ROLLBACK TO \"$savepoint\"", parameters = 0) }
        runCatching { driver.execute(identifier = null, sql = "RELEASE \"$savepoint\"", parameters = 0) }
        throw t
    }
}

internal fun migrateStepWithPreHeal(
    driver: SqlDriver,
    fromVersion: Long,
    stepTo: Long,
    migrateStep: () -> Unit,
    onLog: (String) -> Unit = {},
): List<MigrationStatementResult> {
    try {
        executeStepAtomic(driver, stepTo, migrateStep)
        return emptyList()
    } catch (e: Exception) {
        onLog("Migration $stepTo failed (${e.message?.take(120)}), applying resilient fallback")
        if (isMissingSchemaTargetError(e.message)) {
            val healReport = healSchemaTablesAndColumns(driver)
            if (healReport.hasFailures) {
                throw DatabaseFileMigrationException(
                    DatabaseMigrationFailureCode.TARGET_VALIDATION_FAILED,
                    "Schema pre-heal before migration $stepTo failed: ${healReport.logSummary()}",
                    e,
                )
            }
            try {
                executeStepAtomic(driver, stepTo, migrateStep)
                return emptyList()
            } catch (retryError: Exception) {
                onLog("Migration $stepTo retry after pre-heal failed (${retryError.message?.take(120)}), replaying statements")
            }
        }
        var results = applyMigrationResilient(driver, fromVersion.toInt())
        if (results.any { !it.success && !it.recoverable && isMissingSchemaTargetError(it.error) }) {
            val healReport = healSchemaTablesAndColumns(driver)
            if (healReport.hasFailures) {
                throw DatabaseFileMigrationException(
                    DatabaseMigrationFailureCode.TARGET_VALIDATION_FAILED,
                    "Schema pre-heal during fallback for migration $stepTo failed: ${healReport.logSummary()}",
                    e,
                )
            }
            results = applyMigrationResilient(driver, fromVersion.toInt())
        }
        val failures = results.count { !it.success && !it.recoverable }
        if (failures > 0) {
            onLog("Migration $stepTo had $failures non-recoverable failures")
            throw DatabaseFileMigrationException(
                DatabaseMigrationFailureCode.TARGET_VALIDATION_FAILED,
                "The Phoenix database migration to version $stepTo could not be completed safely.",
                e,
            )
        }
        return results
    }
}

/**
 * Get the SQL statements for a specific migration version.
 *
 * These mirror the .sqm files exactly, split into individual statements so
 * the resilient executor can apply them one-by-one. The key is the .sqm FILE
 * NUMBER — the schema version being migrated FROM (N.sqm migrates N -> N+1).
 * Callers falling back from a failed `Schema.migrate(v, v + 1)` must pass `v`,
 * not `v + 1`. Version 18 is intentionally empty (NOOP).
 */
internal fun getMigrationStatements(version: Int): List<String> = when (version) {
    // Migration 1: Add 1RM column to Exercise
    1 -> listOf(
        "ALTER TABLE Exercise ADD COLUMN one_rep_max_kg REAL DEFAULT NULL",
    )

    // Migration 2: UserProfile table
    2 -> listOf(
        """CREATE TABLE IF NOT EXISTS UserProfile (
            id TEXT PRIMARY KEY NOT NULL,
            name TEXT NOT NULL,
            colorIndex INTEGER NOT NULL DEFAULT 0,
            createdAt INTEGER NOT NULL,
            isActive INTEGER NOT NULL DEFAULT 0
        )""",
    )

    // Migration 3: Superset columns on RoutineExercise
    3 -> listOf(
        "ALTER TABLE RoutineExercise ADD COLUMN supersetGroupId TEXT",
        "ALTER TABLE RoutineExercise ADD COLUMN supersetOrder INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE RoutineExercise ADD COLUMN supersetRestSeconds INTEGER NOT NULL DEFAULT 10",
    )

    // Migration 4: Superset table + RoutineExercise superset columns
    4 -> listOf(
        """CREATE TABLE IF NOT EXISTS Superset (
            id TEXT PRIMARY KEY NOT NULL,
            routineId TEXT NOT NULL,
            name TEXT NOT NULL,
            colorIndex INTEGER NOT NULL DEFAULT 0,
            restBetweenSeconds INTEGER NOT NULL DEFAULT 10,
            orderIndex INTEGER NOT NULL,
            FOREIGN KEY (routineId) REFERENCES Routine(id) ON DELETE CASCADE
        )""",
        "CREATE INDEX IF NOT EXISTS idx_superset_routine ON Superset(routineId)",
        "ALTER TABLE RoutineExercise ADD COLUMN supersetId TEXT",
        "ALTER TABLE RoutineExercise ADD COLUMN orderInSuperset INTEGER NOT NULL DEFAULT 0",
        "CREATE INDEX IF NOT EXISTS idx_routine_exercise_superset ON RoutineExercise(supersetId)",
    )

    // Migration 5: WorkoutSession biomechanics + analytics columns
    5 -> listOf(
        "ALTER TABLE WorkoutSession ADD COLUMN peakForceConcentricA REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN peakForceConcentricB REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN peakForceEccentricA REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN peakForceEccentricB REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN avgForceConcentricA REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN avgForceConcentricB REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN avgForceEccentricA REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN avgForceEccentricB REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN heaviestLiftKg REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN totalVolumeKg REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN estimatedCalories REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN warmupAvgWeightKg REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN workingAvgWeightKg REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN burnoutAvgWeightKg REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN peakWeightKg REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN rpe INTEGER",
    )

    // Migration 6: Training cycle tables + indexes + CycleDay/CycleProgress fallback columns
    6 -> listOf(
        """CREATE TABLE IF NOT EXISTS TrainingCycle (
            id TEXT PRIMARY KEY NOT NULL,
            name TEXT NOT NULL,
            description TEXT,
            created_at INTEGER NOT NULL,
            is_active INTEGER NOT NULL DEFAULT 0,
            profile_id TEXT NOT NULL DEFAULT 'default',
            deletedAt INTEGER,
            template_id TEXT,
            week_number INTEGER NOT NULL DEFAULT 1
        )""",
        """CREATE TABLE IF NOT EXISTS CycleDay (
            id TEXT PRIMARY KEY NOT NULL,
            cycle_id TEXT NOT NULL,
            day_number INTEGER NOT NULL,
            name TEXT,
            routine_id TEXT,
            is_rest_day INTEGER NOT NULL DEFAULT 0,
            echo_level TEXT,
            eccentric_load_percent INTEGER,
            weight_progression_percent REAL,
            rep_modifier INTEGER,
            rest_time_override_seconds INTEGER,
            FOREIGN KEY (cycle_id) REFERENCES TrainingCycle(id) ON DELETE CASCADE,
            FOREIGN KEY (routine_id) REFERENCES Routine(id) ON DELETE SET NULL
        )""",
        """CREATE TABLE IF NOT EXISTS CycleProgress (
            id TEXT PRIMARY KEY NOT NULL,
            cycle_id TEXT NOT NULL UNIQUE,
            current_day_number INTEGER NOT NULL DEFAULT 1,
            last_completed_date INTEGER,
            cycle_start_date INTEGER NOT NULL,
            last_advanced_at INTEGER,
            completed_days TEXT,
            missed_days TEXT,
            rotation_count INTEGER NOT NULL DEFAULT 0,
            FOREIGN KEY (cycle_id) REFERENCES TrainingCycle(id) ON DELETE CASCADE
        )""",
        """CREATE TABLE IF NOT EXISTS CycleProgression (
            cycle_id TEXT PRIMARY KEY NOT NULL,
            frequency_cycles INTEGER NOT NULL DEFAULT 2,
            weight_increase_percent REAL,
            echo_level_increase INTEGER NOT NULL DEFAULT 0,
            eccentric_load_increase_percent INTEGER,
            FOREIGN KEY (cycle_id) REFERENCES TrainingCycle(id) ON DELETE CASCADE
        )""",
        """CREATE TABLE IF NOT EXISTS PlannedSet (
            id TEXT PRIMARY KEY NOT NULL,
            routine_exercise_id TEXT NOT NULL,
            set_number INTEGER NOT NULL,
            set_type TEXT NOT NULL DEFAULT 'STANDARD',
            target_reps INTEGER,
            target_weight_kg REAL,
            target_rpe INTEGER,
            rest_seconds INTEGER,
            FOREIGN KEY (routine_exercise_id) REFERENCES RoutineExercise(id) ON DELETE CASCADE
        )""",
        """CREATE TABLE IF NOT EXISTS CompletedSet (
            id TEXT PRIMARY KEY NOT NULL,
            session_id TEXT NOT NULL,
            planned_set_id TEXT,
            set_number INTEGER NOT NULL,
            set_type TEXT NOT NULL DEFAULT 'STANDARD',
            actual_reps INTEGER NOT NULL,
            actual_weight_kg REAL NOT NULL,
            logged_rpe INTEGER,
            is_pr INTEGER NOT NULL DEFAULT 0,
            completed_at INTEGER NOT NULL,
            FOREIGN KEY (session_id) REFERENCES WorkoutSession(id) ON DELETE CASCADE,
            FOREIGN KEY (planned_set_id) REFERENCES PlannedSet(id) ON DELETE SET NULL
        )""",
        """CREATE TABLE IF NOT EXISTS ProgressionEvent (
            id TEXT PRIMARY KEY NOT NULL,
            exercise_id TEXT NOT NULL,
            suggested_weight_kg REAL NOT NULL,
            previous_weight_kg REAL NOT NULL,
            reason TEXT NOT NULL,
            user_response TEXT,
            actual_weight_kg REAL,
            timestamp INTEGER NOT NULL,
            FOREIGN KEY (exercise_id) REFERENCES Exercise(id) ON DELETE CASCADE
        )""",
        "CREATE INDEX IF NOT EXISTS idx_cycle_day_cycle ON CycleDay(cycle_id)",
        "CREATE INDEX IF NOT EXISTS idx_cycle_progress_cycle ON CycleProgress(cycle_id)",
        "CREATE INDEX IF NOT EXISTS idx_planned_set_exercise ON PlannedSet(routine_exercise_id)",
        "CREATE INDEX IF NOT EXISTS idx_completed_set_session ON CompletedSet(session_id)",
        "CREATE INDEX IF NOT EXISTS idx_progression_exercise ON ProgressionEvent(exercise_id)",
        // Fallback: Add missing columns to CycleDay if table existed without them
        "ALTER TABLE CycleDay ADD COLUMN echo_level TEXT",
        "ALTER TABLE CycleDay ADD COLUMN eccentric_load_percent INTEGER",
        "ALTER TABLE CycleDay ADD COLUMN weight_progression_percent REAL",
        "ALTER TABLE CycleDay ADD COLUMN rep_modifier INTEGER",
        "ALTER TABLE CycleDay ADD COLUMN rest_time_override_seconds INTEGER",
        // Fallback: Add missing columns to CycleProgress if table existed without them
        "ALTER TABLE CycleProgress ADD COLUMN last_advanced_at INTEGER",
        "ALTER TABLE CycleProgress ADD COLUMN completed_days TEXT",
        "ALTER TABLE CycleProgress ADD COLUMN missed_days TEXT",
        "ALTER TABLE CycleProgress ADD COLUMN rotation_count INTEGER NOT NULL DEFAULT 0",
    )

    // Migration 7: PR percentage scaling columns for RoutineExercise
    7 -> listOf(
        "ALTER TABLE RoutineExercise ADD COLUMN usePercentOfPR INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE RoutineExercise ADD COLUMN weightPercentOfPR INTEGER NOT NULL DEFAULT 80",
        "ALTER TABLE RoutineExercise ADD COLUMN prTypeForScaling TEXT NOT NULL DEFAULT 'MAX_WEIGHT'",
        "ALTER TABLE RoutineExercise ADD COLUMN setWeightsPercentOfPR TEXT",
    )

    // Migration 8: Schema healing + index fix + orphan cleanup
    8 -> listOf(
        """CREATE TABLE IF NOT EXISTS Superset (
            id TEXT PRIMARY KEY NOT NULL,
            routineId TEXT NOT NULL,
            name TEXT NOT NULL,
            colorIndex INTEGER NOT NULL DEFAULT 0,
            restBetweenSeconds INTEGER NOT NULL DEFAULT 10,
            orderIndex INTEGER NOT NULL
        )""",
        "UPDATE RoutineExercise SET supersetId = NULL WHERE supersetId = ''",
        "DELETE FROM Superset WHERE id = ''",
        "DROP INDEX IF EXISTS idx_progression_event_exercise",
        "CREATE INDEX IF NOT EXISTS idx_progression_exercise ON ProgressionEvent(exercise_id)",
        "UPDATE RoutineExercise SET supersetId = NULL WHERE supersetId IS NOT NULL AND supersetId NOT IN (SELECT id FROM Superset)",
    )

    // Migration 9: Final orphan cleanup after composite ID regeneration
    9 -> listOf(
        """CREATE TABLE IF NOT EXISTS Superset (
            id TEXT PRIMARY KEY NOT NULL,
            routineId TEXT NOT NULL,
            name TEXT NOT NULL,
            colorIndex INTEGER NOT NULL DEFAULT 0,
            restBetweenSeconds INTEGER NOT NULL DEFAULT 10,
            orderIndex INTEGER NOT NULL
        )""",
        "UPDATE RoutineExercise SET supersetId = NULL WHERE supersetId IS NOT NULL AND supersetId NOT IN (SELECT id FROM Superset)",
    )

    // Migration 10: Comprehensive schema fix with table recreation
    10 -> listOf(
        // Pre-flight columns needed for INSERT...SELECT
        "ALTER TABLE RoutineExercise ADD COLUMN supersetId TEXT",
        "ALTER TABLE RoutineExercise ADD COLUMN orderInSuperset INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE RoutineExercise ADD COLUMN usePercentOfPR INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE RoutineExercise ADD COLUMN weightPercentOfPR INTEGER NOT NULL DEFAULT 80",
        "ALTER TABLE RoutineExercise ADD COLUMN prTypeForScaling TEXT NOT NULL DEFAULT 'MAX_WEIGHT'",
        "ALTER TABLE RoutineExercise ADD COLUMN setWeightsPercentOfPR TEXT",
        // Cleanup temp tables
        "DROP TABLE IF EXISTS RoutineExercise_new",
        "DROP TABLE IF EXISTS RoutineExercise_v10",
        "DROP TABLE IF EXISTS PlannedSet_temp",
        "DROP TABLE IF EXISTS CompletedSet_temp",
        "DROP TABLE IF EXISTS CycleDay_temp",
        "DROP TABLE IF EXISTS CycleProgress_temp",
        // Ensure Superset exists
        """CREATE TABLE IF NOT EXISTS Superset (
            id TEXT PRIMARY KEY NOT NULL,
            routineId TEXT NOT NULL,
            name TEXT NOT NULL,
            colorIndex INTEGER NOT NULL DEFAULT 0,
            restBetweenSeconds INTEGER NOT NULL DEFAULT 10,
            orderIndex INTEGER NOT NULL,
            FOREIGN KEY (routineId) REFERENCES Routine(id) ON DELETE CASCADE
        )""",
        "CREATE INDEX IF NOT EXISTS idx_superset_routine ON Superset(routineId)",
        // Ensure TrainingCycle tables exist
        """CREATE TABLE IF NOT EXISTS TrainingCycle (
            id TEXT PRIMARY KEY NOT NULL,
            name TEXT NOT NULL,
            description TEXT,
            created_at INTEGER NOT NULL,
            is_active INTEGER NOT NULL DEFAULT 0,
            profile_id TEXT NOT NULL DEFAULT 'default',
            deletedAt INTEGER,
            template_id TEXT,
            week_number INTEGER NOT NULL DEFAULT 1
        )""",
        """CREATE TABLE IF NOT EXISTS CycleDay (
            id TEXT PRIMARY KEY NOT NULL,
            cycle_id TEXT NOT NULL,
            day_number INTEGER NOT NULL,
            name TEXT,
            routine_id TEXT,
            is_rest_day INTEGER NOT NULL DEFAULT 0,
            echo_level TEXT,
            eccentric_load_percent INTEGER,
            weight_progression_percent REAL,
            rep_modifier INTEGER,
            rest_time_override_seconds INTEGER,
            FOREIGN KEY (cycle_id) REFERENCES TrainingCycle(id) ON DELETE CASCADE,
            FOREIGN KEY (routine_id) REFERENCES Routine(id) ON DELETE SET NULL
        )""",
        """CREATE TABLE IF NOT EXISTS CycleProgress (
            id TEXT PRIMARY KEY NOT NULL,
            cycle_id TEXT NOT NULL UNIQUE,
            current_day_number INTEGER NOT NULL DEFAULT 1,
            last_completed_date INTEGER,
            cycle_start_date INTEGER NOT NULL,
            last_advanced_at INTEGER,
            completed_days TEXT,
            missed_days TEXT,
            rotation_count INTEGER NOT NULL DEFAULT 0,
            FOREIGN KEY (cycle_id) REFERENCES TrainingCycle(id) ON DELETE CASCADE
        )""",
        """CREATE TABLE IF NOT EXISTS CycleProgression (
            cycle_id TEXT PRIMARY KEY NOT NULL,
            frequency_cycles INTEGER NOT NULL DEFAULT 2,
            weight_increase_percent REAL,
            echo_level_increase INTEGER NOT NULL DEFAULT 0,
            eccentric_load_increase_percent INTEGER,
            FOREIGN KEY (cycle_id) REFERENCES TrainingCycle(id) ON DELETE CASCADE
        )""",
        // Rebuild RoutineExercise with FKs (via PlannedSet_temp and CompletedSet_temp so child FKs don't block DROP TABLE RoutineExercise)
        """CREATE TABLE PlannedSet_temp (
            id TEXT PRIMARY KEY NOT NULL,
            routine_exercise_id TEXT NOT NULL,
            set_number INTEGER NOT NULL,
            set_type TEXT NOT NULL DEFAULT 'STANDARD',
            target_reps INTEGER,
            target_weight_kg REAL,
            target_rpe INTEGER,
            rest_seconds INTEGER
        )""",
        """CREATE TABLE IF NOT EXISTS PlannedSet (
            id TEXT PRIMARY KEY NOT NULL,
            routine_exercise_id TEXT NOT NULL,
            set_number INTEGER NOT NULL,
            set_type TEXT NOT NULL DEFAULT 'STANDARD',
            target_reps INTEGER,
            target_weight_kg REAL,
            target_rpe INTEGER,
            rest_seconds INTEGER
        )""",
        """INSERT OR IGNORE INTO PlannedSet_temp (id, routine_exercise_id, set_number, set_type, target_reps, target_weight_kg, target_rpe, rest_seconds)
        SELECT id, routine_exercise_id, set_number, COALESCE(set_type, 'STANDARD'), target_reps, target_weight_kg, target_rpe, rest_seconds
        FROM PlannedSet""",
        "DROP TABLE IF EXISTS PlannedSet",
        """CREATE TABLE CompletedSet_temp (
            id TEXT PRIMARY KEY NOT NULL,
            session_id TEXT NOT NULL,
            planned_set_id TEXT,
            set_number INTEGER NOT NULL,
            set_type TEXT NOT NULL DEFAULT 'STANDARD',
            actual_reps INTEGER NOT NULL,
            actual_weight_kg REAL NOT NULL,
            logged_rpe INTEGER,
            is_pr INTEGER NOT NULL DEFAULT 0,
            completed_at INTEGER NOT NULL
        )""",
        """CREATE TABLE IF NOT EXISTS CompletedSet (
            id TEXT PRIMARY KEY NOT NULL,
            session_id TEXT NOT NULL,
            planned_set_id TEXT,
            set_number INTEGER NOT NULL,
            set_type TEXT NOT NULL DEFAULT 'STANDARD',
            actual_reps INTEGER NOT NULL,
            actual_weight_kg REAL NOT NULL,
            logged_rpe INTEGER,
            is_pr INTEGER NOT NULL DEFAULT 0,
            completed_at INTEGER NOT NULL
        )""",
        """INSERT OR IGNORE INTO CompletedSet_temp (id, session_id, planned_set_id, set_number, set_type, actual_reps, actual_weight_kg, logged_rpe, is_pr, completed_at)
        SELECT id, session_id, planned_set_id, set_number, COALESCE(set_type, 'STANDARD'), actual_reps, actual_weight_kg, logged_rpe, COALESCE(is_pr, 0), completed_at
        FROM CompletedSet""",
        "DROP TABLE IF EXISTS CompletedSet",
        """CREATE TABLE RoutineExercise_v10 (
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
            isAMRAP INTEGER NOT NULL DEFAULT 0,
            supersetId TEXT,
            orderInSuperset INTEGER NOT NULL DEFAULT 0,
            usePercentOfPR INTEGER NOT NULL DEFAULT 0,
            weightPercentOfPR INTEGER NOT NULL DEFAULT 80,
            prTypeForScaling TEXT NOT NULL DEFAULT 'MAX_WEIGHT',
            setWeightsPercentOfPR TEXT,
            FOREIGN KEY (routineId) REFERENCES Routine(id) ON DELETE CASCADE,
            FOREIGN KEY (exerciseId) REFERENCES Exercise(id) ON DELETE SET NULL,
            FOREIGN KEY (supersetId) REFERENCES Superset(id) ON DELETE SET NULL
        )""",
        """INSERT INTO RoutineExercise_v10 (
            id, routineId, exerciseName, exerciseMuscleGroup, exerciseEquipment,
            exerciseDefaultCableConfig, exerciseId, cableConfig, orderIndex, setReps,
            weightPerCableKg, setWeights, mode, eccentricLoad, echoLevel, progressionKg,
            restSeconds, duration, setRestSeconds, perSetRestTime, isAMRAP,
            supersetId, orderInSuperset,
            usePercentOfPR, weightPercentOfPR, prTypeForScaling, setWeightsPercentOfPR
        )
        SELECT
            id, routineId, exerciseName,
            COALESCE(exerciseMuscleGroup, ''), COALESCE(exerciseEquipment, ''),
            COALESCE(exerciseDefaultCableConfig, 'DOUBLE'),
            CASE WHEN exerciseId IN (SELECT id FROM Exercise) THEN exerciseId ELSE NULL END,
            COALESCE(cableConfig, 'DOUBLE'), orderIndex, COALESCE(setReps, '10,10,10'),
            COALESCE(weightPerCableKg, 0.0), COALESCE(setWeights, ''),
            COALESCE(mode, 'OldSchool'), COALESCE(eccentricLoad, 100),
            COALESCE(echoLevel, 1), COALESCE(progressionKg, 0.0),
            COALESCE(restSeconds, 60), duration, COALESCE(setRestSeconds, '[]'),
            COALESCE(perSetRestTime, 0), COALESCE(isAMRAP, 0),
            CASE WHEN supersetId IN (SELECT id FROM Superset) THEN supersetId ELSE NULL END,
            COALESCE(orderInSuperset, 0),
            COALESCE(usePercentOfPR, 0),
            COALESCE(weightPercentOfPR, 80),
            COALESCE(prTypeForScaling, 'MAX_WEIGHT'),
            setWeightsPercentOfPR
        FROM RoutineExercise
        WHERE routineId IN (SELECT id FROM Routine)""",
        "DROP TABLE RoutineExercise",
        "ALTER TABLE RoutineExercise_v10 RENAME TO RoutineExercise",
        "CREATE INDEX IF NOT EXISTS idx_routine_exercise_routine ON RoutineExercise(routineId)",
        "CREATE INDEX IF NOT EXISTS idx_routine_exercise_superset ON RoutineExercise(supersetId)",
        """CREATE TABLE PlannedSet (
            id TEXT PRIMARY KEY NOT NULL,
            routine_exercise_id TEXT NOT NULL,
            set_number INTEGER NOT NULL,
            set_type TEXT NOT NULL DEFAULT 'STANDARD',
            target_reps INTEGER,
            target_weight_kg REAL,
            target_rpe INTEGER,
            rest_seconds INTEGER,
            FOREIGN KEY (routine_exercise_id) REFERENCES RoutineExercise(id) ON DELETE CASCADE
        )""",
        """INSERT OR IGNORE INTO PlannedSet (id, routine_exercise_id, set_number, set_type, target_reps, target_weight_kg, target_rpe, rest_seconds)
        SELECT id, routine_exercise_id, set_number, set_type, target_reps, target_weight_kg, target_rpe, rest_seconds
        FROM PlannedSet_temp WHERE routine_exercise_id IN (SELECT id FROM RoutineExercise)""",
        "DROP TABLE PlannedSet_temp",
        "CREATE INDEX IF NOT EXISTS idx_planned_set_exercise ON PlannedSet(routine_exercise_id)",
        """CREATE TABLE CompletedSet (
            id TEXT PRIMARY KEY NOT NULL,
            session_id TEXT NOT NULL,
            planned_set_id TEXT,
            set_number INTEGER NOT NULL,
            set_type TEXT NOT NULL DEFAULT 'STANDARD',
            actual_reps INTEGER NOT NULL,
            actual_weight_kg REAL NOT NULL,
            logged_rpe INTEGER,
            is_pr INTEGER NOT NULL DEFAULT 0,
            completed_at INTEGER NOT NULL,
            FOREIGN KEY (session_id) REFERENCES WorkoutSession(id) ON DELETE CASCADE,
            FOREIGN KEY (planned_set_id) REFERENCES PlannedSet(id) ON DELETE SET NULL
        )""",
        """INSERT OR IGNORE INTO CompletedSet (id, session_id, planned_set_id, set_number, set_type, actual_reps, actual_weight_kg, logged_rpe, is_pr, completed_at)
        SELECT id, session_id, planned_set_id, set_number, set_type, actual_reps, actual_weight_kg, logged_rpe, is_pr, completed_at
        FROM CompletedSet_temp WHERE session_id IN (SELECT id FROM WorkoutSession)""",
        "DROP TABLE CompletedSet_temp",
        "CREATE INDEX IF NOT EXISTS idx_completed_set_session ON CompletedSet(session_id)",
        // Create remaining indexes
        "CREATE INDEX IF NOT EXISTS idx_cycle_day_cycle ON CycleDay(cycle_id)",
        "CREATE INDEX IF NOT EXISTS idx_cycle_progress_cycle ON CycleProgress(cycle_id)",
        // Cleanup orphaned references
        "UPDATE RoutineExercise SET supersetId = NULL WHERE supersetId IS NOT NULL AND supersetId NOT IN (SELECT id FROM Superset)",
    )

    // Migration 11: Sync columns on multiple tables
    11 -> listOf(
        "ALTER TABLE WorkoutSession ADD COLUMN updatedAt INTEGER",
        "ALTER TABLE WorkoutSession ADD COLUMN serverId TEXT",
        "ALTER TABLE WorkoutSession ADD COLUMN deletedAt INTEGER",
        "ALTER TABLE PersonalRecord ADD COLUMN updatedAt INTEGER",
        "ALTER TABLE PersonalRecord ADD COLUMN serverId TEXT",
        "ALTER TABLE PersonalRecord ADD COLUMN deletedAt INTEGER",
        "ALTER TABLE Routine ADD COLUMN updatedAt INTEGER",
        "ALTER TABLE Routine ADD COLUMN serverId TEXT",
        "ALTER TABLE Routine ADD COLUMN deletedAt INTEGER",
        "ALTER TABLE Exercise ADD COLUMN updatedAt INTEGER",
        "ALTER TABLE Exercise ADD COLUMN serverId TEXT",
        "ALTER TABLE Exercise ADD COLUMN deletedAt INTEGER",
        "ALTER TABLE EarnedBadge ADD COLUMN updatedAt INTEGER",
        "ALTER TABLE EarnedBadge ADD COLUMN serverId TEXT",
        "ALTER TABLE EarnedBadge ADD COLUMN deletedAt INTEGER",
        "ALTER TABLE GamificationStats ADD COLUMN updatedAt INTEGER",
        "ALTER TABLE GamificationStats ADD COLUMN serverId TEXT",
    )

    // Migration 12: RepMetric table + routineId column on WorkoutSession
    12 -> listOf(
        """CREATE TABLE IF NOT EXISTS RepMetric (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            sessionId TEXT NOT NULL,
            repNumber INTEGER NOT NULL,
            isWarmup INTEGER NOT NULL DEFAULT 0,
            startTimestamp INTEGER NOT NULL,
            endTimestamp INTEGER NOT NULL,
            durationMs INTEGER NOT NULL,
            concentricDurationMs INTEGER NOT NULL,
            concentricPositions TEXT NOT NULL,
            concentricLoadsA TEXT NOT NULL,
            concentricLoadsB TEXT NOT NULL,
            concentricVelocities TEXT NOT NULL,
            concentricTimestamps TEXT NOT NULL,
            eccentricDurationMs INTEGER NOT NULL,
            eccentricPositions TEXT NOT NULL,
            eccentricLoadsA TEXT NOT NULL,
            eccentricLoadsB TEXT NOT NULL,
            eccentricVelocities TEXT NOT NULL,
            eccentricTimestamps TEXT NOT NULL,
            peakForceA REAL NOT NULL,
            peakForceB REAL NOT NULL,
            avgForceConcentricA REAL NOT NULL,
            avgForceConcentricB REAL NOT NULL,
            avgForceEccentricA REAL NOT NULL,
            avgForceEccentricB REAL NOT NULL,
            peakVelocity REAL NOT NULL,
            avgVelocityConcentric REAL NOT NULL,
            avgVelocityEccentric REAL NOT NULL,
            rangeOfMotionMm REAL NOT NULL,
            peakPowerWatts REAL NOT NULL,
            avgPowerWatts REAL NOT NULL,
            updatedAt INTEGER,
            serverId TEXT,
            FOREIGN KEY (sessionId) REFERENCES WorkoutSession(id) ON DELETE CASCADE
        )""",
        "CREATE INDEX IF NOT EXISTS idx_rep_metric_session ON RepMetric(sessionId)",
        "CREATE INDEX IF NOT EXISTS idx_rep_metric_session_rep ON RepMetric(sessionId, repNumber)",
        "ALTER TABLE WorkoutSession ADD COLUMN routineId TEXT",
    )

    // Migration 13: MetricSample performance index
    13 -> listOf(
        "CREATE INDEX IF NOT EXISTS idx_metric_sample_session ON MetricSample(sessionId)",
    )

    // Migration 14: ExerciseSignature and AssessmentResult tables
    14 -> listOf(
        """CREATE TABLE IF NOT EXISTS ExerciseSignature (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            exerciseId TEXT NOT NULL,
            romMm REAL NOT NULL,
            durationMs INTEGER NOT NULL,
            symmetryRatio REAL NOT NULL,
            velocityProfile TEXT NOT NULL,
            cableConfig TEXT NOT NULL,
            sampleCount INTEGER NOT NULL DEFAULT 1,
            confidence REAL NOT NULL DEFAULT 0.0,
            createdAt INTEGER NOT NULL,
            updatedAt INTEGER NOT NULL,
            FOREIGN KEY (exerciseId) REFERENCES Exercise(id) ON DELETE CASCADE
        )""",
        "CREATE INDEX IF NOT EXISTS idx_exercise_signature_exercise ON ExerciseSignature(exerciseId)",
        """CREATE TABLE IF NOT EXISTS AssessmentResult (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            exerciseId TEXT NOT NULL,
            estimatedOneRepMaxKg REAL NOT NULL,
            loadVelocityData TEXT NOT NULL,
            assessmentSessionId TEXT,
            userOverrideKg REAL,
            createdAt INTEGER NOT NULL,
            FOREIGN KEY (exerciseId) REFERENCES Exercise(id) ON DELETE CASCADE,
            FOREIGN KEY (assessmentSessionId) REFERENCES WorkoutSession(id) ON DELETE SET NULL
        )""",
        "CREATE INDEX IF NOT EXISTS idx_assessment_result_exercise ON AssessmentResult(exerciseId)",
    )

    // Migration 15: RepBiomechanics table + WorkoutSession summary columns
    15 -> listOf(
        """CREATE TABLE IF NOT EXISTS RepBiomechanics (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            sessionId TEXT NOT NULL,
            repNumber INTEGER NOT NULL,
            mcvMmS REAL NOT NULL,
            peakVelocityMmS REAL NOT NULL,
            velocityZone TEXT NOT NULL,
            velocityLossPercent REAL,
            estimatedRepsRemaining INTEGER,
            shouldStopSet INTEGER NOT NULL DEFAULT 0,
            normalizedForceN TEXT NOT NULL,
            normalizedPositionPct TEXT NOT NULL,
            stickingPointPct REAL,
            strengthProfile TEXT NOT NULL,
            asymmetryPercent REAL NOT NULL,
            dominantSide TEXT NOT NULL,
            avgLoadA REAL NOT NULL,
            avgLoadB REAL NOT NULL,
            timestamp INTEGER NOT NULL,
            FOREIGN KEY (sessionId) REFERENCES WorkoutSession(id) ON DELETE CASCADE
        )""",
        "CREATE INDEX IF NOT EXISTS idx_rep_biomechanics_session ON RepBiomechanics(sessionId)",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_rep_biomechanics_session_rep ON RepBiomechanics(sessionId, repNumber)",
        "ALTER TABLE WorkoutSession ADD COLUMN avgMcvMmS REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN avgAsymmetryPercent REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN totalVelocityLossPercent REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN dominantSide TEXT",
        "ALTER TABLE WorkoutSession ADD COLUMN strengthProfile TEXT",
    )

    // Migration 16: Form Check score persistence
    16 -> listOf(
        "ALTER TABLE WorkoutSession ADD COLUMN formScore INTEGER",
    )

    // Migration 17: RPG Attributes table
    17 -> listOf(
        """CREATE TABLE IF NOT EXISTS RpgAttributes (
            id INTEGER PRIMARY KEY DEFAULT 1,
            strength INTEGER NOT NULL DEFAULT 0,
            power INTEGER NOT NULL DEFAULT 0,
            stamina INTEGER NOT NULL DEFAULT 0,
            consistency INTEGER NOT NULL DEFAULT 0,
            mastery INTEGER NOT NULL DEFAULT 0,
            characterClass TEXT NOT NULL DEFAULT 'Phoenix',
            lastComputed INTEGER NOT NULL DEFAULT 0
        )""",
    )

    // Migration 18: NOOP (columns healed outside numbered migrations)
    18 -> emptyList()

    // Migration 19: Phase-specific PR tracking
    19 -> listOf(
        "ALTER TABLE PersonalRecord ADD COLUMN phase TEXT NOT NULL DEFAULT 'COMBINED'",
        "DROP INDEX IF EXISTS idx_pr_unique",
        """
        DELETE FROM PersonalRecord
        WHERE id IN (
            SELECT duplicate.id
            FROM PersonalRecord AS duplicate
            WHERE EXISTS (
                SELECT 1
                FROM PersonalRecord AS keeper
                WHERE keeper.exerciseId = duplicate.exerciseId
                  AND keeper.workoutMode = duplicate.workoutMode
                  AND keeper.prType = duplicate.prType
                  AND keeper.phase = duplicate.phase
                  AND (
                      keeper.achievedAt > duplicate.achievedAt
                      OR (keeper.achievedAt = duplicate.achievedAt AND keeper.id > duplicate.id)
                  )
            )
        )
        """.trimIndent(),
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_pr_unique ON PersonalRecord(exerciseId, workoutMode, prType, phase)",
    )

    // Migration 20: Performance index on WorkoutSession.timestamp
    20 -> listOf(
        "CREATE INDEX IF NOT EXISTS idx_workout_session_timestamp ON WorkoutSession(timestamp)",
    )

    // Migration 21: profile_id indexes + PR unique index update
    21 -> listOf(
        "CREATE INDEX IF NOT EXISTS idx_session_profile ON WorkoutSession(profile_id)",
        "CREATE INDEX IF NOT EXISTS idx_pr_profile ON PersonalRecord(profile_id)",
        "CREATE INDEX IF NOT EXISTS idx_routine_profile ON Routine(profile_id)",
        "CREATE INDEX IF NOT EXISTS idx_cycle_profile ON TrainingCycle(profile_id)",
        "CREATE INDEX IF NOT EXISTS idx_assessment_profile ON AssessmentResult(profile_id)",
        "CREATE INDEX IF NOT EXISTS idx_progression_profile ON ProgressionEvent(profile_id)",
        "DROP INDEX IF EXISTS idx_pr_unique",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_pr_unique ON PersonalRecord(exerciseId, workoutMode, prType, phase, profile_id)",
    )

    // Migration 22: Gamification table profile_id indexes
    22 -> listOf(
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_earned_badge_profile ON EarnedBadge(badgeId, profile_id)",
        "CREATE INDEX IF NOT EXISTS idx_streak_history_profile ON StreakHistory(profile_id)",
        "CREATE INDEX IF NOT EXISTS idx_rpg_attributes_profile ON RpgAttributes(profile_id)",
        "CREATE INDEX IF NOT EXISTS idx_gamification_stats_profile ON GamificationStats(profile_id)",
    )

    // Migration 23: ExternalActivity + IntegrationStatus tables for third-party integrations
    23 -> listOf(
        """CREATE TABLE IF NOT EXISTS ExternalActivity (
            id TEXT NOT NULL PRIMARY KEY,
            externalId TEXT NOT NULL,
            provider TEXT NOT NULL,
            name TEXT NOT NULL,
            activityType TEXT NOT NULL DEFAULT 'strength',
            startedAt INTEGER NOT NULL,
            durationSeconds INTEGER NOT NULL DEFAULT 0,
            distanceMeters REAL,
            calories INTEGER,
            avgHeartRate INTEGER,
            maxHeartRate INTEGER,
            elevationGainMeters REAL,
            rawData TEXT,
            syncedAt INTEGER NOT NULL,
            profileId TEXT NOT NULL DEFAULT 'default',
            needsSync INTEGER NOT NULL DEFAULT 1
        )""",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_external_activity_dedup ON ExternalActivity(externalId, provider)",
        "CREATE INDEX IF NOT EXISTS idx_external_activity_profile ON ExternalActivity(profileId)",
        "CREATE INDEX IF NOT EXISTS idx_external_activity_provider ON ExternalActivity(provider)",
        "CREATE INDEX IF NOT EXISTS idx_external_activity_started ON ExternalActivity(startedAt DESC)",
        """CREATE TABLE IF NOT EXISTS IntegrationStatus (
            provider TEXT NOT NULL,
            status TEXT NOT NULL DEFAULT 'disconnected',
            lastSyncAt INTEGER,
            errorMessage TEXT,
            profileId TEXT NOT NULL DEFAULT 'default',
            PRIMARY KEY(provider, profileId)
        )""",
    )

    // Migration 24: Rebuild EarnedBadge to remove legacy inline UNIQUE(badgeId) constraint
    24 -> listOf(
        """CREATE TABLE IF NOT EXISTS EarnedBadge_rebuild (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            badgeId TEXT NOT NULL,
            earnedAt INTEGER NOT NULL,
            celebratedAt INTEGER,
            updatedAt INTEGER,
            serverId TEXT,
            deletedAt INTEGER,
            profile_id TEXT NOT NULL DEFAULT 'default'
        )""",
        """INSERT OR IGNORE INTO EarnedBadge_rebuild (id, badgeId, earnedAt, celebratedAt, updatedAt, serverId, deletedAt, profile_id)
SELECT id, badgeId, earnedAt, celebratedAt, updatedAt, serverId, deletedAt, profile_id
FROM EarnedBadge""",
        "DROP TABLE IF EXISTS EarnedBadge",
        "ALTER TABLE EarnedBadge_rebuild RENAME TO EarnedBadge",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_earned_badge_profile ON EarnedBadge(badgeId, profile_id)",
    )

    // Migration 25: Deduplicate GamificationStats rows and enforce one-row-per-profile
    25 -> listOf(
        "DROP INDEX IF EXISTS idx_gamification_stats_profile",
        """CREATE TABLE IF NOT EXISTS GamificationStats_rebuild (
            id INTEGER PRIMARY KEY,
            totalWorkouts INTEGER NOT NULL DEFAULT 0,
            totalReps INTEGER NOT NULL DEFAULT 0,
            totalVolumeKg INTEGER NOT NULL DEFAULT 0,
            longestStreak INTEGER NOT NULL DEFAULT 0,
            currentStreak INTEGER NOT NULL DEFAULT 0,
            uniqueExercisesUsed INTEGER NOT NULL DEFAULT 0,
            prsAchieved INTEGER NOT NULL DEFAULT 0,
            lastWorkoutDate INTEGER,
            streakStartDate INTEGER,
            lastUpdated INTEGER NOT NULL,
            updatedAt INTEGER,
            serverId TEXT,
            profile_id TEXT NOT NULL DEFAULT 'default'
        )""",
        """INSERT INTO GamificationStats_rebuild (
            id,
            totalWorkouts,
            totalReps,
            totalVolumeKg,
            longestStreak,
            currentStreak,
            uniqueExercisesUsed,
            prsAchieved,
            lastWorkoutDate,
            streakStartDate,
            lastUpdated,
            updatedAt,
            serverId,
            profile_id
        )
SELECT
    gs.id,
    gs.totalWorkouts,
    gs.totalReps,
    gs.totalVolumeKg,
    gs.longestStreak,
    gs.currentStreak,
    gs.uniqueExercisesUsed,
    gs.prsAchieved,
    gs.lastWorkoutDate,
    gs.streakStartDate,
    gs.lastUpdated,
    gs.updatedAt,
    gs.serverId,
    gs.profile_id
FROM GamificationStats gs
WHERE gs.rowid = (
    SELECT candidate.rowid
    FROM GamificationStats candidate
    WHERE candidate.profile_id = gs.profile_id
    ORDER BY COALESCE(candidate.lastUpdated, 0) DESC, COALESCE(candidate.updatedAt, 0) DESC, candidate.id DESC
    LIMIT 1
)""",
        "DROP TABLE IF EXISTS GamificationStats",
        "ALTER TABLE GamificationStats_rebuild RENAME TO GamificationStats",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_gamification_stats_profile ON GamificationStats(profile_id)",
    )

    // Migration 26: SessionNotes side-table (Phase 3.5 — session-level notes persistence)
    26 -> listOf(
        """CREATE TABLE IF NOT EXISTS SessionNotes (
            routineSessionId TEXT NOT NULL PRIMARY KEY,
            notes TEXT,
            updatedAt INTEGER
        )""",
        "CREATE INDEX IF NOT EXISTS idx_session_notes_updated_at ON SessionNotes(updatedAt)",
    )

    // Migration 27: Routine Groups + TrainingCycle soft-delete
    27 -> listOf(
        """CREATE TABLE IF NOT EXISTS RoutineGroup (
            id TEXT PRIMARY KEY NOT NULL,
            name TEXT NOT NULL,
            orderIndex INTEGER NOT NULL DEFAULT 0,
            createdAt INTEGER NOT NULL,
            profile_id TEXT NOT NULL DEFAULT 'default'
        )""",
        "CREATE INDEX IF NOT EXISTS idx_routine_group_profile ON RoutineGroup(profile_id)",
        "ALTER TABLE Routine ADD COLUMN groupId TEXT REFERENCES RoutineGroup(id) ON DELETE SET NULL",
        "ALTER TABLE TrainingCycle ADD COLUMN deletedAt INTEGER",
    )

    // Migration 28: Cable-aware PersonalRecord weight display
    28 -> listOf(
        "ALTER TABLE PersonalRecord ADD COLUMN cable_count INTEGER",
    )

    // Migration 29: Equipment-aware weight display
    29 -> listOf(
        "ALTER TABLE WorkoutSession ADD COLUMN display_multiplier INTEGER",
    )

    // Migration 30: Exercise display name
    30 -> listOf(
        "ALTER TABLE Exercise ADD COLUMN displayName TEXT",
    )

    // Migration 31: Expanded mobile integration entities
    31 -> listOf(
        "ALTER TABLE ExternalActivity ADD COLUMN deletedAt INTEGER",
        "DROP INDEX IF EXISTS idx_external_activity_dedup",
        """
        DELETE FROM ExternalActivity
        WHERE id IN (
            SELECT duplicate.id
            FROM ExternalActivity AS duplicate
            WHERE EXISTS (
                SELECT 1
                FROM ExternalActivity AS keeper
                WHERE keeper.provider = duplicate.provider
                  AND keeper.externalId = duplicate.externalId
                  AND keeper.profileId = duplicate.profileId
                  AND (
                      keeper.syncedAt > duplicate.syncedAt
                      OR (
                          keeper.syncedAt = duplicate.syncedAt
                          AND keeper.startedAt > duplicate.startedAt
                      )
                      OR (
                          keeper.syncedAt = duplicate.syncedAt
                          AND keeper.startedAt = duplicate.startedAt
                          AND keeper.id > duplicate.id
                      )
                  )
            )
        )
        """.trimIndent(),
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_external_activity_dedup ON ExternalActivity(provider, externalId, profileId)",
        """CREATE TABLE IF NOT EXISTS ExternalRoutine (
            id TEXT NOT NULL PRIMARY KEY,
            externalId TEXT NOT NULL,
            provider TEXT NOT NULL,
            title TEXT NOT NULL,
            folderExternalId TEXT,
            folderName TEXT,
            updatedAt INTEGER,
            syncedAt INTEGER NOT NULL,
            rawData TEXT,
            profileId TEXT NOT NULL DEFAULT 'default',
            needsSync INTEGER NOT NULL DEFAULT 0,
            deletedAt INTEGER
        )""",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_external_routine_dedup ON ExternalRoutine(provider, externalId, profileId)",
        "CREATE INDEX IF NOT EXISTS idx_external_routine_profile_provider ON ExternalRoutine(profileId, provider)",
        "CREATE INDEX IF NOT EXISTS idx_external_routine_folder ON ExternalRoutine(profileId, provider, folderExternalId)",
        "CREATE INDEX IF NOT EXISTS idx_external_routine_updated ON ExternalRoutine(updatedAt DESC)",
        """CREATE TABLE IF NOT EXISTS ExternalRoutineExercise (
            id TEXT NOT NULL PRIMARY KEY,
            externalRoutineId TEXT NOT NULL REFERENCES ExternalRoutine(id) ON DELETE CASCADE,
            externalExerciseTemplateId TEXT,
            title TEXT NOT NULL,
            exerciseType TEXT,
            primaryMuscleGroups TEXT NOT NULL DEFAULT '',
            secondaryMuscleGroups TEXT NOT NULL DEFAULT '',
            orderIndex INTEGER NOT NULL DEFAULT 0,
            rawData TEXT
        )""",
        "CREATE INDEX IF NOT EXISTS idx_external_routine_exercise_routine ON ExternalRoutineExercise(externalRoutineId)",
        "CREATE INDEX IF NOT EXISTS idx_external_routine_exercise_template ON ExternalRoutineExercise(externalExerciseTemplateId)",
        """CREATE TABLE IF NOT EXISTS ExternalRoutineSet (
            id TEXT NOT NULL PRIMARY KEY,
            externalRoutineExerciseId TEXT NOT NULL REFERENCES ExternalRoutineExercise(id) ON DELETE CASCADE,
            setIndex INTEGER NOT NULL DEFAULT 0,
            setType TEXT,
            weightKg REAL,
            reps INTEGER,
            minReps INTEGER,
            maxReps INTEGER,
            restSeconds INTEGER,
            rpe REAL,
            durationSeconds INTEGER,
            distanceMeters REAL,
            rawData TEXT
        )""",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_external_routine_set_dedup ON ExternalRoutineSet(externalRoutineExerciseId, setIndex)",
        "CREATE INDEX IF NOT EXISTS idx_external_routine_set_exercise ON ExternalRoutineSet(externalRoutineExerciseId)",
        """CREATE TABLE IF NOT EXISTS ExternalRoutineFolder (
            id TEXT NOT NULL PRIMARY KEY,
            externalId TEXT NOT NULL,
            provider TEXT NOT NULL,
            title TEXT NOT NULL,
            folderIndex INTEGER,
            createdAt INTEGER,
            updatedAt INTEGER,
            profileId TEXT NOT NULL DEFAULT 'default',
            rawData TEXT
        )""",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_external_routine_folder_dedup ON ExternalRoutineFolder(provider, externalId, profileId)",
        "CREATE INDEX IF NOT EXISTS idx_external_routine_folder_profile_provider ON ExternalRoutineFolder(profileId, provider)",
        """CREATE TABLE IF NOT EXISTS ExternalProgram (
            id TEXT NOT NULL PRIMARY KEY,
            externalId TEXT NOT NULL,
            provider TEXT NOT NULL,
            name TEXT NOT NULL,
            isCurrent INTEGER NOT NULL DEFAULT 0,
            scriptText TEXT,
            rawData TEXT,
            updatedAt INTEGER,
            syncedAt INTEGER NOT NULL,
            profileId TEXT NOT NULL DEFAULT 'default',
            needsSync INTEGER NOT NULL DEFAULT 0,
            deletedAt INTEGER
        )""",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_external_program_dedup ON ExternalProgram(provider, externalId, profileId)",
        "CREATE INDEX IF NOT EXISTS idx_external_program_profile_provider ON ExternalProgram(profileId, provider)",
        "CREATE INDEX IF NOT EXISTS idx_external_program_current ON ExternalProgram(profileId, provider, isCurrent)",
        "CREATE INDEX IF NOT EXISTS idx_external_program_updated ON ExternalProgram(updatedAt DESC)",
        """CREATE TABLE IF NOT EXISTS ExternalProgramStats (
            id TEXT NOT NULL PRIMARY KEY,
            externalProgramId TEXT NOT NULL REFERENCES ExternalProgram(id) ON DELETE CASCADE,
            days INTEGER,
            approximateMinutes INTEGER,
            setCount INTEGER,
            muscleGroupBreakdownJson TEXT,
            rawData TEXT,
            computedAt INTEGER
        )""",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_external_program_stats_program ON ExternalProgramStats(externalProgramId)",
        "CREATE INDEX IF NOT EXISTS idx_external_program_stats_computed ON ExternalProgramStats(computedAt DESC)",
        """CREATE TABLE IF NOT EXISTS ExternalExerciseTemplate (
            id TEXT NOT NULL PRIMARY KEY,
            externalId TEXT NOT NULL,
            provider TEXT NOT NULL,
            title TEXT NOT NULL,
            exerciseType TEXT,
            primaryMuscleGroups TEXT NOT NULL DEFAULT '',
            secondaryMuscleGroups TEXT NOT NULL DEFAULT '',
            isCustom INTEGER NOT NULL DEFAULT 0,
            rawData TEXT,
            updatedAt INTEGER,
            profileId TEXT NOT NULL DEFAULT 'default'
        )""",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_external_exercise_template_dedup ON ExternalExerciseTemplate(provider, externalId, profileId)",
        "CREATE INDEX IF NOT EXISTS idx_external_exercise_template_profile_provider ON ExternalExerciseTemplate(profileId, provider)",
        "CREATE INDEX IF NOT EXISTS idx_external_exercise_template_title ON ExternalExerciseTemplate(title)",
        """CREATE TABLE IF NOT EXISTS ExternalExerciseTemplateMapping (
            id TEXT NOT NULL PRIMARY KEY,
            provider TEXT NOT NULL,
            externalTemplateId TEXT NOT NULL,
            localExerciseId TEXT NOT NULL,
            profileId TEXT NOT NULL DEFAULT 'default',
            createdAt INTEGER NOT NULL,
            updatedAt INTEGER NOT NULL,
            rawData TEXT
        )""",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_external_template_mapping_dedup ON ExternalExerciseTemplateMapping(provider, externalTemplateId, profileId)",
        "CREATE INDEX IF NOT EXISTS idx_external_template_mapping_local ON ExternalExerciseTemplateMapping(localExerciseId)",
        """CREATE TABLE IF NOT EXISTS ExternalBodyMeasurement (
            id TEXT NOT NULL PRIMARY KEY,
            externalId TEXT NOT NULL,
            provider TEXT NOT NULL,
            measurementType TEXT NOT NULL,
            value REAL NOT NULL,
            unit TEXT NOT NULL,
            measuredAt INTEGER NOT NULL,
            syncedAt INTEGER NOT NULL,
            rawData TEXT,
            profileId TEXT NOT NULL DEFAULT 'default'
        )""",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_external_body_measurement_dedup ON ExternalBodyMeasurement(provider, externalId, profileId)",
        "CREATE INDEX IF NOT EXISTS idx_external_body_measurement_profile_provider ON ExternalBodyMeasurement(profileId, provider)",
        "CREATE INDEX IF NOT EXISTS idx_external_body_measurement_type_date ON ExternalBodyMeasurement(profileId, measurementType, measuredAt DESC)",
        """CREATE TABLE IF NOT EXISTS IntegrationSyncCursor (
            provider TEXT NOT NULL,
            profileId TEXT NOT NULL DEFAULT 'default',
            cursorType TEXT NOT NULL,
            cursorValue TEXT,
            updatedAt INTEGER NOT NULL,
            PRIMARY KEY(provider, profileId, cursorType)
        )""",
        "CREATE INDEX IF NOT EXISTS idx_integration_sync_cursor_profile_provider ON IntegrationSyncCursor(profileId, provider)",
    )

    // Migration 32: Remove instructional tutorial exercise videos.
    32 -> listOf(
        "DELETE FROM ExerciseVideo WHERE isTutorial = 1",
    )

    // Migration 33: Persist local equipment rack context on workout sessions.
    33 -> listOf(
        "ALTER TABLE WorkoutSession ADD COLUMN externalAddedLoadKg REAL NOT NULL DEFAULT 0",
        "ALTER TABLE WorkoutSession ADD COLUMN counterweightKg REAL NOT NULL DEFAULT 0",
        "ALTER TABLE WorkoutSession ADD COLUMN rackItemsJson TEXT NOT NULL DEFAULT '[]'",
    )

    // Migration 34: Persist routine exercise equipment rack defaults.
    34 -> listOf(
        "ALTER TABLE RoutineExercise ADD COLUMN defaultRackItemIds TEXT NOT NULL DEFAULT '[]'",
    )

    // Migration 35: Persist per-exercise equipment rack behavior overrides.
    35 -> listOf(
        "ALTER TABLE RoutineExercise ADD COLUMN rackBehaviorOverrides TEXT NOT NULL DEFAULT '{}'",
    )

    // Migration 36: Velocity-based 1RM estimate time-series (issue #517).
    36 -> listOf(
        """CREATE TABLE IF NOT EXISTS VelocityOneRepMaxEstimate (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        exerciseId TEXT NOT NULL,
        estimatedPerCableKg REAL NOT NULL,
        mvtUsedMs REAL NOT NULL,
        r2 REAL NOT NULL,
        distinctLoads INTEGER NOT NULL,
        passedQualityGate INTEGER NOT NULL DEFAULT 0,
        computedAt INTEGER NOT NULL,
        profile_id TEXT NOT NULL DEFAULT 'default',
        updatedAt INTEGER,
        serverId TEXT,
        deletedAt INTEGER,
        FOREIGN KEY (exerciseId) REFERENCES Exercise(id) ON DELETE CASCADE
    )""",
        """CREATE INDEX IF NOT EXISTS idx_velocity_1rm_exercise ON VelocityOneRepMaxEstimate(exerciseId, profile_id)""",
    )

    // Migration 37: Personalized MVT storage + per-exercise MVT override (issue #517).
    37 -> listOf(
        "ALTER TABLE Exercise ADD COLUMN mvtOverrideMs REAL",
        """CREATE TABLE IF NOT EXISTS ExerciseMvt (
        exerciseId TEXT NOT NULL,
        profile_id TEXT NOT NULL DEFAULT 'default',
        personalMvtMs REAL NOT NULL,
        sampleCount INTEGER NOT NULL DEFAULT 0,
        updatedAt INTEGER NOT NULL,
        PRIMARY KEY (exerciseId, profile_id),
        FOREIGN KEY (exerciseId) REFERENCES Exercise(id) ON DELETE CASCADE
    )""",
    )

    // Migration 38: per-routine-exercise scaling basis (% of estimated 1RM) — issue #517 Phase 3.
    38 -> listOf(
        "ALTER TABLE RoutineExercise ADD COLUMN scalingBasis TEXT",
    )

    // Migration 39: explicit isBodyweight classification (issue #635).
    // The UPDATE backfills MUST run even on the resilient path (duplicate-column
    // fallback) — reconciliation can heal missing columns but never re-runs data
    // fixes. All statements are idempotent, so partial replay is safe.
    39 -> listOf(
        "ALTER TABLE Exercise ADD COLUMN isBodyweight INTEGER",
        "ALTER TABLE RoutineExercise ADD COLUMN isBodyweight INTEGER",
        """UPDATE Exercise SET isBodyweight = 0
    WHERE isCustom = 0 AND TRIM(name) IN (
        'Squat',
        'Good Morning',
        'Medial Delt Twist',
        'Kneeling 45 Degree Kickback',
        'Just Lift exercise'
    )""",
        """UPDATE RoutineExercise SET isBodyweight = 1, exerciseEquipment = ''
    WHERE exerciseEquipment = 'Bodyweight'""",
        """UPDATE RoutineExercise SET isBodyweight = 0
    WHERE isBodyweight IS NULL AND TRIM(exerciseName) IN (
        'Squat',
        'Good Morning',
        'Medial Delt Twist',
        'Kneeling 45 Degree Kickback',
        'Just Lift exercise'
    )""",
    )

    40 -> listOf(
        "ALTER TABLE PersonalRecord ADD COLUMN uuid TEXT",
        "DELETE FROM PersonalRecord WHERE workoutMode IN ('MAX_WEIGHT', 'MAX_VOLUME', '1RM')",
        """UPDATE PersonalRecord
    SET uuid = lower(hex(randomblob(4))) || '-' ||
               lower(hex(randomblob(2))) || '-4' ||
               substr(lower(hex(randomblob(2))), 2) || '-' ||
               substr('89ab', abs(random()) % 4 + 1, 1) ||
               substr(lower(hex(randomblob(2))), 2) || '-' ||
               lower(hex(randomblob(6)))
    WHERE uuid IS NULL""",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_pr_uuid ON PersonalRecord(uuid) WHERE uuid IS NOT NULL",
    )

    41 -> listOf(
        "ALTER TABLE TrainingCycle ADD COLUMN template_id TEXT",
        "ALTER TABLE TrainingCycle ADD COLUMN week_number INTEGER NOT NULL DEFAULT 1",
    )

    42 -> listOf(
        """CREATE TABLE UserProfilePreferences (
        profile_id TEXT PRIMARY KEY NOT NULL,
        schema_version INTEGER NOT NULL DEFAULT 1,
        legacy_migration_version INTEGER NOT NULL DEFAULT 0,
        body_weight_kg REAL NOT NULL DEFAULT 0 CHECK(body_weight_kg = 0 OR body_weight_kg BETWEEN 20 AND 300),
        weight_unit TEXT NOT NULL DEFAULT 'LB' CHECK(weight_unit IN ('KG', 'LB')),
        weight_increment REAL NOT NULL DEFAULT -1 CHECK(weight_increment = -1 OR weight_increment > 0),
        core_updated_at INTEGER NOT NULL DEFAULT 0,
        core_local_generation INTEGER NOT NULL DEFAULT 0 CHECK(core_local_generation >= 0),
        core_server_revision INTEGER NOT NULL DEFAULT 0 CHECK(core_server_revision >= 0),
        core_dirty INTEGER NOT NULL DEFAULT 1 CHECK(core_dirty IN (0, 1)),
        equipment_rack_json TEXT NOT NULL DEFAULT '{"version":1,"items":[]}',
        rack_updated_at INTEGER NOT NULL DEFAULT 0,
        rack_local_generation INTEGER NOT NULL DEFAULT 0 CHECK(rack_local_generation >= 0),
        rack_server_revision INTEGER NOT NULL DEFAULT 0 CHECK(rack_server_revision >= 0),
        rack_dirty INTEGER NOT NULL DEFAULT 1 CHECK(rack_dirty IN (0, 1)),
        workout_preferences_json TEXT NOT NULL DEFAULT '{"version":1}',
        workout_updated_at INTEGER NOT NULL DEFAULT 0,
        workout_local_generation INTEGER NOT NULL DEFAULT 0 CHECK(workout_local_generation >= 0),
        workout_server_revision INTEGER NOT NULL DEFAULT 0 CHECK(workout_server_revision >= 0),
        workout_dirty INTEGER NOT NULL DEFAULT 1 CHECK(workout_dirty IN (0, 1)),
        led_color_scheme_id INTEGER NOT NULL DEFAULT 0 CHECK(led_color_scheme_id >= 0),
        led_preferences_json TEXT NOT NULL DEFAULT '{"version":1}',
        led_updated_at INTEGER NOT NULL DEFAULT 0,
        led_local_generation INTEGER NOT NULL DEFAULT 0 CHECK(led_local_generation >= 0),
        led_server_revision INTEGER NOT NULL DEFAULT 0 CHECK(led_server_revision >= 0),
        led_dirty INTEGER NOT NULL DEFAULT 1 CHECK(led_dirty IN (0, 1)),
        vbt_enabled INTEGER NOT NULL DEFAULT 1 CHECK(vbt_enabled IN (0, 1)),
        vbt_preferences_json TEXT NOT NULL DEFAULT '{"version":1}',
        vbt_updated_at INTEGER NOT NULL DEFAULT 0,
        vbt_local_generation INTEGER NOT NULL DEFAULT 0 CHECK(vbt_local_generation >= 0),
        vbt_server_revision INTEGER NOT NULL DEFAULT 0 CHECK(vbt_server_revision >= 0),
        vbt_dirty INTEGER NOT NULL DEFAULT 1 CHECK(vbt_dirty IN (0, 1)),
        FOREIGN KEY (profile_id) REFERENCES UserProfile(id) ON DELETE CASCADE
    )""",
        """CREATE TABLE PendingProfileLocalCleanup (
        profile_id TEXT PRIMARY KEY NOT NULL,
        enqueued_at INTEGER NOT NULL
    )""",
        """CREATE TABLE PendingProfileContextRecovery (
        recovery_key TEXT PRIMARY KEY NOT NULL
            DEFAULT 'active_profile_transition'
            CHECK(recovery_key = 'active_profile_transition'),
        prior_profile_id TEXT NOT NULL,
        created_profile_id TEXT,
        enqueued_at INTEGER NOT NULL
    )""",
        """INSERT OR IGNORE INTO UserProfilePreferences(profile_id)
    SELECT id FROM UserProfile""",
    )

    // Migration 43: replace streamed demo videos with openly-licensed still images.
    // Mirrors 43.sqm exactly.
    43 -> listOf(
        "DELETE FROM ExerciseVideo",
        "DROP TABLE IF EXISTS ExerciseVideo",
        """CREATE TABLE ExerciseImage (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        exerciseId TEXT NOT NULL,
        url TEXT NOT NULL,
        sortOrder INTEGER NOT NULL,
        FOREIGN KEY (exerciseId) REFERENCES Exercise(id) ON DELETE CASCADE
    )""",
        "CREATE INDEX idx_exercise_image_exercise ON ExerciseImage(exerciseId)",
        "UPDATE Exercise SET archived = 1 WHERE isCustom = 0",
    )

    // Migration 44: Add set_end_reason to CompletedSet (Issue #673 PR 1)
    // Mirrors 44.sqm exactly.
    44 -> listOf(
        "ALTER TABLE CompletedSet ADD COLUMN set_end_reason TEXT NOT NULL DEFAULT 'UNKNOWN'",
    )

    // Migration 45: Persist routine occurrence and logical attempt identity (Issue #673 PR 2)
    // Mirrors 45.sqm exactly.
    45 -> listOf(
        "ALTER TABLE CompletedSet ADD COLUMN routine_exercise_id TEXT",
        "ALTER TABLE CompletedSet ADD COLUMN attempt_number INTEGER NOT NULL DEFAULT 1",
        """CREATE TABLE ActiveWorkoutRuntime (
        profile_id TEXT NOT NULL,
        routine_session_id TEXT NOT NULL,
        document_version INTEGER NOT NULL,
        runtime_json TEXT NOT NULL,
        updated_at_epoch_ms INTEGER NOT NULL,
        PRIMARY KEY (profile_id, routine_session_id)
    )""",
    )

    // Migration 46: Opt-in drop-set offer configuration (Issue #673 PR 3)
    // Mirrors 46.sqm exactly.
    46 -> listOf(
        "ALTER TABLE RoutineExercise ADD COLUMN dropSetEnabled INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE RoutineExercise ADD COLUMN dropSetMinWeightKg REAL",
    )

    // Migration 47: durable trainer-keyed machine safety obligation (#769)
    // Mirrors 47.sqm exactly.
    47 -> listOf(
        """CREATE TABLE MachineSafetyHazard (
        trainer_address TEXT NOT NULL PRIMARY KEY,
        generation INTEGER NOT NULL,
        document_version INTEGER NOT NULL,
        hazard_json TEXT NOT NULL,
        updated_at_epoch_ms INTEGER NOT NULL
    )""",
    )

    // Migration 48: non-destructive session sync provenance and scoped baselines.
    // Mirrors 48.sqm exactly.
    48 -> listOf(
        "ALTER TABLE WorkoutSession ADD COLUMN portalOrigin INTEGER NOT NULL DEFAULT 0 CHECK(portalOrigin IN (0, 1))",
        """CREATE TABLE ProfileExerciseBaseline (
        profile_id TEXT NOT NULL,
        exercise_id TEXT NOT NULL,
        one_rep_max_per_cable_kg REAL,
        updated_at INTEGER NOT NULL,
        revision INTEGER NOT NULL DEFAULT 1 CHECK(revision > 0),
        PRIMARY KEY (profile_id, exercise_id),
        FOREIGN KEY (profile_id) REFERENCES UserProfile(id) ON DELETE CASCADE,
        FOREIGN KEY (exercise_id) REFERENCES Exercise(id) ON DELETE CASCADE
    )""",
        "CREATE INDEX idx_profile_exercise_baseline_exercise ON ProfileExerciseBaseline(exercise_id)",
    )

    // Migration 49: durable startup recovery, ownership transfer, and workout sync operations.
    // Mirrors 49.sqm exactly.
    49 -> listOf(
        "ALTER TABLE WorkoutSession ADD COLUMN local_sync_generation INTEGER NOT NULL DEFAULT 1 CHECK(local_sync_generation >= 0)",
        """ALTER TABLE WorkoutSession ADD COLUMN synced_sync_generation INTEGER NOT NULL DEFAULT 0
        CHECK(synced_sync_generation >= 0 AND synced_sync_generation <= local_sync_generation)""",
        """CREATE TABLE AppliedDataRepair (
        repair_key TEXT PRIMARY KEY NOT NULL,
        applied_at INTEGER NOT NULL
    )""",
        """CREATE TABLE PendingProfileRecovery (
        recovery_id TEXT PRIMARY KEY NOT NULL,
        kind TEXT NOT NULL CHECK(kind IN ('PROFILE_DATA', 'LEGACY_BASELINE')),
        source_key TEXT NOT NULL UNIQUE,
        source_profile_id TEXT,
        source_profile_name TEXT NOT NULL,
        owner_user_id TEXT,
        counts_json TEXT NOT NULL,
        discovered_at INTEGER NOT NULL,
        resolved_at INTEGER
    )""",
        """CREATE TABLE OwnershipTransferOutbox (
        mutation_id TEXT PRIMARY KEY NOT NULL,
        owner_user_id TEXT NOT NULL,
        source_profile_id TEXT,
        target_profile_id TEXT NOT NULL,
        workout_session_ids_json TEXT NOT NULL,
        routine_ids_json TEXT NOT NULL,
        cycle_ids_json TEXT NOT NULL,
        personal_record_ids_json TEXT NOT NULL,
        created_at INTEGER NOT NULL,
        acknowledged_at INTEGER,
        CHECK(
            workout_session_ids_json <> '[]' OR
            routine_ids_json <> '[]' OR
            cycle_ids_json <> '[]' OR
            personal_record_ids_json <> '[]'
        )
    )""",
        """CREATE TABLE AppliedOwnershipEvent (
        owner_user_id TEXT NOT NULL,
        mutation_id TEXT NOT NULL,
        canonical_body_hash TEXT NOT NULL,
        applied_at INTEGER NOT NULL,
        PRIMARY KEY (owner_user_id, mutation_id)
    )""",
        """CREATE TABLE WorkoutDeletion (
        mutation_id TEXT NOT NULL PRIMARY KEY,
        owner_user_id TEXT,
        profile_id TEXT NOT NULL,
        scope TEXT NOT NULL CHECK(scope IN ('COMPONENT', 'WORKOUT')),
        portal_session_id TEXT NOT NULL,
        component_session_id TEXT,
        deleted_at INTEGER NOT NULL,
        acknowledged_at INTEGER,
        source TEXT NOT NULL CHECK(source IN ('LOCAL', 'REMOTE')),
        CHECK(
            (scope = 'COMPONENT' AND component_session_id IS NOT NULL) OR
            (scope = 'WORKOUT' AND component_session_id IS NULL)
        )
    )""",
        """CREATE INDEX idx_workout_deletion_pending
        ON WorkoutDeletion(owner_user_id, profile_id, source, acknowledged_at, deleted_at, mutation_id)""",
        """CREATE INDEX idx_workout_deletion_target
        ON WorkoutDeletion(owner_user_id, portal_session_id, component_session_id, scope)""",
    )

    // Migration 50: cycle LWW clocks, durable generations/deletions, and conflict drafts.
    // The fallback first heals profile_id because that legacy column is reconciled
    // outside numbered migrations; a direct old-version upgrade can otherwise fail
    // the CycleSyncState seed before on-open reconciliation gets a chance to run.
    50 -> listOf(
        "ALTER TABLE TrainingCycle ADD COLUMN profile_id TEXT NOT NULL DEFAULT 'default'",
        "ALTER TABLE TrainingCycle ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0",
        "UPDATE TrainingCycle SET updatedAt = created_at WHERE updatedAt = 0",
        """CREATE TABLE CycleSyncState (
        cycle_id TEXT PRIMARY KEY NOT NULL,
        profile_id TEXT NOT NULL,
        account_id TEXT,
        dirty_generation INTEGER NOT NULL DEFAULT 1,
        acknowledged_generation INTEGER NOT NULL DEFAULT 0,
        pending_delete_updated_at INTEGER,
        pending_delete_generation INTEGER,
        FOREIGN KEY (cycle_id) REFERENCES TrainingCycle(id) ON DELETE CASCADE
    )""",
        """INSERT INTO CycleSyncState(
        cycle_id, profile_id, account_id, dirty_generation, acknowledged_generation,
        pending_delete_updated_at, pending_delete_generation
    )
    SELECT id, profile_id, NULL, 1, 0, deletedAt, CASE WHEN deletedAt IS NULL THEN NULL ELSE 1 END
    FROM TrainingCycle""",
        """CREATE TABLE CycleConflictDraft (
        id TEXT PRIMARY KEY NOT NULL,
        cycle_id TEXT NOT NULL,
        original_profile_id TEXT NOT NULL,
        rejected_updated_at INTEGER NOT NULL,
        payload_json TEXT NOT NULL,
        created_at INTEGER NOT NULL,
        resolution TEXT
    )""",
        """CREATE INDEX idx_cycle_conflict_draft_profile_cycle
        ON CycleConflictDraft(original_profile_id, cycle_id)""",
    )

    // Migration 51: retained account ownership claims for transferred stable entities.
    // Mirrors 51.sqm exactly.
    51 -> listOf(
        """CREATE TABLE LocalOwnershipClaim (
        owner_user_id TEXT NOT NULL,
        entity_type TEXT NOT NULL CHECK(entity_type IN ('WORKOUT', 'ROUTINE', 'CYCLE', 'PERSONAL_RECORD')),
        entity_id TEXT NOT NULL,
        mutation_id TEXT NOT NULL,
        source_profile_id TEXT,
        target_profile_id TEXT NOT NULL,
        transferred_at INTEGER NOT NULL,
        PRIMARY KEY (owner_user_id, entity_type, entity_id)
    )""",
        """CREATE INDEX idx_local_ownership_claim_mutation
        ON LocalOwnershipClaim(owner_user_id, mutation_id)""",
    )

    // Migration 52: portal version of each training cycle (sent as baseUpdatedAt).
    // Mirrors 52.sqm exactly.
    52 -> listOf(
        "ALTER TABLE TrainingCycle ADD COLUMN server_updated_at TEXT",
    )

    // Migration 53: remember whether routine duration is authoritative for sync.
    // Mirrors 53.sqm exactly.
    53 -> listOf(
        "ALTER TABLE RoutineExercise ADD COLUMN durationSyncKnown INTEGER NOT NULL DEFAULT 0",
    )

    // Migration 54: entities the current portal user must never upload after an
    // account switch. Mirrors 54.sqm exactly.
    54 -> listOf(
        """CREATE TABLE SyncExcludedEntity (
        portal_user_id TEXT NOT NULL,
        entity_type TEXT NOT NULL,
        entity_id TEXT NOT NULL,
        PRIMARY KEY (portal_user_id, entity_type, entity_id)
    )""",
    )

    // Migration 55: routine-group and catalogue-remap indexes on migration-guaranteed
    // columns (the profile_id-scoped ones are heal-only). Mirrors 55.sqm exactly.
    55 -> listOf(
        "CREATE INDEX IF NOT EXISTS idx_session_routine_session ON WorkoutSession(routineSessionId)",
        "CREATE INDEX IF NOT EXISTS idx_routine_exercise_exercise ON RoutineExercise(exerciseId)",
    )

    // Migration 56: drop the unused ExerciseSignature shell. Mirrors 56.sqm exactly.
    56 -> listOf(
        "DELETE FROM SyncExcludedEntity WHERE entity_type IN ('EXERCISE_SIGNATURE', 'REACHED_EXERCISE_SIGNATURE')",
        "DROP TABLE IF EXISTS ExerciseSignature",
    )

    // Migration 57: local-only routine recovery snapshots (Issue #1162). Mirrors
    // 57.sqm exactly: additive table plus its two indexes, nothing else.
    57 -> listOf(
        """CREATE TABLE IF NOT EXISTS RoutineRecovery (
            id TEXT PRIMARY KEY NOT NULL,
            portal_user_id TEXT NOT NULL DEFAULT '',
            profile_id TEXT NOT NULL,
            canonical_identity TEXT NOT NULL,
            reason TEXT NOT NULL,
            payload_json TEXT NOT NULL,
            created_at INTEGER NOT NULL,
            expires_at INTEGER NOT NULL
        )""",
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_routine_recovery_key ON RoutineRecovery(portal_user_id, profile_id, canonical_identity, reason)",
        "CREATE INDEX IF NOT EXISTS idx_routine_recovery_profile ON RoutineRecovery(profile_id, expires_at)",
    )

    // Migration 58: profile-scoped custom equipment names (Issue #1227).
    // Mirrors 58.sqm exactly.
    58 -> listOf(
        "ALTER TABLE UserProfilePreferences ADD COLUMN custom_equipment_json TEXT NOT NULL DEFAULT '{\"version\":1,\"items\":[]}'",
        "ALTER TABLE UserProfilePreferences ADD COLUMN custom_equipment_updated_at INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE UserProfilePreferences ADD COLUMN custom_equipment_local_generation INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE UserProfilePreferences ADD COLUMN custom_equipment_server_revision INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE UserProfilePreferences ADD COLUMN custom_equipment_dirty INTEGER NOT NULL DEFAULT 0",
    )

    // Migration 59: Polar H10 multi-tier telemetry persistence. Mirrors 59.sqm exactly.
    59 -> listOf(
        "ALTER TABLE MetricSample ADD COLUMN heartRateBpm INTEGER",
        "ALTER TABLE MetricSample ADD COLUMN rrIntervalMs REAL",
        "ALTER TABLE MetricSample ADD COLUMN torsoPitchDeg REAL",
        "ALTER TABLE MetricSample ADD COLUMN torsoRollDeg REAL",
        "ALTER TABLE MetricSample ADD COLUMN dynamicAccMg INTEGER",
        "ALTER TABLE MetricSample ADD COLUMN chestAccXMg INTEGER",
        "ALTER TABLE MetricSample ADD COLUMN chestAccYMg INTEGER",
        "ALTER TABLE MetricSample ADD COLUMN chestAccZMg INTEGER",
        """CREATE TABLE IF NOT EXISTS PolarBeatSample (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            sessionId TEXT NOT NULL,
            timestampMs INTEGER NOT NULL,
            phase TEXT NOT NULL,
            hrBpm INTEGER NOT NULL,
            rrMs REAL NOT NULL,
            rmssdMs REAL,
            torsoPitchDeg REAL,
            torsoRollDeg REAL,
            dynamicAccMg INTEGER,
            FOREIGN KEY (sessionId) REFERENCES WorkoutSession(id) ON DELETE CASCADE
        )""",
        "CREATE INDEX IF NOT EXISTS idx_polar_beat_sample_session_ts ON PolarBeatSample(sessionId, timestampMs)",
        """CREATE TABLE IF NOT EXISTS PolarEcgSegment (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            sessionId TEXT NOT NULL,
            sensorTimestampNs INTEGER NOT NULL,
            wallClockTimestampMs INTEGER NOT NULL,
            phase TEXT NOT NULL,
            samplesUvCsv TEXT NOT NULL,
            FOREIGN KEY (sessionId) REFERENCES WorkoutSession(id) ON DELETE CASCADE
        )""",
        "CREATE INDEX IF NOT EXISTS idx_polar_ecg_segment_session_wall ON PolarEcgSegment(sessionId, wallClockTimestampMs)",
        "ALTER TABLE WorkoutSession ADD COLUMN avgHeartRateBpm INTEGER",
        "ALTER TABLE WorkoutSession ADD COLUMN maxHeartRateBpm INTEGER",
        "ALTER TABLE WorkoutSession ADD COLUMN minHeartRateBpm INTEGER",
        "ALTER TABLE WorkoutSession ADD COLUMN avgRrIntervalMs REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN rmssdMs REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN hrr60Bpm INTEGER",
        "ALTER TABLE WorkoutSession ADD COLUMN hrr300Bpm INTEGER",
        "ALTER TABLE WorkoutSession ADD COLUMN maxTorsoPitchDeg REAL",
        "ALTER TABLE WorkoutSession ADD COLUMN maxTorsoRollDeg REAL",
    )

    // Migration 60: index CompletedSet(completed_at) for the issue #1383 window scan.
    // Mirrors 60.sqm exactly.
    60 -> listOf(
        "CREATE INDEX IF NOT EXISTS idx_completed_set_completed_at ON CompletedSet(completed_at)",
    )

    // Migration 61: shared latest-attempt view for exercise history and 1RM candidates.
    // Mirrors 61.sqm exactly.
    61 -> listOf(
        """CREATE VIEW IF NOT EXISTS CompletedSetLatestAttempt AS
        SELECT cs.*
        FROM CompletedSet cs
        INNER JOIN WorkoutSession ws ON cs.session_id = ws.id
        WHERE ws.deletedAt IS NULL
          AND NOT EXISTS (
            SELECT 1
            FROM CompletedSet newer
            INNER JOIN WorkoutSession newer_ws ON newer.session_id = newer_ws.id
            WHERE newer_ws.exerciseId = ws.exerciseId
              AND newer_ws.profile_id = ws.profile_id
              AND newer_ws.deletedAt IS NULL
              AND COALESCE(newer_ws.routineSessionId, newer.session_id) = COALESCE(ws.routineSessionId, cs.session_id)
              AND COALESCE(newer.routine_exercise_id, newer.id) = COALESCE(cs.routine_exercise_id, cs.id)
              AND newer.set_number = cs.set_number
              AND (
                CASE WHEN newer.attempt_number < 1 THEN 1 ELSE newer.attempt_number END
                > CASE WHEN cs.attempt_number < 1 THEN 1 ELSE cs.attempt_number END
                OR (
                  CASE WHEN newer.attempt_number < 1 THEN 1 ELSE newer.attempt_number END
                  = CASE WHEN cs.attempt_number < 1 THEN 1 ELSE cs.attempt_number END
                  AND newer.completed_at > cs.completed_at
                )
              )
          )""",
    )

    // Migration 62: persisted one-shot routine-modifier provenance.
    // Mirrors 62.sqm exactly; preexisting rows are unknown and fail closed.
    62 -> listOf(
        "ALTER TABLE WorkoutSession ADD COLUMN routineModifierApplied INTEGER NOT NULL DEFAULT 1 CHECK(routineModifierApplied IN (0, 1))",
    )

    // Migration 63: Intervals.icu outbound session sync local state (issue #1384).
    // Additive tables only; mirrors 63.sqm exactly. Fresh installs seed no rows.
    63 -> listOf(
        """CREATE TABLE IF NOT EXISTS IntervalsConnection (
            profile_id TEXT PRIMARY KEY NOT NULL,
            resolved_athlete_id TEXT NOT NULL,
            connection_generation INTEGER NOT NULL DEFAULT 0,
            dispatch_auth_generation INTEGER NOT NULL DEFAULT 0,
            installation_id TEXT NOT NULL,
            secret_key_ref TEXT,
            enabled INTEGER NOT NULL DEFAULT 0 CHECK(enabled IN (0, 1)),
            paused INTEGER NOT NULL DEFAULT 0 CHECK(paused IN (0, 1)),
            auth_required INTEGER NOT NULL DEFAULT 0 CHECK(auth_required IN (0, 1)),
            validated_at INTEGER,
            enabled_at INTEGER,
            paused_at INTEGER,
            consent_version INTEGER NOT NULL DEFAULT 0,
            disclosure_version INTEGER NOT NULL DEFAULT 0,
            eligibility_epoch INTEGER NOT NULL DEFAULT 0,
            updated_at INTEGER NOT NULL
        )""",
        """CREATE TABLE IF NOT EXISTS WorkoutCompletionJournal (
            profile_id TEXT NOT NULL,
            local_kind TEXT NOT NULL CHECK(local_kind IN ('ROUTINE', 'STANDALONE')),
            completion_id TEXT NOT NULL,
            state TEXT NOT NULL CHECK(state IN ('REQUESTED', 'FINALIZED')),
            finish_reason TEXT NOT NULL,
            routine_title TEXT,
            expected_session_count INTEGER NOT NULL,
            expected_set_count INTEGER NOT NULL,
            membership_digest TEXT NOT NULL,
            start_epoch_ms INTEGER NOT NULL,
            start_local_iso TEXT NOT NULL,
            time_zone_id TEXT NOT NULL,
            utc_offset_minutes INTEGER NOT NULL,
            completed_epoch_ms INTEGER NOT NULL,
            eligible INTEGER NOT NULL CHECK(eligible IN (0, 1)),
            resolved_athlete_id TEXT,
            connection_generation INTEGER,
            destination_digest TEXT NOT NULL,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL,
            PRIMARY KEY (profile_id, local_kind, completion_id)
        )""",
        "CREATE INDEX IF NOT EXISTS idx_completion_journal_state ON WorkoutCompletionJournal(state, created_at)",
        """CREATE TABLE IF NOT EXISTS WorkoutCompletionJournalChild (
            journal_profile_id TEXT NOT NULL,
            journal_local_kind TEXT NOT NULL,
            journal_completion_id TEXT NOT NULL,
            child_key TEXT NOT NULL,
            child_kind TEXT NOT NULL CHECK(child_kind IN ('SESSION', 'COMPLETED_SET')),
            session_id TEXT NOT NULL,
            codec_version INTEGER NOT NULL,
            replay_payload TEXT,
            committed INTEGER NOT NULL DEFAULT 0 CHECK(committed IN (0, 1)),
            committed_at INTEGER,
            PRIMARY KEY (journal_profile_id, journal_local_kind, journal_completion_id, child_key),
            FOREIGN KEY (journal_profile_id, journal_local_kind, journal_completion_id)
                REFERENCES WorkoutCompletionJournal(profile_id, local_kind, completion_id) ON DELETE CASCADE
        )""",
        "CREATE INDEX IF NOT EXISTS idx_completion_journal_child_session ON WorkoutCompletionJournalChild(session_id)",
        """CREATE TABLE IF NOT EXISTS WorkoutCompletionReceipt (
            profile_id TEXT NOT NULL,
            local_kind TEXT NOT NULL,
            completion_id TEXT NOT NULL,
            external_id TEXT NOT NULL,
            snapshot_version INTEGER NOT NULL,
            membership_json TEXT NOT NULL,
            finish_reason TEXT NOT NULL,
            start_epoch_ms INTEGER NOT NULL,
            start_local_iso TEXT NOT NULL,
            time_zone_id TEXT NOT NULL,
            utc_offset_minutes INTEGER NOT NULL,
            completed_epoch_ms INTEGER NOT NULL,
            eligible INTEGER NOT NULL CHECK(eligible IN (0, 1)),
            resolved_athlete_id TEXT,
            connection_generation INTEGER,
            export_payload TEXT,
            payload_digest TEXT,
            created_at INTEGER NOT NULL,
            PRIMARY KEY (profile_id, local_kind, completion_id)
        )""",
        "CREATE INDEX IF NOT EXISTS idx_completion_receipt_external ON WorkoutCompletionReceipt(external_id)",
        """CREATE TABLE IF NOT EXISTS IntervalsOutbox (
            profile_id TEXT NOT NULL,
            resolved_athlete_id TEXT NOT NULL,
            external_id TEXT NOT NULL,
            receipt_profile_id TEXT NOT NULL,
            receipt_local_kind TEXT NOT NULL,
            receipt_completion_id TEXT NOT NULL,
            payload_json TEXT NOT NULL,
            payload_version INTEGER NOT NULL,
            payload_digest TEXT NOT NULL,
            original_generation INTEGER NOT NULL,
            dispatch_auth_generation INTEGER NOT NULL DEFAULT 0,
            remote_activity_id TEXT,
            state TEXT NOT NULL CHECK(state IN ('PENDING', 'IN_FLIGHT', 'RETRY_WAIT', 'SENT', 'AUTH_REQUIRED', 'PERMANENT_FAILURE', 'UNCERTAIN', 'PAUSED')),
            reason_code TEXT,
            attempts INTEGER NOT NULL DEFAULT 0,
            next_attempt_at INTEGER,
            lease_token TEXT,
            lease_expires_at INTEGER,
            first_sent_at INTEGER,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL,
            PRIMARY KEY (profile_id, resolved_athlete_id, external_id)
        )""",
        "CREATE INDEX IF NOT EXISTS idx_intervals_outbox_due ON IntervalsOutbox(state, next_attempt_at)",
        "CREATE INDEX IF NOT EXISTS idx_intervals_outbox_lease ON IntervalsOutbox(state, lease_expires_at)",
        """CREATE TABLE IF NOT EXISTS IntervalsExternalIdReservation (
            resolved_athlete_id TEXT NOT NULL,
            external_id TEXT NOT NULL,
            owner_profile_id TEXT NOT NULL,
            owner_local_kind TEXT NOT NULL,
            owner_completion_id TEXT NOT NULL,
            created_at INTEGER NOT NULL,
            PRIMARY KEY (resolved_athlete_id, external_id)
        )""",
    )

    // Migration 64: Issue #1400 per-rep aggregate eligibility (calibration/ramp reps) and the
    // 0-100 set velocity-loss clamp for legacy rows. Mirrors 64.sqm exactly; the column is
    // additive (legacy rows default to eligible) and the UPDATE is idempotent on replay.
    64 -> listOf(
        "ALTER TABLE RepBiomechanics ADD COLUMN aggregateEligible INTEGER NOT NULL DEFAULT 1 CHECK(aggregateEligible IN (0, 1))",
        "UPDATE WorkoutSession SET totalVelocityLossPercent = 0 WHERE totalVelocityLossPercent < 0",
    )

    // Migration 65: Issue #1400 F1 metric unit correction (cm/cm-s -> mm/mm-s).
    // Row-guarded by metric_unit_version (1 = legacy scale, 2 = mm/mm-s) so a replayed
    // statement matches zero rows instead of double-scaling. Invalidation DELETEs are
    // idempotent. No data UPDATEs live in schema healing; this is the only scaler.
    65 -> listOf(
        """
        CREATE TABLE IF NOT EXISTS PhaseStatistics (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            sessionId TEXT NOT NULL,
            concentricKgAvg REAL NOT NULL,
            concentricKgMax REAL NOT NULL,
            concentricVelAvg REAL NOT NULL,
            concentricVelMax REAL NOT NULL,
            concentricWattAvg REAL NOT NULL,
            concentricWattMax REAL NOT NULL,
            eccentricKgAvg REAL NOT NULL,
            eccentricKgMax REAL NOT NULL,
            eccentricVelAvg REAL NOT NULL,
            eccentricVelMax REAL NOT NULL,
            eccentricWattAvg REAL NOT NULL,
            eccentricWattMax REAL NOT NULL,
            timestamp INTEGER NOT NULL,
            metric_unit_version INTEGER NOT NULL DEFAULT 1 CHECK(metric_unit_version IN (1, 2)),
            FOREIGN KEY (sessionId) REFERENCES WorkoutSession(id) ON DELETE CASCADE
        )
        """.trimIndent(),
        "ALTER TABLE MetricSample ADD COLUMN metric_unit_version INTEGER NOT NULL DEFAULT 1 CHECK(metric_unit_version IN (1, 2))",
        "ALTER TABLE RepMetric ADD COLUMN metric_unit_version INTEGER NOT NULL DEFAULT 1 CHECK(metric_unit_version IN (1, 2))",
        "ALTER TABLE RepBiomechanics ADD COLUMN metric_unit_version INTEGER NOT NULL DEFAULT 1 CHECK(metric_unit_version IN (1, 2))",
        "ALTER TABLE WorkoutSession ADD COLUMN metric_unit_version INTEGER NOT NULL DEFAULT 1 CHECK(metric_unit_version IN (1, 2))",
        "ALTER TABLE PhaseStatistics ADD COLUMN metric_unit_version INTEGER NOT NULL DEFAULT 1 CHECK(metric_unit_version IN (1, 2))",
        "UPDATE MetricSample SET position = position * 10, positionB = positionB * 10, velocity = velocity * 10, velocityB = velocityB * 10, power = power * 10, metric_unit_version = 2 WHERE metric_unit_version = 1",
        "UPDATE RepMetric SET peakVelocity = peakVelocity * 10, avgVelocityConcentric = avgVelocityConcentric * 10, avgVelocityEccentric = avgVelocityEccentric * 10, rangeOfMotionMm = rangeOfMotionMm * 10, peakPowerWatts = peakPowerWatts * 10, avgPowerWatts = avgPowerWatts * 10, metric_unit_version = 2 WHERE metric_unit_version = 1",
        "UPDATE RepBiomechanics SET mcvMmS = mcvMmS * 10, peakVelocityMmS = peakVelocityMmS * 10, metric_unit_version = 2 WHERE metric_unit_version = 1",
        "UPDATE WorkoutSession SET avgMcvMmS = avgMcvMmS * 10, metric_unit_version = 2 WHERE metric_unit_version = 1",
        "UPDATE PhaseStatistics SET concentricVelAvg = concentricVelAvg * 10, concentricVelMax = concentricVelMax * 10, concentricWattAvg = concentricWattAvg * 10, concentricWattMax = concentricWattMax * 10, eccentricVelAvg = eccentricVelAvg * 10, eccentricVelMax = eccentricVelMax * 10, eccentricWattAvg = eccentricWattAvg * 10, eccentricWattMax = eccentricWattMax * 10, metric_unit_version = 2 WHERE metric_unit_version = 1",
        "DELETE FROM ExerciseMvt",
        "DELETE FROM VelocityOneRepMaxEstimate",
    )

    // Migration 66: Retire mobile Intervals.icu outbound sync tables added in 63.sqm.
    // Child table dropped before WorkoutCompletionJournal so FK-enabled drivers never error.
    // Mirrors 66.sqm exactly.
    66 -> listOf(
        "DROP TABLE IF EXISTS WorkoutCompletionJournalChild",
        "DROP TABLE IF EXISTS WorkoutCompletionJournal",
        "DROP TABLE IF EXISTS WorkoutCompletionReceipt",
        "DROP TABLE IF EXISTS IntervalsOutbox",
        "DROP TABLE IF EXISTS IntervalsExternalIdReservation",
        "DROP TABLE IF EXISTS IntervalsConnection",
    )

    67 -> listOf(
        "ALTER TABLE WorkoutSession ADD COLUMN workout_completed_at_ms INTEGER",
    )

    68 -> listOf(
        "DROP INDEX IF EXISTS idx_rpg_attributes_profile",
        """DELETE FROM RpgAttributes
        WHERE id IN (
            SELECT duplicate.id
            FROM RpgAttributes AS duplicate
            WHERE EXISTS (
                SELECT 1
                FROM RpgAttributes AS keeper
                WHERE keeper.profile_id = duplicate.profile_id
                  AND (
                      COALESCE(keeper.lastComputed, 0) > COALESCE(duplicate.lastComputed, 0)
                      OR (
                          COALESCE(keeper.lastComputed, 0) = COALESCE(duplicate.lastComputed, 0)
                          AND keeper.id > duplicate.id
                      )
                  )
            )
        )""".trimIndent(),
        "CREATE UNIQUE INDEX IF NOT EXISTS idx_rpg_attributes_profile ON RpgAttributes(profile_id)",
    )

    69 -> listOf(
        "CREATE INDEX IF NOT EXISTS idx_assessment_result_session ON AssessmentResult(assessmentSessionId)",
        "CREATE INDEX IF NOT EXISTS idx_completed_set_planned_set ON CompletedSet(planned_set_id)",
        "CREATE INDEX IF NOT EXISTS idx_cycle_day_routine ON CycleDay(routine_id)",
        "CREATE INDEX IF NOT EXISTS idx_routine_group ON Routine(groupId)",
        "CREATE INDEX IF NOT EXISTS idx_polar_ecg_segment_wall ON PolarEcgSegment(wallClockTimestampMs)",
        "CREATE INDEX IF NOT EXISTS idx_session_server_id ON WorkoutSession(serverId)",
    )

    70 -> listOf(
        "ALTER TABLE RepMetric ADD COLUMN power_method TEXT",
    )

    // Migration 71: power-loss autostop durable companions (issue #1392, packet P4).
    // Additive only (SQLite API-26). Attempt rows carry no FK to RepMetric so the
    // completion commit's rep-row replacement can never cascade them away.
    71 -> listOf(
        """CREATE TABLE IF NOT EXISTS PowerLossSetCompanion (
            session_id TEXT NOT NULL,
            set_id TEXT NOT NULL,
            metric_version INTEGER NOT NULL DEFAULT 1,
            target_mode TEXT NOT NULL,
            threshold_percent INTEGER NOT NULL,
            max_working_reps INTEGER,
            require_two_consecutive INTEGER NOT NULL DEFAULT 0 CHECK(require_two_consecutive IN (0, 1)),
            saved_nominal_reps INTEGER,
            active_cables TEXT NOT NULL,
            active_cable_provenance TEXT NOT NULL,
            reference_working_ordinal INTEGER,
            reference_mcp_watts REAL,
            reference_rom_a_mm REAL,
            reference_rom_b_mm REAL,
            trigger_working_ordinal INTEGER,
            winner_reason TEXT,
            short_rom_observed INTEGER NOT NULL DEFAULT 0 CHECK(short_rom_observed IN (0, 1)),
            power_loss_observed INTEGER NOT NULL DEFAULT 0 CHECK(power_loss_observed IN (0, 1)),
            loss_percent_at_decision REAL,
            created_at INTEGER NOT NULL,
            PRIMARY KEY (session_id, set_id),
            FOREIGN KEY (session_id) REFERENCES WorkoutSession(id) ON DELETE CASCADE
        )""",
        "CREATE INDEX IF NOT EXISTS idx_power_loss_set_session ON PowerLossSetCompanion(session_id)",
        """CREATE TABLE IF NOT EXISTS PowerLossAttemptCompanion (
            session_id TEXT NOT NULL,
            set_id TEXT NOT NULL,
            working_concentric_ordinal INTEGER NOT NULL,
            legacy_rep_index INTEGER,
            completed INTEGER NOT NULL DEFAULT 0 CHECK(completed IN (0, 1)),
            mcp_watts REAL,
            eccentric_power_watts REAL,
            concentric_duration_ms INTEGER,
            eccentric_duration_ms INTEGER,
            loss_percent_at_decision REAL,
            reference_working_ordinal INTEGER,
            rom_a_mm REAL,
            rom_b_mm REAL,
            rom_a_percent_of_reference REAL,
            rom_b_percent_of_reference REAL,
            rom_trustworthy INTEGER NOT NULL DEFAULT 0 CHECK(rom_trustworthy IN (0, 1)),
            quality TEXT NOT NULL DEFAULT '',
            short_rom INTEGER NOT NULL DEFAULT 0 CHECK(short_rom IN (0, 1)),
            power_loss_qualified INTEGER NOT NULL DEFAULT 0 CHECK(power_loss_qualified IN (0, 1)),
            PRIMARY KEY (session_id, working_concentric_ordinal),
            FOREIGN KEY (session_id) REFERENCES WorkoutSession(id) ON DELETE CASCADE
        )""",
        "CREATE INDEX IF NOT EXISTS idx_power_loss_attempt_session_set ON PowerLossAttemptCompanion(session_id, set_id)",
    )

    // Migration 72: per-exercise power-loss target config (issue #1392, packet P4
    // remainder). Additive only (SQLite API-26). Absent row = inert REP_TARGET
    // defaults with NULLs — never fabricated zeros. Local-only config: no wire keys.
    72 -> listOf(
        """CREATE TABLE IF NOT EXISTS PowerLossExerciseConfig (
            routine_exercise_id TEXT NOT NULL PRIMARY KEY,
            format_version INTEGER NOT NULL DEFAULT 1,
            target_mode TEXT NOT NULL,
            threshold_percent INTEGER NOT NULL,
            max_working_reps INTEGER,
            require_two_consecutive INTEGER NOT NULL DEFAULT 0 CHECK(require_two_consecutive IN (0, 1)),
            saved_nominal_reps INTEGER,
            updated_at INTEGER NOT NULL,
            FOREIGN KEY (routine_exercise_id) REFERENCES RoutineExercise(id) ON DELETE CASCADE
        )""",
    )

    // Migration 73: local-only routine effort, keyed by owner and execution.
    73 -> listOf(
        """CREATE TABLE IF NOT EXISTS RoutineEffortRating (
            profile_id TEXT NOT NULL,
            routine_session_id TEXT NOT NULL,
            score INTEGER NOT NULL CHECK(typeof(score) = 'integer' AND score BETWEEN 6 AND 10),
            PRIMARY KEY (profile_id, routine_session_id)
        )""",
    )

    else -> emptyList()
}


