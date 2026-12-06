package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.WorkoutStateFixtures.createTestRoutine
import com.devil.phoenixproject.testutil.WorkoutStateFixtures.setReadyDWSM
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertIsNot
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class PhoenixWorkoutLifecycleTest {
    private fun TestScope.record(lifecycle: PhoenixWorkoutLifecycle): List<PhoenixWorkoutEvent> {
        val events = mutableListOf<PhoenixWorkoutEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { lifecycle.events.toList(events) }
        return events
    }

    // ---- Lifecycle ----

    @Test
    fun eachWorkoutGetsANewIdAndEndsOnce() = runTest {
        var clock = 5_000L
        val lifecycle = PhoenixWorkoutLifecycle(clock = { clock })
        val events = record(lifecycle)

        lifecycle.begin(justLift = false)
        lifecycle.begin(justLift = false) // the next set of the same workout
        lifecycle.end()
        lifecycle.end()
        lifecycle.begin(justLift = false) // started in the same second
        lifecycle.end()

        assertEquals(
            listOf(
                PhoenixWorkoutEvent.Started(6L),
                PhoenixWorkoutEvent.Ended(6L),
                PhoenixWorkoutEvent.Started(7L),
                PhoenixWorkoutEvent.Ended(7L),
            ),
            events,
        )
    }

    @Test
    fun workoutIdsSurviveAFloatRoundTripToTheWatch() = runTest {
        var clock = 1_764_892_800_123L // a real epoch-ms clock
        val lifecycle = PhoenixWorkoutLifecycle(clock = { clock })
        val events = record(lifecycle)

        repeat(3) {
            lifecycle.begin(justLift = false)
            lifecycle.end()
            clock += 400
        }

        val ids = events.filterIsInstance<PhoenixWorkoutEvent.Started>().map { it.workoutId }
        assertEquals(3, ids.toSet().size)
        ids.forEach { id ->
            assertTrue(id in 1 until PhoenixWorkoutLifecycle.WORKOUT_ID_LIMIT)
            assertEquals(id, id.toFloat().toLong(), "lapLength may travel as a Float")
        }
    }

    @Test
    fun workoutIdsStayDistinctAcrossTheWrap() = runTest {
        val lifecycle = PhoenixWorkoutLifecycle(clock = { (PhoenixWorkoutLifecycle.WORKOUT_ID_LIMIT - 2) * 1000 })
        val events = record(lifecycle)

        repeat(3) { // three workouts in the same second
            lifecycle.begin(justLift = false)
            lifecycle.end()
        }

        val ids = events.filterIsInstance<PhoenixWorkoutEvent.Started>().map { it.workoutId }
        assertEquals(listOf(PhoenixWorkoutLifecycle.WORKOUT_ID_LIMIT - 1, 1L, 2L), ids)
    }

    @Test
    fun aCollectorThatSubscribesLateStillSeesTheRunningWorkout() = runTest {
        val lifecycle = PhoenixWorkoutLifecycle(clock = { 9_000L })
        lifecycle.begin(justLift = false)

        val events = record(lifecycle)

        assertEquals(listOf<PhoenixWorkoutEvent>(PhoenixWorkoutEvent.Started(10L)), events)
    }

    @Test
    fun leavingJustLiftEndsOnlyAJustLiftWorkout() = runTest {
        val lifecycle = PhoenixWorkoutLifecycle(clock = { 1L })
        val events = record(lifecycle)

        lifecycle.begin(justLift = false)
        lifecycle.endJustLift()
        assertEquals(1, events.size)

        lifecycle.end()
        lifecycle.begin(justLift = true)
        lifecycle.endJustLift()
        assertIs<PhoenixWorkoutEvent.Ended>(events.last())
        assertEquals(4, events.size)
    }

    // ---- Engine ----

    @Test
    fun backingOutDuringInitializingNeverStartsAWorkout() = runTest {
        val harness = DWSMTestHarness(this)
        val events = record(harness.dwsm.coordinator.phoenixWorkout)
        harness.fakeBleRepo.simulateConnect("Vee_Test")

        harness.dwsm.startWorkout(skipCountdown = false)
        harness.dwsm.resetForNewWorkout()
        advanceUntilIdle()

        assertTrue(events.isEmpty(), "Initializing then Idle must not start a watch workout: $events")
        harness.cleanup()
    }

    @Test
    fun setReadyAloneNeverStartsAWorkout() = runTest {
        val harness = setReadyDWSM()
        val events = record(harness.dwsm.coordinator.phoenixWorkout)

        harness.dwsm.exitRoutineFlow()
        advanceUntilIdle()

        assertTrue(events.isEmpty(), "Set Ready then exit must not start a watch workout: $events")
        harness.cleanup()
    }

    @Test
    fun theWorkoutStartsWhenTheSetIsActiveAndEndWorkoutEndsIt() = runTest {
        val harness = DWSMTestHarness(this)
        val events = record(harness.dwsm.coordinator.phoenixWorkout)
        harness.fakeBleRepo.simulateConnect("Vee_Test")

        harness.dwsm.startWorkout(skipCountdown = false)
        advanceTimeBy(1_000)
        runCurrent()
        assertIs<WorkoutState.Countdown>(harness.dwsm.coordinator.workoutState.value)
        assertTrue(events.isEmpty(), "the countdown alone must not start a watch workout: $events")

        advanceTimeBy(5_000)
        runCurrent()
        assertIs<WorkoutState.Active>(harness.dwsm.coordinator.workoutState.value)
        val started = assertIs<PhoenixWorkoutEvent.Started>(events.single())

        harness.dwsm.stopWorkout(exitingWorkout = true)
        advanceUntilIdle()

        assertEquals(listOf(started, PhoenixWorkoutEvent.Ended(started.workoutId)), events)
        harness.cleanup()
    }

    @Test
    fun aStartTheTrainerRejectsNeverStartsAWorkoutOrLeaksItsId() = runTest {
        val harness = DWSMTestHarness(this)
        val events = record(harness.dwsm.coordinator.phoenixWorkout)
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.fakeBleRepo.workoutCommandResult = Result.failure(Exception("config send failed"))

        harness.dwsm.startWorkout(skipCountdown = false)
        advanceUntilIdle()

        assertIsNot<WorkoutState.Active>(harness.dwsm.coordinator.workoutState.value)
        assertTrue(events.isEmpty(), "a failed start must not launch a watch workout: $events")

        // Nothing is left running: the next workout gets its own id, and End Workout ends exactly that one.
        val lifecycle = harness.dwsm.coordinator.phoenixWorkout
        lifecycle.begin(justLift = false)
        harness.dwsm.stopWorkout(exitingWorkout = true)
        advanceUntilIdle()
        val started = assertIs<PhoenixWorkoutEvent.Started>(events.first())
        assertEquals(listOf(started, PhoenixWorkoutEvent.Ended(started.workoutId)), events)
        harness.cleanup()
    }

    @Test
    fun clearingTheLoadedRoutineEndsTheWorkout() = runTest {
        val harness = DWSMTestHarness(this)
        val events = record(harness.dwsm.coordinator.phoenixWorkout)
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.dwsm.startWorkout(skipCountdown = true)
        advanceUntilIdle()
        val started = assertIs<PhoenixWorkoutEvent.Started>(events.single())

        harness.dwsm.clearLoadedRoutine()

        assertEquals(listOf(started, PhoenixWorkoutEvent.Ended(started.workoutId)), events)
        harness.cleanup()
    }

    @Test
    fun engineCleanupEndsTheWorkout() = runTest {
        val harness = DWSMTestHarness(this)
        val events = record(harness.dwsm.coordinator.phoenixWorkout)
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.dwsm.startWorkout(skipCountdown = true)
        advanceUntilIdle()
        val started = assertIs<PhoenixWorkoutEvent.Started>(events.single())

        harness.dwsm.cleanup()

        assertEquals(listOf(started, PhoenixWorkoutEvent.Ended(started.workoutId)), events)
        harness.cleanup()
    }

    @Test
    fun returningToTheMainTabsEndsAWorkoutOnlyOutsideASet() = runTest {
        val harness = DWSMTestHarness(this)
        val coordinator = harness.dwsm.coordinator
        val events = record(coordinator.phoenixWorkout)
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.dwsm.startWorkout(skipCountdown = true)
        advanceUntilIdle()
        assertIs<WorkoutState.Active>(coordinator.workoutState.value)

        coordinator.endPhoenixWorkoutOutsideSession()
        assertEquals(1, events.size, "a set in progress keeps the workout: $events")

        coordinator._workoutState.value = WorkoutState.Idle
        coordinator.endPhoenixWorkoutOutsideSession()
        val started = assertIs<PhoenixWorkoutEvent.Started>(events.first())
        assertEquals(listOf(started, PhoenixWorkoutEvent.Ended(started.workoutId)), events)
        harness.cleanup()
    }

    @Test
    fun backingOutOfARoutinesSetReadyKeepsItsWorkoutUntilTheRunIsDiscarded() = runTest {
        val harness = setReadyDWSM()
        val coordinator = harness.dwsm.coordinator
        val events = record(coordinator.phoenixWorkout)
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.dwsm.startWorkout(skipCountdown = true)
        advanceUntilIdle()
        val started = assertIs<PhoenixWorkoutEvent.Started>(events.single())

        // Between sets, Back from Set Ready goes to Overview and pops to a main tab; Resume is still offered.
        coordinator._workoutState.value = WorkoutState.Idle
        harness.dwsm.returnToOverview()
        coordinator.endPhoenixWorkoutOutsideSession()
        assertEquals(listOf(started), events, "a resumable routine keeps its workout: $events")

        // Resuming and running the next set continues the same workout.
        harness.dwsm.enterSetReady(0, 1)
        harness.dwsm.startWorkout(skipCountdown = true)
        advanceUntilIdle()
        assertEquals(listOf(started), events, "the resumed set must not start a second workout: $events")

        // Starting the routine afresh (Restart) discards the run and ends its workout.
        coordinator._workoutState.value = WorkoutState.Idle
        harness.dwsm.loadRoutine(createTestRoutine())
        assertEquals(listOf(started, PhoenixWorkoutEvent.Ended(started.workoutId)), events)
        harness.cleanup()
    }

    @Test
    fun endWorkoutThenAnImmediateNewWorkoutAreTwoWorkouts() = runTest {
        val harness = DWSMTestHarness(this)
        val events = record(harness.dwsm.coordinator.phoenixWorkout)
        harness.fakeBleRepo.simulateConnect("Vee_Test")
        harness.dwsm.startWorkout(skipCountdown = true)
        advanceUntilIdle()

        harness.dwsm.stopWorkout(exitingWorkout = true)
        advanceUntilIdle()
        harness.dwsm.startWorkout(skipCountdown = true)
        advanceUntilIdle()

        assertEquals(3, events.size, "$events")
        val first = assertIs<PhoenixWorkoutEvent.Started>(events[0])
        assertEquals(PhoenixWorkoutEvent.Ended(first.workoutId), events[1])
        val second = assertIs<PhoenixWorkoutEvent.Started>(events[2])
        assertNotEquals(first.workoutId, second.workoutId)
        harness.cleanup()
    }
}
