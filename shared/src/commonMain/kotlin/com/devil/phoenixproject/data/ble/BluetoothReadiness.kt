package com.devil.phoenixproject.data.ble

import kotlinx.coroutines.CancellationException

/** A non-prompting, point-in-time check; readiness can change immediately afterwards. */
fun interface BluetoothReadiness {
    suspend fun isReady(): Boolean
}

/** Never query the adapter until permission is already granted. */
internal class GuardedBluetoothReadiness(
    private val authorized: () -> Boolean,
    private val poweredOn: suspend () -> Boolean,
) : BluetoothReadiness {
    override suspend fun isReady(): Boolean = try {
        authorized() && poweredOn() && authorized()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
}
