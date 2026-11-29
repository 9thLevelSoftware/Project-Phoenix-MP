package com.devil.phoenixproject.data.local

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver

/**
 * Versions 67–70 have two histories. Before the ordinary version loop (and outside
 * its duplicate-DDL fallback), identify the persisted history and replay only the missing
 * main steps. The caller's upgrade transaction owns these writes. 71/72.sqm are additive
 * CREATE IF NOT EXISTS, so pre-existing feature evidence is never rebuilt or replaced.
 */
internal fun reconcileForkedMigrationHistory(driver: SqlDriver, oldVersion: Long) {
    if (oldVersion !in 67L..70L) return

    fun reject(): Nothing = throw DatabaseFileMigrationException(
        DatabaseMigrationFailureCode.TARGET_VALIDATION_FAILED,
        "Unrecognized Phoenix schema history at version $oldVersion; upgrade stopped.",
    )
    fun columns(table: String) = driver.executeQuery(null, "PRAGMA table_info($table)", { rows ->
        QueryResult.Value(buildMap {
            while (rows.next().value) put(rows.getString(1), listOf(rows.getString(2), rows.getLong(3), rows.getString(4), rows.getLong(5)))
        })
    }, 0).value

    val definitions = driver.executeQuery(null, "SELECT name, sql FROM sqlite_master WHERE sql IS NOT NULL", { rows ->
        QueryResult.Value(buildMap {
            while (rows.next().value) put(rows.getString(0)!!.lowercase(), rows.getString(1)!!)
        })
    }, 0).value
    // Match constraints, composite keys, FK targets and index definitions, not just names.
    // sqlite_master omits IF NOT EXISTS; fresh and migrated DDL may use different spacing.
    fun normalize(sql: String) = ddlTokens.findAll(sql.replace("IF NOT EXISTS ", ""))
        .map { it.value }.toList()
    fun matches(step: Int, present: Boolean): Boolean = getMigrationStatements(step).all { sql ->
        val name = sql.substringAfter("IF NOT EXISTS ").takeWhile { it != ' ' && it != '(' }.lowercase()
        val stored = definitions[name]
        if (present) stored != null && normalize(stored) == normalize(sql) else stored == null
    }

    // Main v69/v70 has no power-loss objects. Leave its normal migration/heal path alone.
    if (oldVersion >= 69L && matches(71, false) && matches(72, false)) return

    // Neither branch can predate the shared v66 unit-correction migration.
    val session = columns("WorkoutSession")
    if ("metric_unit_version" !in session || listOf("MetricSample", "RepMetric", "RepBiomechanics", "PhaseStatistics").any {
            "metric_unit_version" !in columns(it)
        }
    ) reject()
    val timestamp = session["workout_completed_at_ms"]
    if (timestamp != null && timestamp != listOf("INTEGER", 0L, null, 0L)) reject()

    if (oldVersion >= 69L) {
        // The rebased feature kept main 66/67, but used 68/69 for the companions.
        if (timestamp == null || !matches(63, false) || !matches(71, true) || !matches(72, oldVersion == 70L)) reject()
        for (step in 68 until oldVersion.toInt()) {
            getMigrationStatements(step).forEach { driver.execute(null, it, 0) }
        }
        return
    }
    if (matches(63, false) && matches(71, false) && matches(72, false) && (timestamp != null) == (oldVersion == 68L)) return
    if (!(timestamp == null && matches(63, true) && matches(71, true) && matches(72, oldVersion == 68L))) reject()

    // Feature 67 missed main 66; feature 68 also missed main 67. Do not replay the
    // shared unit-scaling migration, or swallow a failed DROP/ALTER as recoverable.
    for (step in 66 until oldVersion.toInt()) {
        getMigrationStatements(step).forEach { driver.execute(null, it, 0) }
    }
}

private val ddlTokens = Regex("'[^']*'|[A-Za-z0-9_]+|[^\\s]")
