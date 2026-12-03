package com.devil.phoenixproject.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.Superset
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveDialog
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import sh.calvin.reorderable.ReorderableColumn
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoutineEditorRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()

    private fun exercise(name: String) = RoutineExercise(
        id = name,
        exercise = Exercise(name = name, muscleGroup = "Legs", equipment = "BAR"),
        orderIndex = 0,
        setReps = listOf(8, 8, 8),
        weightPerCableKg = 30f,
    )

    @Composable
    private fun Editor() {
        PhoenixScreenBackground {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RoutineEditorNameRow(
                    name = "Leg Day A",
                    onNameChange = {},
                    canSave = true,
                    onSave = { events += "save" },
                    canAdjustWeights = true,
                    onAdjustAllWeights = { events += "adjustAll" },
                )
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExerciseRowWithConnector(
                        exercise = exercise("Squat"),
                        elevation = 0.dp,
                        weightUnit = WeightUnit.KG,
                        kgToDisplay = { kg, _ -> kg },
                        onClick = { events += "edit" },
                        onMenuClick = { events += "menu" },
                        dragModifier = Modifier,
                    )
                    SupersetContainer(colorIndex = 0) {
                        SupersetHeader(
                            superset = Superset(id = "s", routineId = "r", name = "Superset A", orderIndex = 1, restBetweenSeconds = 30, exercises = listOf(exercise("Leg Press"), exercise("Leg Curl"))),
                            onRename = { events += "rename" },
                            onChangeColor = {},
                            onAddExercise = {},
                            onCopy = {},
                            onDelete = {},
                            onEditRestTime = { events += "rest" },
                        )
                        // Arranged as the screen arranges it.
                        ReorderableColumn(
                            list = listOf("Leg Press", "Leg Curl"),
                            onSettle = { _, _ -> },
                            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
                        ) { _, name, _ ->
                            ReorderableItem {
                                ExerciseRowInSuperset(
                                    exercise = exercise(name),
                                    supersetRestSeconds = 30,
                                    weightUnit = WeightUnit.KG,
                                    kgToDisplay = { kg, _ -> kg },
                                    isSelectionMode = false,
                                    isSelected = false,
                                    onClick = {},
                                    onLongPress = {},
                                    onSelectionToggle = {},
                                    onRestClick = {},
                                    dragHandle = { EditorDragHandle("handle", Modifier.draggableHandle()) },
                                )
                            }
                        }
                    }
                    LazyColumn(Modifier.fillMaxWidth().height(64.dp)) {
                        routineEditorAddExercise(selecting = false) { events += "add" }
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().height(1.dp)) {
                    routineEditorAddExercise(selecting = true) {}
                }
                RoutineEditorSelectionHeader(count = 2, onCancel = { events += "cancel" })
                Column(Modifier.padding(horizontal = 20.dp)) {
                    ExerciseRowWithConnector(
                        exercise = exercise("Calf Raise"),
                        elevation = 0.dp,
                        weightUnit = WeightUnit.KG,
                        kgToDisplay = { kg, _ -> kg },
                        onClick = {},
                        onMenuClick = {},
                        dragModifier = Modifier,
                        isSelectionMode = true,
                        isSelected = true,
                        onSelectionToggle = { events += "toggle" },
                    )
                }
                SelectionActionBar(
                    visible = true,
                    selectedCount = 2,
                    canAddToSuperset = true,
                    canRemoveFromSuperset = true,
                    hasExistingSupersets = true,
                    onCopy = { events += "copy" },
                    onDelete = { events += "delete" },
                    onAddToSuperset = { events += "superset" },
                    onRemoveFromSuperset = { events += "unlink" },
                    onBulkWeightAdjust = { events += "weights" },
                )
            }
        }
    }

    @Test
    fun movedControlsStillAct() {
        rule.setScreen(ThemeMode.DARK) { Editor() }
        rule.saveScreen("routine-editor-dark.png")
        rule.onNodeWithText("Save").performClick()
        rule.onNodeWithContentDescription("More actions").performClick()
        rule.onNodeWithText("Adjust All Weights").performClick()
        rule.onAllNodesWithContentDescription("Menu")[0].performClick()
        rule.onAllNodesWithText("Add Exercise").assertCountEquals(1)
        rule.onNodeWithText("Add Exercise").performClick()
        rule.onNodeWithContentDescription("Cancel selection").performClick()
        listOf("Add to Superset", "Remove from superset", "Adjust weights", "Copy selected", "Delete selected")
            .forEach { rule.onNodeWithContentDescription(it).performClick() }
        rule.onNodeWithText("SUPERSET A", useUnmergedTree = true).performClick()
        rule.onNodeWithText("30s rest", useUnmergedTree = true).performClick()
        rule.onNodeWithText("Squat").performClick()
        rule.onNodeWithText("Calf Raise").performClick()
        assertEquals(
            listOf("save", "adjustAll", "menu", "add", "cancel", "superset", "unlink", "weights", "copy", "delete", "rename", "rest", "edit", "toggle"),
            events,
        )
    }

    @Test
    fun emptyRoutine() {
        rule.setScreen(ThemeMode.DARK) {
            PhoenixScreenBackground {
                LazyColumn(Modifier.padding(horizontal = 20.dp)) {
                    item { RoutineEditorEmptyPrompt() }
                    routineEditorAddExercise(selecting = false) {}
                }
            }
        }
        rule.onNodeWithText("Add your first exercise.").assertExists()
        rule.saveScreen("routine-editor-empty.png")
    }

    @Test
    fun renameDialogDark() = dialog(ThemeMode.DARK, "routine-editor-rename-dark.png") {
        RenameSupersetDialog(name = "Superset A", onNameChange = {}, onConfirm = {}, onDismiss = {})
    }

    @Test
    fun renameDialogLight() = dialog(ThemeMode.LIGHT, "routine-editor-rename-light.png") {
        RenameSupersetDialog(name = "Superset A", onNameChange = {}, onConfirm = {}, onDismiss = {})
    }

    @Test
    fun colorDialogDark() = dialog(ThemeMode.DARK, "routine-editor-color-dark.png") {
        SupersetColorDialog(selectedIndex = 0, onSelect = {}, onDismiss = {})
    }

    @Test
    fun colorDialogLight() = dialog(ThemeMode.LIGHT, "routine-editor-color-light.png") {
        SupersetColorDialog(selectedIndex = 0, onSelect = {}, onDismiss = {})
    }

    private fun dialog(themeMode: ThemeMode, shot: String, content: @Composable () -> Unit) {
        rule.setScreen(themeMode) { content() }
        rule.saveDialog(shot)
    }

    private fun nameRow(shot: String) {
        rule.setScreen(ThemeMode.DARK) {
            PhoenixScreenBackground {
                RoutineEditorNameRow("Montag Oberkörper", {}, true, {}, true, {})
            }
        }
        rule.saveScreen(shot)
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun nameRowGermanNarrow() = nameRow("routine-editor-name-de.png")

    @Test
    @Config(qualifiers = "de-w393dp-h800dp-xhdpi")
    fun nameRowGermanMidWidth() = nameRow("routine-editor-name-de-393.png")

    @Test
    @Config(qualifiers = "de-w375dp-h800dp-xhdpi")
    fun nameRowGermanSmallerWidth() = nameRow("routine-editor-name-de-375.png")

    @Test
    @Config(qualifiers = "fr-$RENDER_NARROW")
    fun nameRowFrenchNarrow() = nameRow("routine-editor-name-fr.png")

    @Test
    fun light() {
        rule.setScreen(ThemeMode.LIGHT) { Editor() }
        rule.saveScreen("routine-editor-light.png")
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun germanAtLargeText() {
        rule.setScreen(ThemeMode.DARK, 1.3f) { Editor() }
        rule.saveScreen("routine-editor-narrow.png")
    }
}
