package com.devil.phoenixproject.presentation.garmin

import com.devil.phoenixproject.data.garmin.GarminDeviceSnapshot
import com.devil.phoenixproject.data.garmin.GarminTransportState

/** Presentation only. A native install query alone is not proof of a compatible protocol. */
internal fun projectGarminConnection(
    enabled: Boolean,
    selectedDevice: GarminDeviceSnapshot?,
    watchAppMatched: Boolean,
    transportState: GarminTransportState,
    preparedTarget: Boolean,
    recoveryRequired: Boolean,
    armed: Boolean,
    partnerWorkoutActive: Boolean = false,
    errorCode: String? = null,
): GarminConnectionUiState {
    val matched = selectedDevice?.watchAppInstalled == true && watchAppMatched
    val error = errorCode ?: (transportState as? GarminTransportState.Error)?.code
    val availability = when {
        !enabled || !matched -> GarminAvailability.UNAVAILABLE
        recoveryRequired -> GarminAvailability.RECOVERY
        error != null -> GarminAvailability.ERROR
        transportState != GarminTransportState.Ready || !selectedDevice.isConnected || !preparedTarget -> GarminAvailability.SETUP
        armed -> GarminAvailability.ARMED
        else -> GarminAvailability.CONNECTED
    }
    return GarminConnectionUiState(enabled, availability, selectedDevice?.name, matched,
        error.takeIf { availability == GarminAvailability.ERROR },
        partnerWorkoutActive = partnerWorkoutActive)
}
