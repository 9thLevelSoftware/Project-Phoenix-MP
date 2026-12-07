package com.devil.phoenixproject.data.garmin

import com.devil.phoenixproject.presentation.garmin.GarminProtocol

import android.content.Context
import android.os.SystemClock
import co.touchlab.kermit.Logger
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

private val log = Logger.withTag("AndroidGarminTransport")

/** How the CIQ companion SDK reaches the watch (issue #1391). */
internal enum class GarminIqConnectType {
    /** Normal production path: Garmin Connect Mobile service relay. NEVER the trainer BLE scanner. */
    WIRELESS,

    /**
     * CIQ simulator tethering for emulator<->simulator evidence runs only.
     *
     * TETHERED round trip (unexecuted in CI; run manually):
     * 1. Start the Connect IQ simulator with the production watch app and a simulator device,
     *    then enable its monkey-do / comm harness.
     * 2. `adb forward tcp:7381 tcp:7381` from the host the simulator runs on.
     * 3. Launch the Android app in an emulator with
     *    `AndroidGarminCompanionTransport(context, ..., connectType = GarminIqConnectType.TETHERED, adbPort = 7381)`.
     * 4. Press watch buttons in the simulator; `adb logcat -s AndroidGarminTransport` shows
     *    inbound envelopes with native device/app provenance.
     */
    TETHERED,
}

// ---------------------------------------------------------------------------
// Fake-SDK seam. The transport talks to the CIQ companion app SDK only through
// [GarminCiqSdk]; unit tests substitute a fake. Types here are SDK-free so the
// seam is testable on the host JVM.
// ---------------------------------------------------------------------------

/** SDK-level device identity. [deviceRef] is the native identifier, never a dictionary claim. */
internal data class GarminCiqNativeDevice(val deviceRef: String, val name: String)

/** One raw inbound delivery exactly as the SDK handed it over, BEFORE any decoding. */
internal data class GarminCiqNativeInbound(
    val deviceRef: String,
    /** Native watch-app identity delivered by the SDK (IQApp.getApplicationId()). */
    val appUuid: String,
    /** Native receive status name (IQMessageStatus); only SUCCESS may decode. */
    val receiveStatus: String,
    /** Undecoded raw message objects (Monkey dictionaries after SDK conversion). */
    val rawMessages: List<Any?>,
)

internal interface GarminCiqSdkListener {
    fun onSdkReady()
    /** Bounded code: `gcm_not_installed`, `gcm_upgrade_needed`, `service_error`. */
    fun onInitializeError(code: String)
    fun onSdkShutDown()
}

internal interface GarminCiqSdkDeviceListener {
    fun onDeviceStatusChanged(deviceRef: String, name: String, connected: Boolean)
}

internal interface GarminCiqSdkAppListener {
    fun onMessageReceived(inbound: GarminCiqNativeInbound)
}

internal interface GarminCiqSdkSendListener {
    /** Native IQMessageStatus name. */
    fun onMessageStatus(status: String)
}

internal interface GarminCiqSdkAppInfoListener {
    /** [status] is `installed`, `not_installed` or `unknown` (native IQAppStatus). */
    fun onAppInfo(status: String)
    fun onAppNotInstalled()
}

internal interface GarminCiqSdk {
    /** Begin native initialization once per attachment. */
    fun initialize(listener: GarminCiqSdkListener)
    fun shutdown()
    fun listConnectedDevices(): List<GarminCiqNativeDevice>
    fun listKnownDevices(): List<GarminCiqNativeDevice>
    fun registerDeviceEvents(deviceRef: String, listener: GarminCiqSdkDeviceListener)
    fun unregisterDeviceEvents(deviceRef: String)
    fun registerAppEvents(deviceRef: String, appUuid: String, listener: GarminCiqSdkAppListener)
    fun unregisterAppEvents(deviceRef: String, appUuid: String)
    fun queryAppInfo(deviceRef: String, appUuid: String, listener: GarminCiqSdkAppInfoListener)
    fun send(deviceRef: String, appUuid: String, message: Map<String, Any?>, listener: GarminCiqSdkSendListener)
}

