package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.ExternalActivity
import com.devil.phoenixproject.domain.model.IntegrationProvider
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExternalActivitiesRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val activities = listOf(
        activity("run", IntegrationProvider.HEVY, "Morning Run", "running", calories = 320, distance = 5200.0),
        activity("push", IntegrationProvider.LIFTOSAUR, "Push Day With A Rather Long Session Name", "strength"),
    )

    @Test
    fun rowsShowMetricsAndRetappingAFilterClearsIt() {
        rule.setScreen(ThemeMode.DARK) { ExternalActivitiesContent(false, activities, WeightUnit.KG) }
        rule.onNodeWithText("320 kcal", substring = true).assertExists()
        rule.saveScreen("external-dark.png")

        rule.onNodeWithText("Hevy").performClick()
        rule.onNodeWithText("Push Day", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Hevy").performClick()
        rule.onNodeWithText("Push Day", substring = true).assertExists()

        rule.onNodeWithText("Push Day", substring = true).performClick()
        rule.onNodeWithText("Technical", substring = true).performClick()
        rule.saveScreen("external-expanded.png")
    }

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun narrowLargeText() {
        rule.setScreen(ThemeMode.LIGHT, fontScale = 1.3f) { ExternalActivitiesContent(false, activities, WeightUnit.LB) }
        rule.saveScreen("external-narrow.png")
    }

    @Test
    fun emptyState() {
        rule.setScreen(ThemeMode.LIGHT) { ExternalActivitiesContent(false, emptyList(), WeightUnit.KG) }
        rule.saveScreen("external-empty.png")
    }

    private fun activity(
        id: String,
        provider: IntegrationProvider,
        name: String,
        type: String,
        calories: Int? = null,
        distance: Double? = null,
    ) = ExternalActivity(
        id = id,
        externalId = "ext-$id",
        provider = provider,
        name = name,
        activityType = type,
        startedAt = 1_764_500_000_000L,
        durationSeconds = 4_500,
        calories = calories,
        distanceMeters = distance,
    )
}
