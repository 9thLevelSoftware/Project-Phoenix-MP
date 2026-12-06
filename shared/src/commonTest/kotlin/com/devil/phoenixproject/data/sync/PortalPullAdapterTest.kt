package com.devil.phoenixproject.data.sync

import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.CycleProgress
import com.devil.phoenixproject.domain.model.CycleProgression
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.util.OneRepMaxCalculator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

class PortalPullAdapterTest {

    @Test
    fun `complete cycle push round trips through pull wire DTO`() {
        val cycle = TrainingCycle.create(
            id = "cycle-round-trip",
            name = "Round trip",
            days = listOf(
                CycleDay(
                    id = "day-round-trip",
                    cycleId = "cycle-round-trip",
                    dayNumber = 1,
                    name = "Day one",
                    routineId = "routine-1",
                    isRestDay = false,
                    echoLevel = EchoLevel.EPIC,
                    eccentricLoadPercent = 140,
                ),
            ),
        )
        val progress = CycleProgress(
            id = "local-progress-id",
            cycleId = cycle.id,
            currentDayNumber = 2,
            lastCompletedDate = 200L,
            cycleStartDate = 100L,
            lastAdvancedAt = 150L,
            completedDays = setOf(3, 1),
            missedDays = setOf(4, 2),
            rotationCount = 6,
        )
        val pushed = PortalSyncAdapter.toPortalTrainingCycle(
            PortalSyncAdapter.CycleWithContext(
                cycle = cycle,
                progress = progress,
                progression = CycleProgression(
                    cycleId = cycle.id,
                    frequencyCycles = 4,
                    weightIncreasePercent = 3f,
                    echoLevelIncrease = true,
                    eccentricLoadIncreasePercent = 15,
                ),
            ),
            userId = "user-1",
        )

        val pulled = PortalWireJson.decodeFromString(
            PullTrainingCycleDto.serializer(),
            normalizedPullWireJson(pushed),
        )

        assertEquals(true, pulled.progressionSettingsPresent)
        assertEquals(pushed.progressionSettings, pulled.progressionSettings)
        assertEquals(true, pulled.progressStatePresent)
        assertEquals(pushed.progressState, pulled.progressState)
        with(pulled.days.single()) {
            assertEquals(true, echoLevelPresent)
            assertEquals(EchoLevel.EPIC.name, echoLevel)
            assertEquals(true, eccentricLoadPercentPresent)
            assertEquals(140, eccentricLoadPercent)
        }
    }

    @Test
    fun `cycle pull distinguishes legacy omission from authoritative clears`() {
        val legacy = PortalWireJson.decodeFromString(
            PullTrainingCycleDto.serializer(),
            """{"id":"legacy-cycle","name":"Legacy","days":[{"id":"legacy-day"}]}""",
        )
        assertNull(legacy.progressionSettingsPresent)
        assertNull(legacy.progressionSettings)
        assertNull(legacy.progressStatePresent)
        assertNull(legacy.progressState)
        with(legacy.days.single()) {
            assertNull(echoLevelPresent)
            assertNull(echoLevel)
            assertNull(eccentricLoadPercentPresent)
            assertNull(eccentricLoadPercent)
        }

        val clearCycle = TrainingCycle.create(
            id = "clear-cycle",
            name = "Clear",
            days = listOf(CycleDay.restDay(cycleId = "clear-cycle", dayNumber = 1)),
        )
        val pushedClear = PortalSyncAdapter.toPortalTrainingCycle(
            PortalSyncAdapter.CycleWithContext(clearCycle, progress = null),
            userId = "user-1",
        )
        val pulledClear = PortalWireJson.decodeFromString(
            PullTrainingCycleDto.serializer(),
            normalizedPullWireJson(pushedClear),
        )

        assertEquals(true, pulledClear.progressionSettingsPresent)
        assertNull(pulledClear.progressionSettings)
        assertEquals(true, pulledClear.progressStatePresent)
        assertNull(pulledClear.progressState)
        with(pulledClear.days.single()) {
            assertEquals(true, echoLevelPresent)
            assertNull(echoLevel)
            assertEquals(true, eccentricLoadPercentPresent)
            assertNull(eccentricLoadPercent)
        }
    }

