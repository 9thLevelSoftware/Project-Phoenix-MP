@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.devil.phoenixproject.data.ble

import com.devil.phoenixproject.data.repository.ConnectionLogRepository
import com.devil.phoenixproject.data.repository.ReconnectionRequest
import com.devil.phoenixproject.data.repository.ScannedDevice
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.presentation.components.IosSoundManager
import com.devil.phoenixproject.util.BleConstants
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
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
    @Test
    fun transientMonitorFailureRecoversWhileAudioObserversRun() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val advertisement = CompositionAdvertisement()
        val fake = CompositionGattFake(advertisement, dispatcher)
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
            onMetricEmit = { metrics.add(it); true },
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
            onConnectionStateChanged = { states.add(it) },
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

            fake.monitorReadFailure = null
            post(AVAudioSessionMediaServicesWereLostNotification, "media_services_lost")
            advanceTimeBy(200)
            runCurrent()
            assertTrue(metrics.size > metricsBeforeFailure, "fresh monitor metrics must resume after the failure")
            val recoveredMetrics = metrics.size
            post(UIApplicationDidBecomeActiveNotification, "app_active")
            post(AVAudioSessionMediaServicesWereResetNotification, "media_services_reset")
            advanceTimeBy(200)
            runCurrent()
            assertTrue(metrics.size > recoveredMetrics, "metrics must remain live after audio recovery events")
            assertTrue(states.drop(connectedStateIndex).all { it is ConnectionState.Connected })
            assertTrue(requests.isEmpty())
            assertEquals(0, fake.disconnectCalls)
            manager.disconnect()
            runCurrent()
            assertTrue(states.last() is ConnectionState.Disconnected)
        } finally {
            audio.release()
            scope.cancel()
            fake.close()
        }
    }
}
