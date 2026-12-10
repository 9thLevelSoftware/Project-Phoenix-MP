package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import kotlin.math.sign
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.repository.BiomechanicsRepository
import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.RepMetricRepository
import com.devil.phoenixproject.domain.model.AlternateDirection
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ExerciseAlternate
import com.devil.phoenixproject.domain.model.PhoenixModel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.model.swappedTo
import com.devil.phoenixproject.presentation.manager.GroupedRoutineHistoryItem
import com.devil.phoenixproject.presentation.manager.MachineTeardownState
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.calculateWindowSizeClass
import com.devil.phoenixproject.testutil.FakeBiomechanicsRepository
import com.devil.phoenixproject.testutil.FakeCompletedSetRepository
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakeRepMetricRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
import java.io.FileOutputStream

/**
 * Exercise alternates in the UI: the Swap control on the between-sets Up Next card and the
 * routine overview, the swap sheet, and history showing the exercise actually performed.
 * Screenshots go to build/reports/ux-fix/alternates-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExerciseAlternatesUiTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val outDir = File("build/reports/ux-fix").apply { mkdirs() }

    private val squat = Exercise(id = "Split_Squat", name = "Bulgarian Split Squat", muscleGroup = "Legs", muscleGroups = "Quadriceps,Glutes", isBodyweightOverride = false)
    private val rdl = Exercise(id = "Romanian_Deadlift", name = "Romanian Deadlift", muscleGroup = "Hamstrings", muscleGroups = "Hamstrings,Glutes,Lower Back", isBodyweightOverride = false)
    private val conventional = Exercise(id = "Barbell_Deadlift", name = "Barbell Deadlift", muscleGroup = "Lower Back", muscleGroups = "Lower Back,Glutes,Hamstrings", isBodyweightOverride = false)
    private val goodMorning = Exercise(id = "Good_Morning", name = "Good Morning", muscleGroup = "Hamstrings", muscleGroups = "Hamstrings,Lower Back", isBodyweightOverride = false)
    private val stiffLeg = Exercise(id = "Stiff_Leg_Deadlift", name = "Stiff-Legged Deadlift", muscleGroup = "Hamstrings", muscleGroups = "Hamstrings", isBodyweightOverride = false)

    private val formatWeight: (Float, WeightUnit) -> String = { kg, unit ->
        val value = if (unit == WeightUnit.LB) kg * 2.20462f else kg
        "${value.toInt()} ${unit.name.lowercase()}"
    }

    private val rdlWithAlternates = RoutineExercise(
        id = "re2",
        exercise = rdl,
        orderIndex = 1,
        setReps = listOf(8, 8, 8),
        weightPerCableKg = 40f,
        programMode = ProgramMode.Echo,
        echoLevel = EchoLevel.HARDER,
        alternates = listOf(
            ExerciseAlternate(goodMorning, AlternateDirection.EASIER),
            ExerciseAlternate(conventional, AlternateDirection.HARDER),
        ),
    )

    private val swaps = mutableListOf<Pair<Int, Exercise?>>()
    private val pickerHolds = mutableListOf<Boolean>()

    @After
    fun tearDown() {
        runCatching { stopKoin() }
    }

    private fun library() = FakeExerciseRepository().apply {
        listOf(squat, rdl, conventional, goodMorning, stiffLeg).forEach { addExercise(it) }
    }

    private fun restState(next: RoutineExercise) = WorkoutUiState(
        connectionState = ConnectionState.Connected("Vee_1", "AA", PhoenixModel.VFormTrainer),
        machineTeardownState = MachineTeardownState.Ready,
        workoutState = WorkoutState.Resting(
            restSecondsRemaining = 75,
            nextExerciseName = next.exercise.displayName,
            isLastExercise = false,
            currentSet = 0,
            totalSets = 3,
            nextExerciseIndex = 1,
        ),
        workoutParameters = WorkoutParameters(
            programMode = ProgramMode.Echo,
            reps = 8,
            weightPerCableKg = 40f,
            echoLevel = EchoLevel.HARDER,
            eccentricLoad = EccentricLoad.LOAD_100,
        ),
        weightUnit = WeightUnit.LB,
        enableVideoPlayback = false,
        loadedRoutine = Routine(
            id = "r",
            name = "Legs",
            exercises = listOf(
                RoutineExercise(id = "re1", exercise = squat, orderIndex = 0, weightPerCableKg = 30f),
                next,
            ),
        ),
        currentExerciseIndex = 0,
        currentSetIndex = 2,
        autoplayEnabled = true,
        summaryCountdownSeconds = 10,
        weightStepKg = 0.453592f,
    )

    private fun actions() = workoutActions(
        onScan = {}, onStopWorkout = {}, onSkipRest = {}, onSkipCountdown = {}, onProceedFromSummary = {},
        onRpeLogged = {}, onResetForNewWorkout = {}, onStartNextExercise = {}, onJumpToExercise = {},
        onUpdateParameters = {},
        kgToDisplay = { kg, u -> if (u == WeightUnit.LB) kg * 2.20462f else kg },
        displayToKg = { d, u -> if (u == WeightUnit.LB) d / 2.20462f else d },
        formatWeight = formatWeight,
        onSwapExercise = { index, exercise ->
            swaps += index to exercise
            true
        },
        canSwapExercise = { true },
        onSwapPickerOpenChanged = { open -> pickerHolds += open },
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

    private fun settle() {
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
    }

    /**
     * Scrolls the node's scroll container until the node is inside it. Replaces performScrollTo,
     * which animates its scroll and waits for it: on the paused clock these tests need for the
     * rest screen's pulse, that wait never ends once a scroll is actually required.
     */
    private fun SemanticsNodeInteraction.scrollIntoView(): SemanticsNodeInteraction {
        repeat(6) {
            val node = fetchSemanticsNode()
            var container = node.parent
            while (container != null && SemanticsActions.ScrollBy !in container.config) container = container.parent
            container ?: return this
            val viewport = container.boundsInRoot
            val bounds = node.boundsInRoot
            val delta = when {
                bounds.bottom > viewport.bottom -> bounds.bottom - viewport.bottom
                bounds.top < viewport.top -> bounds.top - viewport.top
                else -> return this
            }
            val id = container.id
            rule.onNode(SemanticsMatcher("scroll container $id") { it.id == id })
                .performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy -> scrollBy(0f, delta + delta.sign * 16f) }
            settle()
            settle()
        }
        return this
    }

    private fun save(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        FileOutputStream(File(outDir, "alternates-$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun exists(text: String, substring: Boolean = false) =
        rule.onAllNodes(hasText(text, substring = substring), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun renderRest(width: Dp, height: Dp, fontScale: Float, next: RoutineExercise, restPaused: Boolean = false) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Host(width, height, fontScale) {
                WorkoutTab(
                    state = restState(next).copy(isRestPaused = restPaused),
                    actions = actions(),
                    exerciseRepository = library(),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        settle()
    }

    private fun assertRestCard(name: String) {
        val swap = rule.onAllNodes(hasText("Swap", substring = true) and hasClickAction())
        assertTrue("$name: Swap control is missing", swap.fetchSemanticsNodes().isNotEmpty())
        swap[0].scrollIntoView()
        settle()
        save(name)
        assertTrue("$name: Up next still names the exercise", exists("Romanian Deadlift"))
        assertTrue("$name: Skip Rest is still offered", exists("Skip", substring = true))
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun upNextCardOffersSwapPortrait() {
        renderRest(393.dp, 852.dp, 1f, rdlWithAlternates)
        assertRestCard("rest-up-next-393x852-fs1")
        assertTrue(exists("Swap · 2 options"))
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun upNextCardOffersSwapAtLargeText() {
        renderRest(393.dp, 852.dp, 2f, rdlWithAlternates)
        assertRestCard("rest-up-next-393x852-fs2")
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun upNextCardOffersSwapLandscape() {
        renderRest(852.dp, 393.dp, 1.5f, rdlWithAlternates)
        assertRestCard("rest-up-next-852x393-fs1.5")
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun swappedUpNextShowsTheAlternateAndWhatItReplaces() {
        val swapped = rdlWithAlternates.swappedTo(conventional)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Host(393.dp, 852.dp, 1f) {
                WorkoutTab(
                    state = restState(swapped).let { state ->
                        state.copy(workoutState = (state.workoutState as WorkoutState.Resting).copy(nextExerciseName = conventional.displayName))
                    },
                    actions = actions(),
                    exerciseRepository = library(),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        settle()
        rule.onAllNodes(hasText("Change") and hasClickAction())[0].scrollIntoView()
        settle()
        save("rest-swapped-393x852")
        assertTrue(exists("Barbell Deadlift"))
        assertTrue(exists("Instead of Romanian Deadlift"))
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun swapSheetListsAlternatesThenRelatedAndSwapsInOneTap() {
        renderRest(393.dp, 852.dp, 1f, rdlWithAlternates, restPaused = true)
        rule.onAllNodes(hasText("Swap", substring = true) and hasClickAction())[0].scrollIntoView().performClick()
        settle()
        settle()
        save("swap-sheet-393x852")
        assertTrue(exists("Swap exercise"))
        assertTrue(exists("ALTERNATES"))
        assertTrue(exists("Easier", substring = true))
        assertTrue(exists("Harder", substring = true))
        assertTrue("related library exercises are offered", exists("Stiff-Legged Deadlift"))

        rule.onAllNodes(hasText("Barbell Deadlift") and hasClickAction(), useUnmergedTree = false)
            .let { if (it.fetchSemanticsNodes().isNotEmpty()) it[0] else rule.onAllNodes(hasText("Barbell Deadlift"), useUnmergedTree = true)[0] }
            .performClick()
        settle()
        assertEquals(listOf(1 to conventional), swaps.map { it.first to it.second })
        assertTrue("the open picker holds rest autoplay: $pickerHolds", pickerHolds.dropLast(1).isNotEmpty() && pickerHolds.dropLast(1).all { it })
        assertEquals("and releases it on close: $pickerHolds", false, pickerHolds.last())
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun swapSheetOffersRelatedExercisesWithoutAlternates() {
        renderRest(393.dp, 852.dp, 1f, rdlWithAlternates.copy(alternates = emptyList()), restPaused = true)
        rule.onAllNodes(hasText("Swap", substring = true) and hasClickAction())[0].scrollIntoView().performClick()
        settle()
        settle()
        save("swap-sheet-related-only-393x852")
        assertTrue(!exists("ALTERNATES"))
        assertTrue(exists("RELATED"))
        assertTrue(exists("Barbell Deadlift"))
    }

    private fun renderOverview(width: Dp, height: Dp, fontScale: Float, exercise: RoutineExercise, name: String) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Host(width, height, fontScale) {
                ExerciseOverviewCard(
                    exercise = exercise,
                    exerciseIndex = 1,
                    isCompleted = false,
                    weightUnit = WeightUnit.LB,
                    formatWeight = formatWeight,
                    imageUrls = emptyList(),
                    adjustedWeight = 40f,
                    adjustedReps = 8,
                    isAMRAP = false,
                    isEchoMode = true,
                    echoLevel = EchoLevel.HARDER,
                    eccentricLoadPercent = 100,
                    sizing = routineOverviewSizing(),
                    onWeightChange = {},
                    onRepsChange = {},
                    onEchoLevelChange = {},
                    onEccentricLoadChange = {},
                    swapControl = {
                        com.devil.phoenixproject.presentation.components.ExerciseSwapControl(routineExercise = exercise, onClick = {})
                    },
                )
            }
        }
        settle()
        save(name)
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun overviewCardShowsSwapPortrait() {
        renderOverview(393.dp, 852.dp, 1f, rdlWithAlternates, "overview-393x852")
        assertTrue(exists("Swap · 2 options"))
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun overviewCardShowsSwapLandscapeSwapped() {
        renderOverview(852.dp, 393.dp, 1f, rdlWithAlternates.swappedTo(conventional), "overview-swapped-852x393")
        assertTrue(exists("Barbell Deadlift"))
        assertTrue(exists("Instead of Romanian Deadlift"))
        assertTrue(exists("Change"))
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun historyShowsTheExercisePerformed() {
        startKoin {
            modules(
                module {
                    single<RepMetricRepository> { FakeRepMetricRepository() }
                    single<CompletedSetRepository> { FakeCompletedSetRepository() }
                    single<BiomechanicsRepository> { FakeBiomechanicsRepository() }
                },
            )
        }
        fun session(id: String, exercise: Exercise, at: Long) = WorkoutSession(
            id = id,
            timestamp = at,
            mode = "Echo",
            reps = 8,
            weightPerCableKg = 40f,
            duration = 45_000L,
            totalReps = 8,
            workingReps = 8,
            exerciseId = exercise.id,
            exerciseName = exercise.name,
            routineSessionId = "rs-1",
            routineName = "Legs",
            routineId = "r",
        )
        val sessions = listOf(
            session("s1", squat, 1_000L),
            session("s2", conventional, 2_000L),
            session("s3", conventional, 3_000L),
        )
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Host(393.dp, 852.dp, 1f) {
                HistoryTab(
                    groupedWorkoutHistory = listOf(
                        GroupedRoutineHistoryItem(
                            routineSessionId = "rs-1",
                            routineName = "Legs",
                            sessions = sessions,
                            totalDuration = 135_000L,
                            totalReps = 24,
                            exerciseCount = 2,
                            timestamp = 1_000L,
                        ),
                    ),
                    weightUnit = WeightUnit.LB,
                    formatWeight = formatWeight,
                    kgToDisplay = { kg, _ -> kg * 2.20462f },
                    onDeleteWorkout = {},
                    onDeleteRoutineGroup = { _, _ -> },
                    exerciseRepository = library(),
                )
            }
        }
        settle()
        rule.onAllNodes(hasText("Legs", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
        val routineCard = rule.onAllNodes(hasText("Legs", substring = true) and hasClickAction())
        if (routineCard.fetchSemanticsNodes().isNotEmpty()) {
            routineCard[0].performClick()
            settle()
        }
        save("history-routine-393x852")
        assertTrue("history names the swapped-in exercise", exists("Barbell Deadlift", substring = true))
        assertTrue("history never shows the prescribed exercise", !exists("Romanian Deadlift", substring = true))
    }
}
