package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.data.repository.TrainingCycleRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.data.sync.PortalTokenStorage
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineGroup
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.usecase.RoutineTimeEstimator
import com.devil.phoenixproject.presentation.navigation.NavGraph
import com.devil.phoenixproject.presentation.navigation.NavigationRoutes
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.viewmodel.RoutineCsvViewModel
import com.devil.phoenixproject.presentation.util.PlatformAccessibilitySettings
import com.devil.phoenixproject.ui.theme.ThemeMode
import com.devil.phoenixproject.util.CsvExporter
import com.devil.phoenixproject.util.CsvImporter
import com.devil.phoenixproject.util.CsvImportResult
import com.russhwolf.settings.MapSettings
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

/**
 * #1536: a named Daily Routines group must stay open across a push/pop of the
 * screen's back-stack entry, and must start closed on a fresh visit. Runs the
 * shipping NavGraph; the open-group state is only kept if it is saved with the
 * back-stack entry (rememberSaveable), not plain remember.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w402dp-h874dp-xxhdpi")
class DailyRoutinesNavigationPersistenceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var fixture: RoutineCompleteRuntimeFixture
    private lateinit var nav: NavHostController

    @Before fun setUp() {
        fixture = RoutineCompleteRuntimeFixture()
        fixture.fakeWorkoutRepository.addRoutine(
            Routine(id = "legs", name = "Leg Day A", groupId = "ppl"),
        )
        fixture.fakeWorkoutRepository.addRoutine(
            Routine(id = "full", name = "Full Body Express"),
        )
        // The fixture has no SQLDelight group repository, so seed the coordinator's group flow directly.
        fixture.viewModel.workoutSessionManager.coordinator._routineGroups.value =
            listOf(RoutineGroup(id = "ppl", name = HEADING))
        startKoin {
            modules(module {
                single<WorkoutRepository> { fixture.fakeWorkoutRepository }
                single { RoutineTimeEstimator(fixture.fakeWorkoutRepository) }
                single<ExerciseRepository> { fixture.fakeExerciseRepository }
                single<UserProfileRepository> { fixture.fakeUserProfileRepository }
                single<TrainingCycleRepository> { fixture.fakeTrainingCycleRepository }
                single<PersonalRecordRepository> { fixture.fakePersonalRecordRepository }
                single { PortalTokenStorage(MapSettings()) }
                single<CsvExporter> { NoCsvExporter }
                single<CsvImporter> { object : CsvImporter {
                    override suspend fun importFromCsv(uri: String, profileId: String) =
                        CsvImportResult(imported = 0, skipped = 0, failed = 0)
                } }
                factory { RoutineCsvViewModel(get(), get(), get()) }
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

    @Test fun openGroupSurvivesEditorPushAndPop() {
        openDailyRoutines()
        assertClosed()
        rule.onNodeWithText(HEADING).performClick()
        rule.onNodeWithText("Leg Day A").assertIsDisplayed()

        rule.runOnIdle { nav.navigate(NavigationRoutes.RoutineEditor.createRoute("legs")) }
        rule.waitForIdle()
        assertEquals(NavigationRoutes.RoutineEditor.route, currentRoute())
        back()

        assertEquals(NavigationRoutes.DailyRoutines.route, currentRoute())
        rule.onNodeWithText("Leg Day A").assertIsDisplayed()
    }

    @Test fun freshVisitAfterHomeStartsClosedAgain() {
        openDailyRoutines()
        rule.onNodeWithText(HEADING).performClick()
        rule.onNodeWithText("Leg Day A").assertIsDisplayed()

        rule.runOnIdle { nav.popBackStack(NavigationRoutes.Home.route, inclusive = false) }
        rule.waitForIdle()
        assertEquals(NavigationRoutes.Home.route, currentRoute())
        openDailyRoutines()
        assertClosed()
    }

    private fun openDailyRoutines() {
        rule.runOnIdle { nav.navigate(NavigationRoutes.DailyRoutines.route) }
        rule.waitForIdle()
        assertEquals(NavigationRoutes.DailyRoutines.route, currentRoute())
    }

    private fun assertClosed() {
        rule.onNodeWithText(HEADING).assertIsDisplayed()
        rule.onNodeWithText("Leg Day A").assertDoesNotExist()
        rule.onNodeWithText("Full Body Express").assertIsDisplayed()
    }

    private fun currentRoute() = nav.currentBackStackEntry?.destination?.route
    private fun back() { rule.runOnIdle { nav.popBackStack() }; rule.waitForIdle() }

    private object NoCsvExporter : CsvExporter {
        override fun exportPersonalRecords(personalRecords: List<PersonalRecord>, exerciseNames: Map<String, String>, weightUnit: WeightUnit, formatWeight: (Float, WeightUnit) -> String): Result<String> = error("Unexpected export")
        override fun exportWorkoutHistory(workoutSessions: List<WorkoutSession>, exerciseNames: Map<String, String>, weightUnit: WeightUnit, formatWeight: (Float, WeightUnit) -> String): Result<String> = error("Unexpected export")
        override fun exportPRProgression(personalRecords: List<PersonalRecord>, exerciseNames: Map<String, String>, weightUnit: WeightUnit, formatWeight: (Float, WeightUnit) -> String): Result<String> = error("Unexpected export")
        override fun shareCSV(fileUri: String, fileName: String) = error("Unexpected share")
    }

    private companion object {
        const val HEADING = "Push / Pull / Legs"
    }
}
