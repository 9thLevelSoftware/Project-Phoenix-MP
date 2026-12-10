package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.WarmupSet
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.TestFixtures
import com.devil.phoenixproject.testutil.WorkoutStateFixtures.createTestRoutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

class WatchSetProgressTest {
    private val now = 1_800_000_000_000L
    private val kg: (Float) -> String = { "${it.toInt()} kg" }

    @Test
    fun aRoutineShowsSetReadyTheLiveSetThenTheRestBeforeTheNextSetAndExercise() = runTest {
        val harness = DWSMTestHarness(this)
        try {
            val coordinator = harness.coordinator
            suspend fun watch() = coordinator.watchSetProgress(kg, now = { now }).first()
            harness.fakeBleRepo.simulateConnect("Vee_Test")
            harness.setActiveSummaryCountdownSeconds(-1)
            val source = createTestRoutine(exerciseCount = 2, setsPerExercise = 2, weightKg = 30f, repsPerSet = 8)
            val routine = source.copy(
                exercises = source.exercises.mapIndexed { i, it ->
                    it.copy(exercise = TestFixtures.allExercises[i], setRestSeconds = List(it.setReps.size) { 90 })
                }.map { it.copy(exercise = it.exercise.copy(isBodyweightOverride = false)) },
            )
            val names = routine.exercises.map { it.exercise.displayName }
            routine.exercises.forEach { harness.fakeExerciseRepo.addExercise(it.exercise) }
            harness.dwsm.loadRoutine(routine)
            advanceUntilIdle()
            harness.dwsm.enterSetReady(0, 0)
            advanceUntilIdle()

            assertEquals(
                WatchSetProgress(
                    v = 1, phase = WatchSetPhase.READY, exercise = names[0], exerciseNumber = 1, exerciseCount = 2,
                    setNumber = 1, setCount = 2, targetReps = 8, load = "30 kg/cable",
                ),
                watch(),
            )

            harness.dwsm.startWorkout(skipCountdown = true)
            advanceUntilIdle()
            coordinator._repCount.value = RepCount(warmupReps = 3, workingReps = 5, isWarmupComplete = true)
            val lifting = watch()
            assertEquals(WatchSetPhase.LIFTING, lifting.phase)
            assertEquals(Triple(names[0], 1, 2), Triple(lifting.exercise, lifting.setNumber, lifting.setCount))
            assertEquals(5 to 8, lifting.reps to lifting.targetReps)
            assertEquals("30 kg/cable", lifting.load)
            assertNull(lifting.endsAtMs, "an untimed set has no countdown")

            harness.activeSessionEngine.handleSetCompletion(
                harness.activeSessionEngine.currentExecutionLeaseForTest(),
                SetEndReason.TARGET_REPS_REACHED,
            )
            advanceTimeBy(1_000)
            runCurrent()
            assertIs<WorkoutState.Resting>(coordinator.workoutState.value)
            val rest = watch()
            assertEquals(WatchSetPhase.REST, rest.phase)
            assertEquals(Triple(names[0], 2, 2), Triple(rest.exercise, rest.setNumber, rest.setCount), "rest shows the next set")
            assertEquals(8, rest.targetReps)
            val restEnds = assertNotNull(rest.endsAtMs, "rest counts down")
            assertTrue(restEnds in now + 88_000..now + 90_000, "rest ends about 90 s from now: ${restEnds - now}")

            val plan = assertIs<RestTransitionPlan.NormalAdvance>(harness.restTransitionPlan.value)
            harness.dwsm.applyRestTransitionAwait(RestTransitionCommand.SkipRest(plan.actionIdentity()))
            advanceUntilIdle()
            harness.activeSessionEngine.handleSetCompletion(
                harness.activeSessionEngine.currentExecutionLeaseForTest(),
                SetEndReason.TARGET_REPS_REACHED,
            )
            advanceTimeBy(1_000)
            runCurrent()
            val nextExercise = watch()
            assertEquals(WatchSetPhase.REST, nextExercise.phase)
            assertEquals(Triple(names[1], 2, 1), Triple(nextExercise.exercise, nextExercise.exerciseNumber, nextExercise.setNumber))
        } finally {
            harness.cleanup()
        }
    }

