package com.devil.phoenixproject.data.garmin

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.garmin.android.connectiq.ConnectIQ
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Issue #1391 packet B4: Android transport behaviour against a fake CIQ SDK seam —
 * SDK ready/shutdown with paired register/unregister, provenance rejection before
 * decode, and owner-generation drops of late callbacks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AndroidGarminCompanionTransportTest {
    @Test
    fun helloVersionsSurviveNativeDecodeWithoutTruncation() {
        fun decode(versions: List<*>) = AndroidGarminCompanionTransport.decodeBoundedDictionary(mapOf("supportedVersions" to versions))
        assertEquals(listOf(1, 2), decode(listOf(1L, 2))?.get("supportedVersions"))
        assertEquals(null, decode(listOf(1, 2, 3, 4)))
        assertEquals(null, decode(listOf(1, "2")))
    }

    private class FakeCiqSdk : GarminCiqSdk {
        var initializeCalls = 0
        var shutdownCalls = 0
        var initListener: GarminCiqSdkListener? = null
        var queryBeforeReady = false
        private var ready = false

        var known: List<GarminCiqNativeDevice> = emptyList()
        var connected: List<GarminCiqNativeDevice> = emptyList()

        val deviceListenerRegs = LinkedHashMap<String, GarminCiqSdkDeviceListener>()
        val appListenerRegs = LinkedHashMap<Pair<String, String>, GarminCiqSdkAppListener>()
        val deviceUnregs = mutableListOf<String>()
        val appUnregs = mutableListOf<Pair<String, String>>()
        val sent = mutableListOf<Triple<String, String, Map<String, Any?>>>()
        var lastSendListener: GarminCiqSdkSendListener? = null
        var lastInfoListener: GarminCiqSdkAppInfoListener? = null
        var onQueryAppInfo: (() -> Unit)? = null

        override fun initialize(listener: GarminCiqSdkListener) {
            initializeCalls++
            initListener = listener
        }

        override fun shutdown() {
            shutdownCalls++
        }

        override fun listConnectedDevices(): List<GarminCiqNativeDevice> {
            if (!ready) queryBeforeReady = true
            return connected
        }

        override fun listKnownDevices(): List<GarminCiqNativeDevice> {
            if (!ready) queryBeforeReady = true
            return known
        }

        override fun registerDeviceEvents(deviceRef: String, listener: GarminCiqSdkDeviceListener) {
            deviceListenerRegs[deviceRef] = listener
        }

        override fun unregisterDeviceEvents(deviceRef: String) {
            deviceUnregs += deviceRef
            deviceListenerRegs.remove(deviceRef)
        }

        override fun registerAppEvents(deviceRef: String, appUuid: String, listener: GarminCiqSdkAppListener) {
            appListenerRegs[deviceRef to appUuid] = listener
        }

        override fun unregisterAppEvents(deviceRef: String, appUuid: String) {
            appUnregs += deviceRef to appUuid
            appListenerRegs.remove(deviceRef to appUuid)
        }

        override fun queryAppInfo(deviceRef: String, appUuid: String, listener: GarminCiqSdkAppInfoListener) {
            lastInfoListener = listener
            onQueryAppInfo?.invoke()
            listener.onAppInfo("installed")
        }

        override fun send(
            deviceRef: String,
            appUuid: String,
            message: Map<String, Any?>,
            listener: GarminCiqSdkSendListener,
        ) {
            sent += Triple(deviceRef, appUuid, message)
            lastSendListener = listener
        }

        fun markReady() {
            ready = true
            initListener?.onSdkReady()
        }
    }

    private fun transport(
        sdk: GarminCiqSdk,
        appUuid: String? = APP_UUID,
        dispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        clock: () -> Long = { 1000L },
    ) = AndroidGarminCompanionTransport(
        context = ApplicationProvider.getApplicationContext<Application>(),
        watchAppUuid = { appUuid },
        ownerDispatcher = dispatcher,
        sdkOverride = sdk,
        monotonicNowMs = clock,
    )

    @Test
    fun `inbound in the SDK's normalised app id spelling is accepted for the shipped watch app`() = runBlocking {
        // IQApp(String) stores the id uppercased with dashes removed, so real callbacks report
        // "996EA08A8AF3..." even though the phone is configured with the dashed UUID (#1391).
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val transport = transport(sdk, appUuid = GarminWatchAppIdentity.APP_UUID)
        val received = mutableListOf<GarminInboundEnvelope>()
        val collect: Job = launch(Dispatchers.Unconfined) { transport.inbound.collect { received += it } }

        transport.attach(1L)
        transport.startDeviceSelection { }
        sdk.markReady()
        val listener = sdk.appListenerRegs.getValue("101" to GarminWatchAppIdentity.APP_UUID)
        listener.onMessageReceived(
            GarminCiqNativeInbound(
                deviceRef = "101",
                appUuid = GarminWatchAppIdentity.canonical(GarminWatchAppIdentity.APP_UUID),
                receiveStatus = "SUCCESS",
                rawMessages = listOf(mapOf("action" to "stop_set")),
            ),
        )
        assertEquals(1, received.size, "the SDK spelling of the configured app must not be dropped")
        listener.onMessageReceived(
            GarminCiqNativeInbound("101", "996EA08A8AF34F9E9702BE9502394C9C", "SUCCESS", listOf(mapOf("action" to "stop_set"))),
        )
        assertEquals(1, received.size, "a different app id is still dropped")
        collect.cancel()
    }

    @Test
    fun `sdk ready gates queries and shutdown tears down paired listeners`() = runBlocking {
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val transport = transport(sdk)
        val received = mutableListOf<GarminInboundEnvelope>()
        val collect: Job = launch(Dispatchers.Unconfined) { transport.inbound.collect { received += it } }

        transport.attach(1L)
        assertEquals(GarminTransportState.Initializing, transport.state.value)

        // Selection requested before onSdkReady must wait: no SDK query until ready.
        var selection: GarminDeviceSelectionResult? = null
        transport.startDeviceSelection { selection = it }
        assertNull(selection)
        assertFalse(sdk.queryBeforeReady, "no device query before onSdkReady()")

        sdk.markReady()
        assertEquals(GarminTransportState.Ready, transport.state.value)
        val selected = assertIs<GarminDeviceSelectionResult.Selected>(selection)
        assertEquals("101", selected.device.deviceRef)

        // Device events are registered before the app events (send/app operations).
        assertTrue(sdk.deviceListenerRegs.containsKey("101"))
        assertTrue(sdk.appListenerRegs.containsKey("101" to APP_UUID))

        // Inbound with native provenance decodes after receive-status + UUID checks.
        val inbound = GarminCiqNativeInbound(
            deviceRef = "101",
            appUuid = APP_UUID,
            receiveStatus = "SUCCESS",
            rawMessages = listOf(mapOf("action" to "stop_set")),
        )
        sdk.appListenerRegs.getValue("101" to APP_UUID).onMessageReceived(inbound)
        assertEquals(1, received.size)
        assertEquals("101", received.single().deviceRef)
        assertEquals(APP_UUID, received.single().appUuid)
        assertEquals("stop_set", received.single().message["action"])

        // detach() unregisters everything it registered — exactly once.
        transport.detach()
        assertEquals(setOf("101"), sdk.deviceUnregs.toSet())
        assertEquals(setOf("101" to APP_UUID), sdk.appUnregs.toSet())
        assertTrue(sdk.deviceListenerRegs.isEmpty())
        assertTrue(sdk.appListenerRegs.isEmpty())
        assertEquals(0, sdk.shutdownCalls, "detach() must not tear down the SDK")

        transport.shutdown()
        assertEquals(1, sdk.shutdownCalls)
        assertEquals(GarminTransportState.ShutDown, transport.state.value)
        collect.cancel()
    }

    @Test
    fun `recomposition does not register listeners twice`() = runBlocking {
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val transport = transport(sdk)
        transport.attach(7L)
        sdk.markReady()
        transport.startDeviceSelection { }
        val regsAfterSelection = sdk.deviceListenerRegs.size

        // Same owner generation again (recomposition): no duplicate registration.
        transport.attach(7L)
        assertEquals(1, sdk.initializeCalls)
        assertEquals(regsAfterSelection, sdk.deviceListenerRegs.size)
    }

    @Test
    fun `provenance and receive status are checked before decode`() = runBlocking {
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val transport = transport(sdk)
        val received = mutableListOf<GarminInboundEnvelope>()
        val collect: Job = launch(Dispatchers.Unconfined) { transport.inbound.collect { received += it } }

        transport.attach(1L)
        sdk.markReady()
        transport.startDeviceSelection { }
        val appListener = sdk.appListenerRegs.getValue("101" to APP_UUID)

        // Wrong native app UUID: dropped before decode.
        appListener.onMessageReceived(
            GarminCiqNativeInbound("101", "00000000-0000-0000-0000-000000000000", "SUCCESS", listOf(mapOf("x" to 1))),
        )
        assertTrue(received.isEmpty(), "wrong app UUID must be dropped")

        // Non-SUCCESS receive status: dropped before decode.
        appListener.onMessageReceived(
            GarminCiqNativeInbound("101", APP_UUID, "FAILURE_UNKNOWN", listOf(mapOf("x" to 1))),
        )
        assertTrue(received.isEmpty(), "failed receive status must be dropped")

        // Native provenance with the production watch-app UUID decodes.
        appListener.onMessageReceived(
            GarminCiqNativeInbound(
                "101",
                APP_UUID.lowercase(),
                "SUCCESS",
                listOf(mapOf("action" to "next_set", "n" to 3), "not-a-dictionary"),
            ),
        )
        assertEquals(1, received.size, "only the dictionary message decodes")
        assertEquals(mapOf("action" to "next_set", "n" to 3), received.single().message)
        collect.cancel()
    }

    @Test
    fun `unconfigured production app uuid fails closed`() = runBlocking {
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val transport = transport(sdk, appUuid = null)
        val received = mutableListOf<GarminInboundEnvelope>()
        val collect: Job = launch(Dispatchers.Unconfined) { transport.inbound.collect { received += it } }
        transport.attach(1L)
        sdk.markReady()
        transport.startDeviceSelection { }
        // Without a configured production watch-app UUID nothing may register or decode.
        assertTrue(sdk.appListenerRegs.isEmpty(), "no app events may register without a configured UUID")
        assertTrue(received.isEmpty())
        collect.cancel()
    }

    @Test
    fun `late callbacks carrying an older owner generation are dropped`() = runBlocking {
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val transport = transport(sdk)
        val received = mutableListOf<GarminInboundEnvelope>()
        val collect: Job = launch(Dispatchers.Unconfined) { transport.inbound.collect { received += it } }

        transport.attach(1L)
        sdk.markReady()
        transport.startDeviceSelection { }
        val oldAppListener = sdk.appListenerRegs.getValue("101" to APP_UUID)

        // An outbound send under generation 1 completes late.
        val completions = mutableListOf<GarminSendStatus>()
        transport.send("101", mapOf("cmd" to "ping")) { completions += it }
        val oldSendListener = sdk.lastSendListener

        // New owner generation: listeners are re-registered for generation 2.
        transport.attach(2L)
        sdk.markReady()
        val newAppListener = sdk.appListenerRegs.getValue("101" to APP_UUID)

        // Late inbound on the old generation's listener: dropped, never decoded.
        oldAppListener.onMessageReceived(
            GarminCiqNativeInbound("101", APP_UUID, "SUCCESS", listOf(mapOf("x" to 1))),
        )
        assertTrue(received.isEmpty(), "late callback from an older owner generation must be dropped")

        // Late send completion from the old generation: dropped.
        oldSendListener?.onMessageStatus("SUCCESS")
        assertTrue(completions.isEmpty(), "late send completion from an older owner generation must be dropped")

        // Current generation still works end to end.
        newAppListener.onMessageReceived(
            GarminCiqNativeInbound("101", APP_UUID, "SUCCESS", listOf(mapOf("action" to "stop_set"))),
        )
        assertEquals(1, received.size)
        transport.send("101", mapOf("cmd" to "ping")) { completions += it }
        sdk.lastSendListener?.onMessageStatus("SUCCESS")
        assertEquals(listOf(GarminSendStatus.SUCCESS), completions)
        collect.cancel()
    }

    @Test
    fun `send maps native statuses and rejects unknown targets`() = runBlocking {
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val transport = transport(sdk)
        transport.attach(1L)
        sdk.markReady()
        transport.startDeviceSelection { }

        val results = mutableListOf<GarminSendStatus>()
        transport.send("404", mapOf("cmd" to "x")) { results += it }
        assertEquals(listOf(GarminSendStatus.INVALID_TARGET), results)

        transport.send("101", mapOf("cmd" to "x")) { results += it }
        sdk.lastSendListener?.onMessageStatus("FAILURE_DEVICE_NOT_CONNECTED")
        transport.send("101", mapOf("cmd" to "x")) { results += it }
        sdk.lastSendListener?.onMessageStatus("FAILURE_INVALID_DEVICE")
        transport.send("101", mapOf("cmd" to "x")) { results += it }
        sdk.lastSendListener?.onMessageStatus("SUCCESS")
        assertEquals(
            listOf(
                GarminSendStatus.INVALID_TARGET,
                GarminSendStatus.NOT_CONNECTED,
                GarminSendStatus.INVALID_TARGET,
                GarminSendStatus.SUCCESS,
            ),
            results,
        )
    }

    @Test
    fun `missing or upgrading Garmin Connect Mobile maps to ClientUnavailable`() = runBlocking {
        val sdk = FakeCiqSdk()
        val transport = transport(sdk)
        transport.attach(1L)
        sdk.initListener?.onInitializeError("gcm_not_installed")
        assertEquals(GarminTransportState.ClientUnavailable, transport.state.value)
        sdk.initListener?.onInitializeError("gcm_upgrade_needed")
        assertEquals(GarminTransportState.ClientUnavailable, transport.state.value)
        sdk.initListener?.onInitializeError("service_error")
        val error = assertIs<GarminTransportState.Error>(transport.state.value)
        assertEquals("service_error", error.code)
    }

    @Test
    fun `detach drops captured native callbacks and cancels deferred selection`() = runBlocking {
        val sdk = FakeCiqSdk()
        val transport = transport(sdk)
        transport.attach(1L)
        val oldInit = sdk.initListener!!
        val selection = mutableListOf<GarminDeviceSelectionResult>()
        transport.startDeviceSelection { selection += it }
        transport.detach()
        assertEquals(listOf<GarminDeviceSelectionResult>(GarminDeviceSelectionResult.Cancelled), selection)
        val state = transport.state.value
        oldInit.onSdkReady()
        oldInit.onInitializeError("service_error")
        assertEquals(state, transport.state.value)
        assertFalse(sdk.queryBeforeReady)
        assertTrue(sdk.deviceListenerRegs.isEmpty())
    }

    @Test
    fun `reconnect advances link generation and stale callbacks after detach are ignored`() = runBlocking {
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val transport = transport(sdk)
        val received = mutableListOf<GarminInboundEnvelope>()
        val collect = launch(Dispatchers.Unconfined) { transport.inbound.collect { received += it } }
        transport.attach(1L)
        sdk.markReady()
        transport.startDeviceSelection { }
        val oldDevice = sdk.deviceListenerRegs.getValue("101")
        val oldApp = sdk.appListenerRegs.getValue("101" to APP_UUID)
        val completions = mutableListOf<GarminSendStatus>()
        transport.send("101", mapOf("cmd" to "ping")) { completions += it }
        val oldSend = sdk.lastSendListener!!
        val oldInfo = sdk.lastInfoListener!!
        val initial = transport.devices.value.single().linkGeneration
        oldDevice.onDeviceStatusChanged("101", "Fenix", false)
        val disconnected = transport.devices.value.single().linkGeneration
        oldDevice.onDeviceStatusChanged("101", "Fenix", true)
        assertFalse(transport.devices.value.single().isConnected)
        sdk.deviceListenerRegs.getValue("101").onDeviceStatusChanged("101", "Fenix", true)
        val reconnected = transport.devices.value.single().linkGeneration
        assertTrue(disconnected > initial)
        assertTrue(reconnected > disconnected)
        oldInfo.onAppNotInstalled()
        assertEquals(true, transport.devices.value.single().watchAppInstalled)
        oldSend.onMessageStatus("SUCCESS")
        assertTrue(completions.isEmpty())
        transport.send("101", mapOf("cmd" to "ping")) { completions += it }
        sdk.lastSendListener!!.onMessageStatus("SUCCESS")
        assertEquals(listOf(GarminSendStatus.SUCCESS), completions)
        sdk.lastInfoListener!!.onAppNotInstalled()
        assertEquals(false, transport.devices.value.single().watchAppInstalled)
        oldApp.onMessageReceived(GarminCiqNativeInbound("101", APP_UUID, "SUCCESS", listOf(mapOf("x" to 1))))
        assertTrue(received.isEmpty())
        val reconnectedApp = sdk.appListenerRegs.getValue("101" to APP_UUID)
        val reconnectedDevice = sdk.deviceListenerRegs.getValue("101")
        val reconnectedSend = sdk.lastSendListener!!
        reconnectedApp.onMessageReceived(
            GarminCiqNativeInbound("101", APP_UUID, "SUCCESS", listOf(mapOf("x" to 1))),
        )
        assertEquals(reconnected, received.single().linkGeneration)
        transport.detach()
        val detached = transport.devices.value.single()
        assertNull(detached.watchAppInstalled)
        reconnectedDevice.onDeviceStatusChanged("101", "stale", false)
        reconnectedApp.onMessageReceived(GarminCiqNativeInbound("101", APP_UUID, "SUCCESS", listOf(mapOf("x" to 2))))
        reconnectedSend.onMessageStatus("SUCCESS")
        assertEquals(detached, transport.devices.value.single())
        assertEquals(1, received.size)
        assertEquals(listOf(GarminSendStatus.SUCCESS), completions)
        transport.attach(2L)
        sdk.markReady()
        val currentApp = sdk.appListenerRegs.getValue("101" to APP_UUID)
        oldDevice.onDeviceStatusChanged("101", "stale", false)
        oldApp.onMessageReceived(GarminCiqNativeInbound("101", APP_UUID, "SUCCESS", listOf(mapOf("x" to 3))))
        assertEquals(detached.copy(watchAppInstalled = true, linkGeneration = transport.devices.value.single().linkGeneration), transport.devices.value.single())
        assertEquals(1, received.size)
        currentApp.onMessageReceived(GarminCiqNativeInbound("101", APP_UUID, "SUCCESS", listOf(mapOf("x" to 4))))
        assertEquals(2, received.size)
        assertEquals(transport.devices.value.single().linkGeneration, received.last().linkGeneration)
        collect.cancel()
    }

    @Test
    fun `shutdown rejects captured callbacks after disable`() = runBlocking {
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val transport = transport(sdk)
        val received = mutableListOf<GarminInboundEnvelope>()
        val collect = launch(Dispatchers.Unconfined) { transport.inbound.collect { received += it } }
        transport.attach(1L)
        sdk.markReady()
        transport.startDeviceSelection { }
        val init = sdk.initListener!!
        val device = sdk.deviceListenerRegs.getValue("101")
        val app = sdk.appListenerRegs.getValue("101" to APP_UUID)
        val completions = mutableListOf<GarminSendStatus>()
        transport.send("101", mapOf("cmd" to "ping")) { completions += it }
        val send = sdk.lastSendListener!!
        transport.shutdown()
        val snapshot = transport.devices.value
        init.onSdkReady()
        init.onInitializeError("service_error")
        device.onDeviceStatusChanged("101", "stale", false)
        app.onMessageReceived(GarminCiqNativeInbound("101", APP_UUID, "SUCCESS", listOf(mapOf("x" to 1))))
        send.onMessageStatus("SUCCESS")
        assertEquals(GarminTransportState.ShutDown, transport.state.value)
        assertEquals(snapshot, transport.devices.value)
        assertTrue(received.isEmpty())
        assertTrue(completions.isEmpty())
        assertTrue(sdk.deviceListenerRegs.isEmpty())
        assertTrue(sdk.appListenerRegs.isEmpty())
        collect.cancel()
    }

    @Test
    fun `stale native shutdown from detached owner does not shut down new owner`() = runBlocking {
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val transport = transport(sdk)
        transport.attach(1L)
        sdk.markReady()
        transport.startDeviceSelection { }
        val oldInit = sdk.initListener!!
        transport.detach()
        transport.attach(2L)
        sdk.markReady()
        assertEquals(GarminTransportState.Ready, transport.state.value)
        oldInit.onSdkShutDown()
        assertEquals(GarminTransportState.Ready, transport.state.value)
        assertTrue(sdk.deviceListenerRegs.containsKey("101"))
        assertTrue(sdk.appListenerRegs.containsKey("101" to APP_UUID))
    }

    @Test
    fun `current native shutdown tears down current owner`() = runBlocking {
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val transport = transport(sdk)
        transport.attach(1L)
        sdk.markReady()
        transport.startDeviceSelection { }
        sdk.initListener!!.onSdkShutDown()
        assertEquals(GarminTransportState.ShutDown, transport.state.value)
        assertTrue(sdk.deviceListenerRegs.isEmpty())
        assertTrue(sdk.appListenerRegs.isEmpty())
    }

    @Test
    fun `detach during selection does not register app or deliver stale selection`() {
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val transport = transport(sdk)
        transport.attach(1L)
        sdk.markReady()
        sdk.onQueryAppInfo = { transport.detach() }
        val results = mutableListOf<GarminDeviceSelectionResult>()
        transport.startDeviceSelection { results += it }
        assertTrue(sdk.appListenerRegs.isEmpty())
        assertTrue(results.isEmpty())
    }

    @Test
    fun `retired native initialization cannot complete or cancel replacement selection`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val iq = mockk<ConnectIQ>(relaxed = true)
        val bindings = mutableListOf<ConnectIQ.ConnectIQListener>()
        every { iq.initialize(context, false, capture(bindings)) } returns Unit
        mockkStatic(ConnectIQ::class)
        try {
            every { ConnectIQ.getInstance(context, ConnectIQ.IQConnectType.WIRELESS) } returns iq
            val transport = transport(RealGarminCiqSdk(context, GarminIqConnectType.WIRELESS, 7381))
            transport.attach(1L)
            val retired = bindings.single()
            transport.detach()
            transport.attach(1L) // Caller generation may be reused by a new controller.
            val results = mutableListOf<GarminDeviceSelectionResult>()
            transport.startDeviceSelection { results += it }
            retired.onSdkReady()
            retired.onInitializeError(ConnectIQ.IQSdkErrorStatus.SERVICE_ERROR)
            retired.onSdkShutDown()
            assertEquals(GarminTransportState.Initializing, transport.state.value)
            assertTrue(results.isEmpty())
            assertEquals(2, bindings.size)
            bindings.last().onInitializeError(ConnectIQ.IQSdkErrorStatus.SERVICE_ERROR)
            assertEquals(listOf<GarminDeviceSelectionResult>(GarminDeviceSelectionResult.Failed("service_error")), results)
        } finally {
            unmockkStatic(ConnectIQ::class)
        }
    }

    @Test
    fun `selection result queued before detach is not delivered to replacement owner`() {
        val sdk = FakeCiqSdk()
        sdk.connected = listOf(GarminCiqNativeDevice("101", "Fenix"))
        val dispatcher = StandardTestDispatcher()
        val transport = transport(sdk, dispatcher = dispatcher)
        transport.attach(1L)
        sdk.markReady()
        dispatcher.scheduler.runCurrent()
        val results = mutableListOf<GarminDeviceSelectionResult>()
        transport.startDeviceSelection { results += it }
        assertTrue(sdk.appListenerRegs.isNotEmpty())
        transport.detach()
        transport.attach(2L)
        dispatcher.scheduler.runCurrent()
        assertTrue(results.isEmpty())
        assertNull(transport.devices.value.single().watchAppInstalled)
    }

    @Test
    fun `detach completes before cancellation calls back into the transport`() {
        val sdk = FakeCiqSdk()
        val transport = transport(sdk)
        transport.attach(1L)
        transport.startDeviceSelection {
            assertEquals(GarminDeviceSelectionResult.Cancelled, it)
            // A synchronized monitor is reentrant on this thread. Use another
            // thread so holding the transport lock during delivery cannot pass.
            val attach = FutureTask { transport.attach(2L) }
            Thread(attach).apply { isDaemon = true }.start()
            attach.get(2, TimeUnit.SECONDS)
        }
        transport.detach()
        sdk.markReady()
        assertEquals(GarminTransportState.Ready, transport.state.value)
    }

    private companion object {
        const val APP_UUID = "9e3f1a52-7ab0-4f6c-b2d1-3c2f9a44e001"
    }
}
