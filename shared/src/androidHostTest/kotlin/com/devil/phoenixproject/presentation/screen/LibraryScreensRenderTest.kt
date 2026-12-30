package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.repository.BadgeWithProgress
import com.devil.phoenixproject.data.repository.SmartSuggestionsRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.domain.model.Badge
import com.devil.phoenixproject.domain.model.BadgeCategory
import com.devil.phoenixproject.domain.model.BadgeRequirement
import com.devil.phoenixproject.domain.model.BadgeTier
import com.devil.phoenixproject.domain.model.CharacterClass
import com.devil.phoenixproject.domain.model.currentTimeMillis
import com.devil.phoenixproject.domain.model.RpgProfile
import com.devil.phoenixproject.domain.model.SessionSummary
import com.devil.phoenixproject.domain.model.StreakInfo
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.domain.usecase.CurrentOneRepMax
import com.devil.phoenixproject.domain.usecase.CurrentOneRepMaxSource
import com.devil.phoenixproject.presentation.components.PhoenixScreenBackground
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixSectionTitle
import com.devil.phoenixproject.presentation.util.calculateWindowSizeClass
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.testutil.FakeUserProfileRepository
import com.devil.phoenixproject.ui.theme.PhoenixTheme
import com.devil.phoenixproject.ui.theme.ThemeMode
import java.io.File
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h1500dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryScreensRenderTest {

    private companion object {
        const val NARROW = "w360dp-h2600dp-xhdpi"
    }

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private var fontScale = 1f

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun smartInsightsShowsEachBlockWithItsOwnTimeframeDark() = smartInsights(ThemeMode.DARK, "insights-dark.png")

    @Test
    fun smartInsightsShowsEachBlockWithItsOwnTimeframeLight() = smartInsights(ThemeMode.LIGHT, "insights-light.png")

    @Test
    fun achievementsPiecesRender() {
        rule.setContent {
            PhoenixTheme(themeMode = ThemeMode.DARK) {
                PhoenixScreenBackground {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(PhoenixScreenDefaults.ContentPadding),
                        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
                    ) {
                        SummaryCard(StreakInfo(12, 20, null, null, isAtRisk = true), totalWorkouts = 48, totalBadges = 9)
                        BadgeProgress(earnedCount = 9, totalCount = 36)
                        CategoryFilterRow(selectedCategory = null, onCategorySelected = {})
                        Row(horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                            listOf(
                                badge("First Workout", earned = true, progress = 1),
                                badge("30 Day Streak", earned = false, progress = 12),
                                badge("Hidden", earned = false, progress = 5, secret = true),
                            ).forEach { item ->
                                Column(modifier = Modifier.weight(1f)) { BadgeCard(item, onClick = {}) }
                            }
                        }
                    }
                }
            }
        }

        rule.onNodeWithText("At Risk!").assertExists()
        rule.onNodeWithText("Hidden").assertDoesNotExist()
        rule.onNodeWithText("40%").assertExists()
        save("achievements-dark.png")
    }

    @Test
    fun exerciseDetailPiecesRender() {
        val session = WorkoutSession(
            id = "s1",
            timestamp = 1_764_500_000_000L,
            exerciseId = "bench",
            totalReps = 8,
            workingReps = 8,
            weightPerCableKg = 40f,
        )
        rule.setContent {
            PhoenixTheme(themeMode = ThemeMode.DARK) {
                PhoenixScreenBackground {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(PhoenixScreenDefaults.ContentPadding),
                        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
                    ) {
                        OneRepMaxCard(
                            state = ExerciseDetailOneRepMaxState.Ready(
                                CurrentOneRepMax(42.5f, CurrentOneRepMaxSource.SESSION, 0L),
                            ),
                            previousSessionOneRepMax = 40f,
                            weightUnit = WeightUnit.KG,
                            formatWeight = { value, _ -> "$value kg" },
                        )
                        ViewModeToggle(viewMode = "charts", onViewModeChange = {})
                        ProgressionChartCard(
                            data = listOf(currentTimeMillis() - 1_000_000L to 40f, currentTimeMillis() to 42.5f),
                            weightUnit = WeightUnit.KG,
                            formatWeight = { value, _ -> "$value kg" },
                        )
                        Column {
                            PhoenixSectionTitle("History")
                            SessionHistoryRow(session = session, weightUnit = WeightUnit.KG, isBodyweight = false)
                        }
                    }
                }
            }
        }

        rule.onNodeWithText("+2.5 kg from last").assertExists()
        rule.onNodeWithText("1RM Progression").assertExists()
        save("exercise-detail-dark.png")
        rule.onNodeWithText("× 8 reps", substring = true).performClick()
        rule.onNodeWithText("Total Reps").assertExists()
    }

    private fun smartInsights(themeMode: ThemeMode, fileName: String) {
        val now = currentTimeMillis()
        val day = 24L * 60 * 60 * 1000
        fun summary(id: String, name: String, group: String, ageDays: Long, kg: Float) = SessionSummary(
            exerciseId = id,
            exerciseName = name,
            muscleGroup = group,
            timestamp = now - ageDays * day,
            weightPerCableKg = kg,
            totalReps = 10,
            workingReps = 8,
        )
        val sessions = listOf(
            summary("bench", "Bench Press", "Chest", 1, 40f),
            summary("row", "Row", "Back", 2, 35f),
            summary("squat", "Squat", "Legs", 3, 50f),
            summary("bench", "Bench Press", "Chest", 5, 40f),
        )
        val repository = object : SmartSuggestionsRepository {
            override suspend fun getSessionSummariesSince(sinceTimestamp: Long, profileId: String) = sessions
            override suspend fun getExerciseLastPerformed(profileId: String) =
                listOf(summary("pull", "Lat Pulldown", "Back", 21, 30f), summary("face", "Face Pull", "Shoulders", 40, 10f))
            override suspend fun getExerciseWeightHistory(profileId: String) =
                (1L..6L).map { summary("curl", "Curl", "Arms", it * 3, 15f) }
        }
        val profiles = FakeUserProfileRepository().apply {
            seedReadyProfileForTest("profile-1", name = "First")
            emitReadyForTest("profile-1")
        }
        stopKoin()
        startKoin {
            modules(
                module {
                    single<SmartSuggestionsRepository> { repository }
                    single<UserProfileRepository> { profiles }
                },
            )
        }
        setScreen(themeMode) { SmartInsightsTab(weightUnit = WeightUnit.KG) }
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithText("This Week's Volume").fetchSemanticsNodes().isNotEmpty()
        }

        rule.onNodeWithText("Last 7 days • ", substring = true).assertExists()
        rule.onNodeWithText("Lat Pulldown").assertExists()
        rule.onNodeWithText("Trends Are Moving").assertExists()
        save(fileName)
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Curl", substring = true))
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Acute 7d vs Chronic 28d • ", substring = true))
    }

    @Test
    fun exerciseDetailScreenDark() = exerciseDetailScreen(ThemeMode.DARK, "charts", "exercise-screen-dark.png")

    @Test
    fun exerciseDetailScreenLight() = exerciseDetailScreen(ThemeMode.LIGHT, "charts", "exercise-screen-light.png")

    @Test
    fun exerciseDetailScreenTable() = exerciseDetailScreen(ThemeMode.DARK, "table", "exercise-screen-table.png")

    @Test
    fun achievementsScreenDark() = achievementsScreen(ThemeMode.DARK, "achievements-screen-dark.png")

    @Test
    fun achievementsScreenLight() = achievementsScreen(ThemeMode.LIGHT, "achievements-screen-light.png")

    @Test
    @Config(qualifiers = NARROW)
    fun exerciseDetailScreenNarrowLargeText() {
        fontScale = 1.3f
        exerciseDetailScreen(ThemeMode.DARK, "charts", "exercise-screen-narrow.png")
    }

    @Test
    @Config(qualifiers = NARROW)
    fun achievementsScreenNarrowLargeText() {
        fontScale = 1.3f
        achievementsScreen(ThemeMode.DARK, "achievements-screen-narrow.png")
    }

    @Test
    @Config(qualifiers = NARROW)
    fun smartInsightsNarrowLargeText() {
        fontScale = 1.3f
        smartInsights(ThemeMode.DARK, "insights-narrow.png")
    }

    @Test
    fun exerciseDetailWithoutDataShowsFailureAndEmptyHistory() {
        setScreen(ThemeMode.DARK) {
            ExerciseDetailContent(
                exerciseName = "Bench Press",
                oneRepMaxState = ExerciseDetailOneRepMaxState.Failed,
                previousSessionOneRepMax = null,
                oneRepMaxData = emptyList(),
                weightTrendData = emptyList(),
                chronologicalSessions = emptyList(),
                exerciseSessions = emptyList(),
                exerciseIsBodyweight = false,
                weightUnit = WeightUnit.KG,
                formatWeight = { value, _ -> "$value kg" },
                isConnected = true,
                assessmentProfileId = "profile-1",
                onNavigateToStrengthAssessment = {},
                viewMode = "charts",
                onViewModeChange = {},
            )
        }
        save("exercise-screen-empty.png")
    }

    @Test
    fun achievementsWithoutDataShowsEmptyProfile() {
        setScreen(ThemeMode.LIGHT) {
            BadgesContent(
                isLoading = false,
                streakInfo = StreakInfo(0, 0, null, null),
                totalWorkouts = 0,
                earnedCount = 0,
                totalCount = 36,
                rpgProfile = RpgProfile.EMPTY,
                selectedCategory = BadgeCategory.STRENGTH,
                onCategorySelected = {},
                badges = emptyList(),
                onBadgeClick = {},
            )
        }
        save("achievements-screen-empty.png")
    }

    /** Hosts a screen with the window size class and font scale the app shell would supply. */
    private fun setScreen(themeMode: ThemeMode, content: @Composable () -> Unit) {
        rule.setContent {
            val configuration = LocalConfiguration.current
            val density = LocalDensity.current.density
            CompositionLocalProvider(
                LocalDensity provides Density(density, fontScale),
                LocalWindowSizeClass provides calculateWindowSizeClass(
                    configuration.screenWidthDp.dp,
                    configuration.screenHeightDp.dp,
                ),
            ) {
                PhoenixTheme(themeMode = themeMode, content = content)
            }
        }
    }

    private fun exerciseDetailScreen(themeMode: ThemeMode, viewMode: String, fileName: String) {
        val now = currentTimeMillis()
        val day = 24L * 60 * 60 * 1000
        val sessions = listOf(40f, 40f, 37.5f).mapIndexed { index, kg ->
            WorkoutSession(
                id = "s$index",
                timestamp = now - (index + 1) * 4 * day,
                mode = "Old School",
                exerciseId = "bench",
                totalReps = 8,
                workingReps = 8,
                weightPerCableKg = kg,
            )
        }
        val trend = sessions.reversed().map { it.timestamp to it.weightPerCableKg }
        val name = "Single Arm Bent Over Row With Neutral Grip"
        setScreen(themeMode) {
            ExerciseDetailContent(
                exerciseName = name,
                oneRepMaxState = ExerciseDetailOneRepMaxState.Ready(
                    CurrentOneRepMax(42.5f, CurrentOneRepMaxSource.SESSION, 0L),
                ),
                previousSessionOneRepMax = 40f,
                oneRepMaxData = trend,
                weightTrendData = trend,
                chronologicalSessions = sessions.reversed(),
                exerciseSessions = sessions,
                exerciseIsBodyweight = false,
                weightUnit = WeightUnit.KG,
                formatWeight = { value, _ -> "$value kg" },
                isConnected = false,
                assessmentProfileId = "profile-1",
                onNavigateToStrengthAssessment = {},
                viewMode = viewMode,
                onViewModeChange = {},
            )
        }
        rule.onNodeWithText(name).assertExists()
        rule.onNodeWithText("+2.5 kg from last").assertExists()
        save(fileName)
    }

    private fun achievementsScreen(themeMode: ThemeMode, fileName: String) {
        setScreen(themeMode) {
            BadgesContent(
                isLoading = false,
                streakInfo = StreakInfo(4, 20, null, null),
                totalWorkouts = 48,
                earnedCount = 9,
                totalCount = 36,
                rpgProfile = RpgProfile(70, 55, 40, 80, 35, CharacterClass.MONK),
                selectedCategory = null,
                onCategorySelected = {},
                badges = listOf(
                    badge("First Workout", earned = true, progress = 30),
                    badge("30 Day Streak", earned = false, progress = 12),
                    badge("Hidden", earned = false, progress = 5, secret = true),
                    badge("A Much Longer Badge Name Here", earned = false, progress = 3),
                ),
                onBadgeClick = {},
            )
        }
        rule.onNodeWithText("Badge Progress").assertExists()
        save(fileName)
    }

    private fun badge(name: String, earned: Boolean, progress: Int, secret: Boolean = false) = BadgeWithProgress(
        badge = Badge(
            id = name,
            name = name,
            description = name,
            category = BadgeCategory.CONSISTENCY,
            iconResource = "fire",
            tier = BadgeTier.GOLD,
            requirement = BadgeRequirement.StreakDays(30),
            isSecret = secret,
        ),
        isEarned = earned,
        currentProgress = progress,
        targetProgress = 30,
    )

    private fun save(name: String) {
        val dir = File("build/reports/design-realignment").apply { mkdirs() }
        File(dir, name).outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
