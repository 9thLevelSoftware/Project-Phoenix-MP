@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class, androidx.compose.ui.test.ExperimentalTestApi::class)

package com.devil.phoenixproject.data.ble

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.presentation.screen.WorkoutHud
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.data.repository.ConnectionLogRepository
import com.devil.phoenixproject.data.repository.ReconnectionRequest
import com.devil.phoenixproject.data.repository.ScannedDevice
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.presentation.components.IosSoundManager
import com.devil.phoenixproject.presentation.components.IosSoundRecoveryHost
import com.devil.phoenixproject.presentation.components.IosSoundRecoveryOutcome
import com.devil.phoenixproject.presentation.components.IosSoundRecoveryPolicy
import com.devil.phoenixproject.util.BleConstants
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionMediaServicesWereLostNotification
import platform.AVFAudio.AVAudioSessionMediaServicesWereResetNotification
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification

/** Kable API double; this does not exercise CoreBluetooth or trainer hardware. */
class Issue1490AudioPollingIntegrationTest {
    // Field order, not a reconstruction of OS scheduling. read() entry is a Kable API
    // stand-in for issue; monitorResponse is the fake completion, not an Apple delegate.
    @Test
    fun fieldOrderDistinguishesQueueWaitFromMissingCompletion() = runTest {
        for (stall in listOf("none", "queue", "callback")) for (reset in listOf(false, true)) {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val scope = CoroutineScope(SupervisorJob() + dispatcher)
            val queue = BleOperationQueue()
            val fake = CompositionGattFake(CompositionAdvertisement(), dispatcher)
            val issued = mutableListOf<Long>()
            val transport = object : com.juul.kable.Peripheral by fake {
                override suspend fun read(characteristic: com.juul.kable.Characteristic): ByteArray {
                    issued += testScheduler.currentTime // queue acquired, at transport entry
                    return fake.read(characteristic)
                }
            }
            val completions = mutableListOf<Long>()
            val losses = mutableListOf<Long>()
            val diagnostics = BleFirstLossDiagnostics()
            var loads = 0
            val policy = IosSoundRecoveryPolicy(object : IosSoundRecoveryHost {
                override fun activateSession() = false
                override fun rebuildPlayers(reason: String) { loads++ }
                override fun reprepareCachedPlayers() = Unit
                override fun recordRecovery(trigger: String, outcome: IosSoundRecoveryOutcome) = Unit
            })
            val engine = MetricPollingEngine(scope = scope, bleQueue = queue,
                monitorProcessor = MonitorDataProcessor(), handleDetector = HandleStateDetector(),
                onMetricEmit = { true }, onHeuristicData = {}, isDebugBuild = { false },
                monotonicNowMs = { testScheduler.currentTime }, onConnectionLost = { _, notice, _ ->
                    val pending = notice as PollingLossNotice
                    pending.attempt!!.accept(pending.snapshot!!)
                    losses += testScheduler.currentTime
                })
            try {
                fake.connect(); runCurrent()
                fake.monitorResponse = { completions += testScheduler.currentTime; ByteArray(16) }
                engine.lossAttempt = diagnostics.beginAttempt()
                engine.startMonitorPolling(transport); runCurrent()
                NSNotificationCenter.defaultCenter.postNotificationName(AVAudioSessionRouteChangeNotification, null)
                if (stall == "queue") scope.launch { queue.withLock { awaitCancellation() } }
                // First read succeeds after the route marker. Contention is queued behind it.
                advanceTimeBy(10); runCurrent()
                val lastGood = completions.single()
                if (stall == "callback") fake.readGate = CompletableDeferred()
                advanceTimeBy(945) // resign-active; no BLE action
                advanceTimeBy(736); policy.onEnteredBackground()
                advanceTimeBy(1692); policy.onInterruptionBegan()
                advanceTimeBy(462) // media services lost; diagnostic only
                advanceTimeBy(1751) // field reset began 5586 ms after last good bytes
                if (reset) assertEquals(IosSoundRecoveryOutcome.SKIPPED_INACTIVE, policy.onMediaServicesReset(false))
                assertEquals(0, loads)
                advanceTimeBy(2100); runCurrent(); assertTrue(losses.isEmpty())
                advanceTimeBy(2000); runCurrent()
                if (stall == "none") {
                    assertTrue(completions.size > 1); assertTrue(losses.isEmpty())
                } else {
                    assertEquals(listOf(lastGood), completions)
                    // Both stalls scheduled five more logical reads in the same polling epoch.
                    // Only the missing-completion case actually got past the queue each time.
                    val timeouts = engine.powerMonitor.drain().filter { it.quality == MonitorReadQuality.TIMEOUT }
                    assertEquals((2L..6L).toList(), timeouts.map { it.token.ordinal })
                    assertEquals(1, timeouts.map { it.token.epoch }.distinct().size)
                    val postSuccessIssues = issued.drop(1).map { it - lastGood }
                    assertEquals(if (stall == "queue") emptyList() else listOf(0L, 1550L, 3100L, 4650L, 6200L), postSuccessIssues, stall)
                    assertEquals(listOf(lastGood + 7700), losses)
                    assertEquals(BleLossSource.POLLING, diagnostics.latest()?.source)
                    assertEquals(5, diagnostics.latest()?.timeouts)
                    assertEquals(0, diagnostics.latest()?.errors)
                }
            } finally { engine.stopAll(); scope.cancel(); fake.close(); runCurrent() }
        }
    }

