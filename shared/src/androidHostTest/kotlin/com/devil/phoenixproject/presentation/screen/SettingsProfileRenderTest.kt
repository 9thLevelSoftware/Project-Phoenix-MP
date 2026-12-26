package com.devil.phoenixproject.presentation.screen

import com.devil.phoenixproject.data.repository.ActiveProfileContext
import com.devil.phoenixproject.presentation.components.ProfilePreferenceSections
import androidx.compose.ui.test.isDialog
import kotlin.test.assertEquals
import io.mockk.verify
import io.mockk.coVerify
import androidx.compose.ui.test.performClick
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.preferences.RoutineEffortMode
import com.devil.phoenixproject.data.ble.ContactReportState
import com.devil.phoenixproject.data.ble.InnodigymP1Diagnostics
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.ble.HrmCapabilities
import com.devil.phoenixproject.data.ble.HrmCapabilityState
import com.devil.phoenixproject.data.maintenance.TelemetryCompactionService
import com.devil.phoenixproject.data.preferences.PreferencesManager
import com.devil.phoenixproject.data.repository.AuthRepository
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.OwnershipTransferRepository
import com.devil.phoenixproject.data.repository.ProfileRecoveryRepository
import com.devil.phoenixproject.data.repository.ScannedDevice
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.sync.SyncTriggerManager
import com.devil.phoenixproject.domain.model.BleCompatibilitySetting
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.HrMeasurement
import com.devil.phoenixproject.domain.model.WeightTextScale
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.usecase.CurrentOneRepMax
import com.devil.phoenixproject.domain.usecase.CurrentOneRepMaxSource
import com.devil.phoenixproject.domain.usecase.ResolveCurrentOneRepMaxUseCase
import com.devil.phoenixproject.presentation.components.HrmSensorSettingsCard
import com.devil.phoenixproject.presentation.components.ProfileExerciseInsights
import com.devil.phoenixproject.presentation.util.TestTags
import com.devil.phoenixproject.presentation.viewmodel.ProfileLoadable
import com.devil.phoenixproject.presentation.viewmodel.ProfilePrHighlights
import com.devil.phoenixproject.presentation.viewmodel.ProfileViewModel
import com.devil.phoenixproject.testutil.FakeAssessmentRepository
import com.devil.phoenixproject.testutil.FakeDataBackupManager
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakeExternalMeasurementRepository
import com.devil.phoenixproject.testutil.FakePersonalRecordRepository
import com.devil.phoenixproject.testutil.FakePreferencesManager
import com.devil.phoenixproject.testutil.FakeUserProfileRepository
import com.devil.phoenixproject.testutil.FakeVelocityOneRepMaxRepository
import com.devil.phoenixproject.testutil.FakeWorkoutRepository
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import com.devil.phoenixproject.util.BackupDestination
import com.devil.phoenixproject.util.BackupStats
import com.devil.phoenixproject.util.DataBackupManager
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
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

