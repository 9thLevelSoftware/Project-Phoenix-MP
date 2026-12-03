package com.devil.phoenixproject.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.CharacterClass
import com.devil.phoenixproject.domain.model.ReadinessResult
import com.devil.phoenixproject.domain.model.ReadinessStatus
import com.devil.phoenixproject.domain.model.RpgProfile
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
class ProgressCardsRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Composable
    private fun Cards() {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ReadinessBriefingCard(ReadinessResult.Ready(82, ReadinessStatus.GREEN, 1.1f, 4200f, 3900f), WeightUnit.KG)
                ReadinessBriefingCard(ReadinessResult.InsufficientData, WeightUnit.KG)
                RpgAttributeCard(RpgProfile(70, 55, 40, 80, 30, CharacterClass.MONK))
                RpgAttributeCard(RpgProfile.EMPTY)
            }
        }
    }

    private fun check(themeMode: ThemeMode, fontScale: Float, shot: String) {
        rule.setScreen(themeMode, fontScale) { Cards() }
        // Each figure and attribute is read out as one label and value.
        rule.onNodeWithText("ACWR").assertExists()
        rule.onNodeWithText("1.10", substring = true).assertExists()
        rule.onNodeWithText("Monk").assertExists()
        rule.saveScreen(shot)
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun germanPoundsOnNarrowPhone() {
        rule.setScreen(ThemeMode.LIGHT, 1f) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReadinessBriefingCard(ReadinessResult.Ready(62, ReadinessStatus.YELLOW, 1.42f, 18200f, 12800f), WeightUnit.LB)
                    ReadinessBriefingCard(ReadinessResult.Ready(34, ReadinessStatus.RED, 1.80f, 24800f, 13700f), WeightUnit.LB)
                }
            }
        }
        rule.saveScreen("progress-cards-de-narrow.png")
    }

    @Test
    fun dark() = check(ThemeMode.DARK, 1f, "progress-cards-dark.png")

    @Test
    fun light() = check(ThemeMode.LIGHT, 1f, "progress-cards-light.png")

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun narrowAtLargeText() = check(ThemeMode.DARK, 1.3f, "progress-cards-narrow.png")
}
