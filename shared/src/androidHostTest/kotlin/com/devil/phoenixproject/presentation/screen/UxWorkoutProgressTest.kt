package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.PhoenixModel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import com.devil.phoenixproject.presentation.util.calculateWindowSizeClass
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.ui.theme.PhoenixTheme
import com.devil.phoenixproject.ui.theme.ThemeMode
import com.devil.phoenixproject.util.format
import java.io.File
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The routine progress line ("Ex 4/6 · 8 sets left") on the active-set HUD and the rest
 * screen, its Up next sheet, and the labelled HUD tabs. Renders the production WorkoutTab.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxWorkoutProgressTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun activeSetShowsWhatIsLeftAndLabelledTabs() {
        show(393, 852, 1f, active())
        save("hud-progress-393x852-fs1")
        val failures = mutableListOf<String>()
        // Exercise 4 of 6 on its second set: 2 + 3 + 3 = 8 sets left.
        val line = "Ex 4/6 · 8 sets left"
        checkWhole(line, failures)
        checkInside(line, rule.onNodeWithTag(HUD_TOP_BAR_TAG).getUnclippedBoundsInRoot(), "top bar", failures)
        // The visible labels (Set, Demo, Stats) are hidden from accessibility; each tab carries
        // its full name, so find the tabs by that and check they sit in the bottom bar.
        val bottomBar = rule.onNodeWithTag(HUD_BOTTOM_BAR_TAG).getUnclippedBoundsInRoot()
        for (tab in listOf("Workout", "Exercise demo", "Live stats")) {
            val nodes = rule.onAllNodes(hasContentDescription(tab))
            if (nodes.fetchSemanticsNodes().isEmpty()) {
                failures += "no tab named '$tab'"
                continue
            }
            val b = nodes[0].getUnclippedBoundsInRoot()
            if (b.top < bottomBar.top - 0.5.dp || b.bottom > bottomBar.bottom + 0.5.dp) failures += "tab '$tab' ($b) is outside the bottom bar"
        }
        checkTabLabels(failures, "393x852 fs1")
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    @Config(qualifiers = "w375dp-h667dp-port")
    fun progressLineFitsSmallPhoneAtLargeText() {
        val failures = mutableListOf<String>()
        for (scale in listOf(1.5f, 2f)) {
            show(375, 667, scale, active())
            save("hud-progress-375x667-fs$scale")
            checkWhole("Ex 4/6 · 8 sets left", failures, "fs$scale")
            checkInside("Ex 4/6 · 8 sets left", rule.onNodeWithTag(HUD_TOP_BAR_TAG).getUnclippedBoundsInRoot(), "top bar fs$scale", failures)
            checkTabLabels(failures, "375x667 fs$scale")
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun progressLineFitsLandscape() {
        show(852, 393, 1.5f, active())
        save("hud-progress-852x393-fs1.5")
        val failures = mutableListOf<String>()
        checkWhole("Ex 4/6 · 8 sets left", failures)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun tappingTheLineListsEveryExerciseLeft() {
        show(393, 852, 1f, active())
        rule.onAllNodes(hasText("Ex 4/6", substring = true) and hasClickAction())[0]
            .performSemanticsAction(SemanticsActions.OnClick)
        repeat(5) { settle() } // the sheet opens in its own window over several frames
        save("hud-up-next-sheet-393x852")
        val failures = mutableListOf<String>()
        checkWhole("Exercise 4 of 6 · 8 sets left", failures)
        for (name in listOf("Overhead Press", "Lateral Raise", "Triceps Pushdown")) checkWhole(name, failures)
        if (failures.isNotEmpty()) {
            val roots = rule.onAllNodes(isRoot()).fetchSemanticsNodes().size
            val texts = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
                .fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.joinToString() }
            failures += "($roots roots; texts: $texts)"
        }
        for (done in listOf("Bench Press", "Incline Press", "Chest Fly")) {
            if (exists(done)) failures += "Up next lists the finished $done"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun restScreenCountsFromTheNextSet() {
        // Resting after set 2 of exercise 4: the next set is its third (index 2), so 1 + 3 + 3 = 7.
        show(
            393,
            852,
            1f,
            active().copy(
                workoutState = WorkoutState.Resting(
                    restSecondsRemaining = 75,
                    nextExerciseName = "Overhead Press",
                    isLastExercise = false,
                    currentSet = 2,
                    totalSets = 3,
                    nextExerciseIndex = 3,
                ),
            ),
        )
        save("rest-progress-393x852")
        val failures = mutableListOf<String>()
        checkWhole("Exercise 4 of 6 · 7 sets left", failures)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun restBeforeTheNextExerciseCountsTheFinishedOneAsDone() {
        // Rest after the last set of exercise 4, before exercise 5: 3 + 3 = 6 sets left.
        show(
            393,
            852,
            1f,
            active().copy(
                currentSetIndex = 2,
                workoutState = WorkoutState.Resting(
                    restSecondsRemaining = 90,
                    nextExerciseName = "Lateral Raise",
                    isLastExercise = false,
                    currentSet = 0,
                    totalSets = 3,
                    nextExerciseIndex = 4,
                ),
            ),
        )
        val failures = mutableListOf<String>()
        checkWhole("Exercise 5 of 6 · 6 sets left", failures)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private val fontScale = mutableFloatStateOf(1f)
    private var shown = false

    /** Renders once per test; later calls only change the text scale. */
    private fun show(width: Int, height: Int, scale: Float, state: WorkoutUiState) {
        fontScale.floatValue = scale
        if (shown) {
            settle()
            return
        }
        shown = true
        // The rest screen animates without end, so waitForIdle never returns on an
        // auto-advancing clock (same as UxBetweenSetsLayoutTest).
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(
                LocalWindowSizeClass provides calculateWindowSizeClass(width.dp, height.dp),
                LocalDensity provides Density(LocalDensity.current.density, fontScale.floatValue),
            ) {
                PhoenixTheme(themeMode = ThemeMode.LIGHT) {
                    WorkoutTab(
                        state = state,
                        actions = actions,
                        exerciseRepository = FakeExerciseRepository(),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        settle()
    }

    private fun settle(ms: Long = 300) {
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    /** Latest "wider than its layout" per tab label, from the HUD's test-only layout probe. */
    private val labelOverflow = mutableMapOf<Int, Boolean>()

    @Before
    fun probeTabLabels() {
        hudTabLabelOverflowProbe = { page, overflowed -> labelOverflow[page] = overflowed }
    }

    @After
    fun stopProbingTabLabels() {
        hudTabLabelOverflowProbe = null
    }

    private fun checkTabLabels(failures: MutableList<String>, label: String) {
        for (page in 0..2) {
            when (labelOverflow[page]) {
                null -> failures += "$label: tab label $page reported no text layout"
                true -> failures += "$label: tab label $page is wider than its layout"
                false -> Unit
            }
        }
        val bottomBar = rule.onNodeWithTag(HUD_BOTTOM_BAR_TAG).getUnclippedBoundsInRoot()
        // The visible labels never clip or ellipsize, so their bounds show whether they fit:
        // each must have a size, sit inside the bottom bar and not run into the next one.
        val labels = (0..2).map { page ->
            rule.onNodeWithTag(hudTabLabelTag(page), useUnmergedTree = true).getUnclippedBoundsInRoot()
        }
        labels.forEachIndexed { page, b ->
            if (b.right - b.left <= 0.dp || b.bottom - b.top <= 0.dp) failures += "$label: tab label $page has no size ($b)"
            val inside = b.left >= bottomBar.left - 0.5.dp && b.right <= bottomBar.right + 0.5.dp &&
                b.top >= bottomBar.top - 0.5.dp && b.bottom <= bottomBar.bottom + 0.5.dp
            if (!inside) failures += "$label: tab label $page ($b) is outside the bottom bar ($bottomBar)"
            labels.getOrNull(page + 1)?.let { next ->
                if (b.right > next.left + 0.5.dp) failures += "$label: tab labels $page and ${page + 1} overlap ($b, $next)"
            }
        }
    }

    private fun exists(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    /**
     * Shown with exactly this text and laid out whole: not ellipsized, every character on a
     * line, and no line wider than its node (the same checks as UxBetweenSetsLayoutTest).
     */
    private fun checkWhole(text: String, failures: MutableList<String>, label: String = "") {
        val node = rule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()
        if (node == null) {
            failures += "$label '$text' is not shown"
            return
        }
        val layouts = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        val layout = layouts.firstOrNull() ?: return
        val lines = 0 until layout.lineCount
        val widestLine = lines.maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
        when {
            lines.any { layout.isLineEllipsized(it) } -> failures += "$label '$text' is ellipsized"
            layout.getLineEnd(layout.lineCount - 1) < text.length -> failures += "$label '$text' is cut after ${layout.lineCount} lines"
            widestLine > node.size.width + 1f -> failures += "$label '$text' is ${widestLine}px wide in a ${node.size.width}px node"
        }
    }

    private fun checkInside(text: String, area: DpRect, name: String, failures: MutableList<String>) {
        val nodes = rule.onAllNodes(hasText(text), useUnmergedTree = true)
        if (nodes.fetchSemanticsNodes().isEmpty()) return
        val b = nodes[0].getUnclippedBoundsInRoot()
        val inside = b.left >= area.left - 0.5.dp && b.right <= area.right + 0.5.dp &&
            b.top >= area.top - 0.5.dp && b.bottom <= area.bottom + 0.5.dp
        if (!inside) failures += "'$text' ($b) is outside the $name ($area)"
    }

    private fun save(name: String) {
        val dir = File("build/reports/ux-fix").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            // With the Up next sheet open its window is the last root.
            rule.onAllNodes(isRoot()).fetchSemanticsNodes().size.let { rule.onAllNodes(isRoot())[it - 1] }.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun active(): WorkoutUiState {
        val names = listOf("Bench Press", "Incline Press", "Chest Fly", "Overhead Press", "Lateral Raise", "Triceps Pushdown")
        val routine = Routine(
            id = "progress-routine",
            name = "Push",
            exercises = names.mapIndexed { i, name ->
                RoutineExercise(
                    id = "re$i",
                    exercise = Exercise(id = "e$i", name = name, muscleGroup = "Shoulders"),
                    orderIndex = i,
                    setReps = listOf(10, 10, 10),
                    weightPerCableKg = 20f,
                )
            },
        )
        return WorkoutUiState(
            connectionState = ConnectionState.Connected("Vee_ux", "00:00:00:00:00:01", PhoenixModel.VFormTrainer),
            workoutState = WorkoutState.Active,
            currentMetric = WorkoutMetric(loadA = 20f, loadB = 20f, positionA = 300f, positionB = 280f),
            workoutParameters = WorkoutParameters(programMode = ProgramMode.OldSchool, reps = 10, weightPerCableKg = 20f),
            repCount = RepCount(workingReps = 4, isWarmupComplete = true),
            weightUnit = WeightUnit.LB,
            enableVideoPlayback = false,
            loadedRoutine = routine,
            currentExerciseIndex = 3,
            currentSetIndex = 1,
            completedExercises = setOf(0, 1, 2),
        )
    }

    private val actions = workoutActions(
        onScan = {},
        onStopWorkout = {},
        onSkipRest = {},
        onSkipCountdown = {},
        onProceedFromSummary = {},
        onRpeLogged = {},
        onResetForNewWorkout = {},
        onStartNextExercise = {},
        onJumpToExercise = {},
        onUpdateParameters = {},
        kgToDisplay = WeightDisplayFormatter::toDisplayWeight,
        displayToKg = { weight, _ -> weight },
        formatWeight = { kg, unit ->
            "${WeightDisplayFormatter.toDisplayWeight(kg, unit).format(2).trimEnd('0').trimEnd('.')} ${unit.name.lowercase()}"
        },
    )
}
