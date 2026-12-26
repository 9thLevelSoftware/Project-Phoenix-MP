package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.repository.BleRepository
import com.devil.phoenixproject.data.repository.ConnectionLogRepository
import com.devil.phoenixproject.data.repository.HandleState
import com.devil.phoenixproject.data.repository.PhantomBleRepository
import com.devil.phoenixproject.data.repository.ScannedDevice
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.UserPreferences
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.testutil.DWSMTestHarness
import com.devil.phoenixproject.testutil.TestFixtures
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import platform.posix.usleep

/**
 * Issue #1521: the real workout engine over the Phantom trainer. Every frame the trainer accepts is
 * recorded, so a Fast load set can be compared byte for byte with the ordinary sets around it.
 *
 * Simulation only. The Phantom has no handle sensor, so pickups and releases are injected, and
 * nothing here measures how resistance feels on a machine.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OldSchoolFastLoadPhantomScenarioTest {
    /** Phantom plus injected handles, recording what reaches the trainer and on which address. */
    private class RecordingPhantom(
        val log: ConnectionLogRepository = ConnectionLogRepository(),
        val phantom: PhantomBleRepository = PhantomBleRepository(log),
    ) : BleRepository by phantom {
        /** Program frames as hex, plus STOP, in the order the trainer saw them. */
        val traffic = mutableListOf<String>()
        val frames = mutableListOf<Pair<String?, ByteArray>>()
        private val handles = MutableStateFlow(HandleState.WaitingForRest)
        override val handleState: StateFlow<HandleState> = handles

        fun handles(state: HandleState) {
            handles.value = state
        }

        override suspend fun sendWorkoutCommand(command: ByteArray): Result<Unit> {
            val address = (phantom.connectionState.value as? ConnectionState.Connected)?.deviceAddress
            return phantom.sendWorkoutCommand(command.copyOf()).onSuccess {
                frames += address to command.copyOf()
                traffic += hex(command)
            }
        }

        override suspend fun stopWorkout(): Result<Unit> = phantom.stopWorkout().onSuccess {
            traffic += "STOP"
            handles.value = HandleState.Released
        }

        override fun enableHandleDetection(enabled: Boolean) {
            phantom.enableHandleDetection(enabled)
            handles.value = if (enabled) HandleState.WaitingForRest else HandleState.Released
        }

        override fun enableJustLiftWaitingMode() {
            phantom.enableJustLiftWaitingMode()
            handles.value = HandleState.WaitingForRest
        }

        fun take(): List<String> = traffic.toList().also { traffic.clear() }
    }

    private class Scenario(val scope: TestScope, val trainer: RecordingPhantom, val harness: DWSMTestHarness) {
        val dwsm get() = harness.dwsm
        val state get() = harness.coordinator.workoutState.value

        /**
         * Engine time is virtual, the Phantom runs on a real dispatcher: let both move. The real wait
         * must block; suspending here would let runTest skip straight over the pickup countdown.
         */
        fun settle(virtualMs: Long = 1_000) {
            repeat((virtualMs / 100).toInt()) {
                scope.advanceTimeBy(100)
                scope.runCurrent()
                usleep(2_000u)
            }
            scope.runCurrent()
        }

        suspend fun setUpNextSet() {
            dwsm.updateWorkoutParameters(TestFixtures.justLiftParams)
            harness.activeSessionEngine.prepareForJustLift()
            settle(300)
            assertIs<WorkoutState.Idle>(state)
        }

        suspend fun pickUpHandles() {
            trainer.handles(HandleState.Released)
            settle(200)
            trainer.handles(HandleState.Grabbed)
            settle(200)
        }

        suspend fun ordinarySet(): List<String> {
            pickUpHandles()
            settle(3_000)
            assertIs<WorkoutState.Active>(state)
            return stopAndCollect()
        }

        suspend fun fastSet(): List<String> {
            val review = assertNotNull(dwsm.armOldSchoolFastLoad())
            settle(300)
            assertTrue(trainer.traffic.isEmpty(), "opening the review must send nothing")
            assertTrue(dwsm.confirmOldSchoolFastLoad(review.token))
            settle(500)
            assertIs<WorkoutState.Active>(state)
            return stopAndCollect()
        }

        suspend fun stopAndCollect(): List<String> {
            dwsm.stopWorkout()
            settle(1_000)
            dwsm.resetForNewWorkout()
            settle(1_000)
            return trainer.take()
        }
    }

    private fun scenario(name: String, body: suspend Scenario.() -> Unit) = runTest(timeout = 2.minutes) {
        val trainer = RecordingPhantom()
        val harness = DWSMTestHarness(this, oldSchoolFastLoadEnabled = true, bleRepositoryOverride = trainer)
        try {
            harness.setActiveProfilePreferences(UserPreferences(autoStartCountdownSeconds = 2))
            assertTrue(trainer.scanAndConnect(10_000).isSuccess)
            val scenario = Scenario(this, trainer, harness)
            scenario.settle(300)
            scenario.setUpNextSet()
            trainer.take()
            scenario.body()
            // The recorder and the Phantom's own log must agree on the bytes.
            val logged = trainer.log.logs.value
                .filter { it.message == "Phantom received raw workout command" }
                .map { it.details.orEmpty() }
                .sorted()
            assertEquals(trainer.frames.map { hex(it.second) }.sorted(), logged)
            println("PHANTOM1521|$name|" + trainer.frames.joinToString("|") { "${it.first}=${hex(it.second)}" })
        } finally {
            harness.cleanup()
            trainer.phantom.shutdown()
        }
    }

    private fun isProgram(entry: String) = entry.startsWith("04 00 00 00")

    private fun assertOrdinary(traffic: List<String>) {
        assertEquals(1, traffic.count(::isProgram), "expected one program frame in $traffic")
        assertEquals(ORDINARY_TUPLE, tuple(traffic.single(::isProgram)))
    }

    @Test
    fun standardThenFastThenStandardDiffersOnlyInTheSlowDropGain() = scenario("standard-fast-standard") {
        val before = ordinarySet()
        setUpNextSet()
        val fast = fastSet()
        setUpNextSet()
        val after = ordinarySet()

        assertOrdinary(before)
        assertContentEquals(before, after, "the set after Fast load must send exactly the ordinary traffic")
        val ordinaryFrame = before.single(::isProgram)
        val fastFrame = fast.single(::isProgram)
        assertEquals(FAST_TUPLE, tuple(fastFrame))
        val ordinaryBytes = ordinaryFrame.split(' ')
        val fastBytes = fastFrame.split(' ')
        assertEquals(96, fastBytes.size)
        assertEquals(
            emptyList(),
            ordinaryBytes.indices.filter { ordinaryBytes[it] != fastBytes[it] && it !in 0x48..0x4F },
            "bytes outside the slow-drop gain changed",
        )
        // Same commands, same order, same stop: only that one frame differs.
        assertContentEquals(before, fast.map { if (it == fastFrame) ordinaryFrame else it })
    }

    @Test
    fun handlesFirstStaysOrdinaryAndTheReviewCannotOpen() = scenario("handles-first") {
        pickUpHandles()
        settle(2_500)
        assertIs<WorkoutState.Active>(state)
        assertNull(dwsm.armOldSchoolFastLoad())
        assertOrdinary(stopAndCollect())
    }

    @Test
    fun reviewDuringTheHandleCountdownTakesOverAndSendsOneFastFrame() = scenario("review-during-countdown") {
        pickUpHandles()
        settle(500)
        val review = assertNotNull(dwsm.armOldSchoolFastLoad())
        settle(5_000)
        assertTrue(trainer.traffic.isEmpty(), "the replaced countdown must not start the set")
        assertTrue(dwsm.confirmOldSchoolFastLoad(review.token))
        settle(500)
        assertEquals(FAST_TUPLE, tuple(stopAndCollect().single(::isProgram)))
    }

    @Test
    fun reviewFirstIgnoresHandlesUntilStart() = scenario("review-first") {
        val review = assertNotNull(dwsm.armOldSchoolFastLoad())
        pickUpHandles()
        settle(5_000)
        assertTrue(trainer.traffic.isEmpty())
        assertTrue(dwsm.confirmOldSchoolFastLoad(review.token))
        assertFalse(dwsm.confirmOldSchoolFastLoad(review.token), "a double tap must not start twice")
        settle(500)
        assertEquals(FAST_TUPLE, tuple(stopAndCollect().single(::isProgram)))
    }

    @Test
    fun cancelSendsNothingAndTheNextPickupIsOrdinary() = scenario("cancel") {
        val review = assertNotNull(dwsm.armOldSchoolFastLoad())
        settle(300)
        dwsm.cancelOldSchoolFastLoad(review.token)
        settle(1_000)
        assertTrue(trainer.traffic.isEmpty())
        assertFalse(dwsm.confirmOldSchoolFastLoad(review.token))
        assertOrdinary(ordinarySet())
    }

    @Test
    fun stopBeforeTheFrameSendsNoProgramAndTheNextSetIsOrdinary() = scenario("stop-mid-start") {
        val review = assertNotNull(dwsm.armOldSchoolFastLoad())
        harness.activeSessionEngine.beforeMachineConfigurationClaimForTest = { delay(5_000) }
        assertTrue(dwsm.confirmOldSchoolFastLoad(review.token))
        settle(300)
        val stopped = stopAndCollect()
        assertTrue(stopped.none(::isProgram), "stopped before the write, got $stopped")
        harness.activeSessionEngine.beforeMachineConfigurationClaimForTest = null
        settle(5_000)
        assertTrue(trainer.take().none(::isProgram))
        setUpNextSet()
        assertOrdinary(ordinarySet())
    }

    @Test
    fun disconnectDuringReviewDiscardsTheChoice() = scenario("disconnect-in-review") {
        val review = assertNotNull(dwsm.armOldSchoolFastLoad())
        trainer.disconnect()
        settle(300)
        assertNull(dwsm.oldSchoolFastLoadReview.value)
        assertTrue(trainer.scanAndConnect(10_000).isSuccess)
        settle(300)
        assertFalse(dwsm.confirmOldSchoolFastLoad(review.token))
        assertTrue(trainer.traffic.isEmpty())
        setUpNextSet()
        assertOrdinary(ordinarySet())
    }

    @Test
    fun reconnectingToAnotherTrainerMidStartSendsItNothing() = scenario("other-trainer-mid-start") {
        val review = assertNotNull(dwsm.armOldSchoolFastLoad())
        harness.activeSessionEngine.beforeMachineConfigurationClaimForTest = {
            trainer.disconnect()
            trainer.connect(OTHER_TRAINER)
        }
        assertTrue(dwsm.confirmOldSchoolFastLoad(review.token))
        settle(2_000)
        assertEquals(OTHER_TRAINER.address, (trainer.connectionState.value as ConnectionState.Connected).deviceAddress)
        assertTrue(trainer.frames.isEmpty(), "a set confirmed on one trainer reached another")
        assertIs<WorkoutState.Idle>(state)

        harness.activeSessionEngine.beforeMachineConfigurationClaimForTest = null
        setUpNextSet()
        assertOrdinary(ordinarySet())
        assertEquals(OTHER_TRAINER.address, trainer.frames.single().first)
    }

    private companion object {
        val OTHER_TRAINER = ScannedDevice("VIT-200-OTHER", "11:22:33:44:55:66")

        // -260 / -110 / 0f and -100 / -50 / 20f, little endian.
        const val ORDINARY_TUPLE = "fc fe 92 ff 00 00 00 00"
        const val FAST_TUPLE = "9c ff ce ff 00 00 a0 41"

        fun hex(bytes: ByteArray) = bytes.joinToString(" ") { it.toUByte().toString(16).padStart(2, '0') }

        fun tuple(frame: String) = frame.split(' ').subList(0x48, 0x50).joinToString(" ")
    }
}