// ---------------------------------------------------------------------------
// Real facade over com.garmin.connectiq:ciq-companion-app-sdk (GCM service relay).
// ---------------------------------------------------------------------------

private class NativeCiqInitListener(private val owner: GarminCiqSdkListener) : ConnectIQ.ConnectIQListener {
    override fun onSdkReady() = owner.onSdkReady()

    override fun onInitializeError(status: ConnectIQ.IQSdkErrorStatus) = owner.onInitializeError(
        when (status) {
            ConnectIQ.IQSdkErrorStatus.GCM_NOT_INSTALLED -> "gcm_not_installed"
            ConnectIQ.IQSdkErrorStatus.GCM_UPGRADE_NEEDED -> "gcm_upgrade_needed"
            ConnectIQ.IQSdkErrorStatus.SERVICE_ERROR -> "service_error"
        },
    )

    override fun onSdkShutDown() = owner.onSdkShutDown()
}

internal class RealGarminCiqSdk(
    private val context: Context,
    private val connectType: GarminIqConnectType,
    private val adbPort: Int,
) : GarminCiqSdk {

    private val devicesByRef = HashMap<String, IQDevice>()
    private val appsByUuid = HashMap<String, IQApp>()
    private var initStarted = false

    private val iq: ConnectIQ by lazy {
        val instance = ConnectIQ.getInstance(
            context,
            when (connectType) {
                GarminIqConnectType.WIRELESS -> ConnectIQ.IQConnectType.WIRELESS
                GarminIqConnectType.TETHERED -> ConnectIQ.IQConnectType.TETHERED
            },
        )
        if (connectType == GarminIqConnectType.TETHERED) {
            instance.setAdbPort(adbPort)
        }
        instance
    }

    override fun initialize(listener: GarminCiqSdkListener) {
        // Detach leaves CIQ running. Retire the previous binding before installing
        // another; its delayed notifications still address its original listener.
        if (initStarted) shutdown()
        initStarted = true
        iq.initialize(context, false, NativeCiqInitListener(listener))
    }

    override fun shutdown() {
        initStarted = false
        runCatching { iq.shutdown(context) }
            .onFailure { log.w(it) { "CIQ SDK shutdown failed" } }
    }

    override fun listConnectedDevices(): List<GarminCiqNativeDevice> =
        iq.connectedDevices.orEmpty().map { it.native() }

    override fun listKnownDevices(): List<GarminCiqNativeDevice> =
        iq.knownDevices.orEmpty().map { it.native() }

    override fun registerDeviceEvents(deviceRef: String, listener: GarminCiqSdkDeviceListener) {
        val device = deviceFor(deviceRef)
        iq.registerForDeviceEvents(device) { changed, status ->
            listener.onDeviceStatusChanged(
                deviceRef = changed.deviceIdentifier.toString(),
                name = changed.friendlyName.orEmpty(),
                connected = status == IQDevice.IQDeviceStatus.CONNECTED,
            )
        }
    }

    override fun unregisterDeviceEvents(deviceRef: String) {
        devicesByRef[deviceRef]?.let { iq.unregisterForDeviceEvents(it) }
    }

    override fun registerAppEvents(deviceRef: String, appUuid: String, listener: GarminCiqSdkAppListener) {
        val device = deviceFor(deviceRef)
        val app = appFor(appUuid)
        iq.registerForAppEvents(device, app) { changedDevice, changedApp, messages, status ->
            listener.onMessageReceived(
                GarminCiqNativeInbound(
                    deviceRef = changedDevice.deviceIdentifier.toString(),
                    appUuid = changedApp.applicationId,
                    receiveStatus = status.name,
                    rawMessages = messages.orEmpty(),
                ),
            )
        }
    }

    override fun unregisterAppEvents(deviceRef: String, appUuid: String) {
        val device = devicesByRef[deviceRef] ?: return
        appsByUuid[appUuid]?.let { iq.unregisterForApplicationEvents(device, it) }
    }

    override fun queryAppInfo(deviceRef: String, appUuid: String, listener: GarminCiqSdkAppInfoListener) {
        val device = deviceFor(deviceRef)
        iq.getApplicationInfo(
            appUuid,
            device,
            object : ConnectIQ.IQApplicationInfoListener {
                override fun onApplicationInfoReceived(app: IQApp) {
                    when (app.status) {
                        IQApp.IQAppStatus.INSTALLED -> listener.onAppInfo("installed")
                        IQApp.IQAppStatus.NOT_INSTALLED, IQApp.IQAppStatus.NOT_SUPPORTED ->
                            listener.onAppInfo("not_installed")
                        else -> listener.onAppInfo("unknown")
                    }
                }

                override fun onApplicationNotInstalled(appId: String) {
                    listener.onAppNotInstalled()
                }
            },
        )
    }

    override fun send(
        deviceRef: String,
        appUuid: String,
        message: Map<String, Any?>,
        listener: GarminCiqSdkSendListener,
    ) {
        val device = deviceFor(deviceRef)
        val app = appFor(appUuid)
        iq.sendMessage(device, app, message) { _, _, status -> listener.onMessageStatus(status.name) }
    }

    private fun deviceFor(deviceRef: String): IQDevice {
        devicesByRef[deviceRef]?.let { return it }
        val identifier = deviceRef.toLongOrNull()
            ?: throw IllegalArgumentException("Not a native device reference: $deviceRef")
        return IQDevice(identifier, "Garmin").also { devicesByRef[deviceRef] = it }
    }

    private fun appFor(appUuid: String): IQApp =
        appsByUuid.getOrPut(appUuid) { IQApp(appUuid) }

    private fun IQDevice.native(): GarminCiqNativeDevice {
        val ref = deviceIdentifier.toString()
        devicesByRef[ref] = this
        return GarminCiqNativeDevice(deviceRef = ref, name = friendlyName.orEmpty().ifEmpty { "Garmin" })
    }
}

