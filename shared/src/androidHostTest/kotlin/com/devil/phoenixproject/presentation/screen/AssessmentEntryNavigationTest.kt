package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.savedstate.read
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.data.repository.TrainingCycleRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.domain.assessment.AssessmentEngine
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.presentation.navigation.NavGraph
import com.devil.phoenixproject.presentation.navigation.NavigationRoutes
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.PlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.viewmodel.AssessmentViewModel
import com.devil.phoenixproject.testutil.FakeAssessmentRepository
import com.devil.phoenixproject.ui.theme.ThemeMode
import com.devil.phoenixproject.util.CsvExporter
import com.devil.phoenixproject.util.CsvImporter
import com.devil.phoenixproject.util.CsvImportResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Exercises the shipping graph and screens, with repository and CSV boundary fakes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w402dp-h874dp-xxhdpi")
class AssessmentEntryNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var fixture: RoutineCompleteRuntimeFixture
    private lateinit var nav: NavHostController

    @Before fun setUp() {
        fixture = RoutineCompleteRuntimeFixture()
        fixture.fakeUserProfileRepository.setActiveProfileForTest("athlete-a")
        startKoin {
            modules(module {
                single<UserProfileRepository> { fixture.fakeUserProfileRepository }
                single<TrainingCycleRepository> { fixture.fakeTrainingCycleRepository }
                single<PersonalRecordRepository> { fixture.fakePersonalRecordRepository }
                single<CsvExporter> { NoCsvExporter }
                single<CsvImporter> { object : CsvImporter {
                    override suspend fun importFromCsv(uri: String, profileId: String) =
                        CsvImportResult(imported = 0, skipped = 0, failed = 0)
                } }
                factory { AssessmentViewModel(fixture.fakeExerciseRepository, FakeAssessmentRepository(), AssessmentEngine()) }
            })
        }
        rule.setContent {
            // Home's fire particles continuously request frames; navigation is not an animation test.
            CompositionLocalProvider(LocalPlatformAccessibilitySettings provides PlatformAccessibilitySettings(reduceMotion = true)) {
                MaterialTheme {
                    nav = rememberNavController()
                    NavGraph(nav, fixture.viewModel, fixture.fakeExerciseRepository, ThemeMode.SYSTEM,
                        {}, false, false, {}, {}, {})
                }
            }
        }
        rule.waitForIdle()
    }

    @After fun tearDown() { fixture.close(); stopKoin() }

    @Test fun homeReadySwitchAndBackReturnToHome() {
        val shortcut = rule.onNodeWithContentDescription("Open Strength Assessment picker")
        rule.runOnIdle { fixture.fakeUserProfileRepository.emitSwitchingForTest("athlete-b") }
        shortcut.assertIsNotEnabled()
        rule.runOnIdle { fixture.fakeUserProfileRepository.setActiveProfileForTest("athlete-b") }
        shortcut.assertIsEnabled().performClick()
        assertPickerOwner("athlete-b")
        back()
        assertEquals(NavigationRoutes.Home.route, currentRoute())
    }

    @Test fun homePickerInvalidatesOnSwitchAndCanReopenForNewOwner() {
        rule.onNodeWithContentDescription("Open Strength Assessment picker").performClick()
        assertPickerOwner("athlete-a")
        rule.runOnIdle { fixture.fakeUserProfileRepository.emitSwitchingForTest("athlete-b") }
        rule.waitForIdle()
        assertEquals(NavigationRoutes.Home.route, currentRoute())
        rule.runOnIdle { fixture.fakeUserProfileRepository.setActiveProfileForTest("athlete-b") }
        rule.onNodeWithContentDescription("Open Strength Assessment picker").performClick()
        assertPickerOwner("athlete-b")
    }

    @Test fun progressPickerBackReturnsToProgress() {
        openProgress()
        openProgressPicker()
        assertPickerOwner("athlete-a")
        back()
        assertEquals(NavigationRoutes.Analytics.route, currentRoute())
        rule.onNodeWithText("Strength Assessment").assertExists()
    }

    @Test fun progressPickerInvalidatesOnSwitchAndReopensForNewOwner() {
        openProgress()
        openProgressPicker()
        assertPickerOwner("athlete-a")
        rule.runOnIdle { fixture.fakeUserProfileRepository.emitSwitchingForTest("athlete-b") }
        rule.waitForIdle()
        assertEquals(NavigationRoutes.Analytics.route, currentRoute())
        rule.runOnIdle { fixture.fakeUserProfileRepository.setActiveProfileForTest("athlete-b") }
        openProgressPicker()
        assertPickerOwner("athlete-b")
    }

    private fun openProgress() {
        rule.runOnIdle { nav.navigate(NavigationRoutes.Analytics.route) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Progress tracking").performClick()
    }

    private fun openProgressPicker() {
        rule.onNode(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToNode(hasText("Strength Assessment"))
        rule.onNodeWithText("Strength Assessment").performClick()
        rule.waitForIdle()
    }

    private fun assertPickerOwner(owner: String) {
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(NavigationRoutes.StrengthAssessmentPicker.route, currentRoute())
            assertEquals(owner, nav.currentBackStackEntry?.arguments?.read { getStringOrNull("profileId") })
        }
    }

    private fun currentRoute() = nav.currentBackStackEntry?.destination?.route
    private fun back() { rule.runOnIdle { nav.popBackStack() }; rule.waitForIdle() }

    private object NoCsvExporter : CsvExporter {
        override fun exportPersonalRecords(personalRecords: List<PersonalRecord>, exerciseNames: Map<String, String>, weightUnit: WeightUnit, formatWeight: (Float, WeightUnit) -> String): Result<String> = error("Unexpected export")
        override fun exportWorkoutHistory(workoutSessions: List<WorkoutSession>, exerciseNames: Map<String, String>, weightUnit: WeightUnit, formatWeight: (Float, WeightUnit) -> String): Result<String> = error("Unexpected export")
        override fun exportPRProgression(personalRecords: List<PersonalRecord>, exerciseNames: Map<String, String>, weightUnit: WeightUnit, formatWeight: (Float, WeightUnit) -> String): Result<String> = error("Unexpected export")
        override fun shareCSV(fileUri: String, fileName: String) = error("Unexpected share")
    }
}
