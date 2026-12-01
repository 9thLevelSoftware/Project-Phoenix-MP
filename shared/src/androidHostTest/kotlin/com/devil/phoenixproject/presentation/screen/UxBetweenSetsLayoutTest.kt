package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.PhoenixModel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.presentation.manager.MachineTeardownState
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.calculateWindowSizeClass
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import java.io.File
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Countdown, Rest and the set summary between sets: their primary actions stay on screen and
 * their chip and button labels stay whole at phone sizes, text scales and orientations.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxBetweenSetsLayoutTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private enum class Screen { COUNTDOWN, REST, SUMMARY }
    private enum class Case { CABLE, ECHO, AMRAP_NEXT, BODYWEIGHT_NEXT }
    private enum class Banner { DISCONNECTED, RECOVERY }
    private data class Frame(val screen: Screen, val case: Case, val fontScale: Float, val banner: Banner? = null)

    private val outDir = File("build/reports/ux-fix").apply { mkdirs() }

    // Same output as SettingsManager.formatWeight, which WorkoutTab receives in the app.
    private val formatWeight: (Float, WeightUnit) -> String = { kg, unit ->
        val value = if (unit == WeightUnit.LB) kg * 2.20462f else kg
        val rounded = (value * 100).roundToInt() / 100f
        val text = if (rounded % 1 == 0f) rounded.toInt().toString() else rounded.toString()
        "$text ${unit.name.lowercase()}"
    }

    private val squat = Exercise(name = "Single Arm Bulgarian Split Squat", muscleGroup = "Legs", isBodyweightOverride = false)
    private val deadlift = Exercise(name = "Romanian Deadlift", muscleGroup = "Legs", isBodyweightOverride = false)
    private val pushUp = Exercise(name = "Push Up", muscleGroup = "Chest", isBodyweightOverride = true)

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun portrait393x852() = assertMatrix(393.dp, 852.dp, fontScales = listOf(1f, 1.5f, 2f))

    @Test
    @Config(qualifiers = "w375dp-h667dp-port")
    fun portrait375x667() = assertMatrix(375.dp, 667.dp, fontScales = listOf(1f, 1.5f, 2f))

    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun landscape852x393() = assertMatrix(852.dp, 393.dp, fontScales = listOf(1f, 1.5f))

    @Test
    @Config(qualifiers = "w932dp-h430dp-land")
    fun landscape932x430() = assertMatrix(932.dp, 430.dp, fontScales = listOf(1f, 1.5f))

    /** B2: a disconnect or trainer-reset banner scrolls with the card body, so the footer stays on screen; Reconnect shows beside it. */
    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun bannersKeepTheFooterOnScreen852x393() = assertBannerFrames(852.dp, 393.dp)

    @Test
    @Config(qualifiers = "w375dp-h667dp-port")
    fun bannersKeepTheFooterOnScreen375x667() = assertBannerFrames(375.dp, 667.dp)

    /** B3: a snackbar during Countdown takes its own row above the card instead of covering End Workout. */
    @Test
    @Config(qualifiers = "w375dp-h667dp-port")
    fun snackbarStaysClearOfThePinnedFooter375x667() = assertSnackbarClearsFooter(375.dp, 667.dp)

    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun snackbarStaysClearOfThePinnedFooter852x393() = assertSnackbarClearsFooter(852.dp, 393.dp)

    /** B4: a ring squeezed below its minimum diameter is hidden, not drawn at a degenerate size. */
    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun starvedCountdownRingIsHidden() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Host(640.dp, 220.dp, 1f) {
                CountdownCard(
                    countdownSecondsRemaining = 3,
                    nextExerciseName = squat.name,
                    currentExerciseIndex = 0,
                    totalExercises = 3,
                    onSkipCountdown = {},
                    onEndWorkout = {},
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        settle()
        saveScreenshot("countdown-starved-640x220.png")
        assertTrue("A ring squeezed below its minimum diameter must be hidden", !exists("3"))
        val failures = mutableListOf<String>()
        checkWhole("starved", listOf("Start Now (3)"), failures)
        checkInWindow("starved", "Start Now (3)", buttonBounds("Start Now (3)"), 640.dp, 220.dp, failures)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** UX-12: Resume is the longest timer label; it must fit beside the others or move down a row. */
    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun pausedRestTimerButtonsStayWhole() {
        var fontScale by mutableStateOf(1f)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Host(393.dp, 852.dp, fontScale) {
                WorkoutTab(
                    state = uiState(Screen.REST, Case.CABLE).copy(isRestPaused = true),
                    actions = actions(),
                    exerciseRepository = FakeExerciseRepository(),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        val failures = mutableListOf<String>()
        for (scale in listOf(1f, 1.5f, 2f)) {
            fontScale = scale
            settle()
            checkTimerButtons("paused fs$scale", listOf("30s", "Resume", "Reset"), failures)
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** UX-29: the next exercise comes from its routine index, not from a name prefix match. */
    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun restConfigFollowsNextExerciseIndexNotName() {
        val bodyweightSquat = Exercise(name = "Squat", muscleGroup = "Legs", isBodyweightOverride = true)
        val squatPress = Exercise(name = "Squat Press", muscleGroup = "Legs", isBodyweightOverride = false)
        val routine = Routine(
            id = "r",
            name = "Legs",
            exercises = listOf(
                RoutineExercise(id = "re1", exercise = bodyweightSquat, orderIndex = 0, weightPerCableKg = 0f),
                RoutineExercise(id = "re2", exercise = squatPress, orderIndex = 1, weightPerCableKg = 30f),
            ),
        )
        var resting by mutableStateOf(
            WorkoutState.Resting(
                restSecondsRemaining = 60,
                nextExerciseName = "Squat Press - Set 1",
                isLastExercise = false,
                currentSet = 0,
                totalSets = 3,
                nextExerciseIndex = 1,
            ),
        )
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Host(393.dp, 852.dp, 1f) {
                WorkoutTab(
                    state = uiState(Screen.REST, Case.CABLE).copy(workoutState = resting, loadedRoutine = routine),
                    actions = actions(),
                    exerciseRepository = FakeExerciseRepository(),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        settle()
        assertTrue("Squat Press is a cable exercise; its config must show", exists("Weight per cable"))

        resting = resting.copy(nextExerciseName = "Something renamed", nextExerciseIndex = null)
        settle()
        assertTrue("An unknown next exercise must keep the config the engine published", exists("Weight per cable"))

        resting = resting.copy(nextExerciseName = "Squat", nextExerciseIndex = 0)
        settle()
        assertTrue("A bodyweight next exercise has no weight config", !exists("Weight per cable"))
    }

    /** UX-24: the Scaffold pads the system bars once and nothing inside pads them again. */
    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun systemBarInsetsApplyOnceOnTheWorkoutRoute() {
        renderInScaffold(393.dp, 852.dp)
        dispatchInsets(top = 59, bottom = 34, sides = 0)
        saveScreenshot("insets-rest-cable-393x852-top59-bottom34.png")

        val tab = rule.onNodeWithTag(TAB_TAG).getUnclippedBoundsInRoot()
        assertEquals("Scaffold pads the status bar", 59f, tab.top.value, 1f)
        assertEquals("Scaffold pads the home indicator", 852f - 34f, tab.bottom.value, 1f)
        val header = textBounds("REST TIME")
        assertTrue("REST TIME ($header) is padded for the status bar again below the tab top $tab", header.top - tab.top < 59.dp)
        val endWorkout = requireNotNull(buttonBounds("End Workout"))
        assertTrue("End Workout ($endWorkout) sits above the home indicator", endWorkout.bottom <= tab.bottom)
        assertTrue("End Workout ($endWorkout) is padded for the home indicator again", tab.bottom - endWorkout.bottom < 34.dp)
    }

    /** UX-25: in landscape the Dynamic Island side inset keeps Rest content clear of the cutout. */
    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun landscapeCutoutInsetKeepsRestClearOfTheIsland() {
        renderInScaffold(852.dp, 393.dp)
        dispatchInsets(top = 0, bottom = 21, sides = 59)
        saveScreenshot("insets-rest-cable-852x393-sides59.png")

        // The tab and the card each pad 20 dp inside the safe area.
        val leftmost = requireNotNull(buttonBounds("30s"))
        val rightmost = requireNotNull(buttonBounds("End Workout"))
        assertEquals("+30s starts inside the left cutout inset", 59f + 40f, leftmost.left.value, 1f)
        assertEquals("End Workout ends inside the right cutout inset", 852f - 59f - 40f, rightmost.right.value, 1f)
    }

    private fun assertMatrix(width: Dp, height: Dp, fontScales: List<Float>) {
        val frames = fontScales.flatMap { scale ->
            Screen.entries.flatMap { screen -> Case.entries.map { Frame(screen, it, scale) } }
        }
        val failures = mutableListOf<String>()
        renderFrames(width, height, frames) { f, name ->
            val inViewport = { label: String, r: DpRect? -> checkInWindow(name, label, r, width, height, failures) }
            when (f.screen) {
                Screen.COUNTDOWN -> {
                    val startNow = checkCountShown(name, width, height, failures)
                    inViewport(startNow, buttonBounds(startNow))
                    inViewport("End Workout", buttonBounds("End Workout"))
                    val chipTexts = when (f.case) {
                        Case.ECHO -> listOf("Harder · 120% ecc", "Echo level", "10", "Echo")
                        Case.AMRAP_NEXT -> listOf("100.09 lb", "Weight per cable", "AMRAP", "Old School")
                        else -> listOf("100.09 lb", "Weight per cable", "10", "Old School")
                    } + listOf("Reps", "Mode")
                    checkWhole(name, chipTexts + listOf("End Workout"), failures)
                    if (width > height && f.fontScale == 1f) {
                        chipTexts.forEach { inViewport("chip $it", textBoundsOrNull(it)) }
                        if (!exists("3")) failures += "$name: the countdown ring is hidden"
                    }
                    if (height > width) {
                        chipTexts.forEach { checkUnclipped(name, it, textNode(it), failures) }
                    }
                }

                Screen.REST -> {
                    inViewport("Skip Rest", buttonBounds("Skip Rest"))
                    inViewport("End Workout", buttonBounds("End Workout"))
                    checkWhole(name, listOf("Skip Rest", "End Workout"), failures)
                    checkTimerButtons(name, listOf("30s", "Pause", "Reset"), failures)
                    val hasConfig = exists("NEXT SET CONFIGURATION")
                    when (f.case) {
                        Case.BODYWEIGHT_NEXT -> if (hasConfig) failures += "$name: a bodyweight next exercise shows the set config"

                        Case.AMRAP_NEXT -> {
                            if (!exists("AMRAP")) failures += "$name: the AMRAP set does not read AMRAP"
                            val steppers = rule.onAllNodes(hasContentDescription("Decrease"), useUnmergedTree = true).fetchSemanticsNodes().size
                            if (steppers != 1) failures += "$name: expected only the weight stepper for AMRAP, found $steppers"
                        }

                        else -> if (!hasConfig) failures += "$name: the next set config is missing"
                    }
                    if (width > height) {
                        val timer = textBoundsOrNull("1:15")
                        val config = textBoundsOrNull("UP NEXT")
                        if (timer == null || config == null || timer.right > width / 2 || config.left < width / 2) {
                            failures += "$name: landscape Rest must put the timer ($timer) left of UP NEXT ($config)"
                        }
                    }
                }

                Screen.SUMMARY -> {
                    inViewport("Next Set (10)", buttonBounds("Next Set (10)"))
                    checkWhole(name, listOf("Next Set (10)"), failures)
                }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun assertBannerFrames(width: Dp, height: Dp) {
        val frames = listOf(1f, 1.5f).flatMap { scale ->
            listOf(
                Frame(Screen.COUNTDOWN, Case.CABLE, scale, Banner.DISCONNECTED),
                Frame(Screen.COUNTDOWN, Case.CABLE, scale, Banner.RECOVERY),
                Frame(Screen.REST, Case.CABLE, scale, Banner.DISCONNECTED),
                Frame(Screen.REST, Case.CABLE, scale, Banner.RECOVERY),
                Frame(Screen.SUMMARY, Case.CABLE, scale, Banner.RECOVERY),
            )
        }
        val failures = mutableListOf<String>()
        renderFrames(width, height, frames) { f, name ->
            val bannerText = if (f.banner == Banner.DISCONNECTED) "Workout Paused" else "Trainer reset didn't complete"
            if (!exists(bannerText)) failures += "$name: \"$bannerText\" is not shown"
            if (f.screen == Screen.COUNTDOWN) checkCountShown(name, width, height, failures)
            if (f.banner == Banner.DISCONNECTED) {
                checkInWindow(name, "Reconnect", buttonBounds("Reconnect"), width, height, failures)
                checkUnclipped(name, "Reconnect", buttonNode("Reconnect"), failures)
            }
            footerLabels(f.screen).forEach { label ->
                checkInWindow(name, label, buttonBounds(label), width, height, failures)
                checkUnclipped(name, label, buttonNode(label), failures)
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun assertSnackbarClearsFooter(width: Dp, height: Dp) {
        val message = "Voice stop is unavailable: microphone permission is off"
        renderInScaffold(width, height, Screen.COUNTDOWN, snackbar = message)
        saveScreenshot("snackbar-countdown-${width.value.toInt()}x${height.value.toInt()}.png")

        val failures = mutableListOf<String>()
        val shown = requireNotNull(textBoundsOrNull(message)) { "the snackbar is not shown" }
        footerLabels(Screen.COUNTDOWN).forEach { label ->
            val button = buttonBounds(label)
            checkInWindow("snackbar", label, button, width, height, failures)
            checkUnclipped("snackbar", label, buttonNode(label), failures)
            if (button != null && shown.left < button.right && button.left < shown.right && shown.top < button.bottom && button.top < shown.bottom) {
                failures += "the snackbar $shown covers $label $button"
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** The countdown value is on screen: in the ring, or in Start Now while the ring is hidden. Returns the Start Now label. */
    private fun checkCountShown(context: String, width: Dp, height: Dp, failures: MutableList<String>): String {
        val digit = textNode("3") ?: return "Start Now (3)".also { checkWhole(context, listOf(it), failures) }
        checkInWindow(context, "countdown digit", digit.getUnclippedBoundsInRoot(), width, height, failures)
        checkUnclipped(context, "countdown digit", digit, failures)
        checkWhole(context, listOf("Start Now"), failures)
        return "Start Now"
    }

    private fun footerLabels(screen: Screen) = when (screen) {
        Screen.COUNTDOWN -> listOf("Start Now", "End Workout")
        Screen.REST -> listOf("Skip Rest", "End Workout")
        Screen.SUMMARY -> listOf("Next Set (10)")
    }

    private fun renderFrames(width: Dp, height: Dp, frames: List<Frame>, check: (Frame, String) -> Unit) {
        var frame by mutableStateOf(frames.first())
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val f = frame
            Host(width, height, f.fontScale) {
                key(f) {
                    WorkoutTab(
                        state = uiState(f.screen, f.case, f.banner),
                        actions = actions(),
                        exerciseRepository = FakeExerciseRepository(),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        val size = "${width.value.toInt()}x${height.value.toInt()}"
        for (f in frames) {
            frame = f
            // Leaving the set summary takes a second batch of frames on the paused test clock.
            repeat(2) { settle() }
            val banner = f.banner?.let { "-${it.name.lowercase()}" }.orEmpty()
            val name = "${f.screen.name.lowercase()}-${f.case.name.lowercase().replace('_', '-')}$banner-$size-fs${f.fontScale}"
            saveScreenshot("$name.png")
            check(f, name)
        }
    }

    private fun checkInWindow(context: String, label: String, r: DpRect?, width: Dp, height: Dp, failures: MutableList<String>) {
        if (r == null) {
            failures += "$context: $label is missing"
        } else if (r.left < (-0.5).dp || r.top < (-0.5).dp || r.right > width + 0.5.dp || r.bottom > height + 0.5.dp || r.bottom - r.top < 1.dp) {
            failures += "$context: $label $r is not fully inside the ${width.value.toInt()}x${height.value.toInt()} viewport"
        }
    }

    /** B1: the node is visible in full, not cut by the scrolling body that holds it. */
    private fun checkUnclipped(context: String, label: String, node: SemanticsNodeInteraction?, failures: MutableList<String>) {
        if (node == null) {
            failures += "$context: $label is missing"
            return
        }
        val shown = node.getBoundsInRoot()
        val laidOut = node.getUnclippedBoundsInRoot()
        if (shown.bottom - shown.top < laidOut.bottom - laidOut.top - 0.5.dp || shown.right - shown.left < laidOut.right - laidOut.left - 0.5.dp) {
            failures += "$context: $label shows only $shown of $laidOut"
        }
    }

    private fun uiState(screen: Screen, case: Case, banner: Banner? = null): WorkoutUiState {
        val next = if (case == Case.BODYWEIGHT_NEXT) pushUp else deadlift
        val routine = Routine(
            id = "r",
            name = "Legs",
            exercises = listOf(
                RoutineExercise(id = "re1", exercise = squat, orderIndex = 0, weightPerCableKg = 45.4f),
                RoutineExercise(id = "re2", exercise = next, orderIndex = 1, weightPerCableKg = if (next.isBodyweight) 0f else 40f),
                RoutineExercise(id = "re3", exercise = Exercise(name = "Standing Calf Raise", muscleGroup = "Legs", isBodyweightOverride = false), orderIndex = 2, weightPerCableKg = 30f),
            ),
        )
        val workoutState = when (screen) {
            Screen.COUNTDOWN -> WorkoutState.Countdown(3)

            Screen.REST -> WorkoutState.Resting(
                restSecondsRemaining = 75,
                nextExerciseName = next.displayName,
                isLastExercise = false,
                currentSet = 0,
                totalSets = 3,
                nextExerciseIndex = 1,
            )

            Screen.SUMMARY -> WorkoutState.SetSummary(
                metrics = emptyList(),
                peakLoadKgPerCable = 47f,
                avgLoadKgPerCable = 44f,
                repCount = 10,
                durationMs = 42_000L,
                totalVolumeKg = 908f,
                heaviestLiftKgPerCable = 45.4f,
                configuredWeightKgPerCable = 45.4f,
                peakForceConcentricA = 47f,
                peakForceEccentricA = 46f,
                avgForceConcentricA = 44f,
                avgForceEccentricA = 43f,
                estimatedCalories = 12f,
                isEchoMode = case == Case.ECHO,
                workingReps = 10,
                warmupReps = 3,
            )
        }
        return WorkoutUiState(
            connectionState = if (banner == Banner.DISCONNECTED) {
                ConnectionState.Disconnected
            } else {
                ConnectionState.Connected("Vee_1", "AA", PhoenixModel.VFormTrainer)
            },
            machineTeardownState = if (banner == Banner.RECOVERY) MachineTeardownState.RecoveryRequired(1L) else MachineTeardownState.Ready,
            workoutState = workoutState,
            workoutParameters = WorkoutParameters(
                programMode = if (case == Case.ECHO) ProgramMode.Echo else ProgramMode.OldSchool,
                reps = if (case == Case.AMRAP_NEXT) 0 else 10,
                weightPerCableKg = 45.4f,
                isAMRAP = case == Case.AMRAP_NEXT,
                echoLevel = EchoLevel.HARDER,
                eccentricLoad = EccentricLoad.LOAD_120,
            ),
            weightUnit = WeightUnit.LB,
            enableVideoPlayback = false,
            loadedRoutine = routine,
            currentExerciseIndex = if (screen == Screen.COUNTDOWN && case == Case.BODYWEIGHT_NEXT) 1 else 0,
            currentSetIndex = 1,
            autoplayEnabled = true,
            summaryCountdownSeconds = 10,
            weightStepKg = 0.453592f,
        )
    }

    private fun actions() = workoutActions(
        onScan = {}, onStopWorkout = {}, onSkipRest = {}, onSkipCountdown = {}, onProceedFromSummary = {},
        onRpeLogged = {}, onResetForNewWorkout = {}, onStartNextExercise = {}, onJumpToExercise = {},
        onUpdateParameters = {},
        kgToDisplay = { kg, u -> if (u == WeightUnit.LB) kg * 2.20462f else kg },
        displayToKg = { d, u -> if (u == WeightUnit.LB) d / 2.20462f else d },
        formatWeight = formatWeight,
    )

    @Composable
    private fun Host(width: Dp, height: Dp, fontScale: Float, content: @Composable () -> Unit) {
        val base = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(base.density, fontScale),
            LocalWindowSizeClass provides calculateWindowSizeClass(width, height),
        ) {
            MaterialTheme {
                Box(Modifier.size(width, height)) { content() }
            }
        }
    }

    private var composeView: View? = null

    private fun renderInScaffold(width: Dp, height: Dp, screen: Screen = Screen.REST, snackbar: String? = null) {
        val hostState = SnackbarHostState()
        val state = uiState(screen, Case.CABLE)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val view = LocalView.current
            SideEffect { composeView = view }
            if (snackbar != null) {
                LaunchedEffect(Unit) { hostState.showSnackbar(snackbar, duration = SnackbarDuration.Indefinite) }
            }
            Host(width, height, 1f) {
                ActiveWorkoutScaffold(hostState, snackbarAboveContent = state.hostsPinnedFooterCard) {
                    WorkoutTab(
                        state = state,
                        actions = actions(),
                        exerciseRepository = FakeExerciseRepository(),
                        modifier = Modifier.weight(1f).testTag(TAB_TAG),
                    )
                }
            }
        }
        settle()
    }

    private fun dispatchInsets(top: Int, bottom: Int, sides: Int) {
        rule.runOnUiThread {
            val view = requireNotNull(composeView)
            val density = view.resources.displayMetrics.density
            fun px(dp: Int) = (dp * density).roundToInt()
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(top), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(bottom)))
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(px(sides), 0, px(sides), 0))
                .build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        settle()
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
    }

    private fun exists(text: String) =
        rule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun textNode(text: String): SemanticsNodeInteraction? {
        val matcher = rule.onAllNodes(hasText(text) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
        return if (matcher.fetchSemanticsNodes().isEmpty()) null else matcher[0]
    }

    private fun textBoundsOrNull(text: String): DpRect? = textNode(text)?.getUnclippedBoundsInRoot()

    private fun textBounds(text: String): DpRect = requireNotNull(textBoundsOrNull(text)) { "\"$text\" is not rendered" }

    private fun buttonNode(label: String): SemanticsNodeInteraction? {
        val matcher = rule.onAllNodes(hasText(label, substring = true) and hasClickAction())
        return if (matcher.fetchSemanticsNodes().isEmpty()) null else matcher[0]
    }

    private fun buttonBounds(label: String): DpRect? = buttonNode(label)?.getUnclippedBoundsInRoot()

    /** UX-12: each timer button is at least 48 dp tall, its label is whole, and no two buttons overlap. */
    private fun checkTimerButtons(context: String, labels: List<String>, failures: MutableList<String>) {
        checkWhole(context, labels, failures)
        val buttons = labels.mapNotNull { label -> buttonBounds(label)?.let { label to it } }
        if (buttons.size != labels.size) failures += "$context: timer buttons missing (${buttons.map { it.first }})"
        buttons.forEach { (label, r) ->
            if (r.bottom - r.top < 47.5.dp) failures += "$context: $label button is ${r.bottom - r.top} tall"
        }
        for (i in buttons.indices) for (j in i + 1 until buttons.size) {
            val (a, ra) = buttons[i]
            val (b, rb) = buttons[j]
            if (ra.left < rb.right && rb.left < ra.right && ra.top < rb.bottom && rb.top < ra.bottom) {
                failures += "$context: $a $ra overlaps $b $rb"
            }
        }
    }

    /** Every listed text renders without ellipsis, a cut-off last line, or a line break inside a word. */
    private fun checkWhole(context: String, texts: List<String>, failures: MutableList<String>) {
        val rendered = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .mapNotNull { node -> layoutOf(node)?.let { Triple(it.layoutInput.text.text, it, node) } }
        texts.forEach { text ->
            val match = rendered.firstOrNull { it.first == text }
            if (match == null) {
                failures += "$context: \"$text\" is not rendered"
                return@forEach
            }
            val (_, layout, node) = match
            val lines = 0 until layout.lineCount
            val widestLine = lines.maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
            when {
                node.size.width <= 0 || node.size.height <= 0 -> failures += "$context: \"$text\" collapsed to ${node.size}"
                lines.any { layout.isLineEllipsized(it) } -> failures += "$context: \"$text\" is ellipsized"
                layout.getLineEnd(layout.lineCount - 1) < text.length -> failures += "$context: \"$text\" is cut after ${layout.lineCount} lines"
                widestLine > node.size.width + 1f -> failures += "$context: \"$text\" is ${widestLine}px wide in a ${node.size.width}px node"
                else -> lines.drop(1).map { layout.getLineStart(it) }
                    .filter { it in 1 until text.length && !text[it - 1].isWhitespace() && !text[it].isWhitespace() }
                    .takeIf { it.isNotEmpty() }
                    ?.let { failures += "$context: \"$text\" breaks inside a word at $it" }
            }
        }
    }

    private fun layoutOf(node: SemanticsNode): TextLayoutResult? {
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.firstOrNull()?.takeIf { node.config.getOrNull(SemanticsProperties.Text) != null }
    }

    private fun saveScreenshot(name: String) {
        File(outDir, name).outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private companion object {
        const val TAB_TAG = "workout-tab"
    }
}
