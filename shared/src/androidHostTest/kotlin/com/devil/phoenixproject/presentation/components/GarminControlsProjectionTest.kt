package com.devil.phoenixproject.presentation.components

import com.devil.phoenixproject.presentation.garmin.*
import com.devil.phoenixproject.data.garmin.GarminDeviceSnapshot
import com.devil.phoenixproject.data.garmin.GarminTransportState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GarminControlsProjectionTest {
    @Test fun unmatchedNeverOffersInstallOrArm() {
        for (enabled in listOf(false, true)) for (availability in GarminAvailability.entries) {
            val connection = GarminConnectionUiState(enabled = enabled, availability = availability)
            val arm = GarminArmUiState(armed = true)
            assertEquals(GarminControlsCardState.UNAVAILABLE, garminControlsCardState(connection, arm))
            assertNull(garminStripState(connection, arm))
        }
    }

    @Test fun disabledIsUnavailableEvenWithStaleMatch() {
        val device = GarminDeviceSnapshot("watch", "Watch", true, true)
        val connection = projectGarminConnection(false, device, true, GarminTransportState.Ready, true, false, armed = true)
        assertEquals(false, connection.enabled)
        assertEquals(GarminAvailability.UNAVAILABLE, connection.availability)
        assertEquals(GarminControlsCardState.UNAVAILABLE, garminControlsCardState(connection, GarminArmUiState(armed = true)))
        assertNull(garminStripState(connection, GarminArmUiState(armed = true)))
    }

    @Test fun matchedSetupAndRecoveryCannotRenderArm() {
        fun check(prepared: Boolean, recovery: Boolean, card: GarminControlsCardState, strip: GarminStripState?) {
            val connection = projectGarminConnection(true, GarminDeviceSnapshot("watch", "Watch", true, true),
                true, GarminTransportState.Ready, prepared, recovery, armed = true)
            val arm = GarminArmUiState(armed = true)
            assertEquals(card, garminControlsCardState(connection, arm))
            assertEquals(strip, garminStripState(connection, arm))
        }
        check(false, false, GarminControlsCardState.SETUP, null)
        check(true, true, GarminControlsCardState.RECOVERY, GarminStripState.RECOVERY)
    }

    @Test fun partnerWorkoutNamesItsReasonInsteadOfOfferingArm() {
        val connection = projectGarminConnection(true, GarminDeviceSnapshot("watch", "Watch", true, true),
            true, GarminTransportState.Ready, true, false, armed = false, partnerWorkoutActive = true)
        assertEquals(GarminAvailability.CONNECTED, connection.availability)
        assertTrue(connection.partnerWorkoutActive)
        assertEquals(GarminStripState.PARTNER_WORKOUT, garminStripState(connection, GarminArmUiState()))
        assertEquals(GarminControlsCardState.CONNECTED, garminControlsCardState(connection, GarminArmUiState()))
    }
}
