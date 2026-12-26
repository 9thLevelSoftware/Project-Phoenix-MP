package com.devil.phoenixproject.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.components.exercisepicker.ExerciseFilterShelf
import com.devil.phoenixproject.presentation.components.exercisepicker.ExerciseFilterPresentation
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h800dp-xhdpi")
class CompactExerciseFiltersTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun inlineHeadingsRemainAvailableAndCollapseWithoutDone() {
        rule.setContent {
            MaterialTheme {
                ExerciseFilterShelf(showFavoritesOnly = false, onToggleFavorites = {},
                    showCustomOnly = false, onToggleCustom = {}, selectedMuscles = emptySet(),
                    onToggleMuscle = {}, selectedEquipment = emptySet(), onToggleEquipment = {}, onClearAll = {},
                    filterPresentation = ExerciseFilterPresentation.CompactMenus)
            }
        }
        rule.onNodeWithText("Body part (0)").performClick()
        rule.onNodeWithText("Chest").assertExists()
        rule.onNodeWithText("Gear (0)").assertIsDisplayed()
        rule.onNodeWithText("Done").assertDoesNotExist()
        rule.onNodeWithText("Body part (0)").performClick()
        rule.onNodeWithText("Chest").assertDoesNotExist()
    }

    @Test fun defaultPresentationStillShowsPills() {
        rule.setContent {
            MaterialTheme {
                ExerciseFilterShelf(showFavoritesOnly = false, onToggleFavorites = {},
                    showCustomOnly = false, onToggleCustom = {}, selectedMuscles = emptySet(),
                    onToggleMuscle = {}, selectedEquipment = emptySet(), onToggleEquipment = {}, onClearAll = {})
            }
        }
        rule.onNodeWithText("Chest").assertExists()
        rule.onNodeWithText("Body part (0)").assertDoesNotExist()
    }

    @Test fun hiddenPresentationDoesNotShowEitherCategory() {
        rule.setContent {
            MaterialTheme {
                ExerciseFilterShelf(showFavoritesOnly = false, onToggleFavorites = {},
                    showCustomOnly = false, onToggleCustom = {}, selectedMuscles = emptySet(),
                    onToggleMuscle = {}, selectedEquipment = emptySet(), onToggleEquipment = {}, onClearAll = {},
                    showMuscleAndEquipmentFilters = false, filterPresentation = ExerciseFilterPresentation.CompactMenus)
            }
        }
        rule.onNodeWithText("Body part (0)").assertDoesNotExist()
        rule.onNodeWithText("Gear (0)").assertDoesNotExist()
        rule.onNodeWithText("Chest").assertDoesNotExist()
    }

    @Test fun gearOptionsToggleCanonicalValuesAndReopen() {
        var selected = emptySet<String>()
        rule.setContent {
            var equipment by remember { mutableStateOf(emptySet<String>()) }
            MaterialTheme {
                ExerciseFilterShelf(
                    showFavoritesOnly = false, onToggleFavorites = {},
                    showCustomOnly = false, onToggleCustom = {},
                    selectedMuscles = emptySet(), onToggleMuscle = {},
                    selectedEquipment = equipment,
                    onToggleEquipment = { equipment = if (it in equipment) equipment - it else equipment + it; selected = equipment },
                    onClearAll = { equipment = emptySet(); selected = equipment },
                    customEquipmentOverlay = mapOf("custom-id" to "Custom attachment"),
                    filterPresentation = ExerciseFilterPresentation.CompactMenus,
                )
            }
        }
        rule.onNodeWithText("Gear (0)").performClick()
        rule.onNodeWithText("Long Bar").performClick().assertIsOn()
        rule.onNodeWithText("Gear (1)").assertIsDisplayed()
        rule.onNodeWithText("Custom attachment").performScrollTo().performClick().assertIsOn()
        rule.runOnIdle { org.junit.Assert.assertEquals(setOf("Long Bar", "Custom attachment"), selected) }
        rule.onNodeWithText("Body part (0)").performClick()
        rule.onNodeWithText("Chest").assertExists()
        rule.onNodeWithText("Custom attachment").assertDoesNotExist()
        rule.onNodeWithText("Gear (2)").performClick()
        rule.onNodeWithText("Custom attachment").performScrollTo().assertIsOn()
        rule.onNodeWithText("Clear").performClick()
        rule.onNodeWithText("Gear (0)").assertExists()
    }

    @Test fun headingsKeepFullBoundsAfterChecklistScroll() {
        rule.setContent {
            MaterialTheme {
                ExerciseFilterShelf(showFavoritesOnly = false, onToggleFavorites = {},
                    showCustomOnly = false, onToggleCustom = {}, selectedMuscles = emptySet(),
                    onToggleMuscle = {}, selectedEquipment = emptySet(), onToggleEquipment = {}, onClearAll = {},
                    filterPresentation = ExerciseFilterPresentation.CompactMenus)
            }
        }
        rule.onNodeWithText("Gear (0)").performClick()
        rule.onNodeWithText("Bodyweight").performScrollTo()
        val minHeightPx = with(rule.density) { 48.dp.toPx() }
        rule.onNodeWithText("Body part (0)").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("Gear (0)").assertHeightIsAtLeast(48.dp)
        rule.runOnIdle {
            org.junit.Assert.assertTrue(rule.onNodeWithText("Body part (0)").fetchSemanticsNode().boundsInRoot.height >= minHeightPx)
            org.junit.Assert.assertTrue(rule.onNodeWithText("Gear (0)").fetchSemanticsNode().boundsInRoot.height >= minHeightPx)
        }
    }

    @Test fun selectionsRemainOpenAndSurviveCollapse() {
        rule.setContent {
            var muscles by remember { mutableStateOf(emptySet<String>()) }
            MaterialTheme {
                ExerciseFilterShelf(
                    showFavoritesOnly = false, onToggleFavorites = {},
                    showCustomOnly = false, onToggleCustom = {},
                    selectedMuscles = muscles,
                    onToggleMuscle = { muscles = if (it in muscles) muscles - it else muscles + it },
                    selectedEquipment = emptySet(), onToggleEquipment = {}, onClearAll = { muscles = emptySet() },
                    filterPresentation = ExerciseFilterPresentation.CompactMenus,
                )
            }
        }
        rule.onNodeWithText("Body part (0)").performClick()
        rule.onNodeWithText("Chest").performClick().assertIsOn()
        rule.onNodeWithText("Back").performClick().assertIsOn()
        rule.onNodeWithText("Body part (2)").performClick()
        rule.onNodeWithText("Body part (2)").performClick()
        rule.onNodeWithText("Chest").assertIsOn()
        rule.onNodeWithText("Back").assertIsOn()
    }
}
