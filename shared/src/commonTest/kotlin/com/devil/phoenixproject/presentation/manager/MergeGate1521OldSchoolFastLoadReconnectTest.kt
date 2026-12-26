package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.UserPreferences
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.TestFixtures
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MergeGate1521OldSchoolFastLoadReconnectTest {
    @Test
    fun delayedFastStartMustNotActivateOnANewConnection() = runTest {
        val h = DWSMTestHarness(this, oldSchoolFastLoadEnabled = true)
        try {
            h.fakeBleRepo.simulateConnect("Vee_Test")
            h.setActiveProfilePreferences(UserPreferences(autoStartCountdownSeconds = 2))
            h.dwsm.updateWorkoutParameters(TestFixtures.justLiftParams)
            h.activeSessionEngine.prepareForJustLift()
            runCurrent()
            h.fakeBleRepo.commandsReceived.clear()
            val review = assertNotNull(h.dwsm.armOldSchoolFastLoad())
            var hookRan = false
            h.activeSessionEngine.beforeMachineConfigurationClaimForTest = {
                hookRan = true
                h.fakeBleRepo.simulateDisconnect()
                delay(500)
                h.fakeBleRepo.simulateConnect("VIT-200-OTHER", "11:22:33:44:55:66")
                delay(500)
            }
            assertTrue(h.dwsm.confirmOldSchoolFastLoad(review.token))
            advanceUntilIdle()
            val frames = h.fakeBleRepo.commandsReceived.filter { it.size == 96 && it[0] == 0x04.toByte() }
            println("PROBE|reconnect|hook=$hookRan frames=${frames.size} tuples=" + frames.map { f -> (0x48..0x4f).joinToString("") { (f[it].toInt() and 0xff).toString(16).padStart(2, '0') } } + " state=${h.coordinator.workoutState.value}")
            assertTrue(hookRan)
            assertEquals(0, frames.size)
        } finally {
            h.cleanup()
        }
    }
}
