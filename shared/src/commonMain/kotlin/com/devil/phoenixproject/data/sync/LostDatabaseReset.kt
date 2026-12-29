package com.devil.phoenixproject.data.sync

import co.touchlab.kermit.Logger
import com.devil.phoenixproject.data.preferences.SettingsPreferencesManager
import com.russhwolf.settings.Settings

private const val KEY_KEYCHAIN_RESET_PENDING = "lost_database_keychain_reset_pending"

/**
 * tvOS may purge Caches, and the database with it, while NSUserDefaults and the Keychain survive.
 * Forgets the saved markers that describe rows which no longer exist. Call before anything opens the
 * database: once it is recreated the loss can no longer be detected. Never throws, because an escaping
 * exception would break the Koin module initializer for the whole process.
 */
internal fun forgetStateOfLostDatabase(databaseMissing: Boolean, settings: Settings, secureSettings: () -> Settings) {
    runCatching {
        if (databaseMissing) {
            SettingsPreferencesManager.forgetDatabaseMarkers(settings)
            // Survives a Keychain failure, so the next launch retries although the database exists.
            settings.putBoolean(KEY_KEYCHAIN_RESET_PENDING, true)
        }
        if (settings.getBoolean(KEY_KEYCHAIN_RESET_PENDING, false)) {
            PortalTokenStorage.forgetDatabaseMarkers(secureSettings())
            settings.remove(KEY_KEYCHAIN_RESET_PENDING)
        }
    }.onFailure { Logger.e(it) { "Could not reset the state of a lost database; will retry" } }
}
