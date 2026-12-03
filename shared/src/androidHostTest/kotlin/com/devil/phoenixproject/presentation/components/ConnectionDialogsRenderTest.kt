package com.devil.phoenixproject.presentation.components

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.repository.MachineSafetyConnectResult
import com.devil.phoenixproject.data.repository.MachineSafetyHazardCause
import com.devil.phoenixproject.data.repository.MachineSafetyHazardDocument
import com.devil.phoenixproject.data.repository.MachineSafetyPhase
import com.devil.phoenixproject.data.repository.MachineSafetyWorkoutKind
import com.devil.phoenixproject.data.repository.MachineSafetyWriteResult
import com.devil.phoenixproject.testutil.saveDialog
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHORT_PHONE = "de-w360dp-h640dp-xhdpi"
private const val LANDSCAPE_PHONE = "de-w640dp-h360dp-land-xhdpi"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = SHORT_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConnectionDialogsRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()

    private fun showLost(theme: ThemeMode, name: String) {
        rule.setScreen(theme, 1.3f) {
            ConnectionLostDialog(
                hazard = hazard(
                    phase = MachineSafetyPhase.RELEASE_REQUEST_SENT,
                    connect = MachineSafetyConnectResult.MATCHING_READY,
                    write = MachineSafetyWriteResult.TRANSPORT_ACK,
                ),
                onReconnect = { events += "reconnect" },
                onDismiss = { events += "later" },
                onAcknowledgeUnloaded = { events += "checked" },
            )
        }
        rule.saveDialog(name)
    }

    private fun action(text: String) = rule.onNode(hasText(text, substring = true) and hasClickAction())

    /** A partly clipped node still counts as displayed, so compare its visible and laid-out size. */
    private fun SemanticsNodeInteraction.assertUnclipped() {
        val node = fetchSemanticsNode()
        assertEquals(node.size.height.toFloat(), node.boundsInRoot.height, 1f, "height clipped")
        assertEquals(node.size.width.toFloat(), node.boundsInRoot.width, 1f, "width clipped")
        check(node.size.height > 0) { "action has no height" }
    }

    private fun assertEveryActionReachable() {
        listOf("Stopp anfordern", "Griffe in Ruheposition", "Später erinnern").forEach { action(it).assertUnclipped() }
        action("Stopp anfordern").performClick()
        action("Griffe in Ruheposition").performClick()
        action("Später erinnern").performClick()
        assertEquals(listOf("reconnect", "checked", "later"), events)
    }

    private fun showPlainLoss() {
        rule.setScreen(ThemeMode.DARK, 1.3f) {
            ConnectionLostDialog(hazard = null, onReconnect = { events += "reconnect" }, onDismiss = { events += "later" })
        }
    }

    private fun assertPlainLossActionsReachable() {
        listOf("Stopp anfordern", "Später erinnern").forEach { action(it).assertUnclipped() }
        action("Griffe in Ruheposition").assertDoesNotExist()
        action("Stopp anfordern").performClick()
        action("Später erinnern").performClick()
        assertEquals(listOf("reconnect", "later"), events)
    }

    @Test
    fun plainLossFitsAShortPhone() {
        showPlainLoss()
        assertPlainLossActionsReachable()
    }

    @Test
    @Config(qualifiers = LANDSCAPE_PHONE)
    fun plainLossFitsALandscapePhone() {
        showPlainLoss()
        assertPlainLossActionsReachable()
    }

    @Test
    fun lostActionsFitAShortPhone() {
        showLost(ThemeMode.DARK, "connection-lost-short-de.png")
        assertEveryActionReachable()
    }

    @Test
    @Config(qualifiers = LANDSCAPE_PHONE)
    fun lostActionsFitALandscapePhone() {
        showLost(ThemeMode.LIGHT, "connection-lost-land-de.png")
        assertEveryActionReachable()
    }

    @Test
    @Config(qualifiers = "w412dp-h1500dp-xhdpi")
    fun errorWithoutRetryHasOneOk() {
        rule.setScreen(ThemeMode.LIGHT) {
            ConnectionErrorDialog(message = "No devices found", onDismiss = { events += "dismiss" })
        }
        rule.saveDialog("connection-error-light.png")
        action("OK").performClick()
        rule.onNodeWithText("Retry").assertDoesNotExist()
        assertEquals(listOf("dismiss"), events)
    }

    @Test
    @Config(qualifiers = "w412dp-h1500dp-xhdpi")
    fun errorRetryDismissesFirst() {
        rule.setScreen(ThemeMode.DARK) {
            ConnectionErrorDialog(
                message = "No devices found",
                onDismiss = { events += "dismiss" },
                onRetry = { events += "retry" },
            )
        }
        rule.saveDialog("connection-error-retry-dark.png")
        action("Retry").performClick()
        action("OK").performClick()
        assertEquals(listOf("dismiss", "retry", "dismiss"), events)
    }

    @Test
    @Config(qualifiers = "w412dp-h1500dp-xhdpi")
    fun lostWhileConnectingDisablesReconnect() {
        rule.mainClock.autoAdvance = false
        rule.setScreen(ThemeMode.DARK) {
            ConnectionLostDialog(
                hazard = hazard(
                    phase = MachineSafetyPhase.CONNECTING,
                    connect = MachineSafetyConnectResult.NONE,
                    write = MachineSafetyWriteResult.NONE,
                ),
                onReconnect = {},
                onDismiss = {},
                onAcknowledgeUnloaded = {},
            )
        }
        rule.mainClock.advanceTimeBy(500)
        action("Reconnect to request release").assertIsNotEnabled()
        rule.saveDialog("connection-lost-connecting-dark.png")
    }
}

private fun hazard(
    phase: MachineSafetyPhase,
    connect: MachineSafetyConnectResult,
    write: MachineSafetyWriteResult,
) = MachineSafetyHazardDocument(
    generation = 1L,
    trainerAddress = "trainer-1",
    sessionId = "session",
    workoutKind = MachineSafetyWorkoutKind.ROUTINE,
    createdAtEpochMs = 0L,
    updatedAtEpochMs = 0L,
    phase = phase,
    lastConnectResult = connect,
    lastWriteResult = write,
    cause = MachineSafetyHazardCause.CONNECTION_LOST,
)
