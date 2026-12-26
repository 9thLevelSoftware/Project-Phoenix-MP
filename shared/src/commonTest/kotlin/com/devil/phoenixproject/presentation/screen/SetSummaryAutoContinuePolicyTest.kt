package com.devil.phoenixproject.presentation.screen

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Summary timing is independent of whether the destination is a final held rest. */
internal class SetSummaryAutoContinuePolicyTest {

    @Test
    fun `timed terminal summary continues to rest while manual stays on summary`() {
        for (summarySeconds in listOf(-1, 0, 5, 10, 30)) {
            kotlin.test.assertEquals(
                summarySeconds > 0,
                shouldAutoContinueSetSummary(
                    autoplayEnabled = true,
                    summaryCountdownSeconds = summarySeconds,
                    isHistoryView = false,
                    holdAutoContinue = false,
                ),
                "summary must honor the timed preference (summaryCountdownSeconds=$summarySeconds)",
            )
        }
    }

    @Test
    fun `intermediate summary keeps its per-preference behaviour`() {
        assertTrue(
            shouldAutoContinueSetSummary(
                autoplayEnabled = true,
                summaryCountdownSeconds = 5,
                isHistoryView = false,
                holdAutoContinue = false,
            ),
            "a timed intermediate summary must still auto-continue",
        )
        assertFalse(
            shouldAutoContinueSetSummary(
                autoplayEnabled = true,
                summaryCountdownSeconds = -1,
                isHistoryView = false,
                holdAutoContinue = false,
            ),
            "Automatic (-1) never drives the Compose countdown",
        )
        assertFalse(
            shouldAutoContinueSetSummary(
                autoplayEnabled = true,
                summaryCountdownSeconds = 0,
                isHistoryView = false,
                holdAutoContinue = false,
            ),
            "Manual (0) never drives the Compose countdown",
        )
    }

    @Test
    fun `existing hold history and autoplay gates are unchanged`() {
        assertFalse(
            shouldAutoContinueSetSummary(
                autoplayEnabled = true,
                summaryCountdownSeconds = 5,
                isHistoryView = false,
                holdAutoContinue = true,
            ),
            "the cooldown hold must still stop the countdown",
        )
        assertFalse(
            shouldAutoContinueSetSummary(
                autoplayEnabled = true,
                summaryCountdownSeconds = 5,
                isHistoryView = true,
                holdAutoContinue = false,
            ),
            "history view must never auto-continue",
        )
        assertFalse(
            shouldAutoContinueSetSummary(
                autoplayEnabled = false,
                summaryCountdownSeconds = 5,
                isHistoryView = false,
                holdAutoContinue = false,
            ),
            "autoplay-off must never auto-continue",
        )
    }
}
