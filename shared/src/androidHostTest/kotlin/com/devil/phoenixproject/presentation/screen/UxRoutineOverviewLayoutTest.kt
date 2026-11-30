package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.WindowHeightSizeClass
import com.devil.phoenixproject.presentation.util.WindowSizeClass
import com.devil.phoenixproject.presentation.util.WindowWidthSizeClass
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The overview pager page on an 852x393 landscape iPhone: 393 minus the 64 dp top app bar,
 * the 24 dp time estimate, the 28 dp page dots, the 68 dp action bar and the 21 dp home indicator.
 * The page is 852 minus the pager's 16 dp side padding on each side wide.
 */
private val PAGE_WIDTH = 820.dp
private val PAGE_HEIGHT = 188.dp

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w852dp-h393dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxRoutineOverviewLayoutTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Test
    fun landscapeOverviewShowsRepsAndWeightWithoutScrolling() {
        renderCard(ProgramMode.OldSchool)
        saveScreenshot("routine-overview-land-852x393-oldschool.png")

        assertInsidePage(rule.onNode(hasText("Target Reps"), useUnmergedTree = true), "Target Reps")
        assertInsidePage(rule.onNode(hasText("Weight per cable"), useUnmergedTree = true), "Weight per cable")
        val steppers = rule.onAllNodes(hasContentDescription("Decrease") or hasContentDescription("Increase"))
        assertEquals(4, steppers.fetchSemanticsNodes().size)
        repeat(4) { assertInsidePage(steppers[it], "stepper $it") }
    }

    @Test
    fun landscapeEchoOverviewShowsLevelEccentricAndRepsWithoutScrolling() {
        renderCard(ProgramMode.Echo)
        saveScreenshot("routine-overview-land-852x393-echo.png")

        assertEchoControlsInsidePage()
    }

    @Test
    fun landscapeEchoOverviewAtLargeTextKeepsTheModeLineAndWholePillLabels() {
        renderCard(ProgramMode.Echo, name = "Single Arm Cable Romanian Deadlift", fontScale = 1.5f)
        saveScreenshot("routine-overview-land-852x393-echo-font150.png")

        assertEchoControlsInsidePage()
        assertInsidePage(rule.onNode(hasText("Echo", substring = true), useUnmergedTree = true), "mode line")
        EchoLevel.entries.forEach { level ->
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNode(hasText(level.displayName), useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals("${level.displayName} pill label lines", 1, layouts.single().lineCount)
        }
    }

    @Test
    @Config(qualifiers = "w667dp-h375dp-land")
    fun smallLandscapeEchoOverviewAtLargeTextKeepsTheEccentricValueOnOneLine() {
        renderCard(ProgramMode.Echo, fontScale = 1.5f, pageWidth = 635.dp, pageHeight = 170.dp)
        saveScreenshot("routine-overview-land-667x375-echo-font150.png")

        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNode(hasText("100%"), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals("eccentric value lines", 1, layouts.single().lineCount)
    }

    private fun assertEchoControlsInsidePage() {
        EchoLevel.entries.forEach { level ->
            assertInsidePage(rule.onNode(hasText(level.displayName)), "${level.displayName} pill")
        }
        assertInsidePage(rule.onNode(hasText("ECCENTRIC LOAD"), useUnmergedTree = true), "eccentric label")
        assertInsidePage(
            rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))[0],
            "eccentric slider",
        )
        assertInsidePage(rule.onNode(hasText("Target Reps"), useUnmergedTree = true), "Target Reps")
        val steppers = rule.onAllNodes(hasContentDescription("Decrease") or hasContentDescription("Increase"))
        assertEquals(2, steppers.fetchSemanticsNodes().size)
        repeat(2) { assertInsidePage(steppers[it], "reps stepper $it") }
    }

    private fun renderCard(
        mode: ProgramMode,
        name: String = "Bench Press",
        fontScale: Float = 1f,
        pageWidth: Dp = PAGE_WIDTH,
        pageHeight: Dp = PAGE_HEIGHT,
    ) {
        val exercise = RoutineExercise(
            id = "re",
            exercise = Exercise(name = name, muscleGroup = "Chest", equipment = "BAR"),
            orderIndex = 0,
            setReps = listOf(10, 10, 10),
            weightPerCableKg = 20f,
            programMode = mode,
            echoLevel = EchoLevel.HARDER,
            eccentricLoad = EccentricLoad.LOAD_100,
        )
        rule.setContent {
            CompositionLocalProvider(
                LocalWindowSizeClass provides WindowSizeClass(
                    WindowWidthSizeClass.Expanded,
                    WindowHeightSizeClass.Compact,
                    852.dp,
                    393.dp,
                ),
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
            ) {
                MaterialTheme {
                    Box(Modifier.size(pageWidth, pageHeight)) {
                        ExerciseOverviewCard(
                            exercise = exercise,
                            exerciseIndex = 0,
                            isCompleted = false,
                            weightUnit = WeightUnit.KG,
                            formatWeight = { kg, _ -> "$kg kg" },
                            imageUrls = emptyList(),
                            adjustedWeight = 20f,
                            adjustedReps = 10,
                            isAMRAP = false,
                            isEchoMode = mode is ProgramMode.Echo,
                            echoLevel = EchoLevel.HARDER,
                            eccentricLoadPercent = 100,
                            sizing = routineOverviewSizing(),
                            weightStepKg = 0.5f,
                            maxWeightPerCableKg = 100f,
                            onWeightChange = {},
                            onRepsChange = {},
                            onEchoLevelChange = {},
                            onEccentricLoadChange = {},
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun assertInsidePage(node: SemanticsNodeInteraction, name: String) {
        val b = node.getUnclippedBoundsInRoot()
        assertTrue("$name ($b) is outside the ${PAGE_WIDTH}x$PAGE_HEIGHT page", b.top >= 0.dp && b.bottom <= PAGE_HEIGHT && b.right <= PAGE_WIDTH)
        assertTrue("$name ($b) has collapsed height", b.bottom - b.top > 1.dp)
    }

    private fun saveScreenshot(name: String) {
        val dir = File("build/reports/ux-fix").apply { mkdirs() }
        File(dir, name).outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
