package com.devil.phoenixproject.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.CycleDay
import com.devil.phoenixproject.domain.model.CycleProgress
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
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
class DayStripNavigatorRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()

    private fun day(n: Int, rest: Boolean = false) =
        CycleDay(id = "d$n", cycleId = "c", dayNumber = n, name = null, routineId = null, isRestDay = rest)

    private val days = listOf(day(1), day(2), day(3), day(4), day(5, rest = true), day(6, rest = true))

    private fun progress(current: Int) = CycleProgress(
        id = "p",
        cycleId = "c",
        currentDayNumber = current,
        lastCompletedDate = null,
        cycleStartDate = 0L,
        completedDays = setOf(1, 6),
        missedDays = setOf(2),
    )

    private fun show(theme: ThemeMode, fontScale: Float = 1f, content: @Composable () -> Unit) {
        rule.setScreen(theme, fontScale) {
            Surface(color = MaterialTheme.colorScheme.background) {
                Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) { content() }
            }
        }
    }

    /** Current, selected current, and selected rest day, with completed and missed chips around them. */
    @Composable
    private fun Strips() = Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        DayStrip(days, progress(3), currentSelection = 4, onDaySelected = { events += "day:$it" })
        DayStrip(days, progress(3), currentSelection = 3, onDaySelected = {})
        DayStrip(days, progress(5), currentSelection = 5, onDaySelected = {})
        DayStrip(days, progress(3), currentSelection = 1, onDaySelected = {})
        }
    }

    @Composable
    private fun Navigator(count: Int, current: Int, back: Boolean = true, forward: Boolean = true) {
        ExerciseNavigator(
            currentIndex = current,
            exerciseNames = List(count) { if (it == current) "Single Arm Bent Over Row" else "Exercise" },
            skippedIndices = setOf(2),
            completedIndices = setOf(0, 1),
            onNavigateToExercise = { events += "go:$it" },
            canGoBack = back,
            canSkipForward = forward,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }

    @Test
    fun dayChipsSelectByNumber() {
        show(ThemeMode.LIGHT) {
            DayStrip(days, progress(3), currentSelection = 4, onDaySelected = { events += "day:$it" })
        }
        rule.onNodeWithContentDescription("Day 4, upcoming").assertIsSelected()
        rule.onNodeWithContentDescription("Day 5, rest day").performClick()
        assertEquals(listOf("day:5"), events)
    }

    @Test
    fun navigatorArrowsAndDots() {
        show(ThemeMode.DARK) { Navigator(count = 5, current = 3) }
        rule.onNodeWithContentDescription("Previous exercise").performClick()
        rule.onNodeWithContentDescription("Next exercise").performClick()
        rule.onNodeWithContentDescription("Exercise 3, skipped").performClick()
        rule.onNodeWithText("4 / 5").assertIsDisplayed()
        assertEquals(listOf("go:2", "go:4", "go:2"), events)
    }

    @Test
    fun navigatorDisabledArrowsDoNothing() {
        show(ThemeMode.DARK) { Navigator(count = 2, current = 0, back = false, forward = false) }
        rule.onNodeWithContentDescription("Previous exercise").assertIsNotEnabled().performClick()
        rule.onNodeWithContentDescription("Next exercise").assertIsNotEnabled().performClick()
        assertEquals(emptyList(), events)
    }

    @Test
    fun dark() {
        show(ThemeMode.DARK) { Strips(); Navigator(count = 5, current = 3) }
        rule.saveScreen("day-strip-navigator-dark.png")
    }

    @Test
    fun light() {
        show(ThemeMode.LIGHT) { Strips(); Navigator(count = 5, current = 3) }
        rule.saveScreen("day-strip-navigator-light.png")
    }

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun longRoutineStaysReachableOnNarrowScreens() {
        show(ThemeMode.LIGHT, 1.3f) { Navigator(count = 30, current = 3) }
        rule.onNodeWithContentDescription("Exercise 30").assertIsDisplayed().performClick()
        rule.saveScreen("navigator-narrow-long.png")
        assertEquals(listOf("go:29"), events)
    }

    private fun emptyState(theme: ThemeMode, file: String, fontScale: Float = 1f) {
        rule.setScreen(theme, fontScale) {
            Surface(color = MaterialTheme.colorScheme.background) {
                EmptyState(
                    title = "No routines yet",
                    message = "Create your first routine to start training.",
                    actionText = "Create New Routine",
                    onAction = { events += "create" },
                )
            }
        }
        rule.onNodeWithText("Create New Routine").performClick()
        rule.saveScreen(file)
        assertEquals(listOf("create"), events)
    }

    @Test
    fun emptyStateDark() = emptyState(ThemeMode.DARK, "empty-state-dark.png")

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun emptyStateLightNarrow() = emptyState(ThemeMode.LIGHT, "empty-state-narrow.png", 1.3f)
}
