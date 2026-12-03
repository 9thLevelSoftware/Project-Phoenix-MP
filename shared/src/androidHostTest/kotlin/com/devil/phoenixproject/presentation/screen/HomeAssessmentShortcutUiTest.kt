package com.devil.phoenixproject.presentation.screen

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeAssessmentShortcutUiTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun shortcutTracksReadyProfileAndPassesCurrentOwner() {
        var profileId by mutableStateOf<String?>(null)
        val opened = mutableListOf<String>()
        rule.setContent {
            MaterialTheme {
                HomeAssessmentShortcut(profileId) { opened.add(it) }
            }
        }
        val shortcut = rule.onNodeWithContentDescription("Open Strength Assessment picker")
        shortcut.assertIsNotEnabled()
        rule.runOnIdle { profileId = "athlete-A" }
        shortcut.assertIsEnabled().performClick()
        rule.runOnIdle { profileId = "athlete-B" }
        shortcut.assertIsEnabled().performClick()
        rule.runOnIdle { profileId = null }
        shortcut.assertIsNotEnabled()
        assertEquals(listOf("athlete-A", "athlete-B"), opened)
    }
}
