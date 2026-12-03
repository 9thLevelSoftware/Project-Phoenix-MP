package com.devil.phoenixproject.presentation.components

import com.devil.phoenixproject.presentation.viewmodel.RoutineCsvImportUiState
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.csv.RoutineCsvPlannedRoutine
import com.devil.phoenixproject.domain.csv.RoutineCsvImportPlan
import com.devil.phoenixproject.domain.csv.RoutineCsvImportMode
import com.devil.phoenixproject.domain.csv.RoutineCsvImportAction
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.repository.RoutineRecoveryExercisePreview
import com.devil.phoenixproject.data.repository.RoutineRecoveryItem
import com.devil.phoenixproject.data.repository.RoutineRecoverySetPreview
import com.devil.phoenixproject.domain.model.RoutineModifierType
import com.devil.phoenixproject.domain.model.Superset
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveDialog
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoutineDialogsRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()

    @Test
    fun modifierPicksAPercentAndStarts() {
        rule.setScreen(ThemeMode.DARK, 1f) {
            RoutineModifierDialog(
                type = RoutineModifierType.ACTIVE_RECOVERY,
                onDismiss = { events += "dismiss" },
                onConfirm = { events += "start:${it.percent}" },
            )
        }
        rule.onNodeWithText("60%").performClick()
        rule.onNodeWithText("60%").assertIsSelected()
        rule.saveDialog("routine-modifier-dark.png")
        rule.onNodeWithText("Start").performClick()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("start:60", "dismiss"), events)
    }

    @Test
    fun restTimeSelectsAChip() {
        rule.setScreen(ThemeMode.LIGHT, 1f) {
            RestTimePickerDialog(currentRestSeconds = 30, onSelect = { events += "rest:$it" }, onDismiss = {})
        }
        rule.onNodeWithText("30s").assertIsSelected()
        rule.saveDialog("routine-rest-light.png")
        rule.onNodeWithText("15s").performClick()
        assertEquals(listOf("rest:15"), events)
    }

    private fun showSupersets(theme: ThemeMode) {
        val supersets = listOf(
            Superset(id = "a", routineId = "r", name = "Superset A", colorIndex = 0, orderIndex = 0),
            Superset(id = "b", routineId = "r", name = "Superset B", colorIndex = 1, orderIndex = 1),
        )
        rule.setScreen(theme, 1f) {
            SupersetPickerDialog(
                existingSupersets = supersets,
                onCreateNew = { events += "new" },
                onSelectExisting = { events += "existing:${it.id}" },
                onDismiss = {},
            )
        }
    }

    @Test
    fun supersetChoices() {
        showSupersets(ThemeMode.DARK)
        rule.saveDialog("routine-superset-dark.png")
        rule.onNodeWithText("Superset B").performClick()
        rule.onNodeWithText("Create New Superset", substring = true).performClick()
        assertEquals(listOf("existing:b", "new"), events)
    }

    @Test
    fun supersetChoicesLight() {
        showSupersets(ThemeMode.LIGHT)
        rule.saveDialog("routine-superset-light.png")
    }

    @Test
    fun dateRangeNeedsWorkoutsToExport() {
        rule.setScreen(ThemeMode.DARK, 1f) {
            DateRangePickerDialog(
                onDateRangeSelected = { start, _ -> events += "export:${start != null}" },
                onDismiss = {},
                filterRecordCount = { start, _ -> if (start == null) 12 else 0 },
            )
        }
        rule.onNodeWithText("All Time").assertIsSelected()
        rule.saveDialog("routine-date-range-dark.png")
        rule.onNodeWithText("Export").performClick()
        rule.onNodeWithText("Last 7 Days").performClick()
        rule.onNodeWithText("Export").assertIsNotEnabled()
        assertEquals(listOf("export:false"), events)
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun dateRangeGermanNarrowLargeText() {
        rule.setScreen(ThemeMode.DARK, 1.3f) {
            DateRangePickerDialog(onDateRangeSelected = { _, _ -> }, onDismiss = {}, filterRecordCount = { _, _ -> 3 })
        }
        rule.saveDialog("routine-date-range-narrow-de.png")
    }

    private val recoveries = listOf(
        RoutineRecoveryItem(
            recoveryId = "one",
            graphIndex = 0,
            reason = "alias_coalesce",
            routineName = "Leg Day A",
            exercises = listOf(
                RoutineRecoveryExercisePreview(
                    exerciseName = "Squat",
                    setReps = "8, 8, 8",
                    plannedSets = listOf(
                        RoutineRecoverySetPreview(setNumber = 1L, setType = "STANDARD", targetReps = 8L, targetWeightKg = 30.0),
                    ),
                ),
            ),
        ),
        RoutineRecoveryItem(
            recoveryId = "two",
            graphIndex = 0,
            reason = "server",
            routineName = "Travel Workout",
            exercises = emptyList(),
        ),
    )

    private fun showRecovery(theme: ThemeMode, fontScale: Float = 1f) {
        rule.setScreen(theme, fontScale) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                RoutineRecoveryList(
                    items = recoveries,
                    expandedKey = "one#0",
                    restoredKeys = setOf("two#0"),
                    weightUnit = WeightUnit.KG,
                    onTogglePreview = { events += "toggle:$it" },
                    onRestore = { _, key -> events += "restore:$key" },
                    onClose = {},
                )
            }
        }
    }

    @Test
    fun recoveryListTogglesAndRestores() {
        showRecovery(ThemeMode.DARK)
        rule.saveScreen("routine-recovery-dark.png")
        rule.onNodeWithText("Hide preview", ignoreCase = true).performClick()
        rule.onNodeWithText("Restore as copy", ignoreCase = true).performClick()
        rule.onNodeWithText("Restored").assertIsNotEnabled()
        assertEquals(listOf("toggle:one#0", "restore:one#0"), events)
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun recoveryListGermanNarrowLargeText() {
        showRecovery(ThemeMode.LIGHT, 1.3f)
        rule.saveScreen("routine-recovery-narrow-de.png")
    }
    private fun showCsvPreview(theme: ThemeMode, committing: Boolean) {
        val plan = RoutineCsvImportPlan(
            mode = RoutineCsvImportMode.CREATE_COPIES,
            routines = listOf(
                RoutineCsvPlannedRoutine(
                    name = "Push Day",
                    action = RoutineCsvImportAction.COPY,
                    exerciseCount = 4,
                    setCount = 12,
                    modes = listOf("Old School"),
                    groupName = "Strength",
                ),
            ),
            issues = emptyList(),
            hasMatches = true,
            newGroups = emptyList(),
            writes = listOf(Routine(id = "r", name = "Push Day", exercises = emptyList())),
            overwriteRoutineIds = emptySet(),
        )
        rule.setScreen(theme, 1f) {
            RoutineCsvImportDialog(
                state = RoutineCsvImportUiState.Preview(plan = plan, committing = committing, commitFailed = !committing),
                onSelectMode = { events += "mode:$it" },
                onConfirm = { events += "import" },
                onDismiss = { events += "dismiss" },
            )
        }
    }

    @Test
    fun csvPreviewImportsAndSwitchesMode() {
        showCsvPreview(ThemeMode.LIGHT, committing = false)
        rule.saveDialog("routine-csv-preview-light.png")
        rule.onNodeWithText("replace", substring = true, ignoreCase = true).performClick()
        rule.onNodeWithText("Import").performClick()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("mode:OVERWRITE_MATCHING", "import", "dismiss"), events)
    }

    @Test
    fun csvPreviewLocksWhileImporting() {
        rule.mainClock.autoAdvance = false
        showCsvPreview(ThemeMode.DARK, committing = true)
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Cancel").assertIsNotEnabled()
    }
}
