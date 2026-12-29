package com.devil.phoenixproject.data.sync

import com.devil.phoenixproject.data.maintenance.TelemetryCompactionWatermark
import com.devil.phoenixproject.data.preferences.SettingsPreferencesManager
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class LostDatabaseResetTest {
    private val settings = MapSettings()
    private val secure = MapSettings()
    private val storage = PortalTokenStorage(secure)

    private suspend fun saveMarkers() {
        SettingsPreferencesManager(settings).apply {
            setExerciseCatalogSource("bundled")
            setVelocityOneRepMaxBackfillDone(true)
            setTelemetryCompactionWatermark(TelemetryCompactionWatermark(1, 2L, "session"))
        }
        storage.setPullCursor("user-a", "default", 111L)
        storage.setPullCursor("user-b", "second", 222L)
        storage.setPhasePRBackfillCheckpoint("default", 333L)
        storage.setOwnershipConflict("user-a", "refused rows")
        storage.setPushWatermark("user-a", "default", 444L)
        storage.setRoutineGroupRepairCursor("default", 0L)
    }

    @Test
    fun missingDatabaseForgetsEveryMarkerThatDescribesItsRows() = runTest {
        saveMarkers()
        val deviceId = storage.getDeviceId()

        forgetStateOfLostDatabase(databaseMissing = true, settings = settings) { secure }

        val preferences = SettingsPreferencesManager(settings)
        assertEquals("", preferences.getExerciseCatalogSource())
        assertFalse(preferences.preferencesFlow.value.velocityOneRepMaxBackfillDone)
        assertNull(preferences.telemetryCompactionWatermark())
        assertEquals(0L, storage.getPullCursor("user-a", "default"))
        assertEquals(0L, storage.getPullCursor("user-b", "second"))
        assertEquals(0L, storage.getPhasePRBackfillCheckpoint("default"))
        assertNull(storage.getOwnershipConflict("user-a"))
        // Kept: these must not be re-armed or forgotten.
        assertEquals(444L, storage.getPushWatermark("user-a", "default"))
        assertEquals(0L, storage.getRoutineGroupRepairCursor("default"))
        assertEquals(deviceId, storage.getDeviceId())
    }

    @Test
    fun presentDatabaseTouchesNothing() = runTest {
        saveMarkers()
        var keychainOpened = false

        forgetStateOfLostDatabase(databaseMissing = false, settings = settings) {
            keychainOpened = true
            secure
        }

        assertFalse(keychainOpened)
        assertEquals("bundled", SettingsPreferencesManager(settings).getExerciseCatalogSource())
        assertEquals(111L, storage.getPullCursor("user-a", "default"))
    }

    @Test
    fun failedKeychainResetIsRetriedAfterTheDatabaseExistsAgain() = runTest {
        saveMarkers()

        forgetStateOfLostDatabase(databaseMissing = true, settings = settings) { error("keychain unavailable") }
        assertEquals(111L, storage.getPullCursor("user-a", "default"))
        // The library is re-imported on that launch; a later launch must not import it again.
        SettingsPreferencesManager(settings).setExerciseCatalogSource("bundled")

        forgetStateOfLostDatabase(databaseMissing = false, settings = settings) { secure }

        assertEquals(0L, storage.getPullCursor("user-a", "default"))
        assertNotNull(SettingsPreferencesManager(settings).getExerciseCatalogSource().ifEmpty { null })

        var openedAgain = false
        forgetStateOfLostDatabase(databaseMissing = false, settings = settings) {
            openedAgain = true
            secure
        }
        assertTrue(!openedAgain, "A completed reset must not run again")
    }
}