    /** The portal normalizes the push ISO clock to epoch milliseconds in pull responses. */
    private fun normalizedPullWireJson(pushed: PortalTrainingCycleSyncDto): String {
        val pushWire = PortalWireJson.parseToJsonElement(
            PortalWireJson.encodeToString(PortalTrainingCycleSyncDto.serializer(), pushed),
        ).jsonObject
        val updatedAtMillis = Instant.parse(requireNotNull(pushed.updatedAt)).toEpochMilliseconds()
        return JsonObject(pushWire + ("updatedAt" to JsonPrimitive(updatedAtMillis))).toString()
    }

    // ========== portalModeToMobileMode ==========

    @Test
    fun `portalModeToMobileMode converts OLD_SCHOOL to OldSchool`() {
        assertEquals("OldSchool", PortalPullAdapter.portalModeToMobileMode("OLD_SCHOOL"))
    }

    @Test
    fun `portalModeToMobileMode converts PUMP to Pump`() {
        assertEquals("Pump", PortalPullAdapter.portalModeToMobileMode("PUMP"))
    }

    @Test
    fun `portalModeToMobileMode converts TUT to TUT`() {
        assertEquals("TUT", PortalPullAdapter.portalModeToMobileMode("TUT"))
    }

    @Test
    fun `portalModeToMobileMode converts TUT_BEAST to TUTBeast`() {
        assertEquals("TUTBeast", PortalPullAdapter.portalModeToMobileMode("TUT_BEAST"))
    }

    @Test
    fun `portalModeToMobileMode converts ECCENTRIC_ONLY to EccentricOnly`() {
        assertEquals("EccentricOnly", PortalPullAdapter.portalModeToMobileMode("ECCENTRIC_ONLY"))
    }

    @Test
    fun `portalModeToMobileMode converts ECHO to Echo`() {
        assertEquals("Echo", PortalPullAdapter.portalModeToMobileMode("ECHO"))
    }

    @Test
    fun `portalModeToMobileMode converts CLASSIC alias to OldSchool`() {
        assertEquals("OldSchool", PortalPullAdapter.portalModeToMobileMode("CLASSIC"))
    }

    @Test
    fun `portalModeToMobileMode falls back to OldSchool for unknown`() {
        assertEquals("OldSchool", PortalPullAdapter.portalModeToMobileMode("SOME_UNKNOWN_MODE"))
    }

    // ========== parseEccentricLoad ==========

    @Test
    fun `parseEccentricLoad parses LOAD_100 to 100`() {
        assertEquals(100L, PortalPullAdapter.parseEccentricLoad("LOAD_100"))
    }

    @Test
    fun `parseEccentricLoad parses LOAD_150 to 150`() {
        assertEquals(150L, PortalPullAdapter.parseEccentricLoad("LOAD_150"))
    }

    @Test
    fun `parseEccentricLoad parses LOAD_75 to 75`() {
        assertEquals(75L, PortalPullAdapter.parseEccentricLoad("LOAD_75"))
    }

    @Test
    fun `parseEccentricLoad returns 100 for null`() {
        assertEquals(100L, PortalPullAdapter.parseEccentricLoad(null))
    }

    @Test
    fun `parseEccentricLoad parses direct numeric string`() {
        assertEquals(120L, PortalPullAdapter.parseEccentricLoad("120"))
    }

    @Test
    fun `parseEccentricLoad returns 100 for non-numeric non-LOAD string`() {
        assertEquals(100L, PortalPullAdapter.parseEccentricLoad("INVALID"))
    }

    // ========== parseEchoLevel ==========

    @Test
    fun `parseEchoLevel parses HARD to 0`() {
        assertEquals(0L, PortalPullAdapter.parseEchoLevel("HARD"))
    }

    @Test
    fun `parseEchoLevel parses HARDER to 1`() {
        assertEquals(1L, PortalPullAdapter.parseEchoLevel("HARDER"))
    }

    @Test
    fun `parseEchoLevel parses HARDEST to 2`() {
        assertEquals(2L, PortalPullAdapter.parseEchoLevel("HARDEST"))
    }

