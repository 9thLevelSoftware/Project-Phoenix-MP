package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.repository.HandleState
import com.devil.phoenixproject.domain.model.UserPreferences
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.TestFixtures
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Issue #1521: with Fast load enabled every Just Lift Old School start shares one reservation, so a
 * reservation that outlives its start, or that misses a trainer swap, breaks ordinary sets too.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OldSchoolFastLoadStartSlotTest {
    private suspend fun TestScope.prepare(harness: DWSMTestHarness) {
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.setActiveProfilePreferences(UserPreferences(autoStartCountdownSeconds = 2))
        harness.dwsm.updateWorkoutParameters(TestFixtures.justLiftParams)
        harness.activeSessionEngine.prepareForJustLift()
        runCurrent()
        harness.fakeBleRepo.commandsReceived.clear()
    }

    private fun programFrames(harness: DWSMTestHarness) =
        harness.fakeBleRepo.commandsReceived.filter { it.size == 96 && it[0] == 0x04.toByte() }

    /** Cancelling the start job before its body runs skips its finally block. */
    @Test
    fun startCancelledBeforeItsJobRunsStillReleasesTheSlot() = runTest {
        val harness = DWSMTestHarness(this, oldSchoolFastLoadEnabled = true)
        try {
            prepare(harness)
            val review = assertNotNull(harness.dwsm.armOldSchoolFastLoad())
            assertTrue(harness.dwsm.confirmOldSchoolFastLoad(review.token))
            harness.coordinator.workoutJob?.cancel()
            harness.dwsm.resetForNewWorkout()
            advanceUntilIdle()
            assertTrue(programFrames(harness).isEmpty())

            harness.dwsm.updateWorkoutParameters(TestFixtures.justLiftParams)
            harness.activeSessionEngine.prepareForJustLift()
            harness.dwsm.enableHandleDetection()
            runCurrent()
            assertIs<WorkoutState.Idle>(harness.coordinator.workoutState.value)
            assertTrue(harness.fakeBleRepo.emitPolledHandleState(HandleState.Released))
            runCurrent()
            assertTrue(harness.fakeBleRepo.emitPolledHandleState(HandleState.Grabbed))
            runCurrent()
            advanceTimeBy(3_000)
            advanceUntilIdle()
            assertEquals(1, programFrames(harness).size, "an ordinary set must still start after a cancelled start")
        } finally {
            harness.cleanup()
        }
    }

    /** The connection StateFlow conflates, so a quick swap can go Connected(A) -> Connected(B) with no gap seen. */
    @Test
    fun trainerSwappedWithoutAnObservedDisconnectSendsNothing() = runTest {
        val harness = DWSMTestHarness(this, oldSchoolFastLoadEnabled = true)
        try {
            prepare(harness)
            val review = assertNotNull(harness.dwsm.armOldSchoolFastLoad())
            harness.activeSessionEngine.beforeMachineConfigurationClaimForTest = {
                harness.fakeBleRepo.simulateDisconnect()
                harness.fakeBleRepo.simulateConnect("VIT-200-OTHER", "11:22:33:44:55:66")
            }
            assertTrue(harness.dwsm.confirmOldSchoolFastLoad(review.token))
            advanceUntilIdle()
            assertTrue(programFrames(harness).isEmpty(), "a set confirmed on one trainer must not start another")

            // Nothing reached the trainer, so the safety record armed for that start must not block the next set.
            harness.activeSessionEngine.beforeMachineConfigurationClaimForTest = null
            harness.dwsm.updateWorkoutParameters(TestFixtures.justLiftParams)
            harness.activeSessionEngine.prepareForJustLift()
            runCurrent()
            harness.dwsm.startWorkout(skipCountdown = true, isJustLiftMode = true)
            advanceUntilIdle()
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            assertEquals(1, programFrames(harness).size)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun trainerSwappedDuringReviewWithoutAnObservedDisconnectDiscardsTheReview() = runTest {
        val harness = DWSMTestHarness(this, oldSchoolFastLoadEnabled = true)
        try {
            prepare(harness)
            val review = assertNotNull(harness.dwsm.armOldSchoolFastLoad())
            harness.fakeBleRepo.simulateDisconnect()
            harness.fakeBleRepo.simulateConnect("VIT-200-OTHER", "11:22:33:44:55:66")
            harness.dwsm.confirmOldSchoolFastLoad(review.token)
            advanceUntilIdle()
            assertTrue(programFrames(harness).isEmpty())
            assertNull(harness.dwsm.oldSchoolFastLoadReview.value)
        } finally {
            harness.cleanup()
        }
    }

    /** A start queued behind the previous set's reset must not run while the lifter is reading the review. */
    @Test
    fun startQueuedBehindAResetDoesNotRunUnderTheReview() = runTest {
        val harness = DWSMTestHarness(this, oldSchoolFastLoadEnabled = true)
        try {
            prepare(harness)
            harness.dwsm.startWorkout(skipCountdown = true, isJustLiftMode = true)
            advanceUntilIdle()
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            harness.fakeBleRepo.commandsReceived.clear()

            harness.dwsm.resetForNewWorkout()
            harness.dwsm.updateWorkoutParameters(TestFixtures.justLiftParams)
            harness.dwsm.startWorkout(skipCountdown = true, isJustLiftMode = true)
            val review = assertNotNull(harness.dwsm.armOldSchoolFastLoad())
            advanceUntilIdle()
            assertTrue(programFrames(harness).isEmpty(), "the queued start ran under an open review")
            assertEquals(review.token, harness.dwsm.oldSchoolFastLoadReview.value?.token)
        } finally {
            harness.cleanup()
        }
    }
}
