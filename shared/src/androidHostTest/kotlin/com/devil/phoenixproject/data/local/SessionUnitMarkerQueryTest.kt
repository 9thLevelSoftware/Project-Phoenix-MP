package com.devil.phoenixproject.data.local

import com.devil.phoenixproject.database.PhoenixDatabase
import com.devil.phoenixproject.testutil.createTestDriver
import kotlin.test.assertEquals
import org.junit.Test

/**
 * RCA #552: the portal push reads each session's own `metric_unit_version` only for rows
 * whose origin is local (`portalOrigin = 0`). A portal-pulled row carries the portal's
 * marker, which mobile never receives, so it must never be reported as proven.
 */
class SessionUnitMarkerQueryTest {

    private val driver = createTestDriver()
    private val queries = PhoenixDatabase(driver).phoenixDatabaseQueries

    @Test
    fun `local rows report their stored marker and portal-pulled rows report nothing`() {
        insertSession(id = "local-corrected", marker = 2, portalOrigin = 0)
        insertSession(id = "local-legacy", marker = 1, portalOrigin = 0)
        insertSession(id = "portal-pulled", marker = 2, portalOrigin = 1)

        val rows = queries.selectSessionUnitMarkersForIds(
            listOf("local-corrected", "local-legacy", "portal-pulled", "missing"),
        ).executeAsList().associate { it.id to it.metric_unit_version.toInt() }

        assertEquals(mapOf("local-corrected" to 2, "local-legacy" to 1), rows)
    }

    private fun insertSession(id: String, marker: Int, portalOrigin: Int) {
        driver.execute(
            null,
            "INSERT INTO WorkoutSession (id, timestamp, mode, targetReps, weightPerCableKg, " +
                "avgMcvMmS, heaviestLiftKg, totalVelocityLossPercent, portalOrigin, metric_unit_version) " +
                "VALUES ('$id', 1700000000000, 'OldSchool', 5, 20.0, 45.0, 20.0, 25.0, $portalOrigin, $marker)",
            0,
        )
    }
}
