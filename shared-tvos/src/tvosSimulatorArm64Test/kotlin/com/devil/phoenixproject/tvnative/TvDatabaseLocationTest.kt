package com.devil.phoenixproject.tvnative

import com.devil.phoenixproject.data.local.phoenixDatabasePath
import kotlin.test.Test
import kotlin.test.assertTrue
import platform.Foundation.NSFileManager

class TvDatabaseLocationTest {
    // A real Apple TV refuses writes to Application Support; the simulator does not.
    @Test
    fun databaseLivesInCachesBecauseAppleTvCannotWriteApplicationSupport() {
        val path = phoenixDatabasePath("location-probe.db")
        assertTrue(path.endsWith("/Library/Caches/databases/location-probe.db"), path)
        assertTrue(NSFileManager.defaultManager.fileExistsAtPath(path.substringBeforeLast('/')), path)
    }
}
