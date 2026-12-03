package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.ble.DiagnosticCrash
import com.devil.phoenixproject.data.ble.DiagnosticFault
import com.devil.phoenixproject.data.ble.DiagnosticFaultCategory
import com.devil.phoenixproject.data.ble.DiagnosticPacket
import com.devil.phoenixproject.presentation.viewmodel.DiagnosticsUiState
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
class DiagnosticsRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private var copies = 0

    private val faulty = DiagnosticsUiState(
        connectionLabel = "Connected to Vee_1234",
        isConnected = true,
        packet = DiagnosticPacket(
            runtimeSeconds = 8_642,
            faultWords = listOf(4, 0, 0, 0),
            temperatures = listOf(31, 34),
            hasFaults = true,
            crash = DiagnosticCrash(seconds = 12, stackBase64 = "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo="),
            warnings = 2,
        ),
        faults = listOf(DiagnosticFault(DiagnosticFaultCategory.entries.first(), 4, "Motor driver over temperature")),
        lastUpdatedLabel = "Updated just now",
    )

    @Test
    fun faultsAndCopy() {
        render(ThemeMode.DARK, "diagnostics-dark.png", faulty)
        rule.onNodeWithText("Connected to Vee_1234").assertExists()
        rule.onNodeWithText("Copy", substring = true).performClick()
        assertEquals(1, copies)
    }

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun narrowLargeText() = render(ThemeMode.LIGHT, "diagnostics-narrow.png", faulty, fontScale = 1.3f)

    @Test
    fun disconnectedCannotCopy() {
        render(ThemeMode.LIGHT, "diagnostics-empty.png", DiagnosticsUiState())
        rule.onNodeWithText("Copy", substring = true).assertIsNotEnabled()
    }

    @Test
    fun connectedButWaiting() {
        render(
            ThemeMode.DARK,
            "diagnostics-waiting.png",
            DiagnosticsUiState(connectionLabel = "Connected to Vee_1234", isConnected = true),
        )
        rule.onNodeWithText("Copy", substring = true).assertIsNotEnabled()
    }

    @Test
    fun healthySnapshotWithNothingReported() {
        render(
            ThemeMode.LIGHT,
            "diagnostics-healthy.png",
            faulty.copy(
                packet = DiagnosticPacket(
                    runtimeSeconds = 60,
                    faultWords = listOf(0, 0, 0, 0),
                    temperatures = emptyList(),
                    hasFaults = false,
                ),
                faults = emptyList(),
            ),
        )
        rule.onNodeWithText("No active faults").assertExists()
    }

    @Test
    fun severalFaults() {
        val first = faulty.faults.single()
        render(
            ThemeMode.DARK,
            "diagnostics-faults.png",
            faulty.copy(faults = listOf(first, DiagnosticFault(first.category, 0, "No fault"))),
        )
    }

    private fun render(themeMode: ThemeMode, name: String, state: DiagnosticsUiState, fontScale: Float = 1f) {
        rule.setScreen(themeMode, fontScale) { DiagnosticsContent(state, onCopy = { copies++ }) }
        rule.saveScreen(name)
    }
}