    @Test
    fun aTimedSetCountsDownAndAPausedOneShowsWhatIsLeft() {
        val rope = routineExercise(duration = 180, bodyweight = true)
        val running = project(
            sources(rope).copy(
                workoutState = WorkoutState.Active,
                isBodyweight = true,
                timedRemainingS = 161,
                parameters = WorkoutParameters(programMode = ProgramMode.OldSchool, reps = 0),
            ),
        )
        assertEquals(WatchSetPhase.LIFTING, running.phase)
        assertEquals(180, running.durationS)
        assertNull(running.targetReps, "a timed set has no rep target")
        assertEquals(now + 161_000, running.endsAtMs)
        assertEquals("Bodyweight", running.load)

        val paused = project(sources(rope).copy(workoutState = WorkoutState.Active, isBodyweight = true, timedRemainingS = 40, timerPaused = true))
        assertNull(paused.endsAtMs)
        assertEquals(40, paused.pausedRemainingS)
    }

    @Test
    fun warmUpRepsAndWarmUpSetsAreLabelled() {
        val exercise = routineExercise(warmupSets = listOf(WarmupSet(reps = 5, percentOfWorking = 50), WarmupSet(reps = 3, percentOfWorking = 75)))
        val warmupSet = project(
            sources(exercise).copy(
                workoutState = WorkoutState.Active,
                warmupSetIndex = 1,
                repCount = RepCount(warmupReps = 2, isWarmupComplete = false),
            ),
        )
        assertEquals(true, warmupSet.warmupSet)
        assertEquals(Triple(2, 2, 3), Triple(warmupSet.setNumber, warmupSet.setCount, warmupSet.targetReps))
        assertEquals(2 to 3, warmupSet.warmupReps to warmupSet.warmupTarget)

        val working = project(sources(exercise).copy(workoutState = WorkoutState.Active, repCount = RepCount(warmupReps = 3, workingReps = 1, isWarmupComplete = true)))
        assertNull(working.warmupSet)
        assertNull(working.warmupTarget, "warm-up reps are done")
        assertEquals(1, working.reps)
    }

    @Test
    fun warmUpSetsShowTheirScaledLoadAtSetReadyAndDuringTheRestBeforeTheirExercise() {
        val warmups = listOf(WarmupSet(reps = 5, percentOfWorking = 50))
        val ready = project(sources(routineExercise(warmupSets = warmups)).copy(warmupSetIndex = 0))
        assertEquals(Triple(true, 1, 5), Triple(ready.warmupSet, ready.setNumber, ready.targetReps))
        assertEquals("20 kg/cable", ready.load)

        val first = routineExercise()
        val second = routineExercise(warmupSets = warmups).copy(id = "re-1")
        val rest = project(
            sources(first).copy(
                routine = Routine(id = "r", name = "R", exercises = listOf(first, second)),
                workoutState = resting(nextExerciseIndex = 1, nextSet = 0),
                restRemainingS = 60,
            ),
        )
        assertEquals(Triple(2, true, 1), Triple(rest.exerciseNumber, rest.warmupSet, rest.setNumber))
        assertEquals("20 kg/cable", rest.load)
    }

    @Test
    fun theRestShowsTheNextSetAsEditedOnTheRestScreen() {
        val exercise = routineExercise()
        val rest = project(
            sources(exercise).copy(
                workoutState = resting(nextExerciseIndex = 0, nextSet = 1),
                restRemainingS = 60,
                parameters = WorkoutParameters(
                    programMode = ProgramMode.OldSchool, reps = 12, weightPerCableKg = 45f, selectedExerciseId = exercise.exercise.id,
                ),
            ),
        )
        assertEquals(Triple(2, 12, "45 kg/cable"), Triple(rest.setNumber, rest.targetReps, rest.load))
        assertEquals(now + 60_000, rest.endsAtMs)
    }

    @Test
    fun aWarmUpScalesTheNextExercisesLoadAsEditedOnTheRestScreen() {
        val first = routineExercise()
        val second = routineExercise(warmupSets = listOf(WarmupSet(reps = 5, percentOfWorking = 50)))
            .copy(id = "re-1", exercise = TestFixtures.allExercises[1].copy(isBodyweightOverride = false))
        val rest = project(
            sources(first).copy(
                routine = Routine(id = "r", name = "R", exercises = listOf(first, second)),
                workoutState = resting(nextExerciseIndex = 1, nextSet = 0),
                parameters = WorkoutParameters(programMode = ProgramMode.OldSchool, reps = 10, weightPerCableKg = 60f, selectedExerciseId = second.exercise.id),
            ),
        )
        assertEquals("30 kg/cable", rest.load)
    }

