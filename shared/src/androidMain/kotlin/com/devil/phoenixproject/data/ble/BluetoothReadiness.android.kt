package com.devil.phoenixproject.data.ble

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.devil.phoenixproject.presentation.components.BlePermissionPolicy

internal fun androidBluetoothReadiness(context: Context): BluetoothReadiness =
    GuardedBluetoothReadiness(
        authorized = {
            BlePermissionPolicy.requiredPermissions(Build.VERSION.SDK_INT).all {
                context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
            }
        },
        poweredOn = {
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            manager?.adapter?.isEnabled == true
        },
    )
