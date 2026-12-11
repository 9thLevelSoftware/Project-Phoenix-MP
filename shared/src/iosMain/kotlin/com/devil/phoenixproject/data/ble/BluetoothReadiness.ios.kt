package com.devil.phoenixproject.data.ble

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreBluetooth.CBCentralManager
import platform.CoreBluetooth.CBCentralManagerDelegateProtocol
import platform.CoreBluetooth.CBCentralManagerOptionShowPowerAlertKey
import platform.CoreBluetooth.CBManagerAuthorizationAllowedAlways
import platform.CoreBluetooth.CBManagerState
import platform.CoreBluetooth.CBManagerStatePoweredOff
import platform.CoreBluetooth.CBManagerStatePoweredOn
import platform.CoreBluetooth.CBManagerStateResetting
import platform.CoreBluetooth.CBManagerStateUnauthorized
import platform.CoreBluetooth.CBManagerStateUnsupported
import platform.Foundation.NSNumber
import platform.darwin.NSObject
import kotlin.coroutines.resume

@OptIn(ExperimentalForeignApi::class)
internal fun iosBluetoothReadiness(): BluetoothReadiness = GuardedBluetoothReadiness(
    authorized = { CBCentralManager.authorization == CBManagerAuthorizationAllowedAlways },
    poweredOn = {
        withContext(Dispatchers.Main) {
            // Recheck immediately before construction; an undetermined authorization can prompt.
            if (CBCentralManager.authorization != CBManagerAuthorizationAllowedAlways) {
                false
            } else {
                withTimeoutOrNull(2_000) {
                    suspendCancellableCoroutine { continuation ->
                        val delegate = object : NSObject(), CBCentralManagerDelegateProtocol {
                            override fun centralManagerDidUpdateState(central: CBCentralManager) {
                                if (continuation.isActive) {
                                    central.delegate = null
                                    continuation.resume(central.state == CBManagerStatePoweredOn)
                                }
                            }
                        }
                        val central = CBCentralManager(
                            delegate = delegate,
                            queue = null,
                            options = mapOf(CBCentralManagerOptionShowPowerAlertKey to NSNumber(bool = false)),
                        )
                        // Retain both objects while waiting for CoreBluetooth.
                        continuation.invokeOnCancellation {
                            central.delegate = null
                            delegate.hashCode()
                        }
                    }
                } ?: false
            }
        }
    },
)

/**
 * Issue #1490: CoreBluetooth power-state names for the Settings log export. A system-wide
 * Bluetooth reset reaches every central, so this separate one sees what the trainer's does.
 * Emits nothing unless already authorized: creating a central earlier could prompt.
 */
@OptIn(ExperimentalForeignApi::class)
internal fun iosBluetoothStates(): Flow<String> = flow {
    if (CBCentralManager.authorization != CBManagerAuthorizationAllowedAlways) return@flow
    emitAll(
        callbackFlow {
            val delegate = object : NSObject(), CBCentralManagerDelegateProtocol {
                override fun centralManagerDidUpdateState(central: CBCentralManager) {
                    trySend(bluetoothStateName(central.state))
                }
            }
            val central = CBCentralManager(
                delegate = delegate,
                queue = null,
                options = mapOf(CBCentralManagerOptionShowPowerAlertKey to NSNumber(bool = false)),
            )
            // Retain both objects while collected; the delegate property is weak.
            awaitClose {
                central.delegate = null
                delegate.hashCode()
            }
        },
    )
}.flowOn(Dispatchers.Main)

private fun bluetoothStateName(state: CBManagerState): String = when (state) {
    CBManagerStatePoweredOn -> "poweredOn"
    CBManagerStatePoweredOff -> "poweredOff"
    CBManagerStateResetting -> "resetting"
    CBManagerStateUnauthorized -> "unauthorized"
    CBManagerStateUnsupported -> "unsupported"
    else -> "unknown"
}
