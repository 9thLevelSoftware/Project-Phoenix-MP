package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.CycleProgress
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.MissingFiveThreeOneTrainingMax
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.TrainingCycle
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.cycle.CycleErrorDialog
import com.devil.phoenixproject.presentation.components.cycle.CycleWarningsDialog
import com.devil.phoenixproject.presentation.components.cycle.TrainingCyclesEmpty
import com.devil.phoenixproject.presentation.components.cycle.TrainingCyclesList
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
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrainingCyclesRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()

    private fun day(n: Int, name: String?, routineId: String? = null, rest: Boolean = false) =
        CycleDay(id = "d$n", cycleId = "c", dayNumber = n, name = name, routineId = routineId, isRestDay = rest)

    private val days = listOf(
        day(1, null),
        day(2, "Pull", "pull"),
        day(3, "Legs", "legs"),
        day(4, "Rest", rest = true),
        day(5, "Lost", "gone"),
    )

    private val active = TrainingCycle("c", "Push / Pull / Legs", null, days, createdAt = 0L, isActive = true)
    private val other = TrainingCycle("o", "Upper / Lower", null, days.take(2), createdAt = 0L, isActive = false)

    private fun routine(id: String, name: String) = Routine(
        id = id,
        name = name,
        exercises = listOf("Back Squat", "Romanian Deadlift").mapIndexed { i, exercise ->
            RoutineExercise(
                id = "$id-$i",
                exercise = Exercise(id = "$id-e$i", name = exercise, muscleGroup = "Legs", equipment = "BAR"),
                orderIndex = i,
                setReps = listOf(8, 8, 8),
                weightPerCableKg = 20f,
            )
        },
    )

    private val routines = listOf(routine("pull", "Pull Day A"), routine("legs", "Leg Day A"))

    @Composable
    private fun Cycles(
        current: Int = 3,
        selected: Int = current,
        progressLoaded: Boolean = true,
        completedDays: Set<Int> = emptySet(),
        missing: List<String> = emptyList(),
        cycle: TrainingCycle = active,
    ) = PhoenixScreenBackground {
        TrainingCyclesList(
            cycles = listOf(cycle, other),
            activeCycleId = cycle.id,
            activeCard = cycle,
            cycleProgress = if (progressLoaded) {
                mapOf(active.id to CycleProgress.create(cycleId = active.id, currentDayNumber = current, completedDays = completedDays))
            } else {
                emptyMap()
            },
            routines = routines,
            missingTrainingMaxes = missing.map { MissingFiveThreeOneTrainingMax(it, it) },
            selectedDayNumber = selected,
            onSetTrainingMaxes = { events += "trainingMax" },
            onDaySelected = { events += "day:$it" },
            onStartWorkout = { routineId, cycleId, dayNumber -> events += "start:$routineId:$cycleId:$dayNumber" },
            onAdvanceDay = { events += "advance" },
            onJumpToDay = { events += "jump:$it" },
            onActivate = { events += "activate:${it.id}" },
            onDeactivate = { events += "deactivate" },
            onEdit = { events += "edit:$it" },
            onDelete = { events += "delete:${it.id}" },
            onCreate = { events += "create" },
        )
    }

    private fun shot(name: String, theme: ThemeMode = ThemeMode.DARK, scale: Float = 1f, content: @Composable () -> Unit) {
        rule.setScreen(theme, scale) { content() }
        rule.waitForIdle()
        rule.saveScreen("cycles-$name.png")
    }

    private fun click(text: String) = rule.onNodeWithText(text, useUnmergedTree = true).performScrollTo().performClick()

    private fun assertEvents(vararg expected: String) {
        rule.waitForIdle()
        assertEquals(expected.toList(), events)
    }

    @Test
    fun completedCurrentWorkoutOffersRepeat() {
        rule.setScreen(ThemeMode.DARK) { Cycles(completedDays = setOf(3)) }
        rule.onNodeWithText("COMPLETED • DAY 3 OF 5").assertExists()
        rule.onNodeWithContentDescription("Day 3, completed", ignoreCase = true).assertExists()
        rule.onNodeWithContentDescription("Start Workout", substring = true, ignoreCase = true).assertDoesNotExist()
        click("Repeat workout")
        assertEvents("start:legs:c:3")
    }

    @Test
    fun loadingIsNotReportedAsUpNext() {
        rule.setScreen(ThemeMode.DARK) { Cycles(progressLoaded = false) }
        rule.onNodeWithText("LOADING…", substring = true).assertExists()
        rule.onNodeWithText("UP NEXT", substring = true).assertDoesNotExist()
    }

    @Test
    fun currentWorkoutDay() {
        shot("current") { Cycles() }
        rule.onNodeWithContentDescription("Start Workout", substring = true, ignoreCase = true).performClick()
        click("Edit Cycle")
        click("Create Cycle")
        assertEvents("start:legs:c:3", "edit:c", "create")
    }

    @Test
    fun previewingAnotherDay() {
        shot("preview", ThemeMode.LIGHT) { Cycles(selected = 2) }
        click("Jump to Day 2")
        click("Start Workout")
        assertEvents("jump:2", "start:pull:c:2")
    }

    @Test
    fun currentRestDay() {
        shot("rest") { Cycles(current = 4) }
        click("Skip Rest Day")
        click("Edit Cycle")
        assertEvents("advance", "edit:c")
    }

    @Test
    fun previewingRestDay() {
        shot("rest-preview") { Cycles(selected = 4) }
        click("Jump to Day 4")
        assertEvents("jump:4")
    }

    @Test
    fun currentUnassignedDay() {
        shot("unassigned", ThemeMode.LIGHT) { Cycles(current = 1) }
        click("Assign Routine")
        assertEvents("edit:c")
    }

    @Test
    fun previewingUnassignedDay() {
        shot("unassigned-preview") { Cycles(selected = 1) }
        click("Jump to Day 1")
        assertEvents("jump:1")
    }

    @Test
    fun missingRoutineData() {
        shot("data-missing") { Cycles(current = 5) }
    }

    @Test
    fun missingCycleDayOffersEdit() {
        shot("no-day") { Cycles(selected = 9) }
        click("Edit Cycle")
        assertEvents("edit:c")
    }

    @Test
    fun startWaitsForProgress() {
        shot("loading") { Cycles(current = 1, selected = 3, progressLoaded = false) }
        rule.onNodeWithText("Jump to Day 3").assertIsNotEnabled()
        rule.onNodeWithText("Start Workout").assertIsNotEnabled()
    }

    /** With no progress loaded the card shows day 1, so each gate needs its own first day. */
    @Test
    fun currentStartWaitsForProgress() {
        val startsWithWork = active.copy(days = listOf(day(1, "Legs", "legs"), day(2, "Pull", "pull")))
        shot("loading-current") { Cycles(current = 1, progressLoaded = false, cycle = startsWithWork) }
        val start = rule.onNodeWithContentDescription("Start Workout", substring = true, ignoreCase = true)
        start.assertIsNotEnabled()
        start.performClick()
        assertEvents()
    }

    @Test
    fun skipWaitsForProgress() {
        val startsWithRest = active.copy(days = listOf(day(1, "Rest", rest = true), day(2, "Pull", "pull")))
        shot("loading-rest") { Cycles(current = 1, progressLoaded = false, cycle = startsWithRest) }
        rule.onNodeWithText("Skip Rest Day").assertIsNotEnabled()
    }

    @Test
    fun emptyOffersCreate() {
        shot("empty") { PhoenixScreenBackground { TrainingCyclesEmpty { events += "create" } } }
        rule.waitForIdle()
        rule.onNodeWithText("Create Cycle").performClick()
        assertEvents("create")
    }

    @Test
    fun warningsDialog() {
        rule.setScreen(ThemeMode.DARK) {
            CycleWarningsDialog(listOf("Landmine Press", "Zercher Squat")) { events += "dismiss" }
        }
        rule.waitForIdle()
        rule.saveDialog("cycles-warnings.png")
        rule.onNodeWithText("OK").performClick()
        assertEvents("dismiss")
    }

    @Test
    fun errorDialog() {
        rule.setScreen(ThemeMode.LIGHT) { CycleErrorDialog("Could not update cycle progress") { events += "dismiss" } }
        rule.waitForIdle()
        rule.saveDialog("cycles-error.png")
        rule.onNodeWithText("OK").performClick()
        assertEvents("dismiss")
    }

    @Test
    fun trainingMaxNotice() {
        shot("notice", ThemeMode.LIGHT) {
            Cycles(missing = listOf("Back Squat", "Bench Press", "Deadlift", "Overhead Press"))
        }
        click("Set training max")
        assertEvents("trainingMax")
    }

    @Test
    fun expandedRows() {
        rule.setScreen(ThemeMode.DARK) { Cycles() }
        click("Push / Pull / Legs")
        click("Deactivate")
        click("Edit")
        click("Delete")
        click("Upper / Lower")
        rule.waitForIdle()
        rule.saveScreen("cycles-expanded.png")
        click("Activate")
        assertEvents("deactivate", "edit:c", "delete:c", "activate:o")
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun germanNarrowLargeText() {
        rule.setScreen(ThemeMode.DARK, 1.3f) { Cycles(selected = 2, missing = listOf("Back Squat")) }
        click("Push / Pull / Legs")
        rule.waitForIdle()
        rule.saveScreen("cycles-narrow.png")
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun germanNarrow() {
        rule.setScreen(ThemeMode.LIGHT) { Cycles(selected = 2) }
        click("Push / Pull / Legs")
        rule.waitForIdle()
        rule.saveScreen("cycles-narrow-light.png")
    }
}
