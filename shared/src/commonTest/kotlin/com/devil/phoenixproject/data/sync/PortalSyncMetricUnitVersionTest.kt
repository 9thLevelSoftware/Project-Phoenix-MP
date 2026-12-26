package com.devil.phoenixproject.data.sync

import com.devil.phoenixproject.domain.model.PAIRED_CABLE_POWER_METHOD
import com.devil.phoenixproject.domain.model.RepMetricData
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.util.METRIC_UNIT_VERSION_LEGACY
import com.devil.phoenixproject.util.METRIC_UNIT_VERSION_MM
import com.devil.phoenixproject.util.metricUnitVersionWire
import com.devil.phoenixproject.util.telemetryMetricUnitVersionWire
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * RCA #552 mobile marker emission. `metric_unit_version` (1 = legacy, 2 = corrected) is
 * carried on the session, rep summary and telemetry sample wire objects. Each marker
 * describes only its own row's measurements:
 *  - session: the session row's stored marker, never a sibling's or the parent's;
 *  - rep summary: the RepMetric row's stored marker (scalars);
 *  - telemetry: the curve samples. A stored 2 cannot prove the curves are not
 *    historical (migration 65 rescaled scalars only), so only a proven legacy row
 *    (stored 1) marks its samples. Otherwise the key is omitted.
 */
class PortalSyncMetricUnitVersionTest {

    @Test
    fun `corrected session and rep summary carry 2 and telemetry is not certified`() {
        val result = build(
            swr(session(id = "s-corrected"), sessionMarker = METRIC_UNIT_VERSION_MM, repVersion = METRIC_UNIT_VERSION_MM),
        )

        val session = result.sessions.single()
        assertEquals(2, session.metricUnitVersion)
        assertEquals(2, session.repSummaries().single().metricUnitVersion)
        assertTrue(result.telemetry.isNotEmpty(), "fixture must produce telemetry")
        assertTrue(
            result.telemetry.all { it.metricUnitVersion == null },
            "a corrected row must not certify curve samples that may be historical",
        )
    }

    @Test
    fun `legacy session rep and telemetry carry 1`() {
        val result = build(
            swr(session(id = "s-legacy"), sessionMarker = METRIC_UNIT_VERSION_LEGACY, repVersion = METRIC_UNIT_VERSION_LEGACY),
        )

        val session = result.sessions.single()
        assertEquals(1, session.metricUnitVersion)
        assertEquals(1, session.repSummaries().single().metricUnitVersion)
        assertTrue(result.telemetry.isNotEmpty(), "fixture must produce telemetry")
        assertTrue(result.telemetry.all { it.metricUnitVersion == 1 })
    }

    @Test
    fun `unknown session origin omits the key on the wire but keeps the rep marker`() {
        val result = build(
            swr(session(id = "s-unknown"), sessionMarker = null, repVersion = METRIC_UNIT_VERSION_MM),
        )

        val session = result.sessions.single()
        assertNull(session.metricUnitVersion)
        assertFalse(sessionJson(session).containsKey("metric_unit_version"))
        assertEquals(2, session.repSummaries().single().metricUnitVersion)
    }

    @Test
    fun `corrected rep beside a legacy sibling row keeps the group unmarked and its samples unmarked`() {
        // A routine group: one corrected row and one legacy row with curve samples.
        val group = "routine-group-1"
        val result = build(
            swr(session(id = "a", routineSessionId = group, timestamp = 1_700_000_000_000L), sessionMarker = 2, repVersion = 2),
            swr(session(id = "b", routineSessionId = group, timestamp = 1_700_000_100_000L), sessionMarker = 1, repVersion = 1),
        )

        val portal = result.sessions.single()
        assertNull(portal.metricUnitVersion, "a mixed group cannot be certified by one marker")
        val reps = portal.exercises.flatMap { ex -> ex.sets.flatMap { it.repSummaries } }
        assertEquals(listOf(2, 1), reps.map { it.metricUnitVersion }, "each rep keeps its own row's marker")
        val telemetryBySet = result.telemetry.groupBy { it.setId }
        val correctedSetId = portal.exercises.first { it.id == "a" }.sets.single().id
        val legacySetId = portal.exercises.first { it.id == "b" }.sets.single().id
        assertTrue(telemetryBySet.getValue(correctedSetId).all { it.metricUnitVersion == null })
        assertTrue(telemetryBySet.getValue(legacySetId).all { it.metricUnitVersion == 1 })
    }

    @Test
    fun `routine group with agreeing rows carries the shared marker`() {
        val group = "routine-group-2"
        val result = build(
            swr(session(id = "a", routineSessionId = group), sessionMarker = 2, repVersion = 2),
            swr(session(id = "b", routineSessionId = group), sessionMarker = 2, repVersion = 2),
        )

        assertEquals(2, result.sessions.single().metricUnitVersion)
    }