/** Renders the realigned Settings, Profile insights and heart rate sensor states for review. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h2600dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsProfileRenderTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var profileRepo: FakeUserProfileRepository
    private lateinit var exerciseRepo: FakeExerciseRepository
    private lateinit var profileViewModel: ProfileViewModel

    @Before
    fun setUp() {
        profileRepo = FakeUserProfileRepository().apply {
            setActiveProfileForTest("default")
        }
        exerciseRepo = FakeExerciseRepository()
        val workoutRepo = FakeWorkoutRepository()
        val prRepo = FakePersonalRecordRepository()
        val velocityRepo = FakeVelocityOneRepMaxRepository()
        val assessmentRepo = FakeAssessmentRepository()
        val measurementsRepo = FakeExternalMeasurementRepository()

        profileViewModel = ProfileViewModel(
            profiles = profileRepo,
            exercises = exerciseRepo,
            workouts = workoutRepo,
            personalRecords = prRepo,
            resolveCurrentOneRepMax = ResolveCurrentOneRepMaxUseCase(
                velocityRepository = velocityRepo,
                assessmentRepository = assessmentRepo,
                workoutRepository = workoutRepo,
            ),
            externalMeasurements = measurementsRepo,
        )

        val syncTriggerManager = mockk<SyncTriggerManager>(relaxed = true).also {
            every { it.hasPersistentError } returns MutableStateFlow(false)
        }
        val recoveryRepo = mockk<ProfileRecoveryRepository>(relaxed = true)
        val ownershipRepo = mockk<OwnershipTransferRepository>(relaxed = true)
        val authRepo = mockk<AuthRepository>(relaxed = true)
        val hrmBleManager = mockk<HrmBleManager>(relaxed = true).also {
            every { it.connectionState } returns MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
            every { it.scannedDevices } returns MutableStateFlow<List<ScannedDevice>>(emptyList())
            every { it.batteryLevel } returns MutableStateFlow<Int?>(null)
            every { it.hrMeasurement } returns MutableStateFlow<HrMeasurement?>(null)
            every { it.capabilities } returns MutableStateFlow(HrmCapabilities())
            every { it.rememberedAddress } returns MutableStateFlow<String?>(null)
            every { it.rememberedName } returns MutableStateFlow<String?>(null)
            every { it.isAutoReconnectEnabled } returns MutableStateFlow(false)
            every { it.isRawEcgStorageEnabled } returns MutableStateFlow(false)
            every { it.torsoPitchDeg } returns MutableStateFlow<Double?>(null)
            every { it.torsoRollDeg } returns MutableStateFlow<Double?>(null)
            every { it.dynamicAccMg } returns MutableStateFlow<Int?>(null)
        }

        stopKoin()
        startKoin {
            modules(
                module {
                    single<DataBackupManager> { FakeDataBackupManager() }
                    single<InnodigymP1Diagnostics> { mockk() }
                    single<TelemetryCompactionService> { mockk() }
                    single<PreferencesManager> { FakePreferencesManager() }
                    single<ExerciseRepository> { exerciseRepo }
                    single<UserProfileRepository> { profileRepo }
                    single { syncTriggerManager }
                    single { recoveryRepo }
                    single { ownershipRepo }
                    single { authRepo }
                    single { hrmBleManager }
                },
            )
        }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @androidx.compose.runtime.Composable
    private fun Settings(routineEffort: Pair<String, RoutineEffortMode>? = null) {
        Surface {
            SettingsTab(
                enableVideoPlayback = true,
                themeMode = ThemeMode.DARK,
                dynamicColorAvailable = true,
                dynamicColorEnabled = false,
                onEnableVideoPlaybackChange = {},
                onThemeModeChange = {},
                onDynamicColorEnabledChange = {},
                onDeleteAllWorkouts = {},
                onNavigateToConnectionLogs = {},
                onNavigateToDiagnostics = {},
                onNavigateToLinkAccount = {},
                onNavigateToIntegrations = {},
                onSetTitle = {},
                onTestSounds = {},
                bleCompatibilityMode = BleCompatibilitySetting.AUTO,
                onBleCompatibilityModeChange = {},
                autoBackupEnabled = true,
                onAutoBackupEnabledChange = {},
                includeRawTelemetryInBackups = false,
                onIncludeRawTelemetryInBackupsChange = {},
                backupStats = BackupStats(fileCount = 3, totalBytes = 1_258_000),
                onOpenBackupFolder = {},
                backupDestination = BackupDestination.Custom("content://backups", "Phoenix backups"),
                onBackupDestinationChange = {},
                selectedLanguage = "en",
                onLanguageChange = {},
                weightTextScale = WeightTextScale.STANDARD,
                onWeightTextScaleChange = {},
                routineEffortSelection = routineEffort,
            )
        }
    }

    @Test
    fun settingsDark() {
        rule.setScreen(ThemeMode.DARK) { Settings() }
        rule.saveScreen("settings-dark.png")
    }

    @Test
    fun settingsLight() {
        rule.setScreen(ThemeMode.LIGHT) { Settings() }
        rule.saveScreen("settings-light.png")
    }

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun settingsNarrowLargeText() {
        rule.setScreen(ThemeMode.DARK, fontScale = 1.3f) { Settings() }
        rule.saveScreen("settings-narrow.png")
    }

    @Test
    fun routineEffortSettingsAfterEachSet() {
        rule.setScreen(ThemeMode.DARK) { Settings("default" to RoutineEffortMode.AFTER_EACH_SET) }
        rule.onNodeWithText("Rate routine effort").assertIsDisplayed()
        rule.saveScreen("routine-effort-settings-after-each-set.png")
    }

    @Test
    fun routineEffortSettingsAtEnd() {
        rule.setScreen(ThemeMode.DARK) { Settings("default" to RoutineEffortMode.AT_END) }
        rule.onNodeWithText("Rate routine effort").assertIsDisplayed()
        rule.saveScreen("routine-effort-settings-at-end.png")
    }

    @androidx.compose.runtime.Composable
    private fun Profile() {
        Surface {
            ProfileScreen(
                onOpenProfileSwitcher = {},
                onNavigateToExerciseDetail = {},
                onNavigateToEquipmentRack = {},
                onNavigateToCustomEquipment = {},
                onNavigateToBadges = {},
                onProfileRecoveryRequired = {},
                isConnected = false,
                discoModeActive = false,
                onDiscoModeToggle = {},
                onPlayDiscoUnlockSound = {},
                onPlayDominatrixUnlockSound = {},
                enableVideoPlayback = true,
                isInWorkoutSession = { false },
                viewModel = profileViewModel,
                exerciseRepository = exerciseRepo,
            )
        }
    }

    @Test
    fun profileDark() {
        rule.setScreen(ThemeMode.DARK) { Profile() }
        rule.saveScreen("profile-dark.png")
    }

    @Test
    fun profileLight() {
        rule.setScreen(ThemeMode.LIGHT) { Profile() }
        rule.saveScreen("profile-light.png")
    }

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun profileNarrowLargeText() {
        rule.setScreen(ThemeMode.DARK, fontScale = 1.3f) { Profile() }
        rule.saveScreen("profile-narrow.png")
    }

    @Test
    fun exerciseInsights() {
        val now = 1_790_000_000_000L
        rule.setScreen(ThemeMode.DARK) {
            Surface {
                ProfileExerciseInsights(
                    selectedExercise = Exercise(name = "Bench Press", muscleGroup = "Chest", id = "bench"),
                    missingExerciseId = null,
                    selectionFailure = null,
                    currentOneRepMax = ProfileLoadable.Ready(
                        CurrentOneRepMax(42.5f, CurrentOneRepMaxSource.VELOCITY, now),
                    ),
                    prHighlights = ProfileLoadable.Ready(ProfilePrHighlights(40f, 42.5f, 320f)),
                    recentSessions = ProfileLoadable.Ready(
                        (0..3).map { WorkoutSession(id = "s$it", timestamp = now - it * 259_200_000L, totalVolumeKg = 960f - it * 40f) },
                    ),
                    weightUnit = WeightUnit.KG,
                    onChooseExercise = {},
                    onViewFullHistory = {},
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
        rule.saveScreen("profile-insights.png")
    }

    private fun sensor(
        state: ConnectionState,
        remembered: Boolean = false,
        devices: List<ScannedDevice> = emptyList(),
        caps: HrmCapabilities = HrmCapabilities(),
    ): HrmBleManager = mockk<HrmBleManager>(relaxed = true).also {
        every { it.connectionState } returns MutableStateFlow(state)
        every { it.scannedDevices } returns MutableStateFlow(devices)
        every { it.batteryLevel } returns MutableStateFlow<Int?>(82)
        every { it.hrMeasurement } returns MutableStateFlow<HrMeasurement?>(null)
        every { it.capabilities } returns MutableStateFlow(caps)
        every { it.rememberedAddress } returns MutableStateFlow(if (remembered) "C4:7F:51:0A:33:9E" else null)
        every { it.rememberedName } returns MutableStateFlow(if (remembered) "Chest strap" else null)
        every { it.isAutoReconnectEnabled } returns MutableStateFlow(true)
        every { it.isRawEcgStorageEnabled } returns MutableStateFlow(false)
        every { it.torsoPitchDeg } returns MutableStateFlow<Double?>(4.2)
        every { it.torsoRollDeg } returns MutableStateFlow<Double?>(-1.5)
        every { it.dynamicAccMg } returns MutableStateFlow<Int?>(38)
    }

    private fun renderSensors(name: String, fontScale: Float = 1f) {
        val connected = sensor(
            ConnectionState.Connected("Chest strap", "C4:7F:51:0A:33:9E"),
            caps = HrmCapabilities(
                battery = HrmCapabilityState.CONFIRMED,
                standardHr = HrmCapabilityState.WAITING_FIRST_SAMPLE,
                rrIntervals = HrmCapabilityState.CONFIRMED,
                contact = ContactReportState.REPORTED_DETECTED,
                polarPmd = HrmCapabilityState.CONFIRMED,
            ),
        )
        val remembered = sensor(ConnectionState.Disconnected, remembered = true)
        val scanning = sensor(
            ConnectionState.Scanning,
            devices = listOf(ScannedDevice(name = "Chest strap 9A2C", address = "C4:7F:51:0A:33:9E")),
        )
        rule.setScreen(ThemeMode.DARK, fontScale) {
            Surface {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    HrmSensorSettingsCard(hrmBleManager = remembered)
                    HrmSensorSettingsCard(hrmBleManager = scanning)
                    HrmSensorSettingsCard(hrmBleManager = connected)
                }
            }
        }
        rule.saveScreen(name)
    }

    @Test
    fun heartRateStates() = renderSensors("heart-rate-states.png")

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun heartRateStatesNarrowLargeText() = renderSensors("heart-rate-narrow.png", 1.3f)
    @Test
    fun movedProfileAndSettingsRowsKeepTheirActions() {
        var rack = 0
        var custom = 0
        var badges = 0
        rule.setScreen(ThemeMode.DARK) {
            Surface {
                ProfileScreen(
                    onOpenProfileSwitcher = {},
                    onNavigateToExerciseDetail = {},
                    onNavigateToEquipmentRack = { rack++ },
                    onNavigateToCustomEquipment = { custom++ },
                    onNavigateToBadges = { badges++ },
                    onProfileRecoveryRequired = {},
                    isConnected = false,
                    discoModeActive = false,
                    onDiscoModeToggle = {},
                    onPlayDiscoUnlockSound = {},
                    onPlayDominatrixUnlockSound = {},
                    enableVideoPlayback = true,
                    isInWorkoutSession = { false },
                    viewModel = profileViewModel,
                    exerciseRepository = exerciseRepo,
                )
            }
        }
        rule.onNodeWithText("Achievements").performClick()
        rule.onNodeWithText("Equipment Rack").performClick()
        rule.onNodeWithText("Custom Equipment").performClick()
        rule.runOnIdle {
            assertEquals(1, badges)
            assertEquals(1, rack)
            assertEquals(1, custom)
        }
    }

    @Test
    fun sensorActionsReachTheManagerFromTheirNewPlaces() {
        val connected = sensor(ConnectionState.Connected("Chest strap", "C4:7F:51:0A:33:9E"))
        val remembered = sensor(ConnectionState.Disconnected, remembered = true)
        rule.setScreen(ThemeMode.DARK) {
            Surface {
                Column {
                    HrmSensorSettingsCard(hrmBleManager = remembered)
                    HrmSensorSettingsCard(hrmBleManager = connected)
                }
            }
        }
        rule.onNodeWithText("Forget").performClick()
        rule.onNodeWithText("Reconnect").performClick()
        rule.onNodeWithText("Disconnect").performClick()
        rule.waitForIdle()
        verify { remembered.forgetRememberedDevice() }
        coVerify { remembered.autoReconnectIfRemembered() }
        coVerify { connected.disconnect() }
    }
    @Test
    fun sevenTapsOnTheLedTitleStillUnlockDiscoMode() {
        val ready = profileRepo.activeProfileContext.value as ActiveProfileContext.Ready
        var unlocks = 0
        rule.setScreen(ThemeMode.DARK) {
            Surface {
                ProfilePreferenceSections(
                    profileId = ready.profile.id,
                    preferences = ready.preferences,
                    localSafety = ready.localSafety,
                    importedBodyWeightMeasuredAt = null,
                    busySections = emptySet(),
                    isConnected = false,
                    discoModeActive = false,
                    onCoreChange = { null },
                    onWorkoutChange = { null },
                    onLedChange = { null },
                    onVbtChange = { null },
                    onLocalSafetyChange = { null },
                    onRequestAdultsOnlyConfirmation = {},
                    onUnlockDiscoMode = {
                        unlocks++
                        null
                    },
                    onUnlockDominatrixMode = { null },
                    onManageEquipmentRack = {},
                    onManageCustomEquipment = {},
                    onDiscoModeToggle = {},
                )
            }
        }
        repeat(7) { rule.onNodeWithText("LED").performClick() }
        rule.runOnIdle { assertEquals(1, unlocks) }
    }

    @Test
    fun backupRestoreAndDeleteAllStillOpenTheirDialogs() {
        rule.setScreen(ThemeMode.DARK) { Settings() }
        listOf("Backup All Data", "Restore from Backup", "Delete All Workouts").forEach { action ->
            rule.onNodeWithText(action).performClick()
            rule.onNode(isDialog()).assertExists()
            rule.onNodeWithText("Cancel").performClick()
            rule.onNode(isDialog()).assertDoesNotExist()
        }
    }

    @Test
    fun exerciseInsightsShowLoadingAndFailureInsideTheMergedCard() {
        rule.mainClock.autoAdvance = false
        rule.setScreen(ThemeMode.DARK) {
            Surface {
                ProfileExerciseInsights(
                    selectedExercise = Exercise(name = "Bench Press", muscleGroup = "Chest", id = "bench"),
                    missingExerciseId = null,
                    selectionFailure = null,
                    currentOneRepMax = ProfileLoadable.Loading,
                    prHighlights = ProfileLoadable.Failed(IllegalStateException("boom")),
                    recentSessions = ProfileLoadable.Empty,
                    weightUnit = WeightUnit.KG,
                    onChooseExercise = {},
                    onViewFullHistory = {},
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
        rule.mainClock.advanceTimeBy(500)
        rule.saveScreen("profile-insights-loading-failed.png")
    }

    @Test
    fun heartRateConnectionError() {
        val failed = sensor(ConnectionState.Error("timeout"))
        rule.setScreen(ThemeMode.DARK) {
            Surface { Column(Modifier.padding(20.dp)) { HrmSensorSettingsCard(hrmBleManager = failed) } }
        }
        rule.onNodeWithText("Connection error").assertExists()
        rule.onNodeWithText("Scan for Heart Rate Sensors").assertExists()
        rule.saveScreen("heart-rate-error.png")
    }
}

