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
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class OldSchoolFastLoadEngineTest {
    private suspend fun TestScope.prepare(harness: DWSMTestHarness) {
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.setActiveProfilePreferences(UserPreferences(autoStartCountdownSeconds = 2))
        harness.dwsm.updateWorkoutParameters(TestFixtures.justLiftParams)
        harness.activeSessionEngine.prepareForJustLift()
        runCurrent()
        harness.fakeBleRepo.commandsReceived.clear()
    }

    private fun signedInt16LE(frame: ByteArray, offset: Int): Int =
        ((frame[offset].toInt() and 0xff) or ((frame[offset + 1].toInt() and 0xff) shl 8)).toShort().toInt()

    private fun programFrame(harness: DWSMTestHarness) =
        harness.fakeBleRepo.commandsReceived.last { it.size == 96 && it[0] == 0x04.toByte() }

    @Test
    fun reviewWinsHandlePickupAndOnlyExplicitStartSendsFastProfile() = runTest {
        val harness = DWSMTestHarness(this, oldSchoolFastLoadEnabled = true)
        try {
            prepare(harness)
            val review = assertNotNull(harness.dwsm.armOldSchoolFastLoad())
            assertTrue(harness.fakeBleRepo.emitPolledHandleState(HandleState.Grabbed))
            runCurrent()
            advanceTimeBy(3_000)
            runCurrent()
            assertTrue(harness.fakeBleRepo.commandsReceived.none { it.size == 96 })
            assertEquals(review.token, harness.dwsm.oldSchoolFastLoadReview.value?.token)

            assertTrue(harness.dwsm.confirmOldSchoolFastLoad(review.token))
            advanceUntilIdle()
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            val frame = programFrame(harness)
            assertEquals(-100, frame[0x48].toInt() or (frame[0x49].toInt() shl 8))
            assertEquals(-50, frame[0x4A].toInt() or (frame[0x4B].toInt() shl 8))
            assertEquals(20f.toRawBits(),
                (frame[0x4C].toInt() and 0xff) or
                    ((frame[0x4D].toInt() and 0xff) shl 8) or
                    ((frame[0x4E].toInt() and 0xff) shl 16) or
                    ((frame[0x4F].toInt() and 0xff) shl 24))
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun disconnectRevokesReviewAndReconnectCannotReplayConsent() = runTest {
        val harness = DWSMTestHarness(this, oldSchoolFastLoadEnabled = true)
        try {
            prepare(harness)
            val review = assertNotNull(harness.dwsm.armOldSchoolFastLoad())
            harness.fakeBleRepo.simulateDisconnect()
            runCurrent()
            assertEquals(null, harness.dwsm.oldSchoolFastLoadReview.value)
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            runCurrent()
            assertFalse(harness.dwsm.confirmOldSchoolFastLoad(review.token))
            advanceUntilIdle()
            assertTrue(harness.fakeBleRepo.commandsReceived.none { it.size == 96 && it[0] == 0x04.toByte() })
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun productionDefaultPolicyNeverOffersFastLoad() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            prepare(harness)
            assertEquals(null, harness.dwsm.armOldSchoolFastLoad())
            assertEquals(null, harness.dwsm.oldSchoolFastLoadReview.value)
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun handleStartWinsAndFastLoadCannotArmAfterward() = runTest {
        val harness = DWSMTestHarness(this, oldSchoolFastLoadEnabled = true)
        try {
            prepare(harness)
            assertTrue(harness.fakeBleRepo.emitPolledHandleState(HandleState.Grabbed))
            runCurrent()
            advanceTimeBy(2_000)
            runCurrent()
            advanceUntilIdle()
            assertIs<WorkoutState.Active>(harness.coordinator.workoutState.value)
            assertFalse(harness.dwsm.armOldSchoolFastLoad() != null)
            val frame = programFrame(harness)
            assertEquals(-260, signedInt16LE(frame, 0x48))
            assertEquals(-110, signedInt16LE(frame, 0x4A))
        } finally {
            harness.cleanup()
        }
    }
}
