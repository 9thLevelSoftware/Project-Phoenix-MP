package com.devil.phoenixproject.presentation.partner

import com.devil.phoenixproject.presentation.manager.finishHeldRoutine

import com.devil.phoenixproject.data.repository.SqlDelightCompletedSetRepository
import com.devil.phoenixproject.data.repository.SqlDelightWorkoutRepository
import com.devil.phoenixproject.database.PhoenixDatabase
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.SetEndReason
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.presentation.partner.PartnerSessionController.Companion.GUEST_PROFILE_ID
import com.devil.phoenixproject.presentation.partner.PartnerSessionController.Companion.PARTNER_ID
import com.devil.phoenixproject.presentation.partner.PartnerSessionController.Companion.PRIMARY_ID
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.TestFixtures
import com.devil.phoenixproject.testutil.createTestDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Issue #1428: a partner workout written through the real SQLDelight workout and completed-set
 * repositories. Each lifter's sets land under their own profile and routine session, and a
 * guest's set leaves no row behind.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PartnerWorkoutSqlIntegrationTest {

    private val routine = Routine(
        id = "partner-sql-routine",
        name = "Partner bench",
        exercises = listOf(
            RoutineExercise(
                id = "partner-sql-bench",
                exercise = TestFixtures.benchPress,
                orderIndex = 0,
                setReps = listOf(8),
                weightPerCableKg = 20f,
                programMode = ProgramMode.OldSchool,
                setRestSeconds = listOf(30),
            ),
        ),
    )

    private class Rig(
        val h: DWSMTestHarness,
        val database: PhoenixDatabase,
        val workouts: SqlDelightWorkoutRepository,
        val completedSets: SqlDelightCompletedSetRepository,
        val controller: PartnerSessionController,
        val partnerProfileId: String,
    )

    private suspend fun TestScope.rig(): Rig {
        val database = createTestDatabase()
        val workouts = SqlDelightWorkoutRepository(database, FakeExerciseRepository())
        val completedSets = SqlDelightCompletedSetRepository(database)
        val h = DWSMTestHarness(
            finalRestAddExerciseEnabled = true,
            testScope = this,
            workoutRepositoryOverride = workouts,
            completedSetRepositoryOverride = completedSets,
            onRoutineBoundary = {},
        )
        h.fakeExerciseRepo.addExercise(TestFixtures.benchPress)
        h.fakeBleRepo.simulateConnect("Vee_Test")
        h.setActiveSummaryCountdownSeconds(0)
        val partner = h.fakeUserProfileRepo.createProfile("Avery", 2)
        val controller = PartnerSessionController(
            session = h.dwsm,
            userProfileRepository = h.fakeUserProfileRepo,
            workoutRepository = workouts,
            scope = h.workoutScope,
            newRoutineSessionId = { PARTNER_SESSION },
        )
        advanceUntilIdle()
        assertTrue(h.dwsm.loadRoutineAsync(routine))
        advanceUntilIdle()
        h.dwsm.enterSetReady(0, 0)
        runCurrent()
        return Rig(h, database, workouts, completedSets, controller, partner.id)
    }

    /** Real-time wait for the IO dispatcher the SQL repositories write on. */
    private suspend fun <T> awaitIo(block: suspend () -> T): T =
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(5_000) { block() } }

    /** Lifts the SetReady set to its target and leaves its summary showing. */
    private suspend fun TestScope.liftSet(h: DWSMTestHarness, reps: Int = 8): String {
        h.dwsm.startSetFromReady()
        advanceUntilIdle()
        // The start reads the set's attempt number from SQL on the IO dispatcher first.
        awaitIo { h.coordinator.workoutState.first { it is WorkoutState.Active } }
        advanceUntilIdle()
        assertIs<WorkoutState.Active>(h.coordinator.workoutState.value)
        val lease = h.activeSessionEngine.currentExecutionLeaseForTest()
        h.coordinator._repCount.value = RepCount(workingReps = reps, totalReps = reps, isWarmupComplete = true)
        h.activeSessionEngine.handleSetCompletion(lease, SetEndReason.TARGET_REPS_REACHED)
        advanceUntilIdle()
        assertIs<WorkoutState.SetSummary>(h.coordinator.workoutState.value)
        return lease.sessionId
    }

    /** Lifts a saved set and waits until its session and completed set are in the database. */
    private suspend fun TestScope.liftSavedSet(rig: Rig): String {
        val sessionId = liftSet(rig.h)
        awaitIo { rig.completedSets.getCompletedSetsFlow(sessionId).first { it.isNotEmpty() } }
        advanceUntilIdle()
        return sessionId
    }

    @Test
    fun eachLiftersSetsAreStoredUnderTheirOwnProfileAndRoutineSession() = runTest {
        val rig = rig()
        val h = rig.h
        try {
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = rig.partnerProfileId)))
            runCurrent()
            val ownerSet = liftSavedSet(rig)
            h.dwsm.proceedFromSummary()
            runCurrent()

            assertEquals(PARTNER_ID, assertNotNull(rig.controller.state.value).currentLifter?.id)
            h.dwsm.updateSetReadyWeight(12f)
            val partnerSet = liftSavedSet(rig)
            h.dwsm.proceedFromSummary()
            runCurrent()
            h.finishHeldRoutine()
            awaitIo { h.coordinator.routineFlowState.first { it is RoutineFlowState.Complete } }
            advanceUntilIdle()
            assertIs<RoutineFlowState.Complete>(h.coordinator.routineFlowState.value)

            // The partner's own routine session is marked complete for them.
            val partnerSessions = awaitIo {
                rig.workouts.getAllSessions(rig.partnerProfileId).first { sessions ->
                    sessions.isNotEmpty() && sessions.all { it.workoutCompletedAtMs != null }
                }
            }
            assertEquals(listOf(partnerSet), partnerSessions.map { it.id })

            // Read back through fresh repositories on the same database.
            val reopened = SqlDelightWorkoutRepository(rig.database, FakeExerciseRepository())
            val owner = assertNotNull(reopened.getSession(ownerSet))
            val partner = assertNotNull(reopened.getSession(partnerSet))
            assertEquals("default", owner.profileId)
            assertEquals(20f, owner.weightPerCableKg)
            assertNotNull(owner.routineSessionId)
            assertNotEquals(PARTNER_SESSION, owner.routineSessionId)
            assertEquals(rig.partnerProfileId, partner.profileId)
            assertEquals(12f, partner.weightPerCableKg)
            assertEquals(PARTNER_SESSION, partner.routineSessionId)
            assertNotNull(partner.workoutCompletedAtMs)
            val reopenedSets = SqlDelightCompletedSetRepository(rig.database)
            assertEquals(1, reopenedSets.getCompletedSets(ownerSet).size)
            assertEquals(1, reopenedSets.getCompletedSets(partnerSet).size)
            assertEquals(listOf(ownerSet), rig.workouts.getAllSessions("default").first().map { it.id })
        } finally {
            h.cleanup()
        }
    }

    @Test
    fun aGuestSetLeavesNoRowsAndTheOwnersSetIsStillSaved() = runTest {
        val rig = rig()
        val h = rig.h
        try {
            assertTrue(rig.controller.begin(PartnerSetup(partnerProfileId = null, partnerLiftsFirst = true)))
            runCurrent()
            assertEquals(PARTNER_ID, assertNotNull(rig.controller.state.value).currentLifter?.id)
            val guestSet = liftSet(h)
            h.dwsm.proceedFromSummary()
            runCurrent()

            assertEquals(PRIMARY_ID, assertNotNull(rig.controller.state.value).currentLifter?.id)
            val ownerSet = liftSavedSet(rig)
            h.dwsm.proceedFromSummary()
            runCurrent()
            h.finishHeldRoutine()
            awaitIo { h.coordinator.routineFlowState.first { it is RoutineFlowState.Complete } }
            advanceUntilIdle()
            assertIs<RoutineFlowState.Complete>(h.coordinator.routineFlowState.value)

            // The owner's set is written after the guest's would have been, so by now any
            // guest row would be visible too.
            assertNull(rig.workouts.getSession(guestSet))
            assertTrue(rig.completedSets.getCompletedSets(guestSet).isEmpty())
            assertTrue(rig.workouts.getAllSessions(GUEST_PROFILE_ID).first().isEmpty())
            assertEquals(listOf(ownerSet), rig.workouts.getAllSessions("default").first().map { it.id })
            assertEquals("default", assertNotNull(rig.workouts.getSession(ownerSet)).profileId)
        } finally {
            h.cleanup()
        }
    }

    private companion object {
        const val PARTNER_SESSION = "partner-sql-routine-session"
    }
}
