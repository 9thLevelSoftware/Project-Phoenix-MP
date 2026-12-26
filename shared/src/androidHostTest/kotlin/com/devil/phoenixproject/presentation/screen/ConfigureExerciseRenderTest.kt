package com.devil.phoenixproject.presentation.screen

import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.ProfileExerciseBaselineRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.VelocityOneRepMaxRepository
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.ScalingBasis
import com.devil.phoenixproject.domain.model.WarmupSet
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.usecase.ResolveRoutineScalingBaselineUseCase
import com.devil.phoenixproject.testutil.FakeCompletedSetRepository
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakePersonalRecordRepository
import com.devil.phoenixproject.testutil.FakeProfileExerciseBaselineRepository
import com.devil.phoenixproject.testutil.FakeUserProfileRepository
import com.devil.phoenixproject.testutil.FakeVelocityOneRepMaxRepository
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.saveDialog
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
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

private const val TALL = "w412dp-h2400dp-xhdpi"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TALL)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConfigureExerciseRenderTest {

    @get:Rule
    val rule = createComposeRule()

    private val records = FakePersonalRecordRepository()
    private var saved: RoutineExercise? = null

    @Before
    fun setUp() {
        val profiles = FakeUserProfileRepository().apply { setActiveProfileForTest(id = "default") }
        records.addRecord(
            PersonalRecord(
                exerciseId = "bench",
                exerciseName = "Bench Press",
                weightPerCableKg = 40f,
                reps = 8,
                oneRepMax = 50f,
                timestamp = 1L,
                workoutMode = "Old School",
                volume = 320f,
            ),
        )
        stopKoin()
        startKoin {
            modules(
                module {
                    single<VelocityOneRepMaxRepository> { FakeVelocityOneRepMaxRepository() }
                    single<ProfileExerciseBaselineRepository> { FakeProfileExerciseBaselineRepository() }
                    single<CompletedSetRepository> { FakeCompletedSetRepository() }
                    single<UserProfileRepository> { profiles }
                    single { ResolveRoutineScalingBaselineUseCase(records, get(), get(), get()) }
                },
            )
        }
    }

    @After
    fun tearDown() = stopKoin()

    private fun exercise(
        mode: ProgramMode = ProgramMode.OldSchool,
        equipment: String = "BAR",
    ) = RoutineExercise(
        id = "rex-1",
        exercise = Exercise(
            id = "bench",
            name = "Bench Press",
            muscleGroup = "Chest",
            muscleGroups = "Chest",
            equipment = equipment,
        ),
        orderIndex = 0,
        programMode = mode,
        setReps = listOf(10, null),
        weightPerCableKg = 20f,
    )

    private fun show(
        exercise: RoutineExercise,
        theme: ThemeMode = ThemeMode.DARK,
        fontScale: Float = 1f,
        scopeLabel: String? = null,
    ) {
        rule.setScreen(theme, fontScale) {
            ExerciseEditBottomSheet(
                exercise = exercise,
                weightUnit = WeightUnit.KG,
                enableVideoPlayback = false,
                kgToDisplay = { kg, _ -> kg },
                displayToKg = { v, _ -> v },
                exerciseRepository = FakeExerciseRepository(),
                personalRecordRepository = records,
                formatWeight = { kg, _ -> "${kg.toInt()} kg" },
                onSave = { saved = it },
                onDismiss = {},
                scopeLabel = scopeLabel,
            )
        }
        rule.waitForIdle()
    }

    private val cable = exercise().copy(
        usePercentOfPR = true,
        weightPercentOfPR = 80,
        dropSetEnabled = true,
        dropSetMinWeightKg = 10f,
        warmupSets = listOf(WarmupSet(reps = 12, percentOfWorking = 50), WarmupSet(reps = 8, percentOfWorking = 70)),
    )

    @Test
    fun cableDark() {
        show(cable)
        rule.saveDialog("configure_cable_dark.png")
    }

    @Test
    fun cableLight() {
        show(cable, ThemeMode.LIGHT)
        rule.saveDialog("configure_cable_light.png")
    }

    @Test
    fun echoPerSetRest() {
        show(exercise(ProgramMode.Echo).copy(perSetRestTime = true))
        rule.saveDialog("configure_echo_dark.png")
    }

    @Test
    fun bodyweight() {
        show(exercise(equipment = "").copy(duration = 30, setReps = listOf(null)), ThemeMode.LIGHT)
        rule.saveDialog("configure_bodyweight_light.png")
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun germanNarrowLargeText() {
        show(cable, fontScale = 1.3f)
        rule.saveDialog("configure_german_narrow.png")
    }

    // Issue #1522: Add Exercise in the final rest labels the sheet; the label must not cover the title.
    @Test
    fun scopeLabelSitsBelowTheHeader() {
        show(exercise(), ThemeMode.LIGHT, scopeLabel = "For this workout only")
        val subtitle = rule.onNodeWithText("Bench Press").fetchSemanticsNode().boundsInRoot
        val label = rule.onNodeWithText("For this workout only").fetchSemanticsNode().boundsInRoot
        assertTrue(label.top >= subtitle.bottom, "scope label $label overlaps the sheet header $subtitle")
    }

    @Test
    fun setModeAddSetAndSave() {
        show(exercise())
        rule.onNodeWithText("Add Set").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Duration").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Sets & Duration").assertExists()
        rule.onNodeWithText("Save").performClick()
        rule.waitForIdle()
        assertEquals(3, assertNotNull(saved).setReps.size)
    }

    @Test
    fun modeDropdownRowChangesTheMode() {
        show(exercise())
        rule.onNodeWithText("Old School").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Echo").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Eccentric Load").assertExists()
        rule.onNodeWithText("Weight Change Per Rep").assertDoesNotExist()
        rule.onNodeWithText("Save").performClick()
        rule.waitForIdle()
        assertEquals(ProgramMode.Echo, assertNotNull(saved).programMode)
    }

    @Test
    fun warmupRowTogglesAndPercentPillSelects() {
        show(exercise().copy(usePercentOfPR = true))
        rule.onNodeWithText("Add warm-up sets before working sets").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Apply 12-8-4 Preset (50%/70%/85%)").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Clear All").performScrollTo()
        rule.saveDialog("configure_warmups_dark.png")
        // The shared percent string prints its sign twice (listed in #1460), so match the number.
        rule.onNodeWithText("90%", substring = true).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Save").performClick()
        rule.waitForIdle()
        val result = assertNotNull(saved)
        assertEquals(90, result.weightPercentOfPR)
        assertEquals(3, result.warmupSets.size)
    }

    // Issue #1510: a PR is on screen but Est. 1RM has no source. Say why the PR does not
    // count and what does, instead of only "no data for the selected basis".
    @Test
    fun estimatedOneRepMaxWithoutSourceExplainsThePr() {
        show(exercise().copy(usePercentOfPR = true, scalingBasis = ScalingBasis.ESTIMATED_1RM))
        rule.onNodeWithText("No Est. 1RM source was found", substring = true).performScrollTo().assertExists()
        rule.onNodeWithText("Personal records log peak load", substring = true).performScrollTo().assertExists()
        rule.onNodeWithText("A Strength Assessment can also set one", substring = true).assertExists()
        rule.onNodeWithText("No data for the selected basis yet", substring = true).assertDoesNotExist()
        rule.saveDialog("configure_est_1rm_no_source_dark.png")
    }
}
