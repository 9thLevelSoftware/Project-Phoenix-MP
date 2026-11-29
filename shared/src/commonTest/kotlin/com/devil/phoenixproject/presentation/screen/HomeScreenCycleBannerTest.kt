package com.devil.phoenixproject.presentation.screen

import com.devil.phoenixproject.data.repository.ActiveCycleAction
import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.testutil.FakeTrainingCycleRepository
import com.devil.phoenixproject.util.KmpLocalDate
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HomeScreenCycleBannerTest {
    private val profileId = "banner-owner"
    private val repo = FakeTrainingCycleRepository { profileId }
    private val cycle = TrainingCycle.create(
        id = "banner-cycle", name = "Banner", profileId = profileId, isActive = true,
        days = (1..2).map { CycleDay.create(cycleId = "banner-cycle", dayNumber = it) },
    )

    private fun assertOnlyGuardedRefresh() {
        assertEquals<List<Triple<String, String, ActiveCycleAction>>>(listOf(Triple(profileId, cycle.id, ActiveCycleAction.Refresh)), repo.activeActionAttempts)
        assertEquals(listOf("applyActiveCycleAction"), repo.callLog)
    }

    @Test
    fun overdueBannerShowsTheNewDayAndRecordsTheMissedDay() = runTest {
        repo.addCycle(cycle)
        val yesterday = KmpLocalDate.today().minusDays(1)
        val midnight = LocalDate(yesterday.year, yesterday.month, yesterday.dayOfMonth)
            .atStartOfDayIn(TimeZone.currentSystemDefault()).toEpochMilliseconds()
        repo.updateCycleProgress(repo.initializeProgress(cycle.id).copy(lastAdvancedAt = midnight))

        val result = assertNotNull(loadHomeCycleProgress(repo, cycle))
        assertOnlyGuardedRefresh()
        assertEquals(2, result.currentDayNumber)
        assertEquals(setOf(1), result.missedDays)
        assertEquals(result, repo.getCycleProgress(cycle.id))
    }

    @Test
    fun activeLegacyCycleMissingProgressGetsAPersistedFirstDay() = runTest {
        repo.addCycle(cycle)
        val result = assertNotNull(loadHomeCycleProgress(repo, cycle))
        assertOnlyGuardedRefresh()
        assertEquals(1, result.currentDayNumber)
        assertEquals(result, repo.getCycleProgress(cycle.id))
    }

    @Test
    fun staleBannerDoesNotFallBackToAnExistingRow() = runTest {
        repo.addCycle(cycle)
        val stored = repo.initializeProgress(cycle.id)
        repo.clearActiveCycle(profileId)

        assertNull(loadHomeCycleProgress(repo, cycle))
        assertOnlyGuardedRefresh()
        assertEquals(stored, repo.getCycleProgress(cycle.id))
    }

    @Test
    fun currentBannerReturnsTheUnchangedProgress() = runTest {
        repo.addCycle(cycle)
        val initial = repo.initializeProgress(cycle.id)
        assertEquals(initial, loadHomeCycleProgress(repo, cycle))
        assertOnlyGuardedRefresh()
        assertEquals(emptyList(), repo.updateCycleProgressAttempts)
    }
}
