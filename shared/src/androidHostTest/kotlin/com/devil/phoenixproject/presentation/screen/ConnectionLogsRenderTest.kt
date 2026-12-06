package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.local.ConnectionLogEntity
import com.devil.phoenixproject.presentation.components.LocalTopBarActions
import com.devil.phoenixproject.presentation.components.TopBarActionsState
import com.devil.phoenixproject.presentation.viewmodel.LogFilter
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
class ConnectionLogsRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()

    private val logs = listOf(
        ConnectionLogEntity(1, 1_764_500_000_000L, "CONNECT", "INFO", "AA:BB:CC", "Vee_1234", "Connected to the trainer"),
        ConnectionLogEntity(
            2,
            1_764_499_000_000L,
            "CHARACTERISTIC_READ_FAILURE",
            "ERROR",
            message = "Reading the monitor characteristic timed out after five seconds",
            details = "status=133 attempt=2",
            tag = "HRM",
        ),
    )

    @Test
    fun actionsSitInTheTopBarAndSwitchesToggle() {
        val topBar = TopBarActionsState()
        rule.setScreen(ThemeMode.DARK) { Shell(topBar) { Screen(logs) } }

        rule.saveScreen("logs-dark.png")
        rule.onNodeWithContentDescription("Export logs", ignoreCase = true).performClick()
        rule.onNodeWithText("Logging").performClick()
        rule.onNodeWithText("Auto-scroll").performClick()
        assertEquals(listOf("export", "logging=false", "autoscroll"), events)
    }

    @Test
    fun actionsAreWithdrawnAsSoonAsTheScreenStartsLeaving() {
        val topBar = TopBarActionsState()
        lateinit var nav: NavHostController
        rule.setScreen(ThemeMode.DARK) {
            nav = rememberNavController()
            Shell(topBar) {
                NavHost(nav, startDestination = "home") {
                    composable("home") {}
                    composable("logs") { Screen(logs) }
                }
            }
        }
        rule.runOnIdle { nav.navigate("logs") }
        rule.onNodeWithContentDescription("Export logs", ignoreCase = true).assertExists()

        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { nav.popBackStack() }
        rule.mainClock.advanceTimeBy(48)

        rule.onNodeWithText("Connected to the trainer").assertExists()
        rule.onNodeWithContentDescription("Export logs", ignoreCase = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun withoutAShellTheActionsStayInline() {
        rule.setScreen(ThemeMode.LIGHT, fontScale = 1.3f) { Screen(logs) }
        rule.onNodeWithContentDescription("Export logs", ignoreCase = true).assertExists()
        rule.saveScreen("logs-narrow.png")
    }

    @Test
    fun emptyLogs() {
        rule.setScreen(ThemeMode.LIGHT) { Screen(emptyList()) }
        rule.saveScreen("logs-empty.png")
    }

    @Composable
    private fun Shell(topBar: TopBarActionsState, content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalTopBarActions provides topBar) {
            Column {
                Row { topBar.current?.invoke(this) }
                content()
            }
        }
    }

    @Composable
    private fun Screen(shown: List<ConnectionLogEntity>) {
        ConnectionLogsContent(
            logs = shown,
            filter = LogFilter(showDebug = false),
            isAutoScrollEnabled = false,
            isLoggingEnabled = true,
            onSearchChange = {},
            onSearchDone = {},
            onToggleLevel = {},
            onToggleHrmOnly = {},
            onToggleAutoScroll = { events += "autoscroll" },
            onLoggingChange = { events += "logging=$it" },
            onExport = { events += "export" },
            onClear = { events += "clear" },
        )
    }
}
