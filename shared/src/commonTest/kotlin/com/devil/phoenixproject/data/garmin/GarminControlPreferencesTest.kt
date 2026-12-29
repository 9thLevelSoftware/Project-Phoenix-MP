package com.devil.phoenixproject.data.garmin

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Issue #1549: watch family selection and per-family app identity. */
class GarminControlPreferencesTest {

    @Test
    fun defaultFamilyIsGarminWhenNothingStored() {
        val prefs = GarminControlPreferences(MapSettings())
        assertEquals(WatchFamily.GARMIN, prefs.watchFamily)
    }

    @Test
    fun unknownStoredFamilyReadsAsGarmin() {
        val settings = MapSettings()
        settings.putString(GarminControlPreferences.KEY_WATCH_FAMILY, "APPLE_WATCH")
        assertEquals(WatchFamily.GARMIN, GarminControlPreferences(settings).watchFamily)
    }

    @Test
    fun storedWearFamilyRoundTrips() {
        val settings = MapSettings()
        GarminControlPreferences(settings).watchFamily = WatchFamily.WEAR_OS
        assertEquals(WatchFamily.WEAR_OS, GarminControlPreferences(settings).watchFamily)
    }

    @Test
    fun garminIdentityIsBuildDefaultWhenNoOverride() {
        val prefs = GarminControlPreferences(MapSettings(), defaultWatchAppUuid = "GARMIN-APP")
        assertEquals("GARMIN-APP", prefs.watchAppUuid)
    }

    @Test
    fun wearIdentityIsPhonePackageAndIgnoresStoredGarminOverride() {
        val settings = MapSettings()
        val prefs = GarminControlPreferences(
            settings,
            defaultWatchAppUuid = "GARMIN-APP",
            wearAppId = "com.devil.phoenixproject",
        )
        prefs.watchAppUuid = "STORED-GARMIN-OVERRIDE"
        prefs.watchFamily = WatchFamily.WEAR_OS
        assertEquals("com.devil.phoenixproject", prefs.watchAppUuid)
    }

    @Test
    fun wearIdentityIsNullOutsideAndroid() {
        val prefs = GarminControlPreferences(MapSettings(), defaultWatchAppUuid = "GARMIN-APP")
        prefs.watchFamily = WatchFamily.WEAR_OS
        assertNull(prefs.watchAppUuid)
    }

    @Test
    fun forgetAssociationKeepsFamilyAndClearsControls() {
        val settings = MapSettings()
        val prefs = GarminControlPreferences(settings)
        prefs.watchFamily = WatchFamily.WEAR_OS
        prefs.enabled = true
        prefs.selectedDeviceRef = "watch-1"
        prefs.watchAppUuid = "OVERRIDE"

        prefs.forgetAssociation()

        assertEquals(WatchFamily.WEAR_OS, prefs.watchFamily)
        assertFalse(prefs.enabled)
        assertNull(prefs.selectedDeviceRef)
        assertFalse(settings.hasKey(GarminControlPreferences.KEY_WATCH_APP_UUID))
    }
}
