package com.devil.phoenixproject.util

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RoutineEffortBackupTest {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Test
    fun oldBackupsDefaultToNoRatings() {
        val data = json.decodeFromString<BackupContent>("{}")
        assertEquals(emptyList(), data.routineEffortRatings)
    }

    @Test
    fun ratingsRoundTripAndDeletedOwnersAreFiltered() {
        val rating = RoutineEffortRatingBackup("removed", "run", 8)
        val data = BackupContent(routineEffortRatings = listOf(rating, rating.copy(profileId = "other")))
        val encoded = json.encodeToString(data)
        assertEquals(data, json.decodeFromString<BackupContent>(encoded))
        val filter = DeletedProfileBackupFilter(setOf("removed"))
        val filtered = filter.filterData(json.parseToJsonElement(encoded).jsonObject)
        assertEquals(listOf(rating.copy(profileId = "other")), json.decodeFromJsonElement(BackupContent.serializer(), filtered).routineEffortRatings)
        assertEquals(1, filter.dropped)
        assertFalse(filter.keep("routineEffortRatings", "{\"profileId\":\"removed\",\"routineSessionId\":\"run\",\"score\":8}"))
    }
}
