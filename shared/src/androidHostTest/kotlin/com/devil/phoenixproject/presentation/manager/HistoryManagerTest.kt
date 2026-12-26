package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.presentation.screen.projectHomeRecentActivities
import com.devil.phoenixproject.testutil.FakePersonalRecordRepository
import com.devil.phoenixproject.testutil.FakeUserProfileRepository
import com.devil.phoenixproject.testutil.FakeWorkoutRepository
import com.devil.phoenixproject.testutil.TestCoroutineRule
import com.devil.phoenixproject.util.KmpLocalDate
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryManagerTest {

    @get:Rule
    val testCoroutineRule = TestCoroutineRule()

    private lateinit var fakeWorkoutRepository: FakeWorkoutRepository
    private lateinit var fakePersonalRecordRepository: FakePersonalRecordRepository
    private lateinit var fakeUserProfileRepository: FakeUserProfileRepository

    @Before
    fun setup() {
        fakeWorkoutRepository = FakeWorkoutRepository()
        fakePersonalRecordRepository = FakePersonalRecordRepository()
        fakeUserProfileRepository = FakeUserProfileRepository()
    }

    @Test
    fun `grouped history attaches profile scoped routine effort without changing sets`() = runTest {
        fakeUserProfileRepository.seedReadyProfileForTest("profile-a")
        val sessions = listOf(
            WorkoutSession(id = "a1", profileId = "profile-a", routineSessionId = "run", totalReps = 8, rpe = 7),
            WorkoutSession(id = "a2", profileId = "profile-a", routineSessionId = "run", totalReps = 5),
            WorkoutSession(id = "a3", profileId = "profile-a", routineSessionId = "skipped", totalReps = 4),
            WorkoutSession(id = "b1", profileId = "profile-b", routineSessionId = "run", totalReps = 6),
        )
        fakeWorkoutRepository.addSessions(sessions)
        val repository = object : com.devil.phoenixproject.data.repository.WorkoutRepository by fakeWorkoutRepository {
            override suspend fun getRoutineEfforts(profileId: String): Map<String, Int> =
                if (profileId == "profile-a") mapOf("run" to 9) else mapOf("run" to 6)
            override fun observeRoutineEfforts(profileId: String) =
                flowOf(if (profileId == "profile-a") mapOf("run" to 9) else mapOf("run" to 6))
        }
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager = HistoryManager(repository, fakePersonalRecordRepository, fakeUserProfileRepository, managerScope)
            val collectJob = launch { manager.groupedWorkoutHistory.collect() }
            advanceUntilIdle()
            val groups = manager.groupedWorkoutHistory.value.filterIsInstance<GroupedRoutineHistoryItem>()
            assertEquals(9, groups.single { it.routineSessionId == "run" }.routineEffort)
            assertEquals(sessions.take(2), groups.single { it.routineSessionId == "run" }.sessions)
            assertNull(groups.single { it.routineSessionId == "skipped" }.routineEffort)
            fakeUserProfileRepository.seedReadyProfileForTest("profile-b")
            advanceUntilIdle()
            assertEquals(6, manager.groupedWorkoutHistory.value.filterIsInstance<GroupedRoutineHistoryItem>().single().routineEffort)
            collectJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `open grouped history updates when effort is saved`() = runTest {
        fakeUserProfileRepository.seedReadyProfileForTest("profile-a")
        fakeWorkoutRepository.addSession(WorkoutSession(id = "a", profileId = "profile-a", routineSessionId = "run", totalReps = 8))
        val ratings = MutableStateFlow<Map<String, Int>>(emptyMap())
        val repository = object : com.devil.phoenixproject.data.repository.WorkoutRepository by fakeWorkoutRepository {
            override fun observeRoutineEfforts(profileId: String) = ratings
            override suspend fun saveRoutineEffort(profileId: String, routineSessionId: String, score: Int): Boolean {
                ratings.value = mapOf(routineSessionId to score)
                return true
            }
        }
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager = HistoryManager(repository, fakePersonalRecordRepository, fakeUserProfileRepository, managerScope)
            val collectJob = launch { manager.groupedWorkoutHistory.collect() }
            advanceUntilIdle()
            assertNull(manager.groupedWorkoutHistory.value.filterIsInstance<GroupedRoutineHistoryItem>().single().routineEffort)
            repository.saveRoutineEffort("profile-a", "run", 9)
            advanceUntilIdle()
            assertEquals(9, manager.groupedWorkoutHistory.value.filterIsInstance<GroupedRoutineHistoryItem>().single().routineEffort)
            collectJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `history lazy column keys stay unique when standalone session id matches grouped routineSessionId`() = runTest {
        val collisionId = "dd283eb8-d6d9-4ff0-b9af-50969e583b4f"
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager =
                HistoryManager(
                    fakeWorkoutRepository,
                    fakePersonalRecordRepository,
                    fakeUserProfileRepository,
                    managerScope,
                )
            var latestHistory: List<HistoryItem>? = null
            val collectJob = launch {
                manager.groupedWorkoutHistory.collect { latestHistory = it }
            }
            advanceUntilIdle()

            // Original standalone workout (local BLE capture)
            fakeWorkoutRepository.addSession(
                WorkoutSession(
                    id = collisionId,
                    timestamp = 1_000L,
                    routineSessionId = null,
                    totalReps = 10,
                    duration = 60L,
                ),
            )
            // Pulled portal copy: exercise row references same portal session id as routineSessionId
            fakeWorkoutRepository.addSession(
                WorkoutSession(
                    id = "portal-exercise-row-1",
                    timestamp = 1_000L,
                    routineSessionId = collisionId,
                    routineName = "Synced Workout",
                    totalReps = 10,
                    duration = 60L,
                ),
            )
            advanceUntilIdle()

            val historyItems = assertNotNull(latestHistory)
            val keys = historyItems.map { it.lazyColumnKey }
            val duplicateKeys = keys.groupingBy { it }.eachCount().filter { it.value > 1 }

            assertEquals(emptyList(), duplicateKeys.keys.toList())
            assertEquals(2, historyItems.size)
            collectJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `grouped history filters stale rows against the active profile`() = runTest {
        fakeUserProfileRepository.seedReadyProfileForTest("profile-a")
        val staleGroupedHistory = kotlinx.coroutines.flow.MutableStateFlow<List<HistoryItem>>(
            listOf(
                GroupedRoutineHistoryItem(
                    routineSessionId = "profile-a-run",
                    routineName = "Old profile routine",
                    sessions = listOf(
                        WorkoutSession(
                            id = "profile-a-session",
                            routineSessionId = "profile-a-run",
                            profileId = "profile-a",
                            totalReps = 8,
                        ),
                    ),
                    totalDuration = 0L,
                    totalReps = 8,
                    exerciseCount = 1,
                    timestamp = 3_000L,
                ),
            ),
        )
        val emittedHistory = mutableListOf<List<HistoryItem>>()
        val collectJob = launch {
            filterGroupedHistoryForActiveProfile(fakeUserProfileRepository.activeProfile, staleGroupedHistory)
                .collect { emittedHistory += it }
        }
        advanceUntilIdle()
        assertEquals(listOf("routine:profile-a-run"), emittedHistory.last().map(HistoryItem::lazyColumnKey))

        fakeUserProfileRepository.seedReadyProfileForTest("profile-b")
        advanceUntilIdle()

        assertEquals(emptyList(), emittedHistory.last())
        staleGroupedHistory.value = listOf(
            SingleSessionHistoryItem(
                WorkoutSession(id = "profile-b-session", profileId = "profile-b", totalReps = 5),
            ),
        )
        advanceUntilIdle()
        assertEquals(listOf("single:profile-b-session"), emittedHistory.last().map(HistoryItem::lazyColumnKey))
        collectJob.cancel()
    }

    @Test
    fun `home recent activity filters stale rows when active profile changes`() = runTest {
        fakeUserProfileRepository.seedReadyProfileForTest("profile-a")
        fakeWorkoutRepository.addSessions(
            listOf(
                WorkoutSession(
                    id = "profile-a-session",
                    timestamp = 3_000L,
                    routineSessionId = "profile-a-run",
                    profileId = "profile-a",
                    totalReps = 8,
                ),
                WorkoutSession(
                    id = "profile-b-session",
                    timestamp = 2_000L,
                    profileId = "profile-b",
                    totalReps = 5,
                ),
                WorkoutSession(
                    id = "profile-b-zero-rep",
                    timestamp = 4_000L,
                    profileId = "profile-b",
                    totalReps = 0,
                ),
            ),
        )
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager = HistoryManager(
                fakeWorkoutRepository,
                fakePersonalRecordRepository,
                fakeUserProfileRepository,
                managerScope,
            )
            var activeProfileId = "profile-a"
            val emittedProfileIdsAfterSwitch = mutableListOf<String>()
            val collectJob = launch {
                manager.groupedWorkoutHistory.collect { items ->
                    if (activeProfileId == "profile-b") {
                        emittedProfileIdsAfterSwitch += items.flatMap { item ->
                            when (item) {
                                is GroupedRoutineHistoryItem -> item.sessions.map { it.profileId }
                                is SingleSessionHistoryItem -> listOf(item.session.profileId)
                            }
                        }
                    }
                }
            }
            advanceUntilIdle()
            assertEquals(listOf("routine:profile-a-run"), manager.groupedWorkoutHistory.value.map(HistoryItem::lazyColumnKey))

            activeProfileId = "profile-b"
            fakeUserProfileRepository.seedReadyProfileForTest("profile-b")
            advanceUntilIdle()

            assertEquals(listOf("single:profile-b-session"), manager.groupedWorkoutHistory.value.map(HistoryItem::lazyColumnKey))
            assertEquals(setOf("profile-b"), emittedProfileIdsAfterSwitch.toSet())
            collectJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `home recent activity groups sets before selecting two items`() = runTest {
        fakeUserProfileRepository.seedReadyProfileForTest("profile-a")
        val sessions = listOf(
            WorkoutSession(
                id = "new-set-1",
                timestamp = 3_000L,
                routineSessionId = "new-run",
                routineName = "Push Day",
                profileId = "profile-a",
                totalReps = 5,
            ),
            WorkoutSession(
                id = "new-set-2",
                timestamp = 4_000L,
                routineSessionId = "new-run",
                routineName = "Push Day",
                profileId = "profile-a",
                totalReps = 5,
            ),
            WorkoutSession(
                id = "older-workout",
                timestamp = 2_000L,
                profileId = "profile-a",
                totalReps = 3,
            ),
        )
        fakeWorkoutRepository.addSessions(sessions)
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager = HistoryManager(
                fakeWorkoutRepository,
                fakePersonalRecordRepository,
                fakeUserProfileRepository,
                managerScope,
            )
            val collectJob = launch { manager.groupedWorkoutHistory.collect { } }
            advanceUntilIdle()

            val projected = projectHomeRecentActivities(manager.groupedWorkoutHistory.value)
            assertEquals(
                listOf("routine:new-run", "single:older-workout"),
                projected.map(HistoryItem::lazyColumnKey),
            )
            val newestRoutine = assertIs<GroupedRoutineHistoryItem>(projected.first())
            assertEquals(2, newestRoutine.sessions.size)
            assertEquals(10, newestRoutine.totalReps)
            // History now uses the repository's persisted-set-aware visibility flow.
            assertEquals(1, fakeWorkoutRepository.historyVisibleSessionQueryCount)

            val rawSetControl = projectHomeRecentActivities(
                sessions.filter { it.routineSessionId != null }.map(::SingleSessionHistoryItem),
            )
            assertEquals(
                listOf("single:new-set-2", "single:new-set-1"),
                rawSetControl.map(HistoryItem::lazyColumnKey),
            )
            collectJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `groupedWorkoutHistory groups routine sessions and keeps singles separate`() = runTest {
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager =
                HistoryManager(
                    fakeWorkoutRepository,
                    fakePersonalRecordRepository,
                    fakeUserProfileRepository,
                    managerScope,
                )
            var latestHistory: List<HistoryItem>? = null
            val collectJob = launch {
                manager.groupedWorkoutHistory.collect { latestHistory = it }
            }
            advanceUntilIdle()

            fakeWorkoutRepository.addSession(
                WorkoutSession(
                    id = "routine-set-1",
                    timestamp = 1_000L,
                    routineSessionId = "routine-session-1",
                    routineName = "Push Day",
                    exerciseId = "ex-1",
                    totalReps = 8,
                    duration = 60L,
                ),
            )
            fakeWorkoutRepository.addSession(
                WorkoutSession(
                    id = "routine-set-2",
                    timestamp = 2_000L,
                    routineSessionId = "routine-session-1",
                    routineName = "Push Day",
                    exerciseId = "ex-2",
                    totalReps = 10,
                    duration = 90L,
                ),
            )
            fakeWorkoutRepository.addSession(
                WorkoutSession(
                    id = "single-session",
                    timestamp = 3_000L,
                    routineSessionId = null,
                    totalReps = 12,
                    duration = 45L,
                ),
            )
            advanceUntilIdle()

            val historyItems = assertNotNull(latestHistory)
            assertEquals(2, historyItems.size)

            val single = assertIs<SingleSessionHistoryItem>(historyItems[0])
            assertEquals("single-session", single.session.id)

            val grouped = assertIs<GroupedRoutineHistoryItem>(historyItems[1])
            assertEquals("routine-session-1", grouped.routineSessionId)
            assertEquals("Push Day", grouped.routineName)
            assertEquals(2, grouped.sessions.size)
            assertEquals(18, grouped.totalReps)
            // Total duration now reflects elapsed routine span (first set start -> last set end),
            // so rest between sets is included.
            assertEquals(1_090L, grouped.totalDuration)
            assertEquals(2, grouped.exerciseCount)

            collectJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `workoutStreak returns consecutive day count when streak is current`() = runTest {
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager =
                HistoryManager(
                    fakeWorkoutRepository,
                    fakePersonalRecordRepository,
                    fakeUserProfileRepository,
                    managerScope,
                )
            val today = KmpLocalDate.today()
            var latestStreak: Int? = Int.MIN_VALUE
            val collectJob = launch {
                manager.workoutStreak.collect { latestStreak = it }
            }
            advanceUntilIdle()

            fakeWorkoutRepository.addSession(
                WorkoutSession(id = "d0", timestamp = timestampForDate(today), totalReps = 10),
            )
            fakeWorkoutRepository.addSession(
                WorkoutSession(id = "d1", timestamp = timestampForDate(today.minusDays(1)), totalReps = 10),
            )
            fakeWorkoutRepository.addSession(
                WorkoutSession(id = "d2", timestamp = timestampForDate(today.minusDays(2)), totalReps = 10),
            )
            advanceUntilIdle()

            assertEquals(3, latestStreak)
            collectJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `workoutStreak returns null when latest workout is older than yesterday`() = runTest {
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager =
                HistoryManager(
                    fakeWorkoutRepository,
                    fakePersonalRecordRepository,
                    fakeUserProfileRepository,
                    managerScope,
                )
            val today = KmpLocalDate.today()
            var latestStreak: Int? = Int.MIN_VALUE
            val collectJob = launch {
                manager.workoutStreak.collect { latestStreak = it }
            }
            advanceUntilIdle()

            fakeWorkoutRepository.addSession(
                WorkoutSession(id = "old-1", timestamp = timestampForDate(today.minusDays(3)), totalReps = 10),
            )
            fakeWorkoutRepository.addSession(
                WorkoutSession(id = "old-2", timestamp = timestampForDate(today.minusDays(4)), totalReps = 10),
            )
            advanceUntilIdle()

            assertNull(latestStreak)
            collectJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `progressPercentage compares latest two workout volumes`() = runTest {
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager =
                HistoryManager(
                    fakeWorkoutRepository,
                    fakePersonalRecordRepository,
                    fakeUserProfileRepository,
                    managerScope,
                )
            var latestProgress: Int? = Int.MIN_VALUE
            val collectJob = launch {
                manager.progressPercentage.collect { latestProgress = it }
            }
            advanceUntilIdle()

            fakeWorkoutRepository.addSession(
                WorkoutSession(
                    id = "previous",
                    timestamp = 1_000L,
                    weightPerCableKg = 10f,
                    totalReps = 10,
                ),
            )
            fakeWorkoutRepository.addSession(
                WorkoutSession(
                    id = "latest",
                    timestamp = 2_000L,
                    weightPerCableKg = 20f,
                    totalReps = 10,
                ),
            )
            advanceUntilIdle()

            assertEquals(100, latestProgress)
            collectJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `zeroRepSessionDoesNotExtendStreakOrRegressProgressPercentage`() = runTest {
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager =
                HistoryManager(
                    fakeWorkoutRepository,
                    fakePersonalRecordRepository,
                    fakeUserProfileRepository,
                    managerScope,
                )
            val today = KmpLocalDate.today()
            var latestStreak: Int? = Int.MIN_VALUE
            var latestProgress: Int? = Int.MIN_VALUE
            val streakJob = launch { manager.workoutStreak.collect { latestStreak = it } }
            val progressJob = launch { manager.progressPercentage.collect { latestProgress = it } }
            advanceUntilIdle()

            fakeWorkoutRepository.addSession(
                WorkoutSession(
                    id = "day-before",
                    timestamp = timestampForDate(today.minusDays(2)),
                    weightPerCableKg = 10f,
                    totalReps = 10,
                ),
            )
            fakeWorkoutRepository.addSession(
                WorkoutSession(
                    id = "yesterday",
                    timestamp = timestampForDate(today.minusDays(1)),
                    weightPerCableKg = 20f,
                    totalReps = 10,
                ),
            )
            fakeWorkoutRepository.addSession(
                WorkoutSession(
                    id = "today-zero",
                    timestamp = timestampForDate(today),
                    weightPerCableKg = 0f,
                    workingReps = 0,
                    totalReps = 0,
                ),
            )
            advanceUntilIdle()

            assertEquals(2, latestStreak)
            assertEquals(100, latestProgress)
            streakJob.cancel()
            progressJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `delete methods remove sessions from history`() = runTest {
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager =
                HistoryManager(
                    fakeWorkoutRepository,
                    fakePersonalRecordRepository,
                    fakeUserProfileRepository,
                    managerScope,
                )
            var latestHistory: List<WorkoutSession> = emptyList()
            val collectJob = launch {
                manager.workoutHistory.collect { latestHistory = it }
            }
            advanceUntilIdle()

            fakeWorkoutRepository.addSession(WorkoutSession(id = "session-1"))
            fakeWorkoutRepository.addSession(WorkoutSession(id = "session-2"))
            advanceUntilIdle()
            assertEquals(2, latestHistory.size)

            manager.deleteWorkout("session-1")
            advanceUntilIdle()
            assertEquals(1, latestHistory.size)

            manager.deleteAllWorkouts("default")
            advanceUntilIdle()
            assertEquals(0, latestHistory.size)

            collectJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    private fun timestampForDate(date: KmpLocalDate): Long = LocalDate(date.year, date.month, date.dayOfMonth)
        .atStartOfDayIn(TimeZone.currentSystemDefault())
        .toEpochMilliseconds()

    @Test
    fun `workout history observes at most 20 recent sessions and updates on insert`() = runTest {
        repeat(25) { i ->
            fakeWorkoutRepository.addSession(WorkoutSession(id = "s$i", timestamp = 1_000L + i, totalReps = 10))
        }
        val requestedLimits = mutableListOf<Int>()
        var fullHistoryLoads = 0
        // F-034: the history header must observe a LIMIT query, never the full history.
        val recordingRepository = object : com.devil.phoenixproject.data.repository.WorkoutRepository by fakeWorkoutRepository {
            override fun getAllSessions(profileId: String) = fakeWorkoutRepository.getAllSessions(profileId)
                .also { fullHistoryLoads++ }

            override fun getRecentSessions(profileId: String, limit: Int) = fakeWorkoutRepository.getRecentSessions(profileId, limit)
                .also { requestedLimits += limit }
        }
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager = HistoryManager(
                recordingRepository,
                fakePersonalRecordRepository,
                fakeUserProfileRepository,
                managerScope,
            )
            advanceUntilIdle()

            assertEquals(20, manager.workoutHistory.value.size)
            assertEquals("s24", manager.workoutHistory.value.first().id)
            assertEquals(listOf(HistoryManager.RECENT_HISTORY_LIMIT), requestedLimits)
            assertEquals(0, fullHistoryLoads)

            fakeWorkoutRepository.addSession(WorkoutSession(id = "newest", timestamp = 5_000L, totalReps = 10))
            advanceUntilIdle()

            assertEquals(20, manager.workoutHistory.value.size)
            assertEquals("newest", manager.workoutHistory.value.first().id)
        } finally {
            managerScope.cancel()
        }
    }
}
