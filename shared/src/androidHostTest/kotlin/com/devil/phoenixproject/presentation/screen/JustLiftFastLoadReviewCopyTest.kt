package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.ui.theme.PhoenixTheme
import org.junit.After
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
import java.util.concurrent.TimeUnit

/** Issue #1521: the review describes the set once, and never as constant resistance. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w402dp-h874dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class JustLiftFastLoadReviewCopyTest {
    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val fixture = RoutineCompleteRuntimeFixture(oldSchoolFastLoadEnabled = true)

    @After
    fun tearDown() {
        fixture.close()
        stopKoin()
    }

    private fun settle(ms: Long) {
        repeat((ms / 100).toInt()) {
            rule.mainClock.advanceTimeBy(100)
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
    }

    @Test
    fun reviewShowsTheFastLoadDescriptionOnceAndDropsConstantResistance() {
        startKoin { modules(module { single<UserProfileRepository> { fixture.fakeUserProfileRepository } }) }
        fixture.fakeBleRepository.simulateConnect("Vee_Test")
        rule.mainClock.autoAdvance = false
        rule.setContent { PhoenixTheme { JustLiftScreen(rememberNavController(), fixture.viewModel) } }
        settle(1_500)
        rule.onNodeWithText("Old School").performClick()
        settle(500)
        rule.onAllNodesWithText(CONSTANT).assertCountEquals(1)

        rule.onNode(isToggleable() and hasContentDescription("Fast load")).performClick()
        settle(500)
        rule.onAllNodesWithText("Start set").assertCountEquals(1)
        rule.onAllNodesWithText(INTENT).assertCountEquals(1)
        rule.onAllNodesWithText(CONSTANT).assertCountEquals(0)
    }

    private companion object {
        const val INTENT = "Intended to build resistance faster near the top of each rep"
        const val CONSTANT = "Constant resistance throughout the movement"
    }
}
