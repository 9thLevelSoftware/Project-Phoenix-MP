package com.devil.phoenixproject.presentation

import com.devil.phoenixproject.testutil.readProjectFile
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Issue #893: a vertically scrollable component measured with an infinite max height throws
 * "Vertically scrollable component was measured with an infinity maximum height constraints".
 *
 * WorkoutTab gives the Rest card a bounded height, and the card scrolls its own body above a
 * pinned Skip Rest footer. `UxBetweenSetsLayoutTest` measures that hierarchy at runtime on
 * compact roots. The equipment rack card inside the Rest body keeps its own list scroll legal
 * by bounding it, which this source guard pins.
 */
class WorkoutTabRestingScrollMeasurementContractTest {

    @Test
    fun equipmentRackListScrollRemainsBounded() {
        val src = stripComments(readEquipmentRackSelectionCardSource())

        // The rack card's list scroll sits inside the Rest body scroll and is legal only
        // because heightIn(max = 260.dp) gives it a finite maxHeight. Pin the bounded pair
        // so a cleanup cannot drop the bound (crash) or the scroll (rack items unreachable).
        assertTrue(
            src.contains(".heightIn(max = 260.dp)"),
            "EquipmentRackSelectionCard.kt must keep its bounded rack list height " +
                "`.heightIn(max = 260.dp)` (issue #893 architecture review binding constraint).",
        )
        val boundIdx = src.indexOf(".heightIn(max = 260.dp)")
        val scrollIdx = src.indexOf(".verticalScroll(", boundIdx)
        assertTrue(
            scrollIdx >= 0 && scrollIdx - boundIdx < 120,
            "EquipmentRackSelectionCard.kt must keep its local rack list scroll " +
                "`.verticalScroll(rememberScrollState())` immediately after the " +
                "heightIn(max = 260.dp) bound — the bounded local scroll is what keeps rack " +
                "items reachable without a nested full-body scroll (issue #893).",
        )
    }

    /**
     * Strip line and block comments so documentation explaining the fix (which
     * necessarily mentions `verticalScroll`) does not trip the guards — same
     * technique as SetReadyScreenScrollWiringTest.
     */
    private fun stripComments(src: String): String = src
        .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
        .replace(Regex("//[^\\n]*"), "")

    private fun readEquipmentRackSelectionCardSource(): String {
        val src = readProjectFile(
            "src/commonMain/kotlin/com/devil/phoenixproject/presentation/components/EquipmentRackSelectionCard.kt",
        )
        assertNotNull(
            src,
            "Could not locate EquipmentRackSelectionCard.kt on disk (issue #893 test dependency).",
        )
        return src
    }
}