// ---------------------------------------------------------------------------
// Transport
// ---------------------------------------------------------------------------

/**
 * Android implementation of [GarminCompanionTransport] (issue #1391 packet B4).
 *
 * Uses the Connect IQ companion app SDK (`com.garmin.connectiq:ciq-companion-app-sdk`,
 * Garmin Connect Mobile service relay — never the trainer BLE scanner):
 *
 *  - WIRELESS SDK init; no query before `onSdkReady()`.
 *  - `onInitializeError` GCM_NOT_INSTALLED/GCM_UPGRADE_NEEDED map to
 *    [GarminTransportState.ClientUnavailable]; SERVICE_ERROR maps to a bounded error code.
 *  - `registerForDeviceEvents`/`onDeviceStatusChanged` and `registerForAppEvents`/
 *    `onMessageReceived` are paired with matching unregisters; `shutdown()` also
 *    shuts the SDK down.
 *  - Receive status AND native device/app provenance (production watch-app UUID from
 *    [GarminControlPreferences.watchAppUuid] on every `onMessageReceived`) are checked
 *    BEFORE anything is decoded into a [GarminInboundEnvelope].
 *  - Every SDK callback is marshalled onto [ownerDispatcher]; callbacks stamped with an
 *    older owner generation are dropped; recomposition (same `ownerGeneration` again)
 *    never registers listeners twice.
 *
 * Device selection is the deterministic known/connected-device picker step: the latest
 * GCM-paired set (connected first) is cached as the SDK-authorized device set. Exactly one
 * connected watch selects itself; ambiguity fails with a bounded code and the cached set
 * stays available via [devices] for the selection UI.
 */