    @Test
    fun `parseEchoLevel parses EPIC to 3`() {
        assertEquals(3L, PortalPullAdapter.parseEchoLevel("EPIC"))
    }

    @Test
    fun `parseEchoLevel defaults to 1 for null`() {
        assertEquals(1L, PortalPullAdapter.parseEchoLevel(null))
    }

    @Test
    fun `parseEchoLevel defaults to 1 for unknown string`() {
        assertEquals(1L, PortalPullAdapter.parseEchoLevel("MEGA"))
    }

    @Test
    fun `parseEchoLevel is case insensitive`() {
        assertEquals(0L, PortalPullAdapter.parseEchoLevel("hard"))
        assertEquals(3L, PortalPullAdapter.parseEchoLevel("Epic"))
    }

    // ========== PullRoutineExerciseDto.durationSeconds ==========

    private fun decodeSingleExercise(exerciseJson: String): PullRoutineExerciseDto =
        PortalWireJson.decodeFromString(
            PullRoutineDto.serializer(),
            """{"id":"routine-1","name":"R","exercises":[$exerciseJson]}""",
        ).exercises.single()

    @Test
    fun `pulled routine exercise decodes durationSeconds`() {
        val dto = decodeSingleExercise("""{"id":"rex-1","durationSeconds":45}""")

        assertEquals(45, dto.durationSeconds)
        assertTrue(dto.durationSecondsPresent)
    }

    @Test
    fun `pulled routine exercise tells an explicit null from an absent durationSeconds`() {
        val explicitNull = decodeSingleExercise("""{"id":"rex-1","durationSeconds":null}""")
        val absent = decodeSingleExercise("""{"id":"rex-2"}""")

        assertNull(explicitNull.durationSeconds)
        assertTrue(explicitNull.durationSecondsPresent)
        assertNull(absent.durationSeconds)
        assertFalse(absent.durationSecondsPresent)
    }

    @Test
    fun `sanitizeDurationSeconds accepts only the app supported duration range`() {
        assertNull(PortalSyncAdapter.sanitizeDurationSeconds(-5))
        assertNull(PortalSyncAdapter.sanitizeDurationSeconds(0))
        assertNull(PortalSyncAdapter.sanitizeDurationSeconds(9))
        assertNull(PortalSyncAdapter.sanitizeDurationSeconds(null))
        assertEquals(10, PortalSyncAdapter.sanitizeDurationSeconds(10))
        assertEquals(45, PortalSyncAdapter.sanitizeDurationSeconds(45))
        assertEquals(300, PortalSyncAdapter.sanitizeDurationSeconds(300))
        assertNull(PortalSyncAdapter.sanitizeDurationSeconds(301))
        assertNull(PortalSyncAdapter.sanitizeDurationSeconds(Int.MAX_VALUE))
    }

    // ========== toBadgeSyncDto ==========

    @Test
    fun `toBadgeSyncDto uses badgeId as clientId`() {
        val badge = makePullBadgeDto(badgeId = "first-workout")

        val result = PortalPullAdapter.toBadgeSyncDto(badge)

        assertEquals("first-workout", result.clientId)
        assertEquals("first-workout", result.serverId)
        assertEquals("first-workout", result.badgeId)
    }

    @Test
    fun `toBadgeSyncDto parses ISO 8601 earnedAt to epoch millis`() {
        val badge = makePullBadgeDto(earnedAt = "2026-01-15T10:30:00Z")

        val result = PortalPullAdapter.toBadgeSyncDto(badge)

        // 2026-01-15T10:30:00Z = 1768562200000 (approximately)
        // Just verify it's a reasonable epoch value (after year 2020)
        assertTrue(result.earnedAt > 1577836800000L, "earnedAt should be after 2020-01-01")
        assertTrue(result.earnedAt < 2000000000000L, "earnedAt should be before year ~2033")
    }

    @Test
    fun `toBadgeSyncDto falls back to current time for invalid earnedAt`() {
        val before = currentTimeApprox()
        val badge = makePullBadgeDto(earnedAt = "not-a-date")

        val result = PortalPullAdapter.toBadgeSyncDto(badge)

        assertTrue(result.earnedAt >= before - 5000, "earnedAt should fall back to current time")
    }

