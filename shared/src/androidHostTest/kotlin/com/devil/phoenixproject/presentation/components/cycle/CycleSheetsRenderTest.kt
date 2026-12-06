package com.devil.phoenixproject.presentation.components.cycle

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.CycleProgression
import com.devil.phoenixproject.domain.model.CycleTemplate
import com.devil.phoenixproject.domain.model.CycleTemplates
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CycleSheetsRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()
    private var saved: CycleProgression? = null

    private fun show(theme: ThemeMode = ThemeMode.DARK, fontScale: Float = 1f, content: @Composable () -> Unit) {
        rule.setScreen(theme, fontScale) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) { content() }
        }
    }

    private fun routine(id: String, name: String, vararg exercises: String) = Routine(
        id = id,
        name = name,
        exercises = exercises.mapIndexed { index, exercise ->
            RoutineExercise(
                id = "$id-$index",
                exercise = Exercise(id = exercise, name = exercise, muscleGroup = "Chest"),
                orderIndex = index,
                weightPerCableKg = 20f,
            )
        },
    )

    private fun addDay(editing: Boolean, empty: Boolean = false): @Composable () -> Unit = {
        AddDayContent(
            routines = if (empty) {
                emptyList()
            } else {
                listOf(
                    routine("a", "Push Day A", "Bench Press", "Shoulder Press", "Triceps Pushdown", "Chest Fly"),
                    routine("b", "Pull Day A", "Lat Pulldown", "Bicep Curl"),
                )
            },
            recentRoutineIds = if (empty) emptyList() else listOf("a"),
            onSelectRoutine = { events += "select:${it.id}" },
            onAddRestDay = { events += "rest" },
            onDismiss = { events += "dismiss" },
            onEditExercises = if (editing) {
                { events += "edit" }
            } else {
                null
            },
        )
    }

    @Test
    fun addDayDark() {
        show(content = addDay(editing = true))
        rule.saveScreen("cycle-add-day-dark.png")
        rule.onNodeWithText("Edit Exercises", ignoreCase = true).performClick()
        rule.onNodeWithText("Pull Day A").performClick()
        assertEquals(listOf("edit", "dismiss", "select:b", "dismiss"), events)
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun addDayGermanNarrowLargeText() {
        show(fontScale = 1.3f, content = addDay(editing = true))
        rule.saveScreen("cycle-add-day-narrow-de.png")
    }

    @Test
    fun addDayEmptyLight() {
        show(theme = ThemeMode.LIGHT, content = addDay(editing = false, empty = true))
        rule.onNodeWithText("Rest Day", substring = true, ignoreCase = true).performClick()
        assertEquals(listOf("rest", "dismiss"), events)
        rule.saveScreen("cycle-add-day-empty-light.png")
    }

    @Test
    fun addDayLight() {
        show(theme = ThemeMode.LIGHT, content = addDay(editing = true))
        rule.saveScreen("cycle-add-day-light.png")
    }

    @Test
    fun creationLight() {
        show(theme = ThemeMode.LIGHT) { CycleCreationContent({}, {}, {}) }
        rule.saveScreen("cycle-create-light.png")
    }

    @Test
    @Config(qualifiers = "w412dp-h900dp-xhdpi")
    fun previewLight() {
        show(theme = ThemeMode.LIGHT, content = preview(CycleTemplates.all().first()))
        rule.saveScreen("cycle-preview-light.png")
    }

    private fun progression(): @Composable () -> Unit = {
        ProgressionSettingsContent(
            progression = CycleProgression(cycleId = "c", frequencyCycles = 2, weightIncreasePercent = 2.5f),
            currentRotation = 3,
            onSave = { saved = it },
            onDismiss = { events += "dismiss" },
        )
    }

    @Test
    fun progressionDark() {
        show(content = progression())
        rule.saveScreen("cycle-progression-dark.png")
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun progressionGermanNarrowLargeText() {
        show(fontScale = 1.3f, content = progression())
        rule.saveScreen("cycle-progression-narrow-de.png")
    }

    @Test
    fun progressionRowsToggleAndApply() {
        show(theme = ThemeMode.LIGHT, content = progression())
        rule.onNodeWithText("Increase weight by").assertIsOn().performClick()
        rule.onNodeWithText("Increase weight by").assertIsOff()
        rule.onNodeWithText("Increase eccentric load by").performClick()
        rule.saveScreen("cycle-progression-light.png")
        rule.onNodeWithText("Apply").performScrollTo().performClick()
        assertNull(saved?.weightIncreasePercent)
        assertEquals(5, saved?.eccentricLoadIncreasePercent)
        assertEquals(listOf("dismiss"), events)
    }

    @Test
    fun creationDark() {
        show { CycleCreationContent({ events += "template:${it.id}" }, { events += "custom" }, {}) }
        rule.saveScreen("cycle-create-dark.png")
        rule.onNodeWithText("Create Custom Cycle", ignoreCase = true).performScrollTo().performClick()
        assertEquals(listOf("custom"), events)
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun creationGermanNarrowLargeText() {
        show(fontScale = 1.3f) { CycleCreationContent({}, {}, {}) }
        rule.saveScreen("cycle-create-narrow-de.png")
    }

    private fun preview(template: CycleTemplate): @Composable () -> Unit = {
        TemplatePreviewEditSheet(
            template = template,
            exerciseRepository = FakeExerciseRepository(),
            onContinue = { events += "continue:${it.days.first { day -> !day.isRestDay }.routine!!.exercises.size}" },
            onCancel = { events += "back" },
        )
    }

    @Test
    @Config(qualifiers = "w412dp-h900dp-xhdpi")
    fun previewDarkEditsAndContinues() {
        val template = CycleTemplates.all().first()
        val count = template.days.first { !it.isRestDay }.routine!!.exercises.size
        show(content = preview(template))
        rule.saveScreen("cycle-preview-dark.png")
        rule.onAllNodesWithContentDescription("Remove exercise").onFirst().performClick()
        rule.onNodeWithText("Continue").performClick()
        rule.onNodeWithText("Back").performClick()
        assertEquals(listOf("continue:${count - 1}", "back"), events)
    }

    @Test
    @Config(qualifiers = "de-w360dp-h900dp-xhdpi")
    fun previewGermanNarrowLargeText() {
        show(fontScale = 1.3f, content = preview(CycleTemplates.all().first { it.requiresOneRepMax }))
        rule.saveScreen("cycle-preview-narrow-de.png")
    }
}