    @Test
    fun transientMonitorFailureRecoversWhileAudioObserversRun() = runComposeUiTest {
      runTest {
        var displayedMetric by mutableStateOf<WorkoutMetric?>(null)
        var displayedConnection by mutableStateOf<ConnectionState>(ConnectionState.Disconnected)
        val exercises = FakeExerciseRepository()
        setContent {
            WorkoutHud(
                metric = displayedMetric,
                workoutParameters = WorkoutParameters(ProgramMode.OldSchool, reps = 8),
                repCount = RepCount(), repRanges = null, weightUnit = WeightUnit.KG,
                connectionState = displayedConnection, exerciseRepository = exercises,
                loadedRoutine = null, currentExerciseIndex = 0, currentSetIndex = 0,
                enableVideoPlayback = false, onStopWorkout = {},
                formatWeight = { value, _ -> "${value.toInt()} kg" },
            )
        }
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val advertisement = CompositionAdvertisement()
        val fake = CompositionGattFake(advertisement, dispatcher)
        fake.monitorData = ByteArray(16).also { it[8] = 0xE8.toByte(); it[9] = 0x03 }
        val logs = ConnectionLogRepository.instance
        val audio = IosSoundManager()
        val metrics = mutableListOf<WorkoutMetric>()
        val states = mutableListOf<ConnectionState>()
        val requests = mutableListOf<ReconnectionRequest>()
        var devices = emptyList<ScannedDevice>()
        lateinit var manager: KableBleConnectionManager
        val queue = BleOperationQueue()
        val detector = HandleStateDetector()
        val engine = MetricPollingEngine(
            scope = scope,
            bleQueue = queue,
            monitorProcessor = MonitorDataProcessor(),
            handleDetector = detector,
            onMetricEmit = { metrics.add(it); displayedMetric = it; true },
            onHeuristicData = {},
            onConnectionLost = { peripheral, attempt, generation ->
                manager.handleUnexpectedConnectionLost(peripheral, attempt, generation)
            },
            isDebugBuild = { false },
        )
        manager = KableBleConnectionManager(
            scope = scope,
            logRepo = logs,
            bleQueue = queue,
            pollingEngine = engine,
            discoMode = DiscoMode(scope = scope, sendCommand = { Result.success(Unit) }),
            handleDetector = detector,
            onConnectionStateChanged = { states.add(it); displayedConnection = it },
            onScannedDevicesChanged = { devices = it },
            onReconnectionRequested = { requests.add(it) },
            onRepEventFromCharacteristic = {},
            advertisements = { flow { emit(advertisement); awaitCancellation() } },
            createPeripheral = { fake },
            isCompatibilityPath = { false },
        )
        try {
            manager.startScanning()
            runCurrent()
            val connecting = async { manager.connect(devices.single()) }
            advanceTimeBy(5_000)
            runCurrent()
            assertTrue(connecting.await().isSuccess)
            assertTrue(states.last() is ConnectionState.Connected)
            assertTrue(metrics.isNotEmpty(), "monitor must produce metrics before injection")
            waitForIdle()
            onNodeWithContentDescription("Trainer connected").assertIsDisplayed()
            onNodeWithText("10 kg").assertIsDisplayed()
            val connectedStateIndex = states.lastIndex

            fun post(notification: String?, marker: String) {
                val name = requireNotNull(notification)
                val lastId = logs.logs.value.firstOrNull()?.id ?: 0L
                val info = if (name == AVAudioSessionInterruptionNotification) {
                    mapOf<Any?, Any?>(AVAudioSessionInterruptionTypeKey to 1)
                } else null
                NSNotificationCenter.defaultCenter.postNotificationName(name, null, info)
                assertTrue(logs.logs.value.any { it.id > lastId && it.message == marker }, marker)
                assertTrue(states.last() is ConnectionState.Connected, marker)
            }

            post(AVAudioSessionRouteChangeNotification, "route_change")
            post(UIApplicationDidEnterBackgroundNotification, "app_background")
            fake.monitorReadFailure = IllegalStateException("transient GATT read failure")
            val readsBeforeFailure = fake.reads.count { it.characteristicUuid == BleConstants.MONITOR_UUID }
            val metricsBeforeFailure = metrics.size
            post(AVAudioSessionInterruptionNotification, "interruption")
            // A read may already be in flight; wait for a newly started monitor read,
            // then let the fake's 10 ms asynchronous operation complete with failure.
            var waited = 0
            while (fake.reads.count { it.characteristicUuid == BleConstants.MONITOR_UUID } == readsBeforeFailure && waited < 200) {
                advanceTimeBy(1)
                runCurrent()
                waited++
            }
            assertTrue(fake.reads.count { it.characteristicUuid == BleConstants.MONITOR_UUID } > readsBeforeFailure)
            advanceTimeBy(11)
            runCurrent()
            assertEquals(metricsBeforeFailure, metrics.size, "failed monitor read must not emit a metric")
            assertTrue(states.last() is ConnectionState.Connected)

            fake.monitorData = ByteArray(16).also { it[8] = 0xD0.toByte(); it[9] = 0x07 }
            fake.monitorReadFailure = null
            post(AVAudioSessionMediaServicesWereLostNotification, "media_services_lost")
            advanceTimeBy(200)
            runCurrent()
            assertTrue(metrics.size > metricsBeforeFailure, "fresh monitor metrics must resume after the failure")
            waitForIdle()
            onNodeWithContentDescription("Trainer connected").assertIsDisplayed()
            onNodeWithText("20 kg").assertIsDisplayed()
            val recoveredMetrics = metrics.size
            post(UIApplicationDidBecomeActiveNotification, "app_active")
            post(AVAudioSessionMediaServicesWereResetNotification, "media_services_reset")
            advanceTimeBy(200)
            runCurrent()
            assertTrue(metrics.size > recoveredMetrics, "metrics must remain live after audio recovery events")
            assertTrue(states.drop(connectedStateIndex).all { it is ConnectionState.Connected })
            assertTrue(requests.isEmpty())
            assertEquals(0, fake.disconnectCalls)
            fake.dropConnection()
            runCurrent()
            assertTrue(states.last() is ConnectionState.Disconnected || states.last() is ConnectionState.Error)
            waitForIdle()
            onNodeWithContentDescription("Trainer disconnected").assertIsDisplayed()
        } finally {
            audio.release()
            scope.cancel()
            fake.close()
        }
      }
    }
}
