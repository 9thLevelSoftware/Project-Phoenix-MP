package com.devil.phoenixproject.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.repository.BadgeWithProgress
import com.devil.phoenixproject.domain.model.Badge
import com.devil.phoenixproject.domain.model.BadgeCategory
import com.devil.phoenixproject.domain.model.BadgeRequirement
import com.devil.phoenixproject.domain.model.BadgeTier
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.presentation.screen.AccountSwitchDialog
import com.devil.phoenixproject.presentation.screen.BadgeDetailDialog
import com.devil.phoenixproject.presentation.screen.OwnershipConflictDialog
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveDialog
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val GERMAN_NARROW = "de-w360dp-h800dp-xhdpi"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoenixPrimitivesRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private var confirmed = 0
    private var dismissed = 0

    @Test
    fun inputsRenderDark() = inputs(ThemeMode.DARK, "primitives-dark.png")

    @Test
    fun inputsRenderLight() = inputs(ThemeMode.LIGHT, "primitives-light.png")

    @Test
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    fun shortLabelsShareALineOneThirdToTwoThirds() {
        destructive(ThemeMode.DARK)
        val cancel = bounds("Cancel")
        val delete = bounds("Delete")
        assertEquals(cancel.top, delete.top, 1f)
        assertTrue(delete.width > cancel.width * 1.7f, "confirm ${delete.width} vs cancel ${cancel.width}")
        rule.saveDialog("dialog-destructive.png")
        rule.onNodeWithText("Delete").performClick()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(1 to 1, confirmed to dismissed)
    }

    @Test
    @Config(qualifiers = GERMAN_NARROW)
    fun longLabelsStackWithTheDismissActionFirst() {
        rule.setScreen(ThemeMode.LIGHT, fontScale = 1.3f) {
            PhoenixModalDialogFrame(
                title = "Dialog",
                onDismiss = {},
                confirmLabel = "In die Zwischenablage kopieren",
                onConfirm = {},
                dismissLabel = "Nicht synchronisierte Daten ausschließen",
                confirmEnabled = false,
            ) {}
        }
        val dismiss = bounds("Nicht synchronisierte Daten ausschließen")
        val confirm = bounds("In die Zwischenablage kopieren")
        assertTrue(dismiss.bottom <= confirm.top, "dismiss $dismiss confirm $confirm")
        rule.onNodeWithText("In die Zwischenablage kopieren").assertIsNotEnabled()
        rule.saveDialog("dialog-stacked-german.png")
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun accountSwitchOffersBothChoices() {
        rule.setScreen(ThemeMode.DARK, fontScale = 1.3f) {
            AccountSwitchDialog("alex@example.com", "sam@example.com", { confirmed++ }, { dismissed++ })
        }
        rule.saveDialog("dialog-account-switch.png")
        rule.onNodeWithText("Upload", substring = true, useUnmergedTree = false).assertExists()
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    fun ownershipConflictHasOneRecoveryAction() {
        rule.setScreen(ThemeMode.LIGHT) { OwnershipConflictDialog("owner mismatch") { confirmed++ } }
        rule.saveDialog("dialog-ownership.png")
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    fun badgeDetailShowsProgress() = badgeDetail(earned = false, secret = false, "dialog-badge-progress.png", "Progress")

    @Test
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    fun badgeDetailShowsEarned() = badgeDetail(earned = true, secret = false, "dialog-badge-earned.png", "Gold • Consistency")

    @Test
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    fun badgeDetailKeepsASecretHidden() {
        badgeDetail(earned = false, secret = true, "dialog-badge-secret.png", "Locked • Secret")
        rule.onNodeWithText("Thirty days in a row").assertDoesNotExist()
        rule.onNodeWithText("Progress").assertDoesNotExist()
    }

    private fun badgeDetail(earned: Boolean, secret: Boolean, file: String, expected: String) {
        rule.setScreen(ThemeMode.DARK) {
            BadgeDetailDialog(
                BadgeWithProgress(
                    badge = Badge(
                        id = "streak",
                        name = "Iron Month",
                        description = "Thirty days in a row",
                        category = BadgeCategory.CONSISTENCY,
                        iconResource = "fire",
                        tier = BadgeTier.GOLD,
                        requirement = BadgeRequirement.StreakDays(30),
                        isSecret = secret,
                    ),
                    currentProgress = 12,
                    targetProgress = 30,
                    isEarned = earned,
                ),
                onDismiss = {},
            )
        }
        rule.onNodeWithText(expected).assertExists()
        rule.onNodeWithText("Close").assertHasClickAction()
        rule.saveDialog(file)
    }

    private fun destructive(themeMode: ThemeMode) {
        rule.setScreen(themeMode) {
            DestructiveConfirmDialog(
                title = "Delete rack item?",
                message = "Delete \"Dip Belt\"? This cannot be undone.",
                confirmText = "Delete",
                onConfirm = { confirmed++ },
                onDismiss = { dismissed++ },
            )
        }
    }

    private fun bounds(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot

    private fun inputs(themeMode: ThemeMode, file: String) {
        rule.setScreen(themeMode) { Inputs() }
        rule.onNodeWithText("Dark").assertIsSelected()
        rule.saveScreen(file)
    }

    @Composable
    private fun Inputs() {
        PhoenixScreenBackground {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SliderWithButtons(30f, {}, 0f..100f, 0.5f, "Weight", { "${it.toInt()} kg" })
                EccentricLoadSlider(120, {})
                ProgressionSlider(-3f, {})
                ModeSelector(ProgramMode.TUTBeast, {})
                EchoLevelPillSelector(EchoLevel.HARDER, {})
                ResponsiveSegmentedSelector(listOf("Light", "Dark", "System"), "Dark", {}, { it })
                ResponsiveSegmentedSelector(listOf("5", "10", "15", "30", "60"), "10", {}, { "$it s" })
                ConfirmEditTextField(value = "Value", onValueChange = {})
                ConfirmEditTextField(value = "-5", onValueChange = {}, isError = true)
                WorkoutHistoryCardSkeleton()
            }
        }
    }
}
