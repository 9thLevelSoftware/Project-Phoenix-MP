package com.devil.phoenixproject.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PreparedHistoryCsvTest {
    @Test
    fun invalidatedAtPresentationDeletesAbandonedOutputOnce() {
        var current = true
        var deletes = 0
        val file = PreparedHistoryCsv("request.csv", present = { owns ->
            current = false // The request became stale after preparation.
            owns()
        }, discard = { deletes++ })
        assertFalse(file.shareIfCurrent { current })
        file.discardIfUnshared()
        file.discardIfUnshared()
        assertEquals(1, deletes)
    }

    @Test
    fun successfulHandoffRetainsFileAndCannotBeRepeated() {
        var presentations = 0
        val file = PreparedHistoryCsv("request.csv", present = { owns -> presentations++; owns() },
            discard = { error("recipient still needs this file") })
        assertTrue(file.shareIfCurrent { true })
        assertFalse(file.shareIfCurrent { true })
        file.discardIfUnshared()
        assertEquals(1, presentations)
    }

    @Test
    fun failedPresentationLeavesOutputAvailableForCleanup() {
        var deleted = false
        val file = PreparedHistoryCsv("request.csv", present = { error("no presenter") }, discard = { deleted = true })
        assertFailsWith<IllegalStateException> { file.shareIfCurrent { true } }
        file.discardIfUnshared()
        assertTrue(deleted)
    }
}
