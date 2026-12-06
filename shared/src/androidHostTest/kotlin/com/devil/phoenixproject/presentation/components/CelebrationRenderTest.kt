package com.devil.phoenixproject.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.Badge
import com.devil.phoenixproject.domain.model.BadgeCategory
import com.devil.phoenixproject.domain.model.BadgeRequirement
import com.devil.phoenixproject.domain.model.BadgeTier
import com.devil.phoenixproject.presentation.util.LocalPlatformAccessibilitySettings
import com.devil.phoenixproject.presentation.util.PlatformAccessibilitySettings
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveDialog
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
class CelebrationRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()

    private val badges = listOf(BadgeTier.BRONZE, BadgeTier.SILVER, BadgeTier.GOLD, BadgeTier.PLATINUM, BadgeTier.BRONZE)
        .mapIndexed { i, tier ->
            Badge(
                id = "b$i",
                name = "Badge $i",
                description = "Complete seven days in a row",
                category = BadgeCategory.CONSISTENCY,
                iconResource = "trophy",
                tier = tier,
                requirement = BadgeRequirement.TotalWorkouts(count = 1),
            )
        }

    /** Reduced motion keeps the Lottie loops and the pulse out, so the frame is stable. */
    @Composable
    private fun Still(reduceMotion: Boolean = true, content: @Composable () -> Unit) = CompositionLocalProvider(
        LocalPlatformAccessibilitySettings provides PlatformAccessibilitySettings(reduceMotion = reduceMotion),
        content = content,
    )

    @Composable
    private fun Badges(height: Int, fontScale: Float, reduceMotion: Boolean = true) = Still(reduceMotion) {
        var selected by remember { mutableStateOf<String?>("b0") }
        BatchedBadgeCelebrationDialogContent(
            badges = badges,
            budget = badgeCelebrationLayoutBudget(
                windowWidth = 400.dp,
                windowHeight = height.dp,
                horizontalInsets = 0.dp,
                verticalInsets = 0.dp,
                badgeCount = badges.size,
                detailsExpanded = selected != null,
                fontScale = fontScale,
            )!!,
            selectedBadgeId = selected,
            onBadgeClick = { selected = if (selected == it) null else it },
            onMarkAllCelebrated = { events += "celebrated:${it.size}" },
            onDismiss = { events += "dismiss" },
            scale = 1f,
            alpha = 1f,
        )
    }

    private fun badgeDialog(themeMode: ThemeMode, height: Int, fontScale: Float, shot: String) {
        rule.setScreen(themeMode, fontScale) { Badges(height, fontScale) }
        rule.onNodeWithText("Complete seven days in a row").assertExists()
        rule.saveScreen(shot)
        rule.onNodeWithContentDescription("Badge 1,", substring = true).performClick()
        rule.onNode(hasText("Awesome!") and hasClickAction()).assertIsDisplayed().performClick()
        assertEquals(listOf("celebrated:5", "dismiss"), events)
    }

    @Test
    fun badgesDark() = badgeDialog(ThemeMode.DARK, 900, 1f, "celebration-badges-dark.png")

    @Test
    fun badgesLightShortWindowLargeText() = badgeDialog(ThemeMode.LIGHT, 520, 1.3f, "celebration-badges-light-short.png")

    private fun record(themeMode: ThemeMode, fontScale: Float, shot: String) {
        rule.setScreen(themeMode, fontScale) {
            Still {
                PRCelebrationContent(
                    exerciseName = "Bench Press",
                    weight = "42.5 kg/cable",
                    workoutMode = "Old School",
                    phaseLabel = "Concentric",
                    onDismiss = { events += "dismiss" },
                )
            }
        }
        rule.saveScreen(shot)
        rule.onNodeWithText("Tap to dismiss").assertIsDisplayed()
        rule.onNodeWithText("42.5 kg/cable", useUnmergedTree = true).performClick()
        assertEquals(listOf("dismiss"), events)
    }

    @Test
    fun badgesInMotion() {
        rule.mainClock.autoAdvance = false
        rule.setScreen(ThemeMode.DARK) { Badges(900, 1f, reduceMotion = false) }
        rule.mainClock.advanceTimeBy(1_800)
        rule.saveScreen("celebration-badges-motion.png")
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun recordInTheRealDialogOnANarrowPhone() {
        rule.setScreen(ThemeMode.LIGHT, 1.3f) {
            Still {
                PRCelebrationDialog(
                    show = true,
                    exerciseName = "Einarmiges Bankdrücken mit Kabelzug",
                    weight = "42.5 kg/cable",
                    workoutMode = "Eccentric Only",
                    phaseLabel = "Concentric",
                    onDismiss = {},
                )
            }
        }
        rule.saveDialog("celebration-pr-dialog-de.png")
    }

    @Test
    fun recordDark() = record(ThemeMode.DARK, 1f, "celebration-pr-dark.png")

    @Test
    fun recordLightLargeText() = record(ThemeMode.LIGHT, 1.3f, "celebration-pr-light.png")
}
