package com.devil.phoenixproject.data.preferences

import com.russhwolf.settings.Settings

/** Device-local preference; it is not part of profile sync or backups. */
enum class RoutineEffortMode {
    AFTER_EACH_SET,
    AT_END,
}

class SettingsRoutineEffortPreferenceStore(private val settings: Settings) {
    fun read(profileId: String): RoutineEffortMode {
        val stored = try {
            settings.getStringOrNull(key(profileId))
        } catch (_: ClassCastException) {
            null // Android SharedPreferences throws when a stored value has the wrong type.
        }
        return RoutineEffortMode.entries.find { it.name == stored } ?: RoutineEffortMode.AFTER_EACH_SET
    }

    fun write(profileId: String, mode: RoutineEffortMode) {
        settings.putString(key(profileId), mode.name)
    }

    fun delete(profileId: String) {
        settings.remove(key(profileId))
    }

    private fun key(profileId: String) = "profile_${profileId}_routine_effort_mode"
}
