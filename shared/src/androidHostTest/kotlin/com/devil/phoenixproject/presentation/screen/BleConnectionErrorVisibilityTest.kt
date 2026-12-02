package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.devil.phoenixproject.presentation.util.TestTags
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.data.repository.ProfileExerciseBaselineRepository
import com.devil.phoenixproject.data.repository.ScannedDevice
import com.devil.phoenixproject.data.repository.TrainingCycleRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.data.sync.PortalTokenStorage
import com.devil.phoenixproject.data.sync.ServerDeletionNotice
import com.devil.phoenixproject.data.sync.SyncManager
import com.devil.phoenixproject.data.sync.SyncState
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.usecase.RoutineTimeEstimator
import com.devil.phoenixproject.domain.usecase.TemplateConverter
import com.devil.phoenixproject.presentation.navigation.NavigationRoutes
import com.devil.phoenixproject.presentation.viewmodel.ProfileSwitcherViewModel
import com.devil.phoenixproject.presentation.viewmodel.MainViewModel
import com.devil.phoenixproject.presentation.viewmodel.RoutineCsvViewModel
import com.devil.phoenixproject.testutil.WorkoutStateFixtures
import com.devil.phoenixproject.ui.theme.ThemeMode
import com.russhwolf.settings.MapSettings
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w402dp-h874dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BleConnectionErrorVisibilityTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private lateinit var fixture: RoutineCompleteRuntimeFixture
    private var navController: NavHostController? = null

    @Before
    fun setUp() {
        fixture = RoutineCompleteRuntimeFixture()
        val syncManager = mockk<SyncManager>(relaxed = true).also {
            every { it.syncState } returns MutableStateFlow(SyncState.Idle)
            every { it.isAuthenticated } returns MutableStateFlow(false)
            every { it.lastSyncTime } returns MutableStateFlow(0L)
            every { it.serverDeletionNotice } returns MutableStateFlow<ServerDeletionNotice?>(null)
        }
        stopKoin()
        startKoin {
            modules(
                module {
                    single<UserProfileRepository> { fixture.fakeUserProfileRepository }
                    single<TrainingCycleRepository> { fixture.fakeTrainingCycleRepository }
                    single<WorkoutRepository> { fixture.fakeWorkoutRepository }
                    single<ExerciseRepository> { fixture.fakeExerciseRepository }
                    single<PersonalRecordRepository> { fixture.fakePersonalRecordRepository }
                    single<ProfileExerciseBaselineRepository> { fixture.fakeBaselineRepository }
                    single { PortalTokenStorage(MapSettings()) }
                    single<SyncManager> { syncManager }
                    single { RoutineTimeEstimator(get()) }
                    single { TemplateConverter(get(), get()) }
                    viewModel { RoutineCsvViewModel(get(), get(), get()) }
                    single { com.devil.phoenixproject.data.csv.CsvImportInbox() }
                },
            )
        }
    }

    @After
    fun tearDown() {
        fixture.close()
        stopKoin()
    }

    private fun launchShell(initialRoute: String? = null, viewModel: MainViewModel = fixture.viewModel) {
        val profileSwitcherViewModel = ProfileSwitcherViewModel(fixture.fakeUserProfileRepository)
        rule.setContent {
            val nav = rememberNavController().also { navController = it }
            EnhancedMainScreen(
                viewModel = viewModel,
                exerciseRepository = fixture.fakeExerciseRepository,
                themeMode = ThemeMode.SYSTEM,
                onThemeModeChange = {},
                dynamicColorAvailable = false,
                dynamicColorEnabled = false,
                onDynamicColorEnabledChange = {},
                profileSwitcherViewModel = profileSwitcherViewModel,
                navController = nav,
            )
            if (initialRoute != null) {
                LaunchedEffect(initialRoute) {
                    var waitedMs = 0
                    while (nav.currentBackStack.value.isEmpty() && waitedMs < 10_000) {
                        kotlinx.coroutines.delay(25)
                        waitedMs += 25
                    }
                    nav.navigate(initialRoute)
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun chooserUsesCurrentQualifiedRowsAndForwardsTappedIdentity() {
        val old = ScannedDevice("vEe_Gym", "AA:01", -70, 1L)
        val current = old.copy(rssi = -40, scanGeneration = 2L)
        val other = current.copy(address = "AA:02")
        val vit = ScannedDevice("vit200", "AA:03")
        val phoenix = ScannedDevice("pHoEnIx", "AA:04")
        val removed = ScannedDevice("VIT_old", "AA:05")
        val unrelated = ScannedDevice("NotPhoenix", "AA:06")
        val devices = MutableStateFlow(listOf(old, removed))
        val vm = spyk(fixture.viewModel)
        every { vm.scannedDevices } returns devices
        fixture.fakeBleRepository.simulateScanning()
        launchShell(NavigationRoutes.DailyRoutines.route, vm)

        rule.onNodeWithText("VIT_old (AA:05)").assertIsDisplayed()
        rule.runOnIdle { devices.value = listOf(other, current, vit, phoenix, unrelated) }
        rule.onNodeWithText("VIT_old (AA:05)").assertDoesNotExist()
        rule.onNodeWithText("NotPhoenix (AA:06)").assertDoesNotExist()
        rule.onNodeWithText("vEe_Gym (AA:02)").assertIsDisplayed()
        rule.onNodeWithText("vit200 (AA:03)").assertIsDisplayed()
        rule.onNodeWithText("pHoEnIx (AA:04)").assertIsDisplayed()
        rule.onNodeWithText("vEe_Gym (AA:01)").performClick()
        verify(exactly = 1) { vm.connectToDevice(refEq(current)) }

        rule.waitUntil(timeoutMillis = 5_000) {
            (fixture.viewModel.connectionState.value as? ConnectionState.Connected)?.deviceAddress == current.address
        }
        rule.onNodeWithText("Select your trainer").assertDoesNotExist()
        rule.runOnIdle { fixture.fakeBleRepository.simulateDisconnect() }
        rule.onNodeWithText("Select your trainer").assertDoesNotExist()
    }

    @Test
    fun recoverySuppressesChooserEvenWithQualifiedRowsWhileScanning() {
        val recovery = MutableStateFlow(false)
        val devices = MutableStateFlow(listOf(ScannedDevice("Headphones", "AA:01")))
        val vm = spyk(fixture.viewModel)
        every { vm.machineSafetyRecoveryInProgress } returns recovery
        every { vm.scannedDevices } returns devices
        fixture.fakeBleRepository.simulateScanning()
        launchShell(NavigationRoutes.DailyRoutines.route, vm)

        rule.onNodeWithText("Select your trainer").assertDoesNotExist()
        rule.runOnIdle { devices.value = listOf(ScannedDevice("Phoenix", "AA:02")) }
        rule.onNodeWithText("Select your trainer").assertIsDisplayed()
        rule.runOnIdle { recovery.value = true }
        rule.onNodeWithText("Select your trainer").assertDoesNotExist()
        rule.onNodeWithText("Phoenix (AA:02)").assertDoesNotExist()
    }

    @Test
    fun retryFromTopBarShowsFreshDiscoveryOutcomeThenConnects() {
        launchShell(NavigationRoutes.DailyRoutines.route)
        val connect = rule.onNodeWithContentDescription("Tap to connect to machine")
        // Inject the two repository outcomes, not radio activity or the dialog state.
        // The phone retries via Connect after dismissing its error dialog.
        for (outcome in listOf("No trainer found", "Devices seen, trainer not identified")) {
            fixture.fakeBleRepository.connectResult = Result.failure(IllegalStateException(outcome))
            connect.performClick()
            rule.waitUntil(timeoutMillis = 5_000) { fixture.viewModel.connectionError.value == outcome }
            // Kable ends a discovery timeout disconnected; the generic fake ends a
            // failed connect in Error. Supply the timeout's terminal radio state too.
            rule.runOnIdle { fixture.fakeBleRepository.simulateDisconnect() }
            rule.onNodeWithText(outcome).assertIsDisplayed()
            rule.onNodeWithText("Select your trainer").assertDoesNotExist()
            rule.onNodeWithText("OK").performClick()
            rule.onNodeWithText(outcome).assertDoesNotExist()
        }
        fixture.fakeBleRepository.connectResult = Result.success(Unit)
        connect.performClick()
        rule.waitUntil(timeoutMillis = 5_000) { fixture.viewModel.connectionState.value is ConnectionState.Connected }
        rule.onNodeWithText("Connection Failed").assertDoesNotExist()
        rule.onNodeWithText("Select your trainer").assertDoesNotExist()
    }

    @Test
    fun topBarConnectFailure_surfacesSingleConnectionErrorDialogAndClearsOnDismiss() {
        fixture.fakeBleRepository.shouldFailConnect = true
        launchShell(initialRoute = NavigationRoutes.DailyRoutines.route)

        rule.onNodeWithContentDescription("Tap to connect to machine").performClick()
        rule.waitUntil(timeoutMillis = 5_000) {
            fixture.viewModel.connectionError.value != null
        }
        rule.waitForIdle()

        rule.onAllNodesWithText("Connection Failed").assertCountEquals(1)
        rule.onNodeWithText("No devices found").assertIsDisplayed()

        rule.onNodeWithText("OK").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Connection Failed").assertDoesNotExist()
    }

    @Test
    fun routineOverviewConnectFailure_surfacesConnectionErrorDialog() {
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 2)
        routine.exercises.forEach { fixture.fakeExerciseRepository.addExercise(it.exercise) }
        fixture.fakeWorkoutRepository.addRoutine(routine)
        fixture.viewModel.enterRoutineOverview(routine)
        fixture.fakeBleRepository.shouldFailConnect = true

        launchShell(initialRoute = NavigationRoutes.RoutineOverview.route)
        rule.waitUntil(timeoutMillis = 5_000) {
            fixture.viewModel.routineFlowState.value is RoutineFlowState.Overview
        }
        rule.waitForIdle()

        // Tap Start on RoutineOverviewScreen -> ensureConnection fails
        rule.onNodeWithTag(TestTags.ACTION_START_ROUTINE_EXERCISE).performClick()
        rule.waitUntil(timeoutMillis = 5_000) {
            fixture.viewModel.connectionError.value != null
        }
        rule.waitForIdle()

        rule.onAllNodesWithText("Connection Failed").assertCountEquals(1)
        rule.onNodeWithText("No devices found").assertIsDisplayed()

        rule.onNodeWithText("OK").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Connection Failed").assertDoesNotExist()
    }

    @Test
    fun setReadyScreen_connectionFailureSurfacesDialogThroughEnhancedMainScreen() {
        val routine = WorkoutStateFixtures.createTestRoutine(exerciseCount = 1, setsPerExercise = 2)
        routine.exercises.forEach { fixture.fakeExerciseRepository.addExercise(it.exercise) }
        fixture.fakeWorkoutRepository.addRoutine(routine)
        fixture.viewModel.workoutSessionManager.loadRoutine(routine)
        fixture.viewModel.enterSetReadyWithAdjustments(0, 0, 20f, 10)
        fixture.fakeBleRepository.shouldFailConnect = true

        launchShell(initialRoute = NavigationRoutes.SetReady.route)

        // Trigger ensureConnection failure while SetReadyScreen is active (e.g. via top bar or reconnect)
        rule.onNodeWithContentDescription("Tap to connect to machine").performClick()
        rule.waitUntil(timeoutMillis = 5_000) {
            fixture.viewModel.connectionError.value != null
        }
        rule.waitForIdle()

        rule.onAllNodesWithText("Connection Failed").assertCountEquals(1)
        rule.onNodeWithText("No devices found").assertIsDisplayed()
    }
}
