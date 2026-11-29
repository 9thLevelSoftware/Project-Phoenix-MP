package com.devil.phoenixproject.presentation.preview

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.RoutineFlowState
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.domain.powerloss.PreviewScenario
import com.devil.phoenixproject.presentation.manager.MachineTeardownState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h480dp")
class SimulatedSetScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun hostRevokesOpenPreviewOnConnectAndRequiresFreshEntryWhenIdleAgain() {
        val connection = MutableStateFlow<ConnectionState>(ConnectionState.Connecting)
        val workout = MutableStateFlow<WorkoutState>(WorkoutState.Idle)
        val routine = MutableStateFlow<RoutineFlowState>(RoutineFlowState.NotInRoutine)
        val teardown = MutableStateFlow<MachineTeardownState>(MachineTeardownState.Ready)
        rule.setContent {
            val presenter = rememberSimulatedSetHost(connection, workout, routine, teardown)
            if (presenter != null) {
                val frame = presenter.frame
                if (frame.page == PreviewPage.Home) {
                    Button(onClick = { presenter.open(frame) }) { Text("Open demo") }
                } else SimulatedSetScreen(presenter, frame)
            }
        }
        rule.onAllNodesWithText("Open demo").assertCountEquals(0)
        rule.runOnIdle { connection.value = ConnectionState.Disconnected }
        rule.onNodeWithText("Open demo").performClick()
        rule.onNodeWithText("View sample reps").performScrollTo().performClick()
        rule.onNodeWithText("225 W").assertExists()
        rule.runOnIdle { connection.value = ConnectionState.Connected("Trainer", "address") }
        rule.onAllNodesWithText("Disconnected demo / simulated").assertCountEquals(0)
        rule.onAllNodesWithText("Open demo").assertCountEquals(0)
        rule.runOnIdle { workout.value = WorkoutState.Active; connection.value = ConnectionState.Disconnected }
        rule.onAllNodesWithText("Open demo").assertCountEquals(0)
        rule.runOnIdle { workout.value = WorkoutState.Idle }
        rule.runOnIdle { teardown.value = MachineTeardownState.RecoveryRequired(1L) }
        rule.onAllNodesWithText("Open demo").assertCountEquals(0)
        rule.runOnIdle { teardown.value = MachineTeardownState.Ready }
        rule.onNodeWithText("Open demo").performClick()
        rule.onNodeWithText("Choose an example").assertExists()
        rule.onAllNodesWithText("225 W").assertCountEquals(0)
    }

    @Test
    fun labelsAndScrollableControlsExplainEverySimulatedOutcome() {
        val presenter = SimulatedSetPresenter({ true })
        presenter.open(presenter.frame)
        rule.setContent {
            MaterialTheme {
                val frame = presenter.frame
                if (frame.page != PreviewPage.Home) SimulatedSetScreen(presenter, frame)
            }
        }
        fun tap(label: String) { rule.onNodeWithText(label).performScrollTo().performClick() }
        fun shown(label: String) { rule.onNodeWithText(label).assertExists() }
        for (scenario in PreviewScenario.entries) {
            val choice = when (scenario) {
                PreviewScenario.POWER_LOSS -> "Power loss"
                PreviewScenario.SHORT_RANGE -> "Short range"
                PreviewScenario.MISSING_POWER -> "Missing power"
            }
            shown("Disconnected demo / simulated")
            tap(choice)
            tap("View sample reps")
            shown("225 W")
            tap("Next rep")
            shown("250 W")
            shown("Best: working rep 2")
            tap("Next rep")
            if (scenario == PreviewScenario.MISSING_POWER) {
                shown("No usable power samples. No loss or cue can be calculated.")
                rule.onAllNodesWithText("% loss", substring = true).assertCountEquals(0)
            } else {
                shown("15% loss")
                shown("Simulated cue: power loss is near the 20% threshold.")
            }
            tap("Next rep")
            shown("Would stop")
            val reason = when (scenario) {
                PreviewScenario.POWER_LOSS -> "Power loss"
                PreviewScenario.SHORT_RANGE -> "Short range: 80% of reference"
                PreviewScenario.MISSING_POWER -> "Working rep cap: 4"
            }
            shown("Would stop: $reason")
            tap("View simulated summary")
            shown("Simulated summary")
            shown("Would stop: $reason")
            tap("Choose another example")
        }
        tap("Leave preview")
        rule.onAllNodesWithText("Disconnected demo / simulated").assertCountEquals(0)
    }
}
