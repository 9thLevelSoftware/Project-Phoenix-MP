package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.usecase.RoutineTimeEstimator
import com.devil.phoenixproject.testutil.FakeWorkoutRepository
import com.devil.phoenixproject.ui.theme.PhoenixTheme
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlinx.datetime.LocalDate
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w402dp-h874dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DailyRoutinesPlanUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val today = LocalDate(2026, 12, 9)
    private val squat = Exercise(id = "squat", name = "Back Squat", muscleGroup = "Legs", equipment = "BAR")

    private fun routine(id: String, name: String, exercises: Int = 6) = Routine(
        id = id,
        name = name,
        exercises = List(exercises) { RoutineExercise(id = "$id-$it", exercise = squat, orderIndex = it, weightPerCableKg = 20f) },
    )

    private val routines = listOf(
        routine("echo", "Echo Full Body Basics", 3),
        routine("dec9", "Full Body (Dec 9)", 8),
        routine("nov18", "Full Body A (Nov 18)"),
        routine("nov30", "Full Body Easy (Nov 30)"),
        routine("dec7", "Full Body Hard (Dec 7)"),
        routine("dec10", "Pull and Rope (Dec 10)", 7),
    )
    private val dates = mapOf(
        "dec9" to today,
        "nov18" to LocalDate(2026, 11, 18),
        "nov30" to LocalDate(2026, 11, 30),
        "dec7" to LocalDate(2026, 12, 7),
        "dec10" to LocalDate(2026, 12, 10),
    )

    @Before
    fun setUp() {
        startKoin { modules(module { single { RoutineTimeEstimator(FakeWorkoutRepository() as WorkoutRepository) } }) }
    }

    @After
    fun tearDown() {
        runCatching { stopKoin() }
    }

    @Test
    fun todayLeadsThenUpcomingThenCollapsedPastPlansThenLibrary() {
        val started = mutableListOf<String>()
        rule.setContent {
            PhoenixTheme(themeMode = ThemeMode.LIGHT) {
                RoutinesTab(
                    routines = routines,
                    onStartWorkout = { started += it.id },
                    onDeleteRoutine = {},
                    onDeleteRoutines = {},
                    onSaveRoutine = {},
                    onEditRoutine = {},
                    onCreateRoutine = {},
                    onImportRoutinesCsv = {},
                    scheduledDates = dates,
                    today = today,
                    loggedByDay = mapOf(LocalDate(2026, 12, 7) to listOf(LoggedWorkout("dec7", "Full Body Hard (Dec 7)"))),
                )
            }
        }

        rule.onNodeWithText("Today · Wed, Dec 9").assertIsDisplayed()
        rule.onNodeWithText("Full Body (Dec 9)").assertIsDisplayed()
        rule.onNodeWithText("Upcoming").assertIsDisplayed()
        rule.onNodeWithText("Thu, Dec 10").assertIsDisplayed()
        rule.onNodeWithText("Past plans (3)").assertIsDisplayed()
        rule.onNodeWithText("Full Body Hard (Dec 7)").assertDoesNotExist()
        saveScreenshot("daily-routines-collapsed.png")
        rule.onNodeWithText("Start workout").performClick()
        kotlin.test.assertEquals(listOf("dec9"), started)

        rule.onNodeWithText("Past plans (3)").performClick()
        rule.onNodeWithText("Full Body Hard (Dec 7)").assertExists()
        saveScreenshot("daily-routines-past-expanded.png")
        rule.onNodeWithText("Past plans (3)").performClick()

        rule.onNodeWithContentDescription("Mon, Dec 7, done").assertIsDisplayed()
        rule.onNodeWithContentDescription("Thu, Dec 10, planned").assertIsDisplayed()
        rule.onNodeWithContentDescription("Mon, Dec 7, done").performClick()
        rule.onNodeWithText("Logged: Full Body Hard (Dec 7)").assertIsDisplayed()
        rule.onNodeWithText("Mon, Dec 7").assertIsDisplayed()
        saveScreenshot("daily-routines-past-day.png")
        rule.onNodeWithText("Today").performClick()
        rule.onNodeWithText("Today · Wed, Dec 9").assertIsDisplayed()

        rule.onNodeWithContentDescription("Next week").performClick()
        rule.onNodeWithContentDescription("Mon, Dec 14, nothing planned").assertIsDisplayed()
        rule.onNodeWithText("Today").performClick()
        rule.onNodeWithContentDescription("Wed, Dec 9, planned").assertIsDisplayed()
    }

    private fun saveScreenshot(name: String) {
        val dir = File("build/reports/daily-routines").apply { mkdirs() }
        File(dir, name).outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
