package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.local.BadgeDefinitions
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.HapticEvent
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakeGamificationRepository
import com.devil.phoenixproject.testutil.FakePersonalRecordRepository
import com.devil.phoenixproject.testutil.TestCoroutineRule
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GamificationManagerTest {

    @get:Rule
    val testCoroutineRule = TestCoroutineRule()

    private lateinit var fakeGamificationRepository: FakeGamificationRepository
    private lateinit var fakePersonalRecordRepository: FakePersonalRecordRepository
    private lateinit var fakeExerciseRepository: FakeExerciseRepository
    private lateinit var hapticEvents: MutableSharedFlow<HapticEvent>

    @Before
    fun setup() {
        fakeGamificationRepository = FakeGamificationRepository()
        fakePersonalRecordRepository = FakePersonalRecordRepository()
        fakeExerciseRepository = FakeExerciseRepository()
        hapticEvents = MutableSharedFlow(extraBufferCapacity = 10)
    }

    @Test
    fun `processPostSaveEvents emits PR and badge events while avoiding badge sound stacking`() = runTest {
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager = GamificationManager(
                gamificationRepository = fakeGamificationRepository,
                personalRecordRepository = fakePersonalRecordRepository,
                exerciseRepository = fakeExerciseRepository,
                hapticEvents = hapticEvents,
                scope = managerScope,
                gamificationEnabled = MutableStateFlow(true),
            )
            val badge = BadgeDefinitions.allBadges.first()
            fakeGamificationRepository.pendingBadges = mutableListOf(badge)
            fakeExerciseRepository.addExercise(
                Exercise(
                    id = "bench-1",
                    name = "Bench Press",
                    muscleGroup = "Chest",
                    equipment = "HANDLES",
                ),
            )

            val prEvents = mutableListOf<com.devil.phoenixproject.domain.model.PRCelebrationEvent>()
            val badgeEvents = mutableListOf<List<com.devil.phoenixproject.domain.model.Badge>>()
            val emittedHaptics = mutableListOf<HapticEvent>()

            val prJob = launch { manager.prCelebrationEvent.collect { prEvents += it } }
            val badgeJob = launch { manager.badgeEarnedEvents.collect { badgeEvents += it } }
            val hapticJob = launch { hapticEvents.collect { emittedHaptics += it } }
            advanceUntilIdle()

            val hasCelebrationSound = manager.processPostSaveEvents(
                exerciseId = "bench-1",
                workingReps = 8,
                achievedWeightKg = 24f,
                volumeWeightKg = 20f,
                programMode = ProgramMode.OldSchool,
                isJustLift = false,
                isEchoMode = false,
            )
            advanceUntilIdle()

            assertTrue(hasCelebrationSound.celebrate)
            assertEquals(1, fakePersonalRecordRepository.updateCalls.size)
            assertEquals(1, prEvents.size)
            assertEquals(1, badgeEvents.size)

            val prEvent = prEvents.single()
            assertEquals("Bench Press", prEvent.exerciseName)
            assertEquals(24f, prEvent.weightPerCableKg)
            assertEquals(8, prEvent.reps)
            assertEquals("Old School", prEvent.workoutMode)
            assertEquals("Combined", prEvent.phaseLabel)

            val awardedBadges = badgeEvents.single()
            assertEquals(1, awardedBadges.size)
            assertEquals(badge.id, awardedBadges.single().id)
            assertTrue(emittedHaptics.isEmpty())

            prJob.cancel()
            badgeJob.cancel()
            hapticJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `processPostSaveEvents emits badge haptic when no PR celebration occurs`() = runTest {
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager = GamificationManager(
                gamificationRepository = fakeGamificationRepository,
                personalRecordRepository = fakePersonalRecordRepository,
                exerciseRepository = fakeExerciseRepository,
                hapticEvents = hapticEvents,
                scope = managerScope,
                gamificationEnabled = MutableStateFlow(true),
            )
            val badge = BadgeDefinitions.allBadges.first()
            fakeGamificationRepository.pendingBadges = mutableListOf(badge)

            val prEvents = mutableListOf<com.devil.phoenixproject.domain.model.PRCelebrationEvent>()
            val badgeEvents = mutableListOf<List<com.devil.phoenixproject.domain.model.Badge>>()
            val emittedHaptics = mutableListOf<HapticEvent>()

            val prJob = launch { manager.prCelebrationEvent.collect { prEvents += it } }
            val badgeJob = launch { manager.badgeEarnedEvents.collect { badgeEvents += it } }
            val hapticJob = launch { hapticEvents.collect { emittedHaptics += it } }
            advanceUntilIdle()

            val hasCelebrationSound = manager.processPostSaveEvents(
                exerciseId = "bench-1",
                workingReps = 8,
                achievedWeightKg = 20f,
                volumeWeightKg = 20f,
                programMode = ProgramMode.OldSchool,
                isJustLift = true,
                isEchoMode = false,
            )
            advanceUntilIdle()

            assertFalse(hasCelebrationSound.celebrate)
            assertEquals(0, fakePersonalRecordRepository.updateCalls.size)
            assertTrue(prEvents.isEmpty())
            assertEquals(1, badgeEvents.size)
            assertEquals(badge.id, badgeEvents.single().single().id)
            assertEquals(1, emittedHaptics.size)
            assertEquals(HapticEvent.BADGE_EARNED, emittedHaptics.first())

            prJob.cancel()
            badgeJob.cancel()
            hapticJob.cancel()
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `processPostSaveEvents awards badges for valid completion without exercise id`() = runTest {
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager = GamificationManager(
                gamificationRepository = fakeGamificationRepository,
                personalRecordRepository = fakePersonalRecordRepository,
                exerciseRepository = fakeExerciseRepository,
                hapticEvents = hapticEvents,
                scope = managerScope,
                gamificationEnabled = MutableStateFlow(true),
            )
            val badge = BadgeDefinitions.allBadges.first()
            fakeGamificationRepository.pendingBadges = mutableListOf(badge)

            val hasCelebrationSound = manager.processPostSaveEvents(
                exerciseId = null,
                workingReps = 8,
                achievedWeightKg = 20f,
                volumeWeightKg = 20f,
                programMode = ProgramMode.OldSchool,
                isJustLift = false,
                isEchoMode = false,
            )
            advanceUntilIdle()

            assertFalse(hasCelebrationSound.celebrate)
            assertEquals(0, fakePersonalRecordRepository.updateCalls.size)
            assertEquals(1, fakeGamificationRepository.updateStatsCallCount)
            assertEquals(1, fakeGamificationRepository.checkAndAwardBadgesCallCount)
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `processSetQualityEvent does not award badges when gamification is disabled`() = runTest {
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager = GamificationManager(
                gamificationRepository = fakeGamificationRepository,
                personalRecordRepository = fakePersonalRecordRepository,
                exerciseRepository = fakeExerciseRepository,
                hapticEvents = hapticEvents,
                scope = managerScope,
                gamificationEnabled = MutableStateFlow(false),
            )

            repeat(3) { manager.processSetQualityEvent(90) }
            advanceUntilIdle()

            assertFalse(fakeGamificationRepository.isBadgeEarned("form_master_bronze", "default"))
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `checkVelocityOneRepMaxBadges awards bronze at one improvement`() = runTest {
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager = GamificationManager(
                gamificationRepository = fakeGamificationRepository,
                personalRecordRepository = fakePersonalRecordRepository,
                exerciseRepository = fakeExerciseRepository,
                hapticEvents = hapticEvents,
                scope = managerScope,
                gamificationEnabled = MutableStateFlow(true),
            )

            val earned = manager.checkVelocityOneRepMaxBadges(improvementCount = 1, profileId = "default")
            advanceUntilIdle()

            assertTrue(earned.any { it.id == "velocity_1rm_1" })
            assertFalse(earned.any { it.id == "velocity_1rm_5" })
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `checkVelocityOneRepMaxBadges does not re-award already earned`() = runTest {
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager = GamificationManager(
                gamificationRepository = fakeGamificationRepository,
                personalRecordRepository = fakePersonalRecordRepository,
                exerciseRepository = fakeExerciseRepository,
                hapticEvents = hapticEvents,
                scope = managerScope,
                gamificationEnabled = MutableStateFlow(true),
            )

            manager.checkVelocityOneRepMaxBadges(1, "default")
            val again = manager.checkVelocityOneRepMaxBadges(1, "default")
            advanceUntilIdle()

            assertTrue(again.isEmpty())
        } finally {
            managerScope.cancel()
        }
    }

    @Test
    fun `quality streaks are kept per profile so alternating lifters never share one`() = runTest {
        // Issue #1428: in a partner workout two lifters alternate sets. Each keeps their own
        // Form Master streak: the other lifter's sets neither extend nor break it.
        val managerScope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            val manager = GamificationManager(
                gamificationRepository = fakeGamificationRepository,
                personalRecordRepository = fakePersonalRecordRepository,
                exerciseRepository = fakeExerciseRepository,
                hapticEvents = hapticEvents,
                scope = managerScope,
                gamificationEnabled = MutableStateFlow(true),
            )
            manager.processSetQualityEvent(90, "owner")
            manager.processSetQualityEvent(90, "owner")
            manager.processSetQualityEvent(60, "partner")
            manager.processSetQualityEvent(90, "owner")
            // The partner's poor set did not break the owner's streak of three.
            assertTrue(fakeGamificationRepository.isBadgeEarned("form_master_bronze", "owner"))
            manager.processSetQualityEvent(90, "partner")
            manager.processSetQualityEvent(90, "partner")
            // The owner's good sets did not extend the partner's streak, which restarted at 60.
            assertFalse(fakeGamificationRepository.isBadgeEarned("form_master_bronze", "partner"))
            manager.processSetQualityEvent(90, "partner")
            assertTrue(fakeGamificationRepository.isBadgeEarned("form_master_bronze", "partner"))

            // A new workout starts every lifter's streak again.
            manager.resetQualityStreak()
            manager.processSetQualityEvent(90, "other")
            manager.processSetQualityEvent(90, "other")
            assertFalse(fakeGamificationRepository.isBadgeEarned("form_master_bronze", "other"))
        } finally {
            managerScope.cancel()
        }
    }
}
