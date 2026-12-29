package com.devil.phoenixproject.data.sync

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals

class PortalTokenStorageLostDatabaseTest {
    @Test
    fun forgettingPullCursorsForcesAFullPullForEveryAccountAndKeepsPushState() {
        val settings = MapSettings()
        val storage = PortalTokenStorage(settings)
        storage.setPullCursor("user-a", "default", 111L)
        storage.setPullCursor("user-b", "second", 222L)
        storage.setPushWatermark("user-a", "default", 333L)

        PortalTokenStorage.forgetPullCursors(settings)

        assertEquals(0L, storage.getPullCursor("user-a", "default"))
        assertEquals(0L, storage.getPullCursor("user-b", "second"))
        assertEquals(333L, storage.getPushWatermark("user-a", "default"))
    }
}
