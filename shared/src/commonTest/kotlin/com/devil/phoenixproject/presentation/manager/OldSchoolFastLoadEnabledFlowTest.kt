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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Enabled-policy behaviour for Old School Fast load (issue #1521 phase 2), run on the shared
 * engine with a recording fake transport. Simulator/host evidence only; no physical trainer.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OldSchoolFastLoadEnabledFlowTest {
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

    private fun signedInt16LE(frame: ByteArray, offset: Int): Int =
        ((frame[offset].toInt() and 0xff) or ((frame[offset + 1].toInt() and 0xff) shl 8)).toShort().toInt()

    /** off -> on -> off (cancel) -> stale on token rejected -> on -> Start -> Stop -> next setup ordinary. */
    @Test
    fun offOnOffStopThenNextSetupIsOrdinary() = runTest {
        val harness = DWSMTestHarness(this, oldSchoolFastLoadEnabled = true)
        try {
            prepare(harness)

            // on, then off: cancelling discards the review and sends nothing.
            val firstReview = assertNotNull(harness.dwsm.armOldSchoolFastLoad())
            harness.dwsm.cancelOldSchoolFastLoad(firstReview.token)
            runCurrent()
            assertNull(harness.dwsm.oldSchoolFastLoadReview.value)
            assertFalse(harness.dwsm.confirmOldSchoolFastLoad(firstReview.token))
            assertTrue(programFrames(harness).isEmpty())

            // on again, Start: exactly one fast activation.
            val review = assertNotNull(harness.dwsm.armOldSchoolFastLoad())
            assertTrue(harness.dwsm.confirmOldSchoolFastLoad(review.token))
            advanceUntilIdle()
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            val fast = programFrames(harness)
            assertEquals(1, fast.size)
            assertEquals(-100, signedInt16LE(fast.single(), 0x48))
            assertEquals(-50, signedInt16LE(fast.single(), 0x4A))

            // Stop ends the set; the consent is spent, not replayed.
            harness.dwsm.stopWorkout()
            advanceUntilIdle()
            harness.fakeBleRepo.commandsReceived.clear()

            // Next setup: Old School starts ordinary without consent, and no review is pending.
            // Mirrors the UI re-arm after a finished set: reset, re-prepare, re-enable handle detection.
            harness.dwsm.resetForNewWorkout()
            advanceUntilIdle()
            harness.dwsm.updateWorkoutParameters(TestFixtures.justLiftParams)
            harness.activeSessionEngine.prepareForJustLift()
            harness.dwsm.enableHandleDetection()
            runCurrent()
            harness.fakeBleRepo.commandsReceived.clear()
            assertNull(harness.dwsm.oldSchoolFastLoadReview.value)
            assertFalse(harness.dwsm.confirmOldSchoolFastLoad(review.token))
            // Handles must be released (at rest) before a new grab arms the ordinary start.
            assertTrue(harness.fakeBleRepo.emitPolledHandleState(HandleState.Released))
            runCurrent()
            assertTrue(harness.fakeBleRepo.emitPolledHandleState(HandleState.Grabbed))
            runCurrent()
            advanceTimeBy(3_000)
            runCurrent()
            advanceUntilIdle()
            val ordinary = programFrames(harness)
            assertTrue(ordinary.isNotEmpty(), "next setup must start ordinarily on handle pickup")
            assertEquals(-260, signedInt16LE(ordinary.last(), 0x48))
            assertEquals(-110, signedInt16LE(ordinary.last(), 0x4A))
            assertTrue(ordinary.none { signedInt16LE(it, 0x48) == -100 })
        } finally {
            harness.cleanup()
        }
    }

    /** A review consented before a cancel cannot be confirmed afterwards, even after re-arming. */
    @Test
    fun staleConfirmationAfterCancelAndRearmSendsNothing() = runTest {
        val harness = DWSMTestHarness(this, oldSchoolFastLoadEnabled = true)
        try {
            prepare(harness)
            val stale = assertNotNull(harness.dwsm.armOldSchoolFastLoad())
            harness.dwsm.cancelOldSchoolFastLoad(stale.token)
            val fresh = assertNotNull(harness.dwsm.armOldSchoolFastLoad())
            assertFalse(harness.dwsm.confirmOldSchoolFastLoad(stale.token))
            advanceUntilIdle()
            assertTrue(programFrames(harness).isEmpty())
            assertEquals(fresh.token, harness.dwsm.oldSchoolFastLoadReview.value?.token)
        } finally {
            harness.cleanup()
        }
    }
}