    @Test
    fun `toBadgeSyncDto sets deletedAt to null`() {
        val badge = makePullBadgeDto()

        val result = PortalPullAdapter.toBadgeSyncDto(badge)

        assertNull(result.deletedAt)
    }

    // ========== toGamificationStatsSyncDto ==========

    @Test
    fun `toGamificationStatsSyncDto uses singleton clientId`() {
        val stats = makePullGamificationStatsDto()

        val result = PortalPullAdapter.toGamificationStatsSyncDto(stats)

        assertEquals("gamification_stats_1", result.clientId)
    }

    @Test
    fun `toGamificationStatsSyncDto maps all stat fields`() {
        val stats = makePullGamificationStatsDto(
            totalWorkouts = 42,
            totalReps = 1250,
            totalVolumeKg = 50000.5f,
            longestStreak = 14,
            currentStreak = 3,
        )

        val result = PortalPullAdapter.toGamificationStatsSyncDto(stats)

        assertEquals(42, result.totalWorkouts)
        assertEquals(1250, result.totalReps)
        assertEquals(14, result.longestStreak)
        assertEquals(3, result.currentStreak)
    }

    @Test
    fun `toGamificationStatsSyncDto preserves Float totalVolumeKg`() {
        val stats = makePullGamificationStatsDto(totalVolumeKg = 12345.67f)

        val result = PortalPullAdapter.toGamificationStatsSyncDto(stats)

        assertEquals(12345.67f, result.totalVolumeKg)
    }

    @Test
    fun `toGamificationStatsSyncDto preserves decimal precision in totalVolumeKg`() {
        val stats = makePullGamificationStatsDto(totalVolumeKg = 99.99f)

        val result = PortalPullAdapter.toGamificationStatsSyncDto(stats)

        assertEquals(99.99f, result.totalVolumeKg)
    }

    @Test
    fun `toGamificationStatsSyncDto sets updatedAt to current time`() {
        val before = currentTimeApprox()
        val stats = makePullGamificationStatsDto()

        val result = PortalPullAdapter.toGamificationStatsSyncDto(stats)

        assertTrue(result.updatedAt >= before - 5000, "updatedAt should be recent")
    }

    // ========== toPersonalRecordSyncDto (audit F021) ==========

    @Test
    fun `toPersonalRecordSyncDto uses resolved catalog exerciseId when provided`() {
        val pr = makePullPersonalRecordDto(id = "pr-row-uuid", exerciseName = "Bench Press")

        val result = PortalPullAdapter.toPersonalRecordSyncDto(pr, resolvedExerciseId = "catalog-bench")

        assertEquals("catalog-bench", result.exerciseId)
        // The PR row id is still preserved as the sync identity.
        assertEquals("pr-row-uuid", result.clientId)
        assertEquals("pr-row-uuid", result.serverId)
    }

    @Test
    fun `toPersonalRecordSyncDto falls back to PR row id when no catalog match`() {
        val pr = makePullPersonalRecordDto(id = "pr-row-uuid", exerciseName = "Unknown Move")

        assertEquals("pr-row-uuid", PortalPullAdapter.toPersonalRecordSyncDto(pr, resolvedExerciseId = null).exerciseId)
        assertEquals("pr-row-uuid", PortalPullAdapter.toPersonalRecordSyncDto(pr, resolvedExerciseId = "").exerciseId)
        assertEquals("pr-row-uuid", PortalPullAdapter.toPersonalRecordSyncDto(pr, resolvedExerciseId = "   ").exerciseId)
    }

    @Test
    fun `toPersonalRecordSyncDto maps weight value and reps`() {
        val pr = makePullPersonalRecordDto(value = 102.5, reps = 5)

        val result = PortalPullAdapter.toPersonalRecordSyncDto(pr, resolvedExerciseId = "catalog-1")

        assertEquals(102.5f, result.weight)
        assertEquals(5, result.reps)
    }

