package com.devil.phoenixproject.data.preferences

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RoutineEffortPreferenceTest {
    @Test
    fun missingAndUnknownValuesDefaultToAfterEachSet() {
        val settings = MapSettings()
        val store = SettingsRoutineEffortPreferenceStore(settings)
        assertEquals(RoutineEffortMode.AFTER_EACH_SET, store.read("a"))
        settings.putString("profile_a_routine_effort_mode", "UNKNOWN")
        assertEquals(RoutineEffortMode.AFTER_EACH_SET, store.read("a"))
        settings.putInt("profile_a_routine_effort_mode", 42)
        assertEquals(RoutineEffortMode.AFTER_EACH_SET, store.read("a"))
    }

    @Test
    fun preferencePersistsAndIsIsolatedByProfile() {
        val settings = MapSettings()
        val store = SettingsRoutineEffortPreferenceStore(settings)
        store.write("a", RoutineEffortMode.AT_END)
        assertEquals(RoutineEffortMode.AT_END, SettingsRoutineEffortPreferenceStore(settings).read("a"))
        assertEquals(RoutineEffortMode.AFTER_EACH_SET, store.read("b"))
        store.write("b", RoutineEffortMode.AT_END)
        store.write("a", RoutineEffortMode.AFTER_EACH_SET)
        assertEquals(RoutineEffortMode.AT_END, store.read("b"))
    }

    @Test
    fun profileCleanupRemovesOnlyThatProfilesPreference() {
        val settings = MapSettings()
        val store = SettingsRoutineEffortPreferenceStore(settings)
        store.write("a", RoutineEffortMode.AT_END)
        store.write("b", RoutineEffortMode.AT_END)
        SettingsProfileLocalSafetyStore(settings).delete("a")
        assertNull(settings.getStringOrNull("profile_a_routine_effort_mode"))
        assertEquals(RoutineEffortMode.AFTER_EACH_SET, store.read("a"))
        assertEquals(RoutineEffortMode.AT_END, store.read("b"))
    }
}
