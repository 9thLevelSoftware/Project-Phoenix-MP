package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.testutil.FakeWorkoutRepository
import com.devil.phoenixproject.testutil.FakePersonalRecordRepository
import com.devil.phoenixproject.testutil.FakeUserProfileRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalCoroutinesApi::class)
class FullHistoryStateTest {
    @Test fun switchingProfilesWhileUnobservedDoesNotReplayOldHistory() = runTest {
        val profiles = FakeUserProfileRepository().apply { seedReadyProfileForTest("a") }
        val repo = FakeWorkoutRepository().apply { addSession(WorkoutSession(id = "a", profileId = "a")) }
        val manager = HistoryManager(repo, FakePersonalRecordRepository(), profiles, backgroundScope)
        val first = backgroundScope.launch { manager.fullHistoryState.collect {} }
        runCurrent()
        assertEquals("a", assertIs<FullHistoryState.Ready>(manager.fullHistoryState.value).profileId)
        first.cancel()
        testScheduler.advanceTimeBy(11000)
        runCurrent()
        profiles.seedReadyProfileForTest("b")
        runCurrent()
        val seen = mutableListOf<FullHistoryState>()
        val second = backgroundScope.launch { manager.fullHistoryState.collect { seen.add(it) } }
        runCurrent()
        assertEquals("b", seen.first().profileId)
        second.cancel()
    }
    @Test fun leavingAndReturningToHistoryKeepsSameProfileRows() = runTest {
        val profiles = FakeUserProfileRepository().apply { seedReadyProfileForTest("a") }
        val repo = FakeWorkoutRepository().apply { addSession(WorkoutSession(id = "a", profileId = "a")) }
        val manager = HistoryManager(repo, FakePersonalRecordRepository(), profiles, backgroundScope)
        val first = backgroundScope.launch { manager.allWorkoutSessions.collect {} }
        runCurrent()
        assertEquals(1, manager.allWorkoutSessions.value.size)
        first.cancel()
        testScheduler.advanceTimeBy(30_000)
        runCurrent()
        val seen = mutableListOf<Int>()
        val second = backgroundScope.launch { manager.allWorkoutSessions.collect { seen.add(it.size) } }
        runCurrent()
        assertEquals(listOf(1), seen)
        second.cancel()
    }

    @Test fun switchingProfilesWhileLeftClearsRetainedRows() = runTest {
        val profiles = FakeUserProfileRepository().apply { seedReadyProfileForTest("a") }
        val repo = FakeWorkoutRepository().apply { addSession(WorkoutSession(id = "a", profileId = "a")) }
        val manager = HistoryManager(repo, FakePersonalRecordRepository(), profiles, backgroundScope)
        val first = backgroundScope.launch { manager.allWorkoutSessions.collect {} }
        runCurrent()
        assertEquals(1, manager.allWorkoutSessions.value.size)
        first.cancel()
        profiles.seedReadyProfileForTest("b")
        runCurrent()
        val seen = mutableListOf<Int>()
        val second = backgroundScope.launch { manager.allWorkoutSessions.collect { seen.add(it.size) } }
        runCurrent()
        assertEquals(listOf(0), seen)
        second.cancel()
    }

    @Test fun fullHistoryIncludesAllRowsAndReflectsEditsAndDeletes() = runTest {
        val profiles = FakeUserProfileRepository().apply { seedReadyProfileForTest("a") }
        val repo = FakeWorkoutRepository()
        repo.addSessions((0 until 21).map { WorkoutSession(id = "a$it", profileId = "a", timestamp = it.toLong(), totalVolumeKg = 1f) } +
            WorkoutSession(id = "b", profileId = "b", totalVolumeKg = 100f))
        val manager = HistoryManager(repo, FakePersonalRecordRepository(), profiles, backgroundScope)
        val job = backgroundScope.launch { manager.fullHistoryState.collect {} }
        runCurrent()
        fun total() = assertIs<FullHistoryState.Ready>(manager.fullHistoryState.value).sessions.sumOf { it.totalVolumeKg!!.toDouble() }
        assertEquals(21.0, total())
        repo.addSession(WorkoutSession(id = "a0", profileId = "a", timestamp = 0, totalVolumeKg = 3f))
        runCurrent()
        assertEquals(23.0, total())
        repo.addSession(WorkoutSession(id = "a0", profileId = "a", timestamp = 0, totalVolumeKg = 3f))
        runCurrent()
        assertEquals(23.0, total())
        repo.deleteSession("a0")
        runCurrent()
        assertEquals(20.0, total())
        job.cancel()
    }

    @Test fun retryActuallyResubscribesAndSwitchDoesNotRelabelRows() = runTest {
        val profiles = FakeUserProfileRepository().apply { seedReadyProfileForTest("a") }
        val b = MutableStateFlow<List<WorkoutSession>?>(null)
        var attempts = 0
        val repo = object : WorkoutRepository by FakeWorkoutRepository() {
            override fun getAllSessions(profileId: String) = flow {
                if (profileId == "a") {
                    attempts++
                    if (attempts == 1) error("read failed")
                    emit(listOf(WorkoutSession(id = "a", profileId = "a")))
                } else b.collect { if (it != null) emit(it) }
            }
        }
        val manager = HistoryManager(repo, FakePersonalRecordRepository(), profiles, backgroundScope)
        val job = backgroundScope.launch { manager.fullHistoryState.collect {} }
        runCurrent()
        assertIs<FullHistoryState.Failed>(manager.fullHistoryState.value)
        manager.retryFullHistory()
        runCurrent()
        assertEquals("a", assertIs<FullHistoryState.Ready>(manager.fullHistoryState.value).profileId)
        assertEquals(2, attempts)
        profiles.seedReadyProfileForTest("b")
        runCurrent()
        assertEquals("b", assertIs<FullHistoryState.Loading>(manager.fullHistoryState.value).profileId)
        b.value = emptyList()
        runCurrent()
        assertEquals(emptyList(), assertIs<FullHistoryState.Ready>(manager.fullHistoryState.value).sessions)
        job.cancel()
    }
}