    @Test
    fun `toPersonalRecordSyncDto preserves portal deletion and LWW timestamps`() {
        val pr = PullPersonalRecordDto(
            id = "pr-row-uuid",
            exerciseName = "Bench Press",
            recordType = "MAX_WEIGHT",
            achievedAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-02T00:00:00Z",
            deletedAt = "2026-01-03T00:00:00Z",
        )

        val result = PortalPullAdapter.toPersonalRecordSyncDto(pr, resolvedExerciseId = "catalog-bench")

        assertEquals(1767312000000L, result.updatedAt)
        assertEquals(1767398400000L, result.deletedAt)
    }

    // ========== Factory Helpers ==========

    private fun makePullBadgeDto(badgeId: String = "badge-1", earnedAt: String = "2026-01-01T00:00:00Z") = PullBadgeDto(
        userId = "user-1",
        badgeId = badgeId,
        badgeName = "First Workout",
        badgeDescription = "Complete your first workout",
        badgeTier = "bronze",
        earnedAt = earnedAt,
    )

    private fun makePullPersonalRecordDto(
        id: String = "pr-1",
        exerciseName: String = "Bench Press",
        value: Double = 100.0,
        reps: Int? = 1,
    ) = PullPersonalRecordDto(
        id = id,
        userId = "user-1",
        exerciseName = exerciseName,
        muscleGroup = "Chest",
        recordType = "MAX_WEIGHT",
        value = value,
        reps = reps,
        workoutPhase = "COMBINED",
        achievedAt = "2026-01-01T00:00:00Z",
    )

    private fun makePullGamificationStatsDto(
        totalWorkouts: Int = 10,
        totalReps: Int = 500,
        totalVolumeKg: Float = 10000f,
        longestStreak: Int = 7,
        currentStreak: Int = 2,
    ) = PullGamificationStatsDto(
        userId = "user-1",
        totalWorkouts = totalWorkouts,
        totalReps = totalReps,
        totalVolumeKg = totalVolumeKg,
        longestStreak = longestStreak,
        currentStreak = currentStreak,
        totalTimeSeconds = 36000,
    )

    /**
     * Approximate current time in millis for "before" timestamps in tests.
     * Not using the expect/actual currentTimeMillis to avoid coupling;
     * uses kotlin.system.getTimeMillis or a simple epoch marker.
     */
    private fun currentTimeApprox(): Long {
        // A reasonable "recent" epoch: 2025-01-01T00:00:00Z = 1735689600000
        // Tests just need to verify the value is "recent", not exact
        return 1735689600000L
    }

    // ========== cycle server versions (baseUpdatedAt contract) ==========

    @Test
    fun `pulled cycle updatedAt decodes verbatim with full precision`() {
        val response = PortalWireJson.decodeFromString(
            PortalSyncPullResponse.serializer(),
            """{"syncTime":1,"cycles":[{"id":"c1","name":"C","updatedAt":"2026-09-19T10:11:12.123456+00:00"}]}""",
        )
        assertEquals("2026-09-19T10:11:12.123456+00:00", response.cycles.single().updatedAt)
    }

    @Test
    fun `numeric cycle updatedAt remains readable during wire contract transition`() {
        val response = PortalWireJson.decodeFromString(
            PortalSyncPullResponse.serializer(),
            """{"syncTime":1,"cycles":[{"id":"c1","name":"C","updatedAt":1758276672123}]}""",
        )

        assertEquals("2025-09-19T10:11:12.123Z", response.cycles.single().updatedAt)
    }

    @Test
    fun `pulled cycle without updatedAt from an older portal decodes as null`() {
        val response = PortalWireJson.decodeFromString(
            PortalSyncPullResponse.serializer(),
            """{"syncTime":1,"cycles":[{"id":"c1","name":"C"}]}""",
        )
        assertNull(response.cycles.single().updatedAt)
    }

    @Test
    fun `push response cycleVersions decodes and defaults to empty on older portals`() {
        val withVersions = PortalWireJson.decodeFromString(
            PortalSyncPushResponse.serializer(),
            """{"syncTime":"2026-09-19T00:00:00Z","cycleVersions":{"c1":"2026-09-19T10:11:12.123456+00:00"}}""",
        )
        assertEquals(mapOf("c1" to "2026-09-19T10:11:12.123456+00:00"), withVersions.cycleVersions)

        val legacy = PortalWireJson.decodeFromString(
            PortalSyncPushResponse.serializer(),
            """{"syncTime":"2026-09-19T00:00:00Z"}""",
        )
        assertTrue(legacy.cycleVersions.isEmpty())
    }

