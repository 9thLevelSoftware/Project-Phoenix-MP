package com.devil.phoenixproject.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.RecommendationConfidence
import com.devil.phoenixproject.domain.model.WeightAdjustmentDirection
import com.devil.phoenixproject.domain.model.WeightAdjustmentRecommendation
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.presentation.manager.MachineTeardownState
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SetReadyCardsRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()

    private val items = listOf(
        RackItem(id = "belt", name = "Dip Belt", weightKg = 20f, sortOrder = 0),
        RackItem(id = "vest", name = "Weighted Vest", weightKg = 10f, sortOrder = 1),
    )

    private val format: (Float, WeightUnit) -> String = { weight, _ -> "${weight.toInt()} kg" }

    @Composable
    private fun Rack() {
        var active by remember { mutableStateOf(listOf("belt")) }
        var overrides by remember { mutableStateOf(emptyMap<String, RackItemBehavior>()) }
        EquipmentRackSelectionCard(
            rackItems = items,
            activeRackItemIds = active,
            behaviorOverrides = overrides,
            weightUnit = WeightUnit.KG,
            formatWeight = format,
            onSelectionChange = {
                active = it
                events += "active:${it.joinToString("+")}"
            },
            onBehaviorOverrideChange = {
                overrides = it
                events += "overrides:${it.entries.joinToString { e -> "${e.key}=${e.value}" }}"
            },
            onManageRack = { events += "manage" },
        )
    }

    @Composable
    private fun Others() {
        ExerciseQuickHistoryCard(
            sessions = (1..4).map {
                WorkoutSession(timestamp = it * 86_400_000L, weightPerCableKg = 40f, totalReps = 8, workingReps = 8, duration = 48_000)
            },
            weightUnit = WeightUnit.KG,
            formatWeight = format,
        )
        WeightRecommendationCard(
            recommendation = WeightAdjustmentRecommendation(
                direction = WeightAdjustmentDirection.INCREASE,
                currentWeightKgPerCable = 40f,
                recommendedWeightKgPerCable = 42.5f,
                confidence = RecommendationConfidence.entries.first(),
                reasonCode = "r",
                explanation = "Your last two sets had reps to spare.",
                targetExerciseId = null,
                targetSetIndex = null,
            ),
            weightUnit = WeightUnit.KG,
            formatWeight = format,
            onApply = { events += "apply" },
            onDismiss = { events += "dismiss" },
        )
        WorkoutStartGateNotice(MachineTeardownState.TearingDown(1, 1), onRetry = {}, onReconnect = {})
        WorkoutStartGateNotice(
            MachineTeardownState.RecoveryRequired(1),
            onRetry = { events += "retry" },
            onReconnect = { events += "reconnect" },
        )
        WorkoutStartGateNotice(MachineTeardownState.Ready, onRetry = {}, onReconnect = {})
    }

    private fun show(theme: ThemeMode, fontScale: Float = 1f) {
        rule.setScreen(theme, fontScale) {
            PhoenixScreenBackground {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Others()
                    Rack()
                }
            }
        }
    }

    private fun action(text: String) = rule.onNode(hasText(text, substring = true) and hasClickAction())

    @Test
    fun applyLatchesAndRecoveryActionsFire() {
        show(ThemeMode.DARK)
        action("Apply").performClick()
        action("Apply").assertIsNotEnabled().performClick()
        action("Dismiss").performClick()
        action("Retry").performClick()
        action("Reconnect").performClick()
        assertEquals(listOf("apply", "dismiss", "retry", "reconnect"), events)
    }

    @Test
    fun rackTogglesItemsAndDefaultClearsTheOverride() {
        show(ThemeMode.LIGHT)
        action("Manage").performClick()
        rule.onNodeWithText("Dip Belt 20 kg +").performClick()
        action("Weighted Vest - +10 kg").performScrollTo().performClick()
        action("Weighted Vest - +10 kg").performScrollTo().performClick()
        // Only the belt is selected here, so its three behaviours are the only pills.
        action("-CW").performScrollTo().performClick()
        action("(Default)").performScrollTo().performClick()
        assertEquals(
            listOf("manage", "active:belt+vest", "active:belt", "overrides:belt=COUNTERWEIGHT", "overrides:"),
            events,
        )
    }

    private fun renderExpanded(theme: ThemeMode, file: String, summary: String, fontScale: Float = 1f) {
        show(theme, fontScale)
        rule.onNodeWithText(summary, substring = true).performClick()
        rule.saveScreen(file)
    }

    @Test
    fun dark() = renderExpanded(ThemeMode.DARK, "set-ready-cards-dark.png", "Dip Belt 20 kg")

    @Test
    fun light() = renderExpanded(ThemeMode.LIGHT, "set-ready-cards-light.png", "Dip Belt 20 kg")

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun narrowGermanLargeText() = renderExpanded(ThemeMode.LIGHT, "set-ready-cards-narrow-de.png", "Dip Belt 20 kg", 1.3f)
}
