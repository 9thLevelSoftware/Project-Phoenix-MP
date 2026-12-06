package com.devil.phoenixproject.data.ble

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreBluetooth.CBCentralManager
import platform.CoreBluetooth.CBCentralManagerDelegateProtocol
import platform.CoreBluetooth.CBCentralManagerOptionShowPowerAlertKey
import platform.CoreBluetooth.CBManagerAuthorizationAllowedAlways
import platform.CoreBluetooth.CBManagerStatePoweredOn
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
