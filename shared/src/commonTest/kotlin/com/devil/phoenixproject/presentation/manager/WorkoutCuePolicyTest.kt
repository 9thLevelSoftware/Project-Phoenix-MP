package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.HapticEvent
import com.devil.phoenixproject.domain.model.RepCountTiming
import com.devil.phoenixproject.domain.model.RepEvent
import com.devil.phoenixproject.domain.model.RepType
import com.devil.phoenixproject.domain.model.UserPreferences
import com.devil.phoenixproject.testutil.DWSMTestHarness
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

class WorkoutCuePolicyTest {
    @Test
    fun `test sounds omit numbered rep count when profile counter is off`() {
        val events = currentProfileTestSoundEvents(UserPreferences(audioRepCountEnabled = false))

        assertEquals(
            listOf(
                HapticEvent.REP_COMPLETED,
                HapticEvent.WARMUP_COMPLETE,
                HapticEvent.WORKOUT_COMPLETE,
            ),
            events,
        )
        assertFalse(events.any { it is HapticEvent.REP_COUNT_ANNOUNCED })
    }

    @Test
    fun `test sounds include numbered rep count when profile counter is on`() {
        assertEquals(
            listOf(
                HapticEvent.REP_COMPLETED,
                HapticEvent.WARMUP_COMPLETE,
                HapticEvent.REP_COUNT_ANNOUNCED(5),
                HapticEvent.WORKOUT_COMPLETE,
            ),
            currentProfileTestSoundEvents(UserPreferences(audioRepCountEnabled = true)),
        )
    }

    @Test
    fun `rep count policy is bounded and independent of verbal encouragement`() {
        assertFalse(shouldEmitRepCountAnnouncement(UserPreferences(), 1))
        assertFalse(shouldEmitRepCountAnnouncement(UserPreferences(audioRepCountEnabled = true), 0))
        assertTrue(
            shouldEmitRepCountAnnouncement(
                UserPreferences(audioRepCountEnabled = true, verbalEncouragementEnabled = false),
                25,
            ),
        )
        assertTrue(
            shouldEmitRepCountAnnouncement(
                UserPreferences(audioRepCountEnabled = true, verbalEncouragementEnabled = true),
                25,
            ),
        )
    }

    @Test
    fun watchTapsOncePerRepAtTheSelectedCueIncludingWarmupAndFinalRep() = runTest {
        val harness = DWSMTestHarness(this)
        val taps = mutableListOf<WatchRepCue>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.phoenixWorkout.repCues.toList(taps)
        }
        fun rep(type: RepType, count: Int, atMs: Long) {
            harness.repCounter.onRepEvent!!.invoke(RepEvent(type, warmupCount = 3, workingCount = count, timestamp = atMs))
            testScheduler.runCurrent()
        }

        try {
            harness.fakeBleRepo.simulateConnect("Vee_Test", "AA:BB:CC:DD:EE:FF")
            harness.startCableSet(targetReps = 2)
            for (timing in RepCountTiming.entries) {
                harness.setActiveProfilePreferences(UserPreferences(repSoundEnabled = true, audioRepCountEnabled = true))
                advanceUntilIdle()
                harness.coordinator._workoutParameters.value = harness.coordinator.workoutParameters.value.copy(
                    isJustLift = false, isAMRAP = false, reps = 2, repCountTiming = timing,
                )
                taps.clear()
                rep(RepType.WARMUP_COMPLETED, 0, 1000)
                rep(RepType.WARMUP_COMPLETE, 0, 1000)
                rep(RepType.WORKING_PENDING, 0, 2000)
                rep(RepType.WORKING_COMPLETED, 1, 3000)
                rep(RepType.WORKING_PENDING, 1, 4000)
                rep(RepType.WORKING_COMPLETED, 2, 5000)
                val expected = if (timing == RepCountTiming.TOP) listOf(1000L, 2000L, 4000L) else listOf(1000L, 3000L, 5000L)
                assertEquals(expected, taps.map { it.atMs })
                assertEquals(1, taps.map { it.workoutId }.distinct().size)
            }

            harness.setActiveProfilePreferences(UserPreferences(repSoundEnabled = false))
            advanceUntilIdle()
            taps.clear()
            rep(RepType.WARMUP_COMPLETED, 0, 6000)
            rep(RepType.WORKING_PENDING, 0, 7000)
            rep(RepType.WORKING_COMPLETED, 1, 8000)
            assertTrue(taps.isEmpty())
        } finally {
            collector.cancel()
            harness.cleanup()
        }
    }

    @Test
    fun `top and bottom workout events share the rep count gate`() = runTest {
        val harness = DWSMTestHarness(this)
        val events = mutableListOf<HapticEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            harness.coordinator.hapticEvents.toList(events)
        }

        try {
            harness.fakeBleRepo.simulateConnect("Vee_Test", "AA:BB:CC:DD:EE:FF")
            harness.startCableSet(targetReps = 8)
            val paths = listOf(
                Triple(
                    RepCountTiming.TOP,
                    RepEvent(type = RepType.WORKING_PENDING, warmupCount = 0, workingCount = 4),
                    5,
                ),
                Triple(
                    RepCountTiming.BOTTOM,
                    RepEvent(type = RepType.WORKING_COMPLETED, warmupCount = 0, workingCount = 5),
                    5,
                ),
            )

            paths.forEach { (timing, event, repNumber) ->
                harness.coordinator._workoutParameters.value = harness.coordinator._workoutParameters.value.copy(
                    isJustLift = true,
                    repCountTiming = timing,
                    reps = 8,
                )
                harness.setActiveProfilePreferences(
                    UserPreferences(audioRepCountEnabled = false, repSoundEnabled = true),
                )
                advanceUntilIdle()
                events.clear()
                harness.repCounter.onRepEvent?.invoke(event)
                advanceUntilIdle()
                assertEquals(listOf<HapticEvent>(HapticEvent.REP_COMPLETED), events)

                harness.setActiveProfilePreferences(
                    UserPreferences(audioRepCountEnabled = true, repSoundEnabled = true),
                )
                advanceUntilIdle()
                events.clear()
                harness.repCounter.onRepEvent?.invoke(event)
                advanceUntilIdle()
                assertEquals(listOf<HapticEvent>(HapticEvent.REP_COUNT_ANNOUNCED(repNumber)), events)
            }
        } finally {
            collector.cancel()
            harness.cleanup()
        }
    }
}
