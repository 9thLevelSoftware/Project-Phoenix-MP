package com.devil.phoenixproject.data.ble

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BluetoothReadinessTest {
    @Test
    fun unauthorizedNeverChecksAdapter() = runTest {
        var checked = false
        val provider = GuardedBluetoothReadiness({ false }) { checked = true; true }
        assertFalse(provider.isReady())
        assertFalse(checked)
    }

    @Test
    fun authorizedRequiresPoweredOnAdapter() = runTest {
        assertTrue(GuardedBluetoothReadiness({ true }) { true }.isReady())
        assertFalse(GuardedBluetoothReadiness({ true }) { false }.isReady())
    }

    @Test
    fun revocationDuringAdapterCheckFailsClosed() = runTest {
        var granted = true
        val provider = GuardedBluetoothReadiness({ granted }) { granted = false; true }
        assertFalse(provider.isReady())
    }

    @Test
    fun cancellationIsPropagated() = runTest {
        assertFailsWith<CancellationException> {
            GuardedBluetoothReadiness({ true }) { throw CancellationException() }.isReady()
        }
    }

    @Test
    fun failuresAreNotReady() = runTest {
        assertFalse(GuardedBluetoothReadiness({ error("unknown") }) { true }.isReady())
        assertFalse(GuardedBluetoothReadiness({ true }) { error("unknown") }.isReady())
    }
}