    @Test
    fun beforeABodyweightSetTheRestShowsItsPlannedReps() {
        val pushUps = routineExercise(bodyweight = true).copy(setReps = listOf(8, 12))
        val rest = project(
            sources(pushUps).copy(
                workoutState = resting(nextExerciseIndex = 0, nextSet = 1),
                parameters = WorkoutParameters(programMode = ProgramMode.OldSchool, reps = 8, selectedExerciseId = pushUps.exercise.id),
            ),
        )
        assertEquals(12 to "Bodyweight", rest.targetReps to rest.load)
    }

    @Test
    fun echoShowsItsLevelAndAmrapHasNoTarget() {
        val echo = project(
            sources(routineExercise()).copy(
                workoutState = WorkoutState.Active,
                parameters = WorkoutParameters(programMode = ProgramMode.Echo, reps = 10, echoLevel = EchoLevel.HARDEST, isAMRAP = true),
            ),
        )
        assertEquals("Echo Hardest", echo.load)
        assertEquals(true, echo.amrap)
        assertNull(echo.targetReps)
    }

    @Test
    fun outsideAWorkoutTheWatchShowsHeartRateOnlyAndAFinishedOneIsComplete() {
        val idle = project(sources(routineExercise()).copy(routineFlowState = RoutineFlowState.NotInRoutine))
        assertEquals(WatchSetProgress(v = 1, phase = WatchSetPhase.IDLE), idle)
        assertEquals(WatchSetPhase.COMPLETE, project(sources(routineExercise()).copy(workoutState = WorkoutState.RoutineComplete)).phase)
    }

    @Test
    fun aCountdownThatOnlyDriftsIsNotSentAgainButAPauseOrNewDeadlineIs() {
        val rest = WatchSetProgress(v = 1, phase = WatchSetPhase.REST, endsAtMs = now + 60_000)
        assertTrue(rest.sameOnWatch(rest.copy(endsAtMs = now + 60_900)))
        assertFalse(rest.sameOnWatch(rest.copy(endsAtMs = now + 90_000)), "rest extended")
        assertFalse(rest.sameOnWatch(rest.copy(endsAtMs = null, pausedRemainingS = 30)), "rest paused")
        assertFalse(rest.sameOnWatch(rest.copy(reps = 1)))
    }

    @Test
    fun theWireFormatCarriesTheVersionAndLeavesOutUnknownFields() {
        val json = Json.encodeToString(
            WatchSetProgress.serializer(),
            WatchSetProgress(v = WATCH_SET_PROGRESS_VERSION, phase = WatchSetPhase.LIFTING, exercise = "Bench Press", reps = 4),
        )
        assertEquals("""{"v":1,"phase":"lifting","exercise":"Bench Press","reps":4}""", json)
    }

    private fun resting(nextExerciseIndex: Int, nextSet: Int) = WorkoutState.Resting(
        restSecondsRemaining = 60,
        nextExerciseName = "",
        isLastExercise = false,
        currentSet = nextSet,
        totalSets = 3,
        nextExerciseIndex = nextExerciseIndex,
    )

    private fun project(sources: WatchSetSources) = watchSetProgress(sources, now, kg)

    private fun routineExercise(
        duration: Int? = null,
        bodyweight: Boolean = false,
        warmupSets: List<WarmupSet> = emptyList(),
    ) = RoutineExercise(
        id = "re-0",
        exercise = TestFixtures.benchPress.copy(isBodyweightOverride = bodyweight),
        orderIndex = 0,
        setReps = listOf(10, 10, 10),
        weightPerCableKg = 40f,
        duration = duration,
        warmupSets = warmupSets,
    )

    private fun sources(exercise: RoutineExercise) = WatchSetSources(
        workoutState = WorkoutState.Idle,
        routineFlowState = RoutineFlowState.SetReady(exerciseIndex = 0, setIndex = 0, adjustedWeight = 40f, adjustedReps = 10),
        routine = Routine(id = "r", name = "R", exercises = listOf(exercise)),
        exerciseIndex = 0,
        setIndex = 0,
        warmupSetIndex = -1,
        repCount = RepCount(),
        parameters = WorkoutParameters(programMode = ProgramMode.OldSchool, reps = 10, weightPerCableKg = 40f, warmupReps = 3),
        isBodyweight = false,
        timedRemainingS = null,
        timerPaused = false,
        restRemainingS = 0,
        restPaused = false,
        justLiftRestS = null,
    )
}
