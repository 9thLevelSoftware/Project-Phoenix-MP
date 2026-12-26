package com.devil.phoenixproject.presentation.partner

import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.repository.ActiveCycleAction
import com.devil.phoenixproject.data.repository.UserProfile
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.presentation.manager.MachineSafetyUiState
import com.devil.phoenixproject.presentation.manager.finishHeldRoutine
import com.devil.phoenixproject.presentation.manager.SetPersistence
import com.devil.phoenixproject.presentation.partner.PartnerSessionController.Companion.GUEST_PROFILE_ID
import com.devil.phoenixproject.presentation.partner.PartnerSessionController.Companion.PARTNER_ID
import com.devil.phoenixproject.presentation.partner.PartnerSessionController.Companion.PRIMARY_ID
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.TestFixtures
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Issue #1428: partner workouts on the real routine engine (fake BLE and repositories).
 * Every turn is an ordinary set: the controller decides whose turn it is, what SetReady opens
 * with, and who the set is recorded under.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PartnerSessionControllerTest {

    private val exercise = TestFixtures.benchPress
    private val exerciseId = requireNotNull(exercise.id)

    private fun routine(sets: Int = 2, id: String = "partner-routine", setWeights: List<Float> = emptyList()) = Routine(
        id = id,
        name = "Partner bench",
        exercises = listOf(
            RoutineExercise(
                id = "partner-bench",
                exercise = exercise,
                orderIndex = 0,
                setReps = List(sets) { 8 },
                weightPerCableKg = 20f,
                setWeightsPerCableKg = setWeights,
                programMode = ProgramMode.OldSchool,
                setRestSeconds = List(sets) { 30 },
            ),
        ),
    )

    private class Rig(
        val h: DWSMTestHarness,
        val controller: PartnerSessionController,
        val partner: UserProfile,
        val marks: MutableList<Pair<String, String>>,
    ) {
        val state: PartnerSessionState get() = assertNotNull(controller.state.value)
        val ready: RoutineFlowState.SetReady
            get() = assertIs<RoutineFlowState.SetReady>(h.coordinator.routineFlowState.value)
    }

    private suspend fun TestScope.rig(
        sets: Int = 2,
        summaryCountdownSeconds: Int = 0,
        hrm: HrmBleManager? = null,
        loadRoutine: Boolean = true,
        setWeights: List<Float> = emptyList(),
        partnerBodyWeightKg: Float? = null,
    ): Rig {
        val h = DWSMTestHarness(this, hrmBleManager = hrm, onRoutineBoundary = {}, finalRestAddExerciseEnabled = true)
        h.fakeExerciseRepo.addExercise(exercise)
        h.fakeBleRepo.simulateConnect("Vee_Test")
        h.setActiveSummaryCountdownSeconds(summaryCountdownSeconds)
        val partner = h.fakeUserProfileRepo.createProfile("Avery", 2)
        val marks = mutableListOf<Pair<String, String>>()
        val workoutRepository = object : WorkoutRepository by h.fakeWorkoutRepo {
            override suspend fun markRoutineWorkoutComplete(profileId: String, routineSessionId: String, completedAtMs: Long) {
                marks += profileId to routineSessionId
            }
        }
        val controller = PartnerSessionController(
            session = h.dwsm,
            userProfileRepository = h.fakeUserProfileRepo,
            workoutRepository = workoutRepository,
            scope = h.workoutScope,
            newRoutineSessionId = { PARTNER_SESSION },
            bodyWeightKgFor = { profileId -> partnerBodyWeightKg.takeIf { profileId == partner.id } },
        )
        advanceUntilIdle()
        if (loadRoutine) {
            assertTrue(h.dwsm.loadRoutineAsync(routine(sets, setWeights = setWeights)))
            advanceUntilIdle()
            h.dwsm.enterSetReady(0, 0)
            runCurrent()
        }
        return Rig(h, controller, partner, marks)
    }

    /** Starts the SetReady set, completes it at its target and leaves the set summary showing. */
    private fun TestScope.liftSet(h: DWSMTestHarness, reps: Int = 8): String {
        h.dwsm.startSetFromReady()
        advanceUntilIdle()
        assertIs<WorkoutState.Active>(h.coordinator.workoutState.value)
        val lease = h.activeSessionEngine.currentExecutionLeaseForTest()
        h.coordinator._repCount.value = RepCount(workingReps = reps, totalReps = reps, isWarmupComplete = true)
        h.activeSessionEngine.handleSetCompletion(lease, SetEndReason.TARGET_REPS_REACHED)
        advanceUntilIdle()
        assertIs<WorkoutState.SetSummary>(h.coordinator.workoutState.value)
        linkSavedSetsToRoutineSessions(h)
        return lease.sessionId
    }

    /**
     * Starts the SetReady set and completes it at its target. With a summary countdown the
     * summary then runs out by itself, so where the routine goes next is left to the caller.
     */
    private fun TestScope.liftSetLettingTheSummaryRun(h: DWSMTestHarness, reps: Int = 8): String {
        h.dwsm.startSetFromReady()
        advanceUntilIdle()
        assertIs<WorkoutState.Active>(h.coordinator.workoutState.value)
        val lease = h.activeSessionEngine.currentExecutionLeaseForTest()
        h.coordinator._repCount.value = RepCount(workingReps = reps, totalReps = reps, isWarmupComplete = true)
        h.activeSessionEngine.handleSetCompletion(lease, SetEndReason.TARGET_REPS_REACHED)
        advanceUntilIdle()
        linkSavedSetsToRoutineSessions(h)
        return lease.sessionId
    }

    /**
     * SQL numbers a set's attempts by joining its session's routine session; the in-memory
     * completed-set fake needs that link registered for each saved session.
     */
    private fun linkSavedSetsToRoutineSessions(h: DWSMTestHarness) {
        for (session in h.fakeWorkoutRepo.allSessions()) {
            session.routineSessionId?.let { h.fakeCompletedSetRepo.setSessionRoutine(session.id, it) }
        }
    }

    /** The summary's Continue. [runCurrent] only, so a swap timer is not run out. */
    private fun TestScope.proceed(h: DWSMTestHarness) {
        h.dwsm.proceedFromSummary()
        runCurrent()
    }

    @Test
    fun turnsAlternateAndEachLifterKeepsTheirOwnValuesProfileAndRoutineSession() = runTest {
        // Set 2 is programmed heavier, so an owner edit carried into it would show.
        val rig = rig(setWeights = listOf(20f, 25f), partnerBodyWeightKg = 72.5f)
        val h = rig.h
        try {
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id)))
            runCurrent()
            assertEquals(PRIMARY_ID, rig.state.currentLifter?.id)
            assertEquals(PARTNER_ID, rig.state.nextLifter?.id)
            assertEquals(20f, rig.ready.adjustedWeight)
            h.dwsm.updateSetReadyWeight(30f)
            val ownerFirst = liftSet(h)
            // The owner's turns keep the owner's own session body weight.
            assertNull(assertNotNull(h.activeSessionEngine.currentExecutionLeaseForTest().attribution).bodyWeightKg)
            proceed(h)

            // Same step, the partner's turn, opening with the routine value, not the owner's 30.
            assertEquals(0 to 0, rig.ready.exerciseIndex to rig.ready.setIndex)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
            assertEquals(20f, rig.ready.adjustedWeight)
            h.dwsm.updateSetReadyWeight(12f)
            val partnerFirst = liftSet(h)
            // A partner's bodyweight volume uses their own body weight, never the owner's.
            assertEquals(72.5f, assertNotNull(h.activeSessionEngine.currentExecutionLeaseForTest().attribution).bodyWeightKg)
            proceed(h)

            // Next step: the owner first again. Like a solo routine, the owner's edit belonged to
            // set 1 only, so set 2 opens at its programmed 25.
            assertEquals(0 to 1, rig.ready.exerciseIndex to rig.ready.setIndex)
            assertEquals(PRIMARY_ID, rig.state.currentLifter?.id)
            assertEquals(25f, rig.ready.adjustedWeight)
            val ownerSecond = liftSet(h)
            proceed(h)
            // The partner's own 12 carries forward to their next set of the exercise.
            assertEquals(0 to 1, rig.ready.exerciseIndex to rig.ready.setIndex)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
            assertEquals(12f, rig.ready.adjustedWeight)
            val partnerSecond = liftSet(h)
            h.dwsm.proceedFromSummary()
            runCurrent()
            h.finishHeldRoutine()
            advanceUntilIdle()

            assertIs<RoutineFlowState.Complete>(h.coordinator.routineFlowState.value)
            assertNull(rig.controller.state.value)
            assertNull(h.coordinator.partnerPolicy)

            val sessions = h.fakeWorkoutRepo.allSessions().associateBy { it.id }
            val ownerRoutineSession = assertNotNull(sessions.getValue(ownerFirst).routineSessionId)
            for (id in listOf(ownerFirst, ownerSecond)) {
                assertEquals("default", sessions.getValue(id).profileId)
                assertEquals(ownerRoutineSession, sessions.getValue(id).routineSessionId)
            }
            assertEquals(30f, sessions.getValue(ownerFirst).weightPerCableKg)
            assertEquals(25f, sessions.getValue(ownerSecond).weightPerCableKg)
            for (id in listOf(partnerFirst, partnerSecond)) {
                assertEquals(rig.partner.id, sessions.getValue(id).profileId)
                assertEquals(PARTNER_SESSION, sessions.getValue(id).routineSessionId)
                assertEquals(12f, sessions.getValue(id).weightPerCableKg)
            }
            assertNotEquals(PARTNER_SESSION, ownerRoutineSession)

            // PRs land on each lifter's own profile.
            assertEquals(30f, h.fakePRRepo.getBestWeightPR(exerciseId, "default")?.weightPerCableKg)
            assertEquals(12f, h.fakePRRepo.getBestWeightPR(exerciseId, rig.partner.id)?.weightPerCableKg)

            // The partner's own routine session is marked complete for them.
            assertEquals(listOf(rig.partner.id to PARTNER_SESSION), rig.marks)
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun guestSetsWriteNothingAndTheOwnersSetsStillSave() = runTest {
        val rig = rig(sets = 1)
        val h = rig.h
        try {
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = null, partnerLiftsFirst = true)))
            runCurrent()
            assertTrue(rig.state.partner.isGuest)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)

            h.dwsm.startSetFromReady()
            advanceUntilIdle()
            val guestLease = h.activeSessionEngine.currentExecutionLeaseForTest()
            val attribution = assertNotNull(guestLease.attribution)
            assertEquals(SetPersistence.DISCARD, attribution.persistence)
            assertEquals(GUEST_PROFILE_ID, attribution.profileId)
            assertFalse(attribution.recordHeartRate)
            // A guest's body weight is unknown: never the owner's in its place.
            assertEquals(0f, attribution.bodyWeightKg)
            h.coordinator._repCount.value = RepCount(workingReps = 8, totalReps = 8, isWarmupComplete = true)
            h.activeSessionEngine.handleSetCompletion(guestLease, SetEndReason.TARGET_REPS_REACHED)
            advanceUntilIdle()
            assertIs<WorkoutState.SetSummary>(h.coordinator.workoutState.value)

            assertTrue(h.fakeWorkoutRepo.saveSessionAttempts.isEmpty())
            assertTrue(h.fakeWorkoutRepo.allSessions().isEmpty())
            assertTrue(h.fakeCompletedSetRepo.insertedCompletedSets.isEmpty())
            assertTrue(h.fakePRRepo.updateCalls.isEmpty())

            proceed(h)
            assertEquals(PRIMARY_ID, rig.state.currentLifter?.id)
            val ownerSet = liftSet(h)
            h.dwsm.proceedFromSummary()
            runCurrent()
            h.finishHeldRoutine()
            advanceUntilIdle()

            assertIs<RoutineFlowState.Complete>(h.coordinator.routineFlowState.value)
            val saved = h.fakeWorkoutRepo.allSessions().single()
            assertEquals(ownerSet, saved.id)
            assertEquals("default", saved.profileId)
            assertTrue(h.fakeWorkoutRepo.allSessions().none { it.profileId == GUEST_PROFILE_ID })
            assertNull(h.fakePRRepo.getBestWeightPR(exerciseId, GUEST_PROFILE_ID))
            // Nothing of the guest's is ever marked complete.
            assertTrue(rig.marks.isEmpty())
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun manualSwapThenSwapTimerHoldStartUntilTheHandoverEnds() = runTest {
        val rig = rig()
        val h = rig.h
        try {
            assertTrue(
                rig.controller.begin(
                    PartnerSetup(partnerProfileId = rig.partner.id, swapMode = PartnerSwapMode.MANUAL, swapTimerSeconds = 30),
                ),
            )
            runCurrent()
            // Nobody has lifted yet: the first lifter never waits for a swap.
            assertNull(rig.state.handover)
            assertTrue(rig.controller.startAllowed())
            liftSet(h)
            proceed(h)

            val waiting = assertNotNull(rig.state.handover)
            assertEquals(PARTNER_ID, waiting.participantId)
            assertTrue(waiting.awaitingSwap)
            assertFalse(rig.controller.startAllowed())
            // Skip Timer does nothing before the swap is confirmed.
            rig.controller.skipSwapTimer()
            assertTrue(assertNotNull(rig.state.handover).awaitingSwap)

            rig.controller.confirmSwap()
            runCurrent()
            assertEquals(30, assertNotNull(rig.state.handover).timerRemainingSeconds)
            assertFalse(rig.controller.startAllowed())
            advanceTimeBy(29_000)
            runCurrent()
            assertEquals(1, assertNotNull(rig.state.handover).timerRemainingSeconds)
            assertFalse(rig.controller.startAllowed())
            advanceTimeBy(1_000)
            runCurrent()
            assertNull(rig.state.handover)
            assertTrue(rig.controller.startAllowed())

            // Re-entering the same SetReady does not ask for the swap again.
            h.dwsm.enterSetReady(0, 0)
            runCurrent()
            assertNull(rig.state.handover)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun autoSwapOnlyWaitsForAnOptionalTimerWhichCanBeSkipped() = runTest {
        val rig = rig()
        val h = rig.h
        try {
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id, swapTimerSeconds = 60)))
            runCurrent()
            liftSet(h)
            proceed(h)
            runCurrent()
            val timer = assertNotNull(rig.state.handover)
            assertFalse(timer.awaitingSwap)
            assertEquals(60, timer.timerRemainingSeconds)
            assertFalse(rig.controller.startAllowed())
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals(50, assertNotNull(rig.state.handover).timerRemainingSeconds)
            rig.controller.skipSwapTimer()
            assertNull(rig.state.handover)
            assertTrue(rig.controller.startAllowed())
            advanceTimeBy(60_000)
            runCurrent()
            assertNull(rig.state.handover)
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun autoSwapWithoutATimerNeverBlocksStart() = runTest {
        val rig = rig()
        val h = rig.h
        try {
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id)))
            runCurrent()
            liftSet(h)
            proceed(h)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
            assertNull(rig.state.handover)
            assertTrue(rig.controller.startAllowed())
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun partnerTurnsSuppressAutoplayAndEndingThePartnerWorkoutRestoresIt() = runTest {
        // A summary countdown turns autoplay on, and the set summary then continues by itself.
        val rig = rig(summaryCountdownSeconds = 10)
        val h = rig.h
        try {
            assertTrue(h.settingsManager.autoplayEnabled.value)
            assertTrue(h.activeSessionEngine.effectiveAutoplay())
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id)))
            runCurrent()
            assertFalse(h.activeSessionEngine.effectiveAutoplay())

            h.dwsm.startSetFromReady()
            advanceUntilIdle()
            val lease = h.activeSessionEngine.currentExecutionLeaseForTest()
            h.coordinator._repCount.value = RepCount(workingReps = 8, totalReps = 8, isWarmupComplete = true)
            h.activeSessionEngine.handleSetCompletion(lease, SetEndReason.TARGET_REPS_REACHED)
            // The summary countdown runs out and continues to the partner's SetReady, with no
            // rest countdown and no automatic start.
            advanceUntilIdle()
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
            assertEquals(0 to 0, rig.ready.exerciseIndex to rig.ready.setIndex)
            advanceTimeBy(120_000)
            runCurrent()
            assertFalse(h.coordinator.workoutState.value is WorkoutState.Active)
            assertFalse(h.coordinator.workoutState.value is WorkoutState.Resting)
            assertEquals(0 to 0, rig.ready.exerciseIndex to rig.ready.setIndex)

            rig.controller.endPartnerWorkout()
            runCurrent()
            assertNull(rig.controller.state.value)
            assertTrue(h.activeSessionEngine.effectiveAutoplay())
            // The owner has already lifted this step, so the routine moves on for them.
            assertEquals(0 to 1, rig.ready.exerciseIndex to rig.ready.setIndex)
            // The partner never lifted, so nothing of theirs is marked complete.
            assertTrue(rig.marks.isEmpty())
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun endingThePartnerWorkoutAfterOnlyThePartnerLiftedLetsTheOwnerLiftThatStepSolo() = runTest {
        val rig = rig(sets = 1)
        val h = rig.h
        try {
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id, partnerLiftsFirst = true)))
            runCurrent()
            val partnerSet = liftSet(h)
            proceed(h)
            assertEquals(PRIMARY_ID, rig.state.currentLifter?.id)

            rig.controller.endPartnerWorkout()
            runCurrent()
            assertNull(h.coordinator.partnerPolicy)
            // The owner has not lifted this step yet, so it re-opens for them, solo.
            assertEquals(0 to 0, rig.ready.exerciseIndex to rig.ready.setIndex)
            val ownerSet = liftSet(h)
            assertNull(h.activeSessionEngine.currentExecutionLeaseForTest().attribution)
            h.dwsm.proceedFromSummary()
            runCurrent()
            h.finishHeldRoutine()
            advanceUntilIdle()

            assertIs<RoutineFlowState.Complete>(h.coordinator.routineFlowState.value)
            val sessions = h.fakeWorkoutRepo.allSessions().associateBy { it.id }
            assertEquals("default", sessions.getValue(ownerSet).profileId)
            assertEquals(rig.partner.id, sessions.getValue(partnerSet).profileId)
            // Ending with a partner set saved marks their routine session complete.
            assertEquals(listOf(rig.partner.id to PARTNER_SESSION), rig.marks)
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun skipTurnPassesTheStepAndSkippingTheLastLifterMovesOn() = runTest {
        val rig = rig()
        val h = rig.h
        try {
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id)))
            runCurrent()
            assertTrue(rig.controller.skipTurn())
            runCurrent()
            assertEquals(0 to 0, rig.ready.exerciseIndex to rig.ready.setIndex)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
            assertEquals(listOf(PARTNER_ID), rig.state.queue)
            val partnerSet = liftSet(h)
            // Only the routine owner's own sets count as the owner's completed sets.
            assertTrue(h.coordinator._completedRoutineSetKeys.value.isEmpty())
            proceed(h)

            assertEquals(0 to 1, rig.ready.exerciseIndex to rig.ready.setIndex)
            assertEquals(PRIMARY_ID, rig.state.currentLifter?.id)
            assertTrue(rig.controller.skipTurn())
            runCurrent()
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
            // Both skip the last step: nobody is left to lift it and the routine finishes.
            assertTrue(rig.controller.skipTurn())
            advanceUntilIdle()
            assertIs<RoutineFlowState.Complete>(h.coordinator.routineFlowState.value)

            assertEquals(listOf(partnerSet), h.fakeWorkoutRepo.allSessions().map { it.id })
            assertTrue(h.fakeWorkoutRepo.allSessions().none { it.profileId == "default" })
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun changeOrderSwapsWhoLiftsFirstForThisAndLaterSteps() = runTest {
        val rig = rig()
        val h = rig.h
        try {
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id)))
            runCurrent()
            assertEquals(PRIMARY_ID, rig.state.currentLifter?.id)
            assertTrue(rig.controller.changeOrder())
            runCurrent()
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
            assertEquals(listOf(PARTNER_ID, PRIMARY_ID), rig.state.order)
            liftSet(h)
            proceed(h)
            assertEquals(PRIMARY_ID, rig.state.currentLifter?.id)
            liftSet(h)
            proceed(h)
            assertEquals(0 to 1, rig.ready.exerciseIndex to rig.ready.setIndex)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun partnerDropOutLeavesTheOwnerOnASoloRoutine() = runTest {
        val rig = rig()
        val h = rig.h
        try {
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id)))
            runCurrent()
            liftSet(h)
            proceed(h)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)

            assertTrue(rig.controller.dropOut(PARTNER_ID))
            advanceUntilIdle()
            assertNull(rig.controller.state.value)
            assertNull(h.coordinator.partnerPolicy)
            // The owner already lifted set 1, so they carry on at set 2, solo.
            assertEquals(0 to 1, rig.ready.exerciseIndex to rig.ready.setIndex)
            val solo = liftSet(h)
            assertNull(h.activeSessionEngine.currentExecutionLeaseForTest().attribution)
            h.dwsm.proceedFromSummary()
            runCurrent()
            h.finishHeldRoutine()
            advanceUntilIdle()
            assertIs<RoutineFlowState.Complete>(h.coordinator.routineFlowState.value)
            assertEquals("default", h.fakeWorkoutRepo.allSessions().single { it.id == solo }.profileId)
            assertTrue(h.fakeWorkoutRepo.allSessions().none { it.profileId == rig.partner.id })
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun ownerDropOutLeavesThePartnerLiftingAloneAndNothingStartsByItself() = runTest {
        // A summary countdown turns autoplay on, and the set summary then continues by itself.
        val rig = rig(summaryCountdownSeconds = 10)
        val h = rig.h
        try {
            assertTrue(h.activeSessionEngine.effectiveAutoplay())
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id)))
            runCurrent()
            h.dwsm.updateSetReadyWeight(30f)
            val ownerSet = liftSetLettingTheSummaryRun(h)
            assertEquals(0 to 0, rig.ready.exerciseIndex to rig.ready.setIndex)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
            assertEquals(20f, rig.ready.adjustedWeight)
            h.dwsm.updateSetReadyWeight(12f)

            assertTrue(rig.controller.dropOut(PRIMARY_ID))
            runCurrent()
            val state = rig.state
            assertFalse(state.isPartnered)
            assertEquals(PARTNER_ID, state.currentLifter?.id)
            assertNull(state.nextLifter)
            // Alone, the partner still hands over through SetReady: autoplay would start their
            // next set by itself at whatever load the machine was given.
            assertTrue(assertNotNull(h.coordinator.partnerPolicy).suppressesAutoplay)
            assertFalse(h.activeSessionEngine.effectiveAutoplay())
            assertEquals(12f, rig.ready.adjustedWeight)

            val first = liftSetLettingTheSummaryRun(h)
            // The summary runs out into the partner's next SetReady with their own 12, and no
            // rest countdown or automatic start follows.
            assertEquals(0 to 1, rig.ready.exerciseIndex to rig.ready.setIndex)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
            assertEquals(12f, rig.ready.adjustedWeight)
            advanceTimeBy(120_000)
            runCurrent()
            assertFalse(h.coordinator.workoutState.value is WorkoutState.Active)
            assertFalse(h.coordinator.workoutState.value is WorkoutState.Resting)
            assertEquals(0 to 1, rig.ready.exerciseIndex to rig.ready.setIndex)
            assertEquals(2, h.fakeWorkoutRepo.allSessions().size)
            // The partner's set is not one of the owner's completed sets.
            assertEquals(setOf(0 to 0), h.coordinator._completedRoutineSetKeys.value)

            val second = liftSetLettingTheSummaryRun(h)
            // The timed summary has advanced, but the final decision waits for the lifter.
            assertIs<WorkoutState.Resting>(h.coordinator.workoutState.value)
            h.finishHeldRoutine()
            advanceUntilIdle()
            assertIs<RoutineFlowState.Complete>(h.coordinator.routineFlowState.value)
            val sessions = h.fakeWorkoutRepo.allSessions().associateBy { it.id }
            assertEquals(setOf(ownerSet, first, second), sessions.keys)
            assertEquals("default", sessions.getValue(ownerSet).profileId)
            assertEquals(30f, sessions.getValue(ownerSet).weightPerCableKg)
            for (id in listOf(first, second)) {
                assertEquals(rig.partner.id, sessions.getValue(id).profileId)
                assertEquals(PARTNER_SESSION, sessions.getValue(id).routineSessionId)
                assertEquals(12f, sessions.getValue(id).weightPerCableKg)
            }
            assertEquals(listOf(rig.partner.id to PARTNER_SESSION), rig.marks)
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun heartRateIsRecordedOnlyOnTheStrapWearersSets() = runTest {
        val hrm = HrmBleManager(scope = backgroundScope, advertisements = { emptyFlow() })
        val rig = rig(hrm = hrm)
        val h = rig.h
        try {
            assertTrue(
                rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id, strapOwner = PartnerStrapOwner.PARTNER)),
            )
            runCurrent()
            val ownerSet = liftSet(h)
            assertNull(hrm.lastRecordedSessionId.value, "The owner is not wearing the strap")
            assertFalse(h.coordinator.lastCapturedSetRecordedHeartRate)
            proceed(h)
            val partnerSet = liftSet(h)
            assertEquals(partnerSet, hrm.lastRecordedSessionId.value)
            assertTrue(h.coordinator.lastCapturedSetRecordedHeartRate)
            proceed(h)
            val ownerSecond = liftSet(h)
            assertEquals(partnerSet, hrm.lastRecordedSessionId.value)
            assertNotEquals(ownerSet, hrm.lastRecordedSessionId.value)
            assertNotEquals(ownerSecond, hrm.lastRecordedSessionId.value)
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun guestsNeverWearTheStrapAndTheOwnerRecordsAgainOnceSolo() = runTest {
        val hrm = HrmBleManager(scope = backgroundScope, advertisements = { emptyFlow() })
        val rig = rig(hrm = hrm)
        val h = rig.h
        try {
            // A guest cannot be the strap wearer; the setup falls back to nobody.
            assertTrue(
                rig.controller.begin(PartnerSetup(partnerProfileId = null, strapOwner = PartnerStrapOwner.PARTNER)),
            )
            runCurrent()
            assertNull(rig.state.strapOwnerId)
            liftSet(h)
            assertNull(hrm.lastRecordedSessionId.value)
            assertFalse(h.coordinator.lastCapturedSetRecordedHeartRate)
            proceed(h)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)

            // Solo again: the owner's sets record heart rate as before, and the routine's
            // heart-rate cool-down no longer waits on a set that did not record it.
            rig.controller.endPartnerWorkout()
            runCurrent()
            assertNull(h.coordinator.partnerPolicy)
            assertTrue(h.coordinator.lastCapturedSetRecordedHeartRate)
            assertEquals(0 to 1, rig.ready.exerciseIndex to rig.ready.setIndex)
            val solo = liftSet(h)
            assertEquals(solo, hrm.lastRecordedSessionId.value)
        } finally {
            h.cleanup()
        }
    }

    /** Loads [routine] as day 1 of the active training cycle and opens its first SetReady. */
    private suspend fun TestScope.loadAsCycleDay(h: DWSMTestHarness, routine: Routine): TrainingCycle {
        h.fakeWorkoutRepo.addRoutine(routine)
        val cycle = TrainingCycle.create(
            id = "partner-cycle",
            name = "Cycle",
            days = listOf(
                CycleDay.create(id = "partner-day", cycleId = "partner-cycle", dayNumber = 1, name = "Bench", routineId = routine.id),
                CycleDay.restDay(id = "partner-rest", cycleId = "partner-cycle", dayNumber = 2),
            ),
        )
        h.fakeTrainingCycleRepo.addCycle(cycle)
        h.fakeTrainingCycleRepo.setActiveCycle(cycle.id, cycle.profileId)
        assertTrue(h.dwsm.loadRoutineFromCycleAsync(routine.id, cycle.id, 1))
        advanceUntilIdle()
        h.dwsm.enterSetReady(0, 0)
        runCurrent()
        return cycle
    }

    @Test
    fun cycleDayIsOnlyCreditedWhenTheRoutineOwnerLifted() = runTest {
        for (ownerLifts in listOf(false, true)) {
            val rig = rig(sets = 1, loadRoutine = false)
            val h = rig.h
            try {
                val cycle = loadAsCycleDay(h, routine(sets = 1))
                val before = h.fakeTrainingCycleRepo.activeActionAttempts.size

                assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = null)))
                runCurrent()
                if (ownerLifts) {
                    liftSet(h)
                    proceed(h)
                } else {
                    assertTrue(rig.controller.skipTurn())
                    runCurrent()
                }
                assertEquals(ownerLifts, assertNotNull(h.coordinator.partnerPolicy).routineOwnerEarnsCycleCredit())
                assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
                liftSet(h)
                h.dwsm.proceedFromSummary()
                runCurrent()
                h.finishHeldRoutine()
                advanceUntilIdle()
                assertIs<RoutineFlowState.Complete>(h.coordinator.routineFlowState.value)

                val attempts = h.fakeTrainingCycleRepo.activeActionAttempts.drop(before)
                if (ownerLifts) {
                    assertEquals(listOf(Triple("default", cycle.id, ActiveCycleAction.Complete(1))), attempts)
                } else {
                    assertTrue(attempts.isEmpty(), "A guest-only run must not complete the owner's cycle day: $attempts")
                }
            } finally {
                h.cleanup()
            }
        }
    }

    @Test
    fun endingTheWorkoutOnThePartnersFinalSummaryCreditsTheOwnersDayOnce() = runTest {
        val rig = rig(sets = 1, loadRoutine = false)
        val h = rig.h
        try {
            val cycle = loadAsCycleDay(h, routine(sets = 1))
            val before = h.fakeTrainingCycleRepo.activeActionAttempts.size
            val credit = listOf(Triple("default", cycle.id, ActiveCycleAction.Complete(1)))
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id)))
            runCurrent()
            assertEquals(PRIMARY_ID, rig.state.currentLifter?.id)
            liftSet(h)
            // The owner's last turn on the routine's final step trains the owner's day, even
            // though the partner still lifts that step after them.
            assertEquals(credit, h.fakeTrainingCycleRepo.activeActionAttempts.drop(before))
            proceed(h)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
            val partnerSet = liftSet(h)

            // End workout from the partner's held final summary: the day stays credited once.
            h.dwsm.stopWorkout(exitingWorkout = true)
            advanceUntilIdle()
            assertEquals(credit, h.fakeTrainingCycleRepo.activeActionAttempts.drop(before))
            assertEquals(rig.partner.id, h.fakeWorkoutRepo.allSessions().single { it.id == partnerSet }.profileId)
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun ownerSetsFromBeforeThePartnerWorkoutBeganStillEarnTheCycleDay() = runTest {
        val rig = rig(sets = 2, loadRoutine = false)
        val h = rig.h
        try {
            val cycle = loadAsCycleDay(h, routine(sets = 2))
            val before = h.fakeTrainingCycleRepo.activeActionAttempts.size
            // The owner lifts set 1 alone; a guest joins for set 2.
            liftSet(h)
            proceed(h)
            assertEquals(0 to 1, rig.ready.exerciseIndex to rig.ready.setIndex)
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = null)))
            runCurrent()
            assertTrue(rig.state.routineOwnerLifted)
            assertTrue(assertNotNull(h.coordinator.partnerPolicy).routineOwnerEarnsCycleCredit())

            // The owner sits the last set out and the guest finishes the routine.
            assertTrue(rig.controller.skipTurn())
            runCurrent()
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
            liftSet(h)
            h.dwsm.proceedFromSummary()
            runCurrent()
            h.finishHeldRoutine()
            advanceUntilIdle()
            assertIs<RoutineFlowState.Complete>(h.coordinator.routineFlowState.value)
            assertEquals(
                listOf(Triple("default", cycle.id, ActiveCycleAction.Complete(1))),
                h.fakeTrainingCycleRepo.activeActionAttempts.drop(before),
            )
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun aFailedStartHandsTheTurnBackSoItCanBeRearranged() = runTest {
        val rig = rig()
        val h = rig.h
        try {
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id)))
            runCurrent()
            h.fakeBleRepo.workoutCommandResult = Result.failure(IllegalStateException("config send failed"))
            h.dwsm.startSetFromReady()
            advanceUntilIdle()
            assertFalse(h.coordinator.workoutState.value is WorkoutState.Active)
            assertTrue(h.fakeWorkoutRepo.allSessions().isEmpty())
            // The owner's turn never became a set: it is still theirs and nobody is mid-set.
            assertFalse(rig.state.headInFlight)
            assertEquals(PRIMARY_ID, rig.state.currentLifter?.id)

            h.fakeBleRepo.workoutCommandResult = Result.success(Unit)
            assertTrue(rig.controller.changeOrder())
            runCurrent()
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)

            // The failed frame may have reached the trainer, so the machine-safety barrier
            // refuses the partner's start until someone confirms the handles are at rest. That
            // refused start hands the turn back too.
            val commandsBefore = h.fakeBleRepo.commandsReceived.size
            h.dwsm.startSetFromReady()
            advanceUntilIdle()
            assertFalse(h.coordinator.workoutState.value is WorkoutState.Active)
            assertEquals(commandsBefore, h.fakeBleRepo.commandsReceived.size)
            assertFalse(rig.state.headInFlight)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
            val warning = assertIs<MachineSafetyUiState.Visible>(h.machineSafetyCoordinator?.uiState?.value)
            h.machineSafetyCoordinator?.acknowledgeUnloaded(warning.identity)
            advanceUntilIdle()

            val partnerSet = liftSet(h)
            assertEquals(rig.partner.id, h.fakeWorkoutRepo.allSessions().single { it.id == partnerSet }.profileId)
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun aRefusedSetReadyLeavesThePartnerTurnUntouched() = runTest {
        val rig = rig(loadRoutine = false)
        val h = rig.h
        try {
            h.dwsm.enterRoutineOverview(routine())
            advanceUntilIdle()
            val overview = assertIs<RoutineFlowState.Overview>(h.coordinator.routineFlowState.value).routine
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id, partnerLiftsFirst = true)))
            runCurrent()
            val before = rig.state
            assertNull(before.step)

            // Disconnected, the overview's launch is refused, so no SetReady was shown.
            h.fakeBleRepo.simulateDisconnect()
            runCurrent()
            assertFalse(h.dwsm.launchOverviewExercise(overview, 0, 20f, 8))
            assertIs<RoutineFlowState.Overview>(h.coordinator.routineFlowState.value)
            assertEquals(before, rig.state)

            h.fakeBleRepo.simulateConnect("Vee_Test")
            runCurrent()
            assertTrue(h.dwsm.launchOverviewExercise(overview, 0, 20f, 8))
            runCurrent()
            assertEquals(0 to 0, rig.state.step)
            assertEquals(PARTNER_ID, rig.state.currentLifter?.id)
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun soloRoutinesRunUnchangedWhileNoPartnerWorkoutIsActive() = runTest {
        val rig = rig(summaryCountdownSeconds = 0)
        val h = rig.h
        try {
            assertNull(h.coordinator.partnerPolicy)
            assertTrue(rig.controller.startAllowed())
            val first = liftSet(h)
            assertNull(h.activeSessionEngine.currentExecutionLeaseForTest().attribution)
            proceed(h)
            assertEquals(0 to 1, rig.ready.exerciseIndex to rig.ready.setIndex)
            val second = liftSet(h)
            h.dwsm.proceedFromSummary()
            runCurrent()
            h.finishHeldRoutine()
            advanceUntilIdle()
            assertIs<RoutineFlowState.Complete>(h.coordinator.routineFlowState.value)
            val sessions = h.fakeWorkoutRepo.allSessions()
            assertEquals(setOf(first, second), sessions.map { it.id }.toSet())
            assertTrue(sessions.all { it.profileId == "default" })
            assertEquals(1, sessions.mapNotNull { it.routineSessionId }.toSet().size)
            assertTrue(rig.marks.isEmpty())
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun beginRejectsTemporaryRoutinesRunningSetsAndTheOwnersOwnProfile() = runTest {
        val rig = rig()
        val h = rig.h
        try {
            assertFalse(rig.controller.begin(PartnerSetup(partnerProfileId = "default")))
            assertFalse(rig.controller.begin(PartnerSetup(partnerProfileId = "missing-profile")))
            assertFalse(rig.controller.begin(PartnerSetup(partnerProfileId = null, swapTimerSeconds = 601)))
            h.dwsm.startSetFromReady()
            advanceUntilIdle()
            assertIs<WorkoutState.Active>(h.coordinator.workoutState.value)
            assertFalse(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id)))
            assertNull(rig.controller.state.value)
            assertNull(h.coordinator.partnerPolicy)
            assertFalse(rig.controller.canBegin(routine(id = "temp_single_x")))
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun switchingTheActiveProfileEndsThePartnerWorkout() = runTest {
        val rig = rig()
        val h = rig.h
        try {
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partner.id)))
            runCurrent()
            assertNotNull(h.coordinator.partnerPolicy)
            h.fakeUserProfileRepo.setActiveProfileForTest(rig.partner.id)
            advanceUntilIdle()
            assertNull(rig.controller.state.value)
            assertNull(h.coordinator.partnerPolicy)
        } finally {
            h.cleanup()
        }
    }

    private companion object {
        const val PARTNER_SESSION = "partner-routine-session"
    }
}
