package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import com.devil.phoenixproject.presentation.util.WindowHeightSizeClass
import com.devil.phoenixproject.presentation.util.WindowSizeClass
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkoutHudLayoutTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Test
    @Config(qualifiers = "w932dp-h430dp-land")
    fun largeLandscapePhoneWarmup() = assertHudLayout(932.dp, 430.dp, WindowWidthSizeClass.Expanded, WindowHeightSizeClass.Compact)

    @Test
    @Config(qualifiers = "w667dp-h375dp-land")
    fun smallLandscapePhoneWarmup() = assertHudLayout(667.dp, 375.dp, WindowWidthSizeClass.Medium, WindowHeightSizeClass.Compact)

    @Test
    @Config(qualifiers = "w667dp-h375dp-land")
    fun smallLandscapePhoneTimedSet() =
        assertHudLayout(667.dp, 375.dp, WindowWidthSizeClass.Medium, WindowHeightSizeClass.Compact, timedSeconds = 30)

    @Test
    @Config(qualifiers = "w430dp-h932dp-port")
    fun portraitPhoneWarmup() = assertHudLayout(430.dp, 932.dp, WindowWidthSizeClass.Compact, WindowHeightSizeClass.Expanded)

    @Test
    @Config(qualifiers = "w430dp-h932dp-port")
    fun portraitPhoneTimedSet() =
        assertHudLayout(430.dp, 932.dp, WindowWidthSizeClass.Compact, WindowHeightSizeClass.Expanded, timedSeconds = 30)

    private fun assertHudLayout(
        width: Dp,
        height: Dp,
        widthClass: WindowWidthSizeClass,
        heightClass: WindowHeightSizeClass,
        timedSeconds: Int? = null,
    ) {
        val exercise = Exercise(name = "Barbell Squat", muscleGroup = "Legs")
        val routine = Routine(
            id = "r",
            name = "Legs",
            exercises = listOf(RoutineExercise(id = "re", exercise = exercise, orderIndex = 0, weightPerCableKg = 0f)),
        )
        rule.setContent {
            CompositionLocalProvider(LocalWindowSizeClass provides WindowSizeClass(widthClass, heightClass, width, height)) {
                MaterialTheme {
                    Box(Modifier.size(width, height)) {
                        WorkoutHud(
                            metric = WorkoutMetric(loadA = 2.5f, loadB = 2.5f, positionA = 0f, positionB = 0f),
                            workoutParameters = WorkoutParameters(programMode = ProgramMode.Echo, reps = 10, warmupReps = 3),
                            repCount = RepCount(warmupReps = 0, isWarmupComplete = false),
                            repRanges = null,
                            weightUnit = WeightUnit.LB,
                            connectionState = ConnectionState.Disconnected,
                            exerciseRepository = FakeExerciseRepository(),
                            loadedRoutine = routine,
                            currentExerciseIndex = 0,
                            currentSetIndex = 0,
                            enableVideoPlayback = false,
                            onStopWorkout = {},
                            formatWeight = { kg, _ -> "$kg lb" },
                            kgToDisplay = WeightDisplayFormatter::toDisplayWeight,
                            currentHeuristicKgMax = 2.5f,
                            timedExerciseRemainingSeconds = timedSeconds,
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        saveScreenshot("workout-hud-${width.value.toInt()}x${height.value.toInt()}${if (timedSeconds != null) "-timed" else ""}.png")

        val counter = if (timedSeconds != null) "${timedSeconds}s" else "0 / 3"
        val timedTexts = if (timedSeconds != null) listOf("TIME", "Pause", "Reset") else emptyList()
        val stack = (listOf("Barbell Squat", "Set 1 / 3", "WARMUP", "0 / 3", counter, "6", "lbs / cable") + timedTexts)
            .distinct()
            .map { it to bounds(it) }
        val topBarBottom = rule.onNodeWithTag(HUD_TOP_BAR_TAG).getUnclippedBoundsInRoot().bottom
        val bottomBarTop = rule.onNodeWithTag(HUD_BOTTOM_BAR_TAG).getUnclippedBoundsInRoot().top
        val counterBounds = bounds(counter)
        val singleLineMax = if (width > height) 110.dp else 150.dp
        assertTrue("$counter wraps ($counterBounds)", counterBounds.bottom - counterBounds.top < singleLineMax)
        stack.forEach { (text, rect) ->
            assertTrue("$text ($rect) overlaps the top bar at $topBarBottom", rect.top >= topBarBottom)
            assertTrue("$text ($rect) overlaps the bottom bar at $bottomBarTop", rect.bottom <= bottomBarTop)
            assertTrue("$text ($rect) has collapsed height", rect.bottom - rect.top > 1.dp)
        }
        for (i in stack.indices) for (j in i + 1 until stack.size) {
            val (a, ra) = stack[i]
            val (b, rb) = stack[j]
            assertTrue("$a ($ra) overlaps $b ($rb)", !ra.overlaps(rb))
        }
    }

    private fun bounds(text: String): DpRect =
        rule.onNode(androidx.compose.ui.test.hasText(text), useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun DpRect.overlaps(o: DpRect) = left < o.right && o.left < right && top < o.bottom && o.top < bottom

    private fun saveScreenshot(name: String) {
        val dir = File("build/reports/workout-hud").apply { mkdirs() }
        File(dir, name).outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