internal class AndroidGarminCompanionTransport(
    context: Context,
    private val watchAppUuid: () -> String?,
    private val ownerDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    connectType: GarminIqConnectType = GarminIqConnectType.WIRELESS,
    adbPort: Int = DEFAULT_TETHERED_ADB_PORT,
    sdkOverride: GarminCiqSdk? = null,
    private val monotonicNowMs: () -> Long = { SystemClock.elapsedRealtime() },
) : GarminCompanionTransport {

    private val appContext: Context = if (sdkOverride != null) context else context.applicationContext
    private val sdk: GarminCiqSdk = sdkOverride ?: RealGarminCiqSdk(appContext, connectType, adbPort)

    private val lock = Any()

    private val _state = MutableStateFlow<GarminTransportState>(GarminTransportState.Uninitialized)
    override val state: StateFlow<GarminTransportState> = _state.asStateFlow()

    private val _devices = MutableStateFlow<List<GarminDeviceSnapshot>>(emptyList())
    override val devices: StateFlow<List<GarminDeviceSnapshot>> = _devices.asStateFlow()

    // No replay, no queue: replay=0 so new subscribers see nothing from before they
    // arrived, and the single drop-oldest slot bounds delivery — a slow or absent
    // collector drops messages instead of accumulating a backlog.
    private val _inbound = MutableSharedFlow<GarminInboundEnvelope>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val inbound: SharedFlow<GarminInboundEnvelope> = _inbound.asSharedFlow()

    @Volatile private var ownerGeneration: Long? = null // Unique even if the caller reuses its number.
    private var attachmentSequence = 0L
    private var callerGeneration: Long? = null
    private var sdkReady = false
    private var selectedRef: String? = null
    private var deferredSelection: ((GarminDeviceSelectionResult) -> Unit)? = null

    /** Native refs with device events registered (paired unregister bookkeeping). */
    private val deviceEventsRegistered = LinkedHashMap<String, DeviceListener>()

    /** Keep registration identity as well as the UUID needed for paired unregister. */
    private val appEventsRegistered = LinkedHashMap<String, AppListener>()

    private val deviceFacts = LinkedHashMap<String, GarminDeviceSnapshot>()
    private var linkSequence = 0L

    // ---- lifecycle ----

    override fun attach(ownerGeneration: Long) {
        locked {
            // Recomposition with the same generation must not register listeners twice.
            if (callerGeneration == ownerGeneration) return
            callerGeneration = ownerGeneration
            val attachment = ++attachmentSequence
            this.ownerGeneration = attachment
            sdkReady = false
            teardownListenersLocked()
            failDeferredLocked(GarminDeviceSelectionResult.Cancelled)
            _state.value = GarminTransportState.Initializing
            if (this.ownerGeneration != attachment) return
            try {
                sdk.initialize(SdkInitListener(attachment))
            } catch (e: Exception) {
                log.w(e) { "CIQ SDK initialize failed" }
                _state.value = GarminTransportState.Error("init_failed")
            }
        }
    }

    override fun detach() {
        locked {
            ownerGeneration = null
            callerGeneration = null
            sdkReady = false
            teardownListenersLocked()
            failDeferredLocked(GarminDeviceSelectionResult.Cancelled)
        }
    }

    override fun shutdown() {
        locked {
            ownerGeneration = null
            callerGeneration = null
            teardownListenersLocked()
            failDeferredLocked(GarminDeviceSelectionResult.Cancelled)
            sdkReady = false
            _state.value = GarminTransportState.ShutDown
            try {
                sdk.shutdown()
            } catch (e: Exception) {
                log.w(e) { "CIQ SDK shutdown failed" }
            }
        }
    }

    // ---- outbound ----

    override fun send(deviceRef: String, message: Map<String, Any?>, onCompletion: (GarminSendStatus) -> Unit) {
        locked {
            val generation = ownerGeneration
            val link = deviceFacts[deviceRef]?.linkGeneration
            val deliver: (GarminSendStatus) -> Unit = { status ->
                post {
                    if (synchronized(lock) { generation == ownerGeneration && link == deviceFacts[deviceRef]?.linkGeneration }) {
                        onCompletion(status)
                    }
                }
            }
            if (generation == null || !sdkReady) {
                deliver(GarminSendStatus.TRANSPORT_ERROR)
                return
            }
            val known = deviceFacts[deviceRef]
            if (known == null && deviceRef !in deviceEventsRegistered) {
                deliver(GarminSendStatus.INVALID_TARGET)
                return
            }
            if (known?.watchAppInstalled == false) {
                deliver(GarminSendStatus.APP_NOT_INSTALLED)
                return
            }
            val appUuid = watchAppUuid()
            if (appUuid == null) {
                deliver(GarminSendStatus.APP_NOT_INSTALLED)
                return
            }
            // Device events before any send/app operation (interface contract).
            ensureDeviceRegisteredLocked(deviceRef, generation)
            ensureAppRegisteredLocked(deviceRef, generation)
            try {
                sdk.send(deviceRef, appUuid, message, object : GarminCiqSdkSendListener {
                    override fun onMessageStatus(status: String) = deliver(mapSendStatus(status))
                })
            } catch (e: Exception) {
                log.w(e) { "CIQ sendMessage failed" }
                deliver(GarminSendStatus.TRANSPORT_ERROR)
            }
        }
    }

    override fun startDeviceSelection(onComplete: (GarminDeviceSelectionResult) -> Unit) {
        val generation = locked {
            val current = ownerGeneration ?: run {
                post { onComplete(GarminDeviceSelectionResult.Failed("not_attached")) }
                return
            }
            if (!sdkReady) {
                // Wait for onSdkReady() before any query.
                failDeferredLocked(GarminDeviceSelectionResult.Cancelled)
                deferredSelection = onComplete
                return
            }
            current
        }
        runDeviceSelection(generation, onComplete)
    }

    private fun runDeviceSelection(generation: Long, onComplete: (GarminDeviceSelectionResult) -> Unit) {
        val (connected, merged) = locked {
            if (generation != ownerGeneration || !sdkReady) return
            val connected: List<GarminCiqNativeDevice>
            val merged: List<GarminCiqNativeDevice>
            try {
                connected = sdk.listConnectedDevices()
                if (generation != ownerGeneration) return
                // Latest SDK-authorized device set: connected watches first, then known.
                merged = (connected + sdk.listKnownDevices()).distinctBy { it.deviceRef }
            } catch (e: Exception) {
                log.w(e) { "CIQ device query failed" }
                post { if (generation == ownerGeneration) onComplete(GarminDeviceSelectionResult.Failed("query_failed")) }
                return
            }
            if (generation != ownerGeneration) return
            replaceAuthorizedSetLocked(merged, connected.mapTo(LinkedHashSet()) { it.deviceRef })
            registerForCachedDevicesLocked(generation)
            connected to merged
        }

        // App-install facts arrive asynchronously and update the cached snapshots.
        val appUuid = watchAppUuid()
        if (appUuid != null) {
            merged.forEach { device ->
                if (generation != ownerGeneration) return
                queryAppInstalled(device.deviceRef, appUuid, generation)
            }
        }

        val result: GarminDeviceSelectionResult = when {
            merged.isEmpty() -> GarminDeviceSelectionResult.Failed("no_devices")
            connected.size == 1 -> GarminDeviceSelectionResult.Selected(
                deviceFactsSnapshot(connected.first().deviceRef) ?: GarminDeviceSnapshot(
                    deviceRef = connected.first().deviceRef,
                    name = connected.first().name,
                    isConnected = true,
                    watchAppInstalled = null,
                ),
            )
            connected.size > 1 -> GarminDeviceSelectionResult.Failed("multiple_connected")
            merged.size == 1 -> GarminDeviceSelectionResult.Selected(
                deviceFactsSnapshot(merged.first().deviceRef) ?: GarminDeviceSnapshot(
                    deviceRef = merged.first().deviceRef,
                    name = merged.first().name,
                    isConnected = false,
                    watchAppInstalled = null,
                ),
            )
            else -> GarminDeviceSelectionResult.Failed("multiple_known")
        }
        if (result is GarminDeviceSelectionResult.Selected) {
            locked {
                if (generation != ownerGeneration) return
                selectedRef = result.device.deviceRef
                ensureAppRegisteredLocked(result.device.deviceRef, generation)
            }
        }
        post { if (generation == ownerGeneration) onComplete(result) }
    }

    // ---- inbound ----

    private fun onNativeInbound(inbound: GarminCiqNativeInbound, registration: AppListener) = post {
        fun current() = registration.generation == ownerGeneration &&
            appEventsRegistered[inbound.deviceRef] === registration &&
            deviceFacts[inbound.deviceRef]?.let { it.isConnected && it.linkGeneration == registration.link } == true
        if (!synchronized(lock) { current() }) return@post
        // Check receive status first.
        if (inbound.receiveStatus != "SUCCESS") {
            log.i { "Dropped CIQ message: receive status ${inbound.receiveStatus}" }
            return@post
        }
        // Native device/app provenance, checked BEFORE any decoding. The production
        // watch-app UUID must match the configured one on EVERY onMessageReceived.
        val expected = watchAppUuid()
        // The SDK reports the id in its normalised spelling (uppercase, no dashes), so
        // compare canonical forms rather than the configured spelling.
        if (expected != registration.appUuid || !GarminWatchAppIdentity.sameApp(registration.appUuid, inbound.appUuid)) {
            log.w { "Dropped CIQ message: app provenance mismatch (${inbound.appUuid})" }
            return@post
        }
        val receivedAt = monotonicNowMs()
        for (raw in inbound.rawMessages) {
            val decoded = decodeBoundedDictionary(raw) ?: continue
            if (!synchronized(lock) { current() }) return@post
            _inbound.tryEmit(
                GarminInboundEnvelope(
                    message = decoded,
                    deviceRef = inbound.deviceRef,
                    appUuid = inbound.appUuid,
                    receivedAtMonotonicMs = receivedAt,
                    linkGeneration = registration.link,
                ),
            )
        }
    }

    // ---- SDK listener plumbing (every callback is owner-generation stamped) ----

    private inner class SdkInitListener(private val generation: Long) : GarminCiqSdkListener {
        override fun onSdkReady() = post {
            locked {
                if (generation != ownerGeneration) return@locked
                sdkReady = true
                _state.value = GarminTransportState.Ready
                if (generation != ownerGeneration) return@locked
                registerForCachedDevicesLocked(generation)
                val pending = deferredSelection
                deferredSelection = null
                if (pending != null) {
                    // Run outside the lock; selection queries the SDK.
                    post { runDeviceSelection(generation, pending) }
                } else {
                    selectedRef?.let { ref -> post { refreshInstall(ref, generation) } }
                }
            }
        }

        override fun onInitializeError(code: String) = post {
            locked {
                if (generation != ownerGeneration) return@locked
                sdkReady = false
                _state.value = when (code) {
                    "gcm_not_installed", "gcm_upgrade_needed" -> GarminTransportState.ClientUnavailable
                    else -> GarminTransportState.Error(code)
                }
                failDeferredLocked(GarminDeviceSelectionResult.Failed(code))
            }
        }

        override fun onSdkShutDown() = post {
            locked {
                if (generation != ownerGeneration) return@locked
                ownerGeneration = null
                callerGeneration = null
                sdkReady = false
                teardownListenersLocked()
                failDeferredLocked(GarminDeviceSelectionResult.Cancelled)
                _state.value = GarminTransportState.ShutDown
            }
        }
    }

    private inner class DeviceListener(private val generation: Long, val link: Long) : GarminCiqSdkDeviceListener {
        override fun onDeviceStatusChanged(deviceRef: String, name: String, connected: Boolean) = post {
            locked {
                if (generation != ownerGeneration) return@locked
                val previous = deviceFacts[deviceRef] ?: return@locked
                if (deviceEventsRegistered[deviceRef] !== this@DeviceListener || previous.linkGeneration != link) return@locked
                val changed = connected != previous.isConnected
                deviceFacts[deviceRef] = previous.copy(
                    name = name.ifEmpty { previous.name },
                    isConnected = connected,
                    watchAppInstalled = if (changed) null else previous.watchAppInstalled,
                    linkGeneration = if (changed) ++linkSequence else previous.linkGeneration,
                )
                _devices.value = deviceFacts.values.toList()
                if (changed) {
                    ensureDeviceRegisteredLocked(deviceRef, generation)
                    if (deviceRef == selectedRef || deviceRef in appEventsRegistered) ensureAppRegisteredLocked(deviceRef, generation)
                }
                if (changed && connected) post { refreshInstall(deviceRef, generation) }
            }
        }
    }

    private inner class AppListener(val generation: Long, val link: Long, val appUuid: String) : GarminCiqSdkAppListener {
        override fun onMessageReceived(inbound: GarminCiqNativeInbound) = onNativeInbound(inbound, this)
    }

    private fun refreshInstall(deviceRef: String, generation: Long) {
        val uuid = watchAppUuid() ?: return
        queryAppInstalled(deviceRef, uuid, generation)
    }

    private fun queryAppInstalled(deviceRef: String, appUuid: String, generation: Long) {
        val link = synchronized(lock) {
            if (generation != ownerGeneration) return
            deviceFacts[deviceRef]?.linkGeneration ?: return
        }
        try {
            sdk.queryAppInfo(deviceRef, appUuid, object : GarminCiqSdkAppInfoListener {
                override fun onAppInfo(status: String) = post {
                    updateWatchAppInstalled(generation, link, appUuid, deviceRef, when (status) {
                        "installed" -> true
                        "not_installed" -> false
                        else -> null
                    })
                }

                override fun onAppNotInstalled() = post {
                    updateWatchAppInstalled(generation, link, appUuid, deviceRef, false)
                }
            })
        } catch (e: Exception) {
            log.w(e) { "CIQ application info query failed" }
        }
    }

    private fun updateWatchAppInstalled(generation: Long, link: Long, appUuid: String, deviceRef: String, installed: Boolean?) {
        locked {
            if (generation != ownerGeneration || appUuid != watchAppUuid()) return
            val previous = deviceFacts[deviceRef] ?: return
            if (link != previous.linkGeneration) return
            deviceFacts[deviceRef] = previous.copy(watchAppInstalled = installed)
            _devices.value = deviceFacts.values.toList()
        }
    }

    // ---- bookkeeping ----

    private fun registerForCachedDevicesLocked(generation: Long) {
        // Device-event registration happens before status/send/app operations.
        deviceFacts.values.forEach { snapshot ->
            ensureDeviceRegisteredLocked(snapshot.deviceRef, generation)
        }
        appEventsRegistered.keys.toList().forEach { ensureAppRegisteredLocked(it, generation) }
        selectedRef?.let { ensureAppRegisteredLocked(it, generation) }
    }

    private fun ensureDeviceRegisteredLocked(deviceRef: String, generation: Long) {
        val link = deviceFacts[deviceRef]?.linkGeneration ?: return
        if (generation != ownerGeneration || deviceEventsRegistered[deviceRef]?.link == link) return
        deviceEventsRegistered.remove(deviceRef)?.let { runCatching { sdk.unregisterDeviceEvents(deviceRef) } }
        val listener = DeviceListener(generation, link)
        try {
            sdk.registerDeviceEvents(deviceRef, listener)
            deviceEventsRegistered[deviceRef] = listener
        } catch (e: Exception) {
            log.w(e) { "registerForDeviceEvents failed for $deviceRef" }
        }
    }

    private fun ensureAppRegisteredLocked(deviceRef: String, generation: Long) {
        val link = deviceFacts[deviceRef]?.linkGeneration ?: return
        val appUuid = watchAppUuid()
        if (generation != ownerGeneration || appEventsRegistered[deviceRef]?.let { it.appUuid == appUuid && it.link == link } == true) return
        appEventsRegistered.remove(deviceRef)?.let { previous ->
            runCatching { sdk.unregisterAppEvents(deviceRef, previous.appUuid) }
        }
        if (appUuid == null) return
        val listener = AppListener(generation, link, appUuid)
        try {
            sdk.registerAppEvents(deviceRef, appUuid, listener)
            appEventsRegistered[deviceRef] = listener
        } catch (e: Exception) {
            log.w(e) { "registerForAppEvents failed for $deviceRef" }
        }
    }

    /** Paired unregister for every register performed by this generation. */
    private fun teardownListenersLocked() {
        appEventsRegistered.forEach { (deviceRef, listener) ->
            runCatching { sdk.unregisterAppEvents(deviceRef, listener.appUuid) }
        }
        appEventsRegistered.clear()
        deviceEventsRegistered.keys.forEach { deviceRef ->
            runCatching { sdk.unregisterDeviceEvents(deviceRef) }
        }
        deviceEventsRegistered.clear()
        // A detached/restarted SDK has a new link lifetime even for cached device refs.
        deviceFacts.entries.forEach { entry ->
            entry.setValue(entry.value.copy(watchAppInstalled = null, linkGeneration = ++linkSequence))
        }
        _devices.value = deviceFacts.values.toList()
    }

    /** Replace the cached authorized device set; clear native references for dropped refs. */
    private fun replaceAuthorizedSetLocked(merged: List<GarminCiqNativeDevice>, connectedRefs: Set<String>) {
        val mergedRefs = merged.mapTo(LinkedHashSet()) { it.deviceRef }
        (deviceFacts.keys - mergedRefs).forEach { dropped ->
            if (dropped in appEventsRegistered) {
                appEventsRegistered.remove(dropped)?.let { runCatching { sdk.unregisterAppEvents(dropped, it.appUuid) } }
            }
            if (dropped in deviceEventsRegistered) {
                runCatching { sdk.unregisterDeviceEvents(dropped) }
                deviceEventsRegistered.remove(dropped)
            }
        }
        val replaced = LinkedHashMap<String, GarminDeviceSnapshot>()
        merged.forEach { device ->
            val connected = device.deviceRef in connectedRefs
            val sameLink = deviceFacts[device.deviceRef]?.takeIf { it.isConnected == connected }
            replaced[device.deviceRef] = GarminDeviceSnapshot(
                deviceRef = device.deviceRef,
                name = device.name,
                isConnected = connected,
                watchAppInstalled = sameLink?.watchAppInstalled,
                linkGeneration = sameLink?.linkGeneration ?: ++linkSequence,
            )
        }
        deviceFacts.clear()
        deviceFacts.putAll(replaced)
        if (selectedRef !in mergedRefs) selectedRef = null
        _devices.value = deviceFacts.values.toList()
    }

    private fun deviceFactsSnapshot(deviceRef: String): GarminDeviceSnapshot? = synchronized(lock) {
        deviceFacts[deviceRef]
    }

    private fun failDeferredLocked(result: GarminDeviceSelectionResult) {
        val pending = deferredSelection ?: return
        deferredSelection = null
        post { pending(result) }
    }

    // Native methods can call back synchronously. Complete the outermost state
    // transition and release its monitor before dispatching those callbacks.
    private val afterUnlock = ThreadLocal<MutableList<() -> Unit>>()

    private inline fun <T> locked(block: () -> T): T {
        if (afterUnlock.get() != null) return synchronized(lock, block)
        val callbacks = mutableListOf<() -> Unit>()
        afterUnlock.set(callbacks)
        try {
            return synchronized(lock, block)
        } finally {
            afterUnlock.remove()
            callbacks.forEach { post(it) }
        }
    }

    private fun post(block: () -> Unit) {
        afterUnlock.get()?.let { callbacks -> callbacks += block; return }
        val context = kotlin.coroutines.EmptyCoroutineContext
        if (ownerDispatcher.isDispatchNeeded(context)) {
            ownerDispatcher.dispatch(context, Runnable { block() })
        } else {
            block()
        }
    }

    companion object {
        const val DEFAULT_TETHERED_ADB_PORT = 7381

        internal fun decodeBoundedDictionary(raw: Any?) = GarminProtocol.decodeNativeDictionary(raw)
    }
}

private fun mapSendStatus(nativeStatus: String): GarminSendStatus = when (nativeStatus) {
    "SUCCESS" -> GarminSendStatus.SUCCESS
    "FAILURE_INVALID_DEVICE" -> GarminSendStatus.INVALID_TARGET
    "FAILURE_DEVICE_NOT_CONNECTED" -> GarminSendStatus.NOT_CONNECTED
    else -> GarminSendStatus.TRANSPORT_ERROR
}
