package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.domain.model.SetEndReason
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class PhoenixWorkoutLifecycleTest {
    /** Started and Ended events; [recovering] also keeps Recovering. */
    private fun TestScope.record(lifecycle: PhoenixWorkoutLifecycle, recovering: Boolean = false): List<PhoenixWorkoutEvent> {
        val events = mutableListOf<PhoenixWorkoutEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            lifecycle.events.collect { if (recovering || it !is PhoenixWorkoutEvent.Recovering) events += it }
        }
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
        lifecycle.endJustLift() // no set yet: ends at once
        assertIs<PhoenixWorkoutEvent.Ended>(events.last())
        assertEquals(4, events.size)
    }

    // ---- Baseline and recovery ----

    private class FakeHeartRate : WorkoutHeartRate {
        val calls = mutableListOf<String>()
        var onRecoveryEnded: (() -> Unit)? = null

        override fun startBaseline() {
            calls += "startBaseline"
        }

        override fun endBaseline() {
            calls += "endBaseline"
        }

        override fun startRecovery(onEnded: () -> Unit) {
            calls += "startRecovery"
            onRecoveryEnded = onEnded
        }

        override fun stopRecovery() {
            calls += "stopRecovery"
        }
    }

    private fun lifecycleWith(heartRate: WorkoutHeartRate, clock: () -> Long = { 9_000L }) =
        PhoenixWorkoutLifecycle(clock = clock).also { it.heartRate = heartRate }

    @Test
    fun theWorkoutStartsBeforeTheFirstSetAndItsBaselineEndsAtTheFirstSet() = runTest {
        val heartRate = FakeHeartRate()
        val lifecycle = lifecycleWith(heartRate)
        val events = record(lifecycle)

        lifecycle.begin(justLift = false)
        assertEquals(listOf<PhoenixWorkoutEvent>(PhoenixWorkoutEvent.Started(10L)), events)
        assertEquals(listOf("startBaseline"), heartRate.calls)

        lifecycle.setActive(justLift = false)
        lifecycle.setActive(justLift = false)

        assertEquals(1, events.size, "the first set continues the started workout: $events")
        assertEquals(listOf("startBaseline", "endBaseline"), heartRate.calls)
    }

    @Test
    fun finishingKeepsTheWorkoutUntilTheRecoveryEnds() = runTest {
        val heartRate = FakeHeartRate()
        val lifecycle = lifecycleWith(heartRate)
        val events = record(lifecycle)
        lifecycle.begin(justLift = false)
        lifecycle.setActive(justLift = false)

        lifecycle.finish()
        lifecycle.end() // leaving the completion screen abandons nothing
        assertEquals(1, events.size, "the watch keeps recording through the recovery: $events")
        assertEquals("startRecovery", heartRate.calls.last())

        heartRate.onRecoveryEnded!!()
        heartRate.onRecoveryEnded!!()

        assertEquals(listOf(PhoenixWorkoutEvent.Started(10L), PhoenixWorkoutEvent.Ended(10L)), events)
    }

    @Test
    fun finishingAnnouncesTheRecoveryDeadlineForTheWatch() = runTest {
        val lifecycle = lifecycleWith(FakeHeartRate())
        val events = record(lifecycle, recovering = true)
        lifecycle.begin(justLift = false)
        lifecycle.setActive(justLift = false)

        lifecycle.finish()

        assertEquals(PhoenixWorkoutEvent.Recovering(10L, 9_000L + RECOVERY_MS + WATCH_RECOVERY_GRACE_MS), events.last())
    }

    @Test
    fun aWorkoutScreenOpenedDuringTheRecoveryStartsItsWorkoutWhenTheRecoveryEnds() = runTest {
        var clock = 9_000L
        val heartRate = FakeHeartRate()
        val lifecycle = lifecycleWith(heartRate) { clock }
        val events = record(lifecycle)
        lifecycle.begin(justLift = false)
        lifecycle.setActive(justLift = false)
        lifecycle.finish()
        clock = 400_000L

        lifecycle.begin(justLift = false) // Set Ready of the next workout, still recovering
        heartRate.onRecoveryEnded!!()

        assertEquals(
            listOf(PhoenixWorkoutEvent.Started(10L), PhoenixWorkoutEvent.Ended(10L), PhoenixWorkoutEvent.Started(401L)),
            events,
        )
        assertEquals("startBaseline", heartRate.calls.last())
    }

    @Test
    fun leavingDuringTheRecoveryDropsThePendingWorkout() = runTest {
        val heartRate = FakeHeartRate()
        val lifecycle = lifecycleWith(heartRate)
        val events = record(lifecycle)
        lifecycle.begin(justLift = true)
        lifecycle.setActive(justLift = true)
        lifecycle.endJustLift() // End in Just Lift: recovering
        lifecycle.begin(justLift = true) // back on the Just Lift screen

        lifecycle.endJustLift() // and left it
        heartRate.onRecoveryEnded!!()

        assertEquals(listOf(PhoenixWorkoutEvent.Started(10L), PhoenixWorkoutEvent.Ended(10L)), events)
    }

    @Test
    fun finishingBeforeAnySetEndsAtOnceWithoutARecovery() = runTest {
        val heartRate = FakeHeartRate()
        val lifecycle = lifecycleWith(heartRate)
        val events = record(lifecycle)

        lifecycle.begin(justLift = false)
        lifecycle.finish()

        assertEquals(listOf(PhoenixWorkoutEvent.Started(10L), PhoenixWorkoutEvent.Ended(10L)), events)
        assertTrue("startRecovery" !in heartRate.calls)
    }

    @Test
    fun aNewWorkoutDuringTheRecoveryEndsTheRecoveryFirst() = runTest {
        var clock = 9_000L
        val heartRate = FakeHeartRate()
        val lifecycle = lifecycleWith(heartRate) { clock }
        val events = record(lifecycle)
        lifecycle.begin(justLift = false)
        lifecycle.setActive(justLift = false)
        lifecycle.finish()
        clock = 60_000L

        lifecycle.begin(justLift = false) // back on a workout screen: the recovery carries on
        assertEquals(listOf<PhoenixWorkoutEvent>(PhoenixWorkoutEvent.Started(10L)), events, "entering a screen keeps the recovery")
        lifecycle.setActive(justLift = false) // a new set ends it
        heartRate.onRecoveryEnded!!() // the stopped recovery reports in late

        assertEquals(
            listOf(PhoenixWorkoutEvent.Started(10L), PhoenixWorkoutEvent.Ended(10L), PhoenixWorkoutEvent.Started(61L)),
            events,
        )
        assertEquals(
            listOf("startBaseline", "endBaseline", "startRecovery", "stopRecovery", "startBaseline", "endBaseline"),
            heartRate.calls,
        )
    }

    @Test
    fun leavingJustLiftAfterASetRunsTheRecovery() = runTest {
        val heartRate = FakeHeartRate()
        val lifecycle = lifecycleWith(heartRate)
        val events = record(lifecycle)
        lifecycle.begin(justLift = true)
        lifecycle.setActive(justLift = true)

        lifecycle.endJustLift()

        assertEquals(1, events.size)
        heartRate.onRecoveryEnded!!()
        assertEquals(PhoenixWorkoutEvent.Ended(10L), events.last())
    }

    @Test
    fun theRecoveryIsTheCooldownAndStoppingItEndsTheWorkout() = runTest {
        var now = 0L
        val hrm = HrmBleManager(timeSource = { now })
        val lifecycle = lifecycleWith(HrmWorkoutHeartRate(hrm, backgroundScope + UnconfinedTestDispatcher(testScheduler)))
        val events = record(lifecycle)
        lifecycle.begin(justLift = false)
        hrm.startSessionRecording("set-1")
        lifecycle.setActive(justLift = false)
        hrm.onExternalHeartRate(150)
        hrm.freezeSessionRecording("set-1")

        lifecycle.finish()
        runCurrent()
        assertTrue(hrm.isCooldownActive.value, "End starts the 5-minute cooldown")
        assertEquals(1, events.size)

        hrm.stopCooldownByUser()
        runCurrent()

        assertEquals(PhoenixWorkoutEvent.Ended(10L), events.last())
    }

    @Test
    fun aHeartRateGapDoesNotEndTheRecoveryButItsDeadlineDoes() = runTest {
        var now = 0L
        val hrm = HrmBleManager(timeSource = { now })
        val lifecycle = lifecycleWith(HrmWorkoutHeartRate(hrm, backgroundScope + UnconfinedTestDispatcher(testScheduler)))
        val events = record(lifecycle)
        lifecycle.begin(justLift = false)
        hrm.startSessionRecording("set-1")
        lifecycle.setActive(justLift = false)
        hrm.onExternalHeartRate(150)
        hrm.freezeSessionRecording("set-1")
        lifecycle.finish()
        runCurrent()

        now = 20_000L
        hrm.checkPacketAbsenceTimeout(now) // the watch went quiet: the cooldown is cancelled
        assertTrue(!hrm.isCooldownActive.value)
        advanceTimeBy(RECOVERY_MS - 1)
        assertEquals(1, events.size, "the watch keeps recording through a gap: $events")

        advanceTimeBy(2)
        runCurrent()
        assertEquals(PhoenixWorkoutEvent.Ended(10L), events.last())
    }

    @Test
    fun aNewWorkoutDuringTheCooldownCancelsIt() = runTest {
        var now = 0L
        val hrm = HrmBleManager(timeSource = { now })
        val lifecycle = lifecycleWith(HrmWorkoutHeartRate(hrm, backgroundScope + UnconfinedTestDispatcher(testScheduler))) { now + 9_000L }
        val events = record(lifecycle)
        lifecycle.begin(justLift = false)
        hrm.startSessionRecording("set-1")
        lifecycle.setActive(justLift = false)
        hrm.onExternalHeartRate(150)
        hrm.freezeSessionRecording("set-1")
        lifecycle.finish()
        runCurrent()
        assertTrue(hrm.isCooldownActive.value)

        now = 60_000L
        hrm.startSessionRecording("set-2") // the engine records the new set before it is active
        lifecycle.setActive(justLift = false)
        runCurrent()

        assertTrue(!hrm.isCooldownActive.value)
        assertEquals(
            listOf(PhoenixWorkoutEvent.Started(10L), PhoenixWorkoutEvent.Ended(10L), PhoenixWorkoutEvent.Started(70L)),
            events,
        )
    }

    // ---- Engine ----

    /**
     * 2026-12-07 field report: the watch workout stopped after the last set of the first exercise, while the
     * rest screen showed the next one. One Phoenix workout must span every set and exercise of a routine,
     * through each rest and Set Ready, until End Workout.
     */
    @Test
    fun oneWorkoutSpansEveryExerciseOfARoutineUntilEndWorkout() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val coordinator = harness.coordinator
            val events = record(coordinator.phoenixWorkout, recovering = true)
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            harness.setActiveSummaryCountdownSeconds(-1)
            val source = createTestRoutine(exerciseCount = 2, setsPerExercise = 2)
            val routine = source.copy(
                // Both cable exercises (the fixture's second is bodyweight, which waits for a rep entry).
                exercises = source.exercises.map {
                    it.copy(exercise = source.exercises[0].exercise, setRestSeconds = List(it.setReps.size) { 60 })
                },
            )
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.dwsm.loadRoutine(routine)
            advanceUntilIdle()
            harness.dwsm.enterSetReady(0, 0)
            coordinator.phoenixWorkout.begin(justLift = false) // the Set Ready screen opened
            val started = assertIs<PhoenixWorkoutEvent.Started>(events.single())

            val visited = mutableListOf<Pair<Int, Int>>()
            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()
            repeat(4) { set ->
                assertEquals(WorkoutState.Active, coordinator.workoutState.value, "set $set")
                visited += coordinator.currentExerciseIndex.value to coordinator.currentSetIndex.value
                harness.activeSessionEngine.handleSetCompletion(
                    harness.activeSessionEngine.currentExecutionLeaseForTest(),
                    SetEndReason.TARGET_REPS_REACHED,
                )
                advanceTimeBy(1_000)
                runCurrent()
                if (set == 3) return@repeat

                val rest = assertIs<WorkoutState.Resting>(coordinator.workoutState.value, "set $set")
                // The screen the user saw: rest with Up Next, and the main-tab check the app runs on navigation.
                coordinator.endPhoenixWorkoutOutsideSession()
                assertEquals(listOf<PhoenixWorkoutEvent>(started), events, "rest after set $set (next ${rest.nextExerciseName})")

                val plan = assertIs<RestTransitionPlan.NormalAdvance>(harness.restTransitionPlan.value)
                harness.dwsm.applyRestTransitionAwait(RestTransitionCommand.SkipRest(plan.actionIdentity()))
                advanceUntilIdle()
                if (coordinator.workoutState.value != WorkoutState.Active) {
                    // The next exercise waits at Set Ready; opening it and starting the set continue the workout.
                    coordinator.phoenixWorkout.begin(justLift = false)
                    harness.dwsm.startWorkout(skipCountdown = true)
                    advanceUntilIdle()
                }
            }
            assertEquals(listOf(0 to 0, 0 to 1, 1 to 0, 1 to 1), visited)
            assertEquals(listOf<PhoenixWorkoutEvent>(started), events, "no end or restart between exercises")

            harness.dwsm.stopWorkout(exitingWorkout = true)
            advanceUntilIdle()
            assertEquals(started.workoutId, events.last().workoutId)
            assertIsNot<PhoenixWorkoutEvent.Started>(events.last(), "End Workout ends (or starts the recovery of) that workout")
        } finally {
            harness.cleanup()
        }
    }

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
