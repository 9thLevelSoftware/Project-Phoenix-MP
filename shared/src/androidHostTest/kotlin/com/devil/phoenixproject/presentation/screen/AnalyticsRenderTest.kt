package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.BiomechanicsRepository
import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.PersonalRecordRepository
import com.devil.phoenixproject.data.repository.RepMetricRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.domain.model.AsymmetryResult
import com.devil.phoenixproject.domain.model.BiomechanicsRepResult
import com.devil.phoenixproject.domain.model.BiomechanicsVelocityZone
import com.devil.phoenixproject.domain.model.CompletedSet
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.ForceCurveResult
import com.devil.phoenixproject.domain.model.PRType
import com.devil.phoenixproject.domain.model.PersonalRecord
import com.devil.phoenixproject.domain.model.RepMetricData
import com.devil.phoenixproject.domain.model.SetType
import com.devil.phoenixproject.domain.model.StrengthProfile
import com.devil.phoenixproject.domain.model.VelocityResult
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.presentation.components.BiomechanicsHistorySummary
import com.devil.phoenixproject.presentation.components.LocalTopBarActions
import com.devil.phoenixproject.presentation.components.RepBiomechanicsDetail
import com.devil.phoenixproject.presentation.components.RepReplayCard
import com.devil.phoenixproject.presentation.components.ShellScreenActions
import com.devil.phoenixproject.presentation.components.TopBarActions
import com.devil.phoenixproject.presentation.components.TopBarActionsState
import com.devil.phoenixproject.testutil.FakeBiomechanicsRepository
import com.devil.phoenixproject.testutil.FakeRepMetricRepository
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.saveDialog
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import com.devil.phoenixproject.util.CsvExporter
import com.devil.phoenixproject.util.CsvImporter
import com.devil.phoenixproject.util.KmpUtils
import io.mockk.mockk
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import org.robolectric.shadows.ShadowLooper

private const val DAY_MS = 24L * 60 * 60 * 1000