    @Test
    fun `the session marker is the row's own and not inherited from a sibling`() {
        val group = "routine-group-3"
        val result = build(
            swr(session(id = "a", routineSessionId = group), sessionMarker = null, repVersion = 2),
            swr(session(id = "b", routineSessionId = group), sessionMarker = 2, repVersion = 2),
        )

        assertNull(
            result.sessions.single().metricUnitVersion,
            "a row with unknown origin makes the group unknown, even beside a corrected sibling",
        )
    }

    @Test
    fun `wire helpers pass only proven markers`() {
        assertEquals(1, metricUnitVersionWire(1))
        assertEquals(2, metricUnitVersionWire(2))
        assertNull(metricUnitVersionWire(0))
        assertNull(metricUnitVersionWire(3))
        assertNull(metricUnitVersionWire(null))

        assertEquals(1, telemetryMetricUnitVersionWire(1))
        assertNull(telemetryMetricUnitVersionWire(2), "stored 2 cannot prove curve origin")
        assertNull(telemetryMetricUnitVersionWire(null))
    }

    // ─── helpers ────────────────────────────────────────────────────

    private fun build(vararg rows: PortalSyncAdapter.SessionWithReps) =
        PortalSyncAdapter.toPortalWorkoutSessionsWithTelemetry(rows.toList(), "user-1")

    private fun swr(
        session: WorkoutSession,
        sessionMarker: Int?,
        repVersion: Int,
    ): PortalSyncAdapter.SessionWithReps = PortalSyncAdapter.SessionWithReps(
        session = session,
        repMetrics = listOf(rep(repVersion)),
        sessionMetricUnitVersion = sessionMarker,
    )

    private fun session(
        id: String,
        routineSessionId: String? = null,
        timestamp: Long = 1_700_000_000_000L,
    ): WorkoutSession = WorkoutSession(
        id = id,
        timestamp = timestamp,
        mode = "Old School",
        reps = 10,
        weightPerCableKg = 20f,
        duration = 60_000L,
        totalReps = 10,
        warmupReps = 1,
        workingReps = 9,
        exerciseName = "Bench Press",
        exerciseId = "ex-catalog-1",
        routineSessionId = routineSessionId,
        routineName = "Push Day",
        totalVolumeKg = 1800f,
        rpe = 8,
        updatedAt = 1_700_000_060_000L,
    )

    private fun rep(version: Int): RepMetricData = RepMetricData(
        repNumber = 1,
        isWarmup = false,
        startTimestamp = 1_700_000_000_000L,
        endTimestamp = 1_700_000_002_500L,
        durationMs = 2500L,
        concentricDurationMs = 1000L,
        concentricPositions = floatArrayOf(0f, 100f, 200f),
        concentricLoadsA = floatArrayOf(10f, 12f, 11f),
        concentricLoadsB = floatArrayOf(10f, 12f, 11f),
        concentricVelocities = floatArrayOf(400f, 500f, 600f),
        concentricTimestamps = longArrayOf(0L, 500L, 1000L),
        eccentricDurationMs = 1500L,
        eccentricPositions = floatArrayOf(200f, 100f, 0f),
        eccentricLoadsA = floatArrayOf(11f, 10f, 9f),
        eccentricLoadsB = floatArrayOf(11f, 10f, 9f),
        eccentricVelocities = floatArrayOf(300f, 400f, 350f),
        eccentricTimestamps = longArrayOf(0L, 500L, 1000L),
        peakForceA = 15f,
        peakForceB = 15f,
        avgForceConcentricA = 10f,
        avgForceConcentricB = 10f,
        avgForceEccentricA = 8f,
        avgForceEccentricB = 8f,
        peakVelocity = 800f,
        avgVelocityConcentric = 500f,
        avgVelocityEccentric = 350f,
        rangeOfMotionMm = 300f,
        peakPowerWatts = 300f,
        avgPowerWatts = 200f,
        metricUnitVersion = version,
        powerMethod = PAIRED_CABLE_POWER_METHOD,
    )

    private fun PortalWorkoutSessionDto.repSummaries(): List<PortalRepSummaryDto> =
        exercises.flatMap { ex -> ex.sets.flatMap { it.repSummaries } }

    private fun sessionJson(session: PortalWorkoutSessionDto): JsonObject {
        val array: JsonArray = PortalWireJson.parseToJsonElement(
            PortalWireJson.encodeToString(ListSerializer(PortalWorkoutSessionDto.serializer()), listOf(session)),
        ).jsonArray
        return array.single().jsonObject
    }
}
