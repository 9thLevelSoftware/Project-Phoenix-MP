package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.repository.UserProfile
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.RoutineGroup
import com.devil.phoenixproject.domain.usecase.RoutineTimeEstimator
import com.devil.phoenixproject.testutil.FakeWorkoutRepository
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveDialog
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import com.devil.phoenixproject.ui.theme.screenBackgroundBrush
import kotlin.test.assertEquals
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoutinesRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()

    @Before
    fun setUp() {
        stopKoin()
        startKoin { modules(module { single { RoutineTimeEstimator(FakeWorkoutRepository()) } }) }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    private fun routine(id: String, name: String, groupId: String? = null) = Routine(
        id = id,
        name = name,
        groupId = groupId,
        exercises = listOf("Back Squat", "Romanian Deadlift").mapIndexed { i, exercise ->
            RoutineExercise(
                id = "$id-$i",
                exercise = Exercise(id = "ex-$i", name = exercise, muscleGroup = "Legs", equipment = "BAR"),
                orderIndex = i,
                setReps = listOf(8, 8, 8),
                weightPerCableKg = 30f,
            )
        },
    )

    @Composable
    private fun Tab(routines: List<Routine>, withProfiles: Boolean = false, activeProfileId: String = "default") {
        Box(Modifier.fillMaxSize().background(screenBackgroundBrush())) {
            RoutinesTab(
                routines = routines,
                activeProfileId = activeProfileId,
                routineGroups = if (routines.isEmpty()) emptyList() else listOf(RoutineGroup(id = "ppl", name = "Push / Pull / Legs")),
                profiles = if (withProfiles) listOf(UserProfile(id = "other", name = "Sam", colorIndex = 1, createdAt = 0L, isActive = false)) else emptyList(),
                onMoveToProfile = { ids, target -> events += "moveProfile:${ids.sorted()}:$target" },
                onStartWorkout = { events += "start:${it.id}" },
                onDeleteRoutine = { events += "delete:$it" },
                onDeleteRoutines = { events += "deleteAll:${it.sorted()}" },
                onSaveRoutine = { events += "save:${it.name}" },
                onEditRoutine = { events += "edit:$it" },
                onCreateRoutine = { events += "create" },
                onImportRoutinesCsv = { events += "import" },
                onExportRoutineCsv = {},
                onMoveToGroup = { ids, group -> events += "move:${ids.sorted()}:$group" },
            )
        }
    }

    private val routines = listOf(
        routine("legs", "Leg Day A", "ppl"),
        routine("pull", "Pull Day", "ppl"),
        routine("full", "Full Body Express"),
    )

    private fun list(themeMode: ThemeMode, shot: String) {
        rule.setScreen(themeMode) { Tab(routines) }
        rule.onNodeWithText("Create New Routine").performClick()
        rule.onNodeWithContentDescription("Import routines from CSV").performClick()
        rule.onNodeWithText("Ungrouped").assertIsDisplayed()
        // Named groups start closed: heading and ungrouped row only, no child rows (#1536).
        rule.onNodeWithText("Push / Pull / Legs").assertIsDisplayed()
        rule.onNodeWithText("Leg Day A").assertDoesNotExist()
        rule.onNodeWithText("Full Body Express").assertIsDisplayed()
        rule.onNodeWithText("Push / Pull / Legs").performClick()
        rule.onNodeWithText("Leg Day A").performClick()
        rule.saveScreen(shot)
        rule.onNodeWithText("Start Workout").performClick()
        rule.onNodeWithText("Edit").performClick()
        assertEquals(listOf("create", "import", "start:legs", "edit:legs"), events)
    }

    @Test
    fun listDark() = list(ThemeMode.DARK, "routines-list-dark.png")

    @Test
    fun listLight() = list(ThemeMode.LIGHT, "routines-list-light.png")

    @Test
    fun selectionMovesActionsToTheBottomBar() {
        rule.setScreen(ThemeMode.DARK) { Tab(routines) }
        rule.onNodeWithText("Push / Pull / Legs").performClick()
        rule.onNodeWithText("Leg Day A").performTouchInput { longClick() }
        rule.onNodeWithText("Pull Day").performClick()
        rule.onNodeWithText("Create New Routine").assertDoesNotExist()
        rule.saveScreen("routines-selection-dark.png")
        rule.onNodeWithText("Move to Group").performClick()
        rule.saveDialog("routines-move-to-group.png")
        rule.onNodeWithText("Remove from Group").performClick()
        assertEquals(listOf("move:[legs, pull]:null"), events)
        rule.onNodeWithText("Create New Routine").assertIsDisplayed()
    }

    @Test
    fun duplicateAndProfilePickerUseTheDialogButtons() {
        rule.setScreen(ThemeMode.LIGHT) { Tab(routines, withProfiles = true) }
        rule.onNodeWithText("Push / Pull / Legs").performClick()
        rule.onNodeWithText("Pull Day").performTouchInput { longClick() }
        rule.onNodeWithContentDescription("Copy selected").performClick()
        rule.saveDialog("routines-duplicate-dialog.png")
        rule.onAllNodesWithText("Cancel")[1].performClick()
        rule.onNodeWithText("Move to Profile").performClick()
        rule.saveDialog("routines-profile-picker.png")
        rule.onNodeWithText("Sam").performClick()
        assertEquals(listOf("moveProfile:[pull]:other"), events)
    }

    @Test
    fun groupsStartClosedAndResetOnProfileSwitch() {
        val profileId = mutableStateOf("default")
        rule.setScreen(ThemeMode.LIGHT) { Tab(routines, activeProfileId = profileId.value) }
        rule.onNodeWithText("Leg Day A").assertDoesNotExist()
        rule.onNodeWithText("Push / Pull / Legs").performClick()
        rule.onNodeWithText("Leg Day A").assertIsDisplayed()
        rule.runOnIdle { profileId.value = "other" }
        // Same group IDs under the new profile start closed again.
        rule.onNodeWithText("Leg Day A").assertDoesNotExist()
        rule.onNodeWithText("Full Body Express").assertIsDisplayed()
        rule.saveScreen("daily-routines-profile-switch-closed.png")
    }

    /** Visual evidence states for #1536 (PNGs land in build/reports/design-realignment). */
    @Test
    fun dailyRoutinesGroupStatesForReview() {
        rule.setScreen(ThemeMode.LIGHT) { Tab(routines) }
        rule.onNodeWithText("Push / Pull / Legs").assertIsDisplayed()
        rule.saveScreen("daily-routines-fresh-closed.png")
        rule.onNodeWithText("Push / Pull / Legs").performClick()
        rule.onNodeWithText("Leg Day A").assertIsDisplayed()
        rule.saveScreen("daily-routines-one-open.png")
    }

    @Test
    fun dailyRoutinesLargeTextOneOpen() {
        rule.setScreen(ThemeMode.LIGHT, 1.3f) { Tab(routines) }
        rule.onNodeWithText("Push / Pull / Legs").performClick()
        rule.onNodeWithText("Leg Day A").assertIsDisplayed()
        rule.saveScreen("daily-routines-large-text.png")
    }

    @Test
    fun batchDeleteAsksFirst() {
        rule.setScreen(ThemeMode.LIGHT) { Tab(routines) }
        rule.onNodeWithText("Full Body Express").performTouchInput { longClick() }
        rule.saveScreen("routines-selection-light.png")
        rule.onNodeWithContentDescription("Delete selected").performClick()
        assertEquals(emptyList(), events)
        rule.onAllNodesWithText("Cancel").assertCountEquals(2)
    }

    @Test
    fun emptyKeepsBothWaysIn() {
        rule.setScreen(ThemeMode.DARK) { Tab(emptyList()) }
        rule.saveScreen("routines-empty-dark.png")
        rule.onNodeWithText("Create New Routine").performClick()
        rule.onNodeWithText("Import routines from CSV").performClick()
        assertEquals(listOf("create", "import"), events)
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun narrowGermanAtLargeText() {
        rule.setScreen(ThemeMode.DARK, 1.3f) { Tab(routines) }
        rule.onNodeWithText("Push / Pull / Legs").performClick()
        rule.onNodeWithText("Leg Day A").performClick()
        rule.saveScreen("routines-list-narrow-de.png")
        rule.onNodeWithText("Full Body Express").performTouchInput { longClick() }
        rule.saveScreen("routines-selection-narrow-de.png")
    }

    @Test
    @Config(qualifiers = "de-w360dp-h900dp-xhdpi")
    fun narrowGermanAtNormalText() {
        rule.setScreen(ThemeMode.LIGHT) { Tab(routines, withProfiles = true) }
        rule.onNodeWithText("Push / Pull / Legs").performClick()
        rule.onNodeWithText("Leg Day A").performClick()
        rule.saveScreen("routines-card-de-360.png")
        rule.onNodeWithText("Pull Day").performTouchInput { longClick() }
        rule.saveScreen("routines-selection-profiles-de-360.png")
    }
}