/** Renders the realigned Analytics tabs for review and covers the controls that moved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h2600dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnalyticsRenderTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var fixture: RoutineCompleteRuntimeFixture

    @Before
    fun setUp() {
        fixture = RoutineCompleteRuntimeFixture()
        stopKoin()
        startKoin {
            modules(
                module {
                    single<CsvExporter> { mockk(relaxed = true) }
                    single<CsvImporter> { mockk(relaxed = true) }
                    single<RepMetricRepository> { repMetrics }
                    single<CompletedSetRepository> { fixture.fakeCompletedSetRepository }
                    single<BiomechanicsRepository> { biomechanics }
                    single<UserProfileRepository> { fixture.fakeUserProfileRepository }
                    single<PersonalRecordRepository> { fixture.fakePersonalRecordRepository }
                },
            )
        }
    }

    @After
    fun tearDown() {
        fixture.close()
        stopKoin()
    }

    private val repMetrics = FakeRepMetricRepository()
    private val biomechanics = FakeBiomechanicsRepository()

    private fun seed() {
        val now = currentTimeMillis()
        listOf(
            Triple("split-squat", "Single Arm Cable Bulgarian Split Squat", "Legs"),
            Triple("bench", "Bench Press", "Chest"),
            Triple("row", "Seated Row", "Back"),
            Triple("press", "Overhead Press", "Shoulders"),
            Triple("raise", "Lateral Raise", "Shoulders"),
        ).forEach { (id, name, group) ->
            fixture.fakeExerciseRepository.addExercise(
                Exercise(name = name, muscleGroup = group, muscleGroups = group, equipment = "Handles", id = id),
            )
        }
        runBlocking {
            repMetrics.saveRepMetrics("single", listOf(repMetric(1, warmup = true), repMetric(2, warmup = false)))
            fixture.fakeCompletedSetRepository.insertCompletedSet(
                CompletedSet(
                    id = "set-1",
                    sessionId = "single",
                    plannedSetId = null,
                    setNumber = 0,
                    setType = SetType.STANDARD,
                    actualReps = 10,
                    actualWeightKg = 45f,
                    loggedRpe = 8,
                    isPr = true,
                    completedAt = now,
                ),
            )
        }
        biomechanics.replaceForSession("single", listOf(repResult(1, loss = null), repResult(2, loss = 24f)))
        fixture.fakeWorkoutRepository.addSessions(
            listOf(
                session("single", now - DAY_MS, "Bench Press").copy(
                    exerciseId = "bench",
                    peakForceConcentricA = 46f,
                    peakForceConcentricB = 45f,
                    avgMcvMmS = 580f,
                    avgAsymmetryPercent = 2.4f,
                    dominantSide = "B",
                    totalVelocityLossPercent = 18f,
                    strengthProfile = "BELL_SHAPED",
                ),
                session("lift", now - 2 * DAY_MS, "Seated Row").copy(exerciseId = "row", isJustLift = true),
                session("r1", now - 9 * DAY_MS, "Overhead Press").copy(exerciseId = "press", routineSessionId = "push", routineName = "Push Day"),
                session("r2", now - 9 * DAY_MS + 60_000, "Lateral Raise").copy(exerciseId = "raise", routineSessionId = "push", routineName = "Push Day"),
                session("old", now - 420 * DAY_MS, "Squat"),
            ),
        )
        listOf("Old School" to 45f, "Pump" to 30f).forEachIndexed { index, (mode, weight) ->
            fixture.fakePersonalRecordRepository.addRecord(
                PersonalRecord(
                    id = index + 1L,
                    exerciseId = if (index == 0) "split-squat" else "bench",
                    exerciseName = if (index == 0) "Single Arm Cable Bulgarian Split Squat" else "Bench Press",
                    weightPerCableKg = weight,
                    reps = 8,
                    oneRepMax = weight + 10f,
                    timestamp = now - DAY_MS,
                    workoutMode = mode,
                    prType = PRType.MAX_WEIGHT,
                    volume = weight * 8,
                    profileId = "default",
                ),
            )
        }
    }

    private fun repMetric(number: Int, warmup: Boolean) = RepMetricData(
        repNumber = number,
        isWarmup = warmup,
        startTimestamp = 0,
        endTimestamp = 3900,
        durationMs = 3900,
        concentricDurationMs = 1800,
        concentricPositions = floatArrayOf(),
        concentricLoadsA = floatArrayOf(5f, 18f, 24f, 22f),
        concentricLoadsB = floatArrayOf(5f, 18f, 24f, 22f),
        concentricVelocities = floatArrayOf(),
        concentricTimestamps = longArrayOf(),
        eccentricDurationMs = 2100,
        eccentricPositions = floatArrayOf(),
        eccentricLoadsA = floatArrayOf(16f, 12f, 9f, 6f),
        eccentricLoadsB = floatArrayOf(16f, 12f, 9f, 6f),
        eccentricVelocities = floatArrayOf(),
        eccentricTimestamps = longArrayOf(),
        peakForceA = 45f,
        peakForceB = 44f,
        avgForceConcentricA = 30f,
        avgForceConcentricB = 30f,
        avgForceEccentricA = 20f,
        avgForceEccentricB = 20f,
        peakVelocity = 800f,
        avgVelocityConcentric = 580f,
        avgVelocityEccentric = 400f,
        rangeOfMotionMm = 500f,
        peakPowerWatts = 300f,
        avgPowerWatts = 200f,
    )

    private fun repResult(number: Int, loss: Float?) = BiomechanicsRepResult(
        velocity = VelocityResult(
            meanConcentricVelocityMmS = 1080.5f,
            peakVelocityMmS = 1200f,
            zone = BiomechanicsVelocityZone.fromMcv(1080.5f),
            velocityLossPercent = loss,
            estimatedRepsRemaining = null,
            shouldStopSet = false,
            repNumber = number,
        ),
        forceCurve = ForceCurveResult(
            normalizedForceN = floatArrayOf(100f, 220f, 300f, 260f, 180f),
            normalizedPositionPct = floatArrayOf(0f, 25f, 50f, 75f, 100f),
            stickingPointPct = 32f,
            strengthProfile = StrengthProfile.BELL_SHAPED,
            repNumber = number,
        ),
        asymmetry = AsymmetryResult(asymmetryPercent = 3.1f, dominantSide = "A", avgLoadA = 20f, avgLoadB = 19f, repNumber = number),
        repNumber = number,
        timestamp = 0,
    )

    private fun session(id: String, timestamp: Long, name: String) = WorkoutSession(
        id = id,
        timestamp = timestamp,
        mode = "Old School",
        exerciseName = name,
        weightPerCableKg = 40f,
        heaviestLiftKg = 45f,
        totalReps = 30,
        workingReps = 30,
        reps = 10,
        totalVolumeKg = 2700f,
    )

    @Composable
    private fun Analytics() {
        Surface {
            AnalyticsScreen(
                viewModel = fixture.viewModel,
                assessmentProfileId = "default",
                onNavigateToStrengthAssessment = {},
                onNavigateToExerciseDetail = {},
            )
        }
    }

    private fun render(theme: ThemeMode = ThemeMode.DARK, fontScale: Float = 1f) {
        rule.setScreen(theme, fontScale) { Analytics() }
        settle()
    }

    private fun settle() {
        repeat(3) {
            ShadowLooper.idleMainLooper()
            rule.waitForIdle()
        }
    }

    private fun open(tab: String) {
        rule.onNodeWithText(tab).performClick()
        settle()
    }

    @Test
    fun dashboardDark() {
        seed()
        render()
        rule.onNodeWithText("Trends Are Moving").assertExists()
        rule.saveScreen("analytics-dashboard-dark.png")
    }

    @Test
    fun dashboardLight() {
        seed()
        render(ThemeMode.LIGHT)
        rule.saveScreen("analytics-dashboard-light.png")
    }

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun dashboardNarrowLargeText() {
        seed()
        render(fontScale = 1.3f)
        rule.saveScreen("analytics-dashboard-narrow.png")
    }

    @Test
    fun dashboardEmpty() {
        render()
        rule.saveScreen("analytics-dashboard-empty.png")
    }

    @Test
    fun progress() {
        seed()
        render()
        open("Progress")
        rule.saveScreen("analytics-progress-dark.png")
    }

    @Test
    @Config(qualifiers = "de-w360dp-h2600dp-xhdpi")
    fun progressGermanNarrowLargeText() {
        seed()
        render(fontScale = 1.3f)
        open("Fortschritt")
        rule.saveScreen("analytics-progress-narrow-de.png")
    }

    @Test
    fun progressDeleteAsksFirstAndRemovesTheRecord() {
        seed()
        render()
        open("Progress")
        rule.onAllNodesWithContentDescription("Delete").onFirst().performClick()
        settle()
        rule.saveDialog("analytics-pr-delete.png")
        assertEquals(2, records())
        rule.onNode(androidx.compose.ui.test.hasText("Delete") and androidx.compose.ui.test.hasAnyAncestor(isDialog()) and androidx.compose.ui.test.hasClickAction()).performClick()
        settle()
        assertEquals(1, records())
    }

    private fun records() = runBlocking { fixture.fakePersonalRecordRepository.getAllPRsGrouped("default").first().size }

    @Test
    fun history() {
        seed()
        render()
        open("History")
        rule.saveScreen("analytics-history-dark.png")
        rule.onNodeWithText("Bench Press").performClick()
        settle()
        rule.onNodeWithText("View Per-Rep Details").performClick()
        settle()
        rule.onAllNodesWithText("Rep 2").assertCountEquals(2)
        rule.saveScreen("analytics-history-expanded.png")
    }

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun historyNarrowLargeTextLight() {
        seed()
        render(ThemeMode.LIGHT, fontScale = 1.3f)
        open("History")
        rule.saveScreen("analytics-history-narrow.png")
    }

    @Test
    fun historyEntriesCarryTheYearOnlyWhenItIsNotThisOne() {
        seed()
        render()
        open("History")
        val year = KmpUtils.formatTimestamp(currentTimeMillis() - 420 * DAY_MS, "yyyy-MM-dd").substringBefore('-')
        // Only the 420-day-old entry shows a year, and no entry falls back to a numeric date.
        rule.onAllNodesWithText("Single Exercise • ", substring = true, useUnmergedTree = true).assertCountEquals(3)
        rule.onAllNodesWithText(", $year • ", substring = true, useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun historyEmpty() {
        render()
        open("History")
        rule.saveScreen("analytics-history-empty.png")
    }

    @Test
    fun exportSitsInTheTopBarAndKeepsTheSyncStatus() {
        seed()
        val topBar = TopBarActionsState()
        rule.setScreen(ThemeMode.DARK) {
            CompositionLocalProvider(LocalTopBarActions provides topBar) {
                Column {
                    Row { ShellScreenActions(topBar) { Text("sync status") } }
                    Analytics()
                }
            }
        }
        settle()

        rule.onNodeWithText("sync status").assertExists()
        // One action only: the beside-the-tabs fallback must not appear when a shell is present.
        rule.onNodeWithContentDescription("Export data").performClick()
        settle()
        rule.onNodeWithText("Personal Records (2)").assertExists()
        rule.saveDialog("analytics-export-dialog.png")
    }

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun exportDialogNarrowLargeText() {
        seed()
        render(fontScale = 1.3f)
        rule.onNodeWithContentDescription("Export data").performClick()
        settle()
        rule.saveDialog("analytics-export-dialog-narrow.png")
    }

    @Test
    fun repRows() = renderRepRows(1f, "analytics-rep-rows.png")

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun repRowsNarrowLargeText() = renderRepRows(1.3f, "analytics-rep-rows-narrow.png")

    private fun renderRepRows(fontScale: Float, name: String) {
        rule.setScreen(ThemeMode.DARK, fontScale) {
            Surface {
                Column(Modifier.padding(36.dp)) {
                    RepBiomechanicsDetail(listOf(repResult(1, loss = null), repResult(12, loss = 24.5f)), isLoading = false)
                    RepBiomechanicsDetail(emptyList(), isLoading = false)
                    RepBiomechanicsDetail(emptyList(), isLoading = true)
                }
            }
        }
        rule.onNodeWithText("Rep 12").performClick()
        settle()
        rule.onNodeWithText("Asymmetry: 3.1% (Cable A) • Sticking point: 32% ROM").assertExists()
        rule.saveScreen(name)
    }

    @Test
    fun historyLoading() {
        rule.setScreen(ThemeMode.DARK) {
            Surface {
                HistoryTab(
                    groupedWorkoutHistory = emptyList(),
                    isLoading = true,
                    weightUnit = WeightUnit.KG,
                    formatWeight = { kg, _ -> "$kg kg" },
                    kgToDisplay = { kg, _ -> kg },
                    onDeleteWorkout = {},
                    onDeleteRoutineGroup = { _, _ -> },
                    exerciseRepository = fixture.fakeExerciseRepository,
                    onTagJustLiftSessionExercise = { _, _, _ -> },
                    onClearJustLiftSessionExercise = {},
                    recentJustLiftExerciseIds = emptyList(),
                    customEquipmentOverlay = emptyMap(),
                    hrmBleManager = fixture.viewModel.hrmBleManager,
                    workoutRepository = fixture.fakeWorkoutRepository,
                )
            }
        }
        rule.saveScreen("analytics-history-loading.png")
    }

    @Test
    fun shellKeepsSyncStatusOnlyForActionsThatShareTheBar() {
        val topBar = TopBarActionsState()
        var shares by mutableStateOf<Boolean?>(null)
        rule.setScreen(ThemeMode.DARK) {
            CompositionLocalProvider(LocalTopBarActions provides topBar) {
                shares?.let { keeps -> TopBarActions(keepsSyncStatus = keeps) { Text("screen action") } }
                Row { ShellScreenActions(topBar) { Text("sync status") } }
            }
        }
        rule.onNodeWithText("sync status").assertExists()
        shares = false
        settle()
        rule.onNodeWithText("screen action").assertExists()
        rule.onNodeWithText("sync status").assertDoesNotExist()
        shares = null
        settle()
        shares = true
        settle()
        rule.onNodeWithText("screen action").assertExists()
        rule.onNodeWithText("sync status").assertExists()
    }

    @Test
    fun detailCards() {
        rule.setScreen(ThemeMode.DARK) {
            Surface {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BiomechanicsHistorySummary(
                        avgMcvMmS = 580f,
                        avgAsymmetryPercent = 2.4f,
                        totalVelocityLossPercent = 18f,
                        dominantSide = "B",
                        strengthProfile = "BELL_SHAPED",
                        onExpandReps = {},
                    )
                    BiomechanicsHistorySummary(null, null, null, null, null, onExpandReps = {})
                    RepReplayCard(
                        repData = RepMetricData(
                            repNumber = 3,
                            isWarmup = true,
                            startTimestamp = 0,
                            endTimestamp = 3900,
                            durationMs = 3900,
                            concentricDurationMs = 1800,
                            concentricPositions = floatArrayOf(),
                            concentricLoadsA = floatArrayOf(5f, 18f, 24f, 22f),
                            concentricLoadsB = floatArrayOf(5f, 18f, 24f, 22f),
                            concentricVelocities = floatArrayOf(),
                            concentricTimestamps = longArrayOf(),
                            eccentricDurationMs = 2100,
                            eccentricPositions = floatArrayOf(),
                            eccentricLoadsA = floatArrayOf(16f, 12f, 9f, 6f),
                            eccentricLoadsB = floatArrayOf(16f, 12f, 9f, 6f),
                            eccentricVelocities = floatArrayOf(),
                            eccentricTimestamps = longArrayOf(),
                            peakForceA = 45f,
                            peakForceB = 44f,
                            avgForceConcentricA = 30f,
                            avgForceConcentricB = 30f,
                            avgForceEccentricA = 20f,
                            avgForceEccentricB = 20f,
                            peakVelocity = 800f,
                            avgVelocityConcentric = 580f,
                            avgVelocityEccentric = 400f,
                            rangeOfMotionMm = 500f,
                            peakPowerWatts = 300f,
                            avgPowerWatts = 200f,
                        ),
                        weightUnit = WeightUnit.KG,
                        formatWeight = { kg, _ -> "${kg.toInt()} kg" },
                    )
                }
            }
        }
        rule.onNodeWithText("Strength profile: Bell-shaped").assertExists()
        rule.onNodeWithText("Strength profile: —").assertExists()
        rule.onNodeWithText("Asymmetry: 2.4% (Cable B)").assertExists()
        rule.onNodeWithText("Vel. Loss: 18.0%").assertExists()
        rule.saveScreen("analytics-detail-cards.png")
    }
}
