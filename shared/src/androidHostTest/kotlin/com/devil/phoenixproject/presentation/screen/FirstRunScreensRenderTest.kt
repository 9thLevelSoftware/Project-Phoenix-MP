package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.RobolectricTestRunner

private const val PHONE = "w412dp-h892dp-xhdpi"
private const val GERMAN = "de-w412dp-h892dp-xhdpi"
private const val SMALL = "w360dp-h640dp-xhdpi"
private const val LANDSCAPE = "w780dp-h360dp-land-xhdpi"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FirstRunScreensRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private var accepted = 0

    @Test
    fun splashIsDarkEvenInTheLightTheme() = splash(ThemeMode.LIGHT, "splash.png")

    @Test
    @Config(qualifiers = SMALL)
    fun splashSmallWithLargeText() = splash(ThemeMode.DARK, "splash-narrow.png", fontScale = 1.3f)

    @Test
    fun agreementNeedsBothTheScrollAndTheAgeCheck() {
        eula(ThemeMode.DARK)
        rule.saveScreen("eula-dark.png")
        rule.onNodeWithText("SCROLL TO BOTTOM TO CONTINUE").assertIsNotEnabled()

        scrollToEnd()
        rule.onNodeWithText("Scroll down to read", substring = true).assertDoesNotExist()
        // Scrolling back up must not lock the button again.
        rule.onNodeWithTag(EULA_SCROLL_TAG).performTouchInput { swipeDown() }
        rule.onNodeWithText("I ACCEPT", substring = true, ignoreCase = true).assertDoesNotExist()
        rule.onNode(hasClickAction() and hasText("CONFIRM", substring = true, ignoreCase = true)).assertIsNotEnabled()
        rule.onNodeWithText("I certify", substring = true).performClick()
        rule.saveScreen("eula-ready.png")
        rule.onNodeWithText("I ACCEPT", substring = true, ignoreCase = true).assertIsEnabled().performClick()
        assertEquals(1, accepted)
    }

    @Test
    @Config(qualifiers = SMALL)
    fun agreementFitsASmallScreenWithLargeText() {
        eula(ThemeMode.LIGHT, fontScale = 1.3f)
        rule.onNodeWithTag(EULA_SCROLL_TAG).assertIsDisplayed()
        rule.onNodeWithText("You must accept these terms", substring = true).assertIsDisplayed()
        rule.saveScreen("eula-narrow.png")
    }

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun agreementStaysReadableInLandscape() {
        eula(ThemeMode.DARK)
        rule.onNodeWithTag(EULA_SCROLL_TAG).assertIsDisplayed()
        rule.onNodeWithText("You must accept these terms", substring = true).assertIsDisplayed()
        rule.saveScreen("eula-landscape.png")
    }

    @Test
    @Config(qualifiers = GERMAN)
    fun germanTitleSplitsCleanly() {
        eula(ThemeMode.DARK)
        rule.onNodeWithText("Endbenutzer-Lizenzvereinbarung (EULA),").assertIsDisplayed()
        rule.onNodeWithText("Sicherheitshinweis und Risikoübernahme").assertIsDisplayed()
        rule.saveScreen("eula-german.png")
    }

    private fun splash(themeMode: ThemeMode, name: String, fontScale: Float = 1f) {
        // Embers and breathing never settle, so drive the clock by hand.
        rule.mainClock.autoAdvance = false
        rule.setScreen(themeMode, fontScale) { SplashScreen() }
        rule.mainClock.advanceTimeBy(3_000)
        rule.onNodeWithText("PROJECT PHOENIX").assertIsDisplayed()
        rule.onNodeWithText("RISE FROM THE ASHES").assertIsDisplayed()
        rule.saveScreen(name)
    }

    private fun eula(themeMode: ThemeMode, fontScale: Float = 1f) {
        rule.setScreen(themeMode, fontScale) { EulaScreen(onAccept = { accepted++ }) }
    }

    private fun scrollToEnd() {
        repeat(20) { rule.onNodeWithTag(EULA_SCROLL_TAG).performTouchInput { swipeUp() } }
        rule.waitForIdle()
    }
}