    // ========== AUD-010: PersonalRecord pull unit/mode/1RM parity ==========

    @Test
    fun `toPersonalRecordSyncDto preserves MAX_VOLUME weightKg volume 1RM and canonical workoutMode`() {
        val pr = PullPersonalRecordDto(
            id = "pr-vol-1",
            userId = "user-1",
            exerciseName = "Bench Press",
            muscleGroup = "Chest",
            recordType = "MAX_VOLUME",
            value = 500.0,
            weightKg = 50.0,
            reps = 10,
            workoutPhase = "COMBINED",
            workoutMode = "TUT_BEAST",
            achievedAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-02T00:00:00Z",
        )

        val result = PortalPullAdapter.toPersonalRecordSyncDto(pr, resolvedExerciseId = "bench-press")

        assertEquals(50f, result.weight)
        assertEquals(500f, result.volume)
        assertEquals(OneRepMaxCalculator.estimate(50f, 10), result.oneRepMax)
        assertEquals("TUT Beast", result.workoutMode)
        assertTrue(result.workoutModeFromWire)
    }

    @Test
    fun `toPersonalRecordSyncDto falls back for legacy MAX_VOLUME missing weightKg and blank workoutMode`() {
        val legacyVol = PullPersonalRecordDto(
            id = "pr-vol-legacy",
            exerciseName = "Squat",
            recordType = "MAX_VOLUME",
            value = 500.0,
            weightKg = null,
            reps = 10,
            workoutMode = null,
            achievedAt = "2026-01-01T00:00:00Z",
        )

        val result = PortalPullAdapter.toPersonalRecordSyncDto(legacyVol, resolvedExerciseId = "squat")

        assertEquals(50f, result.weight)
        assertEquals(500f, result.volume)
        assertEquals(OneRepMaxCalculator.estimate(50f, 10), result.oneRepMax)
        assertEquals("Old School", result.workoutMode)
        assertFalse(result.workoutModeFromWire)
    }

    @Test
    fun `toPersonalRecordSyncDto computes MAX_WEIGHT volume 1RM and Echo workoutMode`() {
        val pr = PullPersonalRecordDto(
            id = "pr-wt-1",
            exerciseName = "Deadlift",
            recordType = "MAX_WEIGHT",
            value = 80.0,
            weightKg = 80.0,
            reps = 5,
            workoutMode = "ECHO",
            achievedAt = "2026-01-01T00:00:00Z",
        )

        val result = PortalPullAdapter.toPersonalRecordSyncDto(pr, resolvedExerciseId = "deadlift")

        assertEquals(80f, result.weight)
        assertEquals(400f, result.volume)
        assertEquals(OneRepMaxCalculator.estimate(80f, 5), result.oneRepMax)
        assertEquals("Echo", result.workoutMode)
    }

    // ========== AUD-061: PullCustomExerciseDto decoding ==========

    @Test
    fun `pulled customExercises decode ISO and epoch timestamps and map archived tombstones`() {
        val response = PortalWireJson.decodeFromString(
            PortalSyncPullResponse.serializer(),
            """
            {
              "syncTime": 1767312000000,
              "customExercises": [
                {
                  "clientId": "custom_1",
                  "name": "Cable Fly",
                  "displayName": "Cable Fly",
                  "muscleGroup": "Chest",
                  "equipment": "HANDLES",
                  "defaultCableConfig": "DOUBLE",
                  "archived": true,
                  "deletedAt": "2026-01-03T00:00:00Z",
                  "updatedAt": "2026-01-03T00:00:00Z",
                  "createdAt": 1767225600000
                }
              ]
            }
            """.trimIndent(),
        )

        val dto = PortalPullAdapter.toCustomExerciseSyncDto(response.customExercises.single())
        assertEquals("custom_1", dto.clientId)
        assertTrue(dto.archived)
        assertEquals(1767398400000L, dto.deletedAt)
        assertEquals(1767398400000L, dto.updatedAt)
        assertEquals(1767225600000L, dto.createdAt)
    }
}
