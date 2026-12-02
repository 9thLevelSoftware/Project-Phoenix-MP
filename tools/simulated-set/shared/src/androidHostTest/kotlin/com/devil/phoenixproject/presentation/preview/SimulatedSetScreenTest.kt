package com.devil.phoenixproject.presentation.preview

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.devil.phoenixproject.domain.powerloss.PreviewScenario
import org.junit.Rule
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h480dp")
class SimulatedSetScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun tap(label: String) { rule.onNodeWithText(label).performScrollTo().performClick() }
    private fun shown(label: String) { rule.onNodeWithText(label).assertExists() }

    @Test
    fun restoringTheHostStartsAtSetup() {
        val restoration = StateRestorationTester(rule)
        restoration.setContent { SimulatedSetHost() }
        tap("View sample reps")
        shown("225 W")
        restoration.emulateSavedInstanceStateRestore()
        shown("Choose an example")
        rule.onAllNodesWithText("225 W").assertCountEquals(0)
    }

    @Test
    fun enlargedLabelsAndScrollableControlsExplainEverySimulatedOutcome() {
        // Observe the real host-test sandbox, not stand-in settings or history repositories.
        val context = RuntimeEnvironment.getApplication()
        val durableRoots = listOf(context.filesDir, File(context.dataDir, "shared_prefs"),
            File(context.dataDir, "databases")) + context.getExternalFilesDirs(null).filterNotNull()
        fun snapshot() = durableRoots.flatMap { root -> root.walkTopDown().filter { it.isFile }.map { file ->
            file.absolutePath to MessageDigest.getInstance("SHA-256").digest(file.readBytes()).toList()
        }.toList() }.toMap()
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                SimulatedSetHost()
            }
        }
        rule.waitForIdle()
        val before = snapshot()
        for (scenario in PreviewScenario.entries) {
            val choice = when (scenario) {
                PreviewScenario.POWER_LOSS -> "Power loss"
                PreviewScenario.SHORT_RANGE -> "Short range"
                PreviewScenario.MISSING_POWER -> "Missing power"
            }
            shown("Simulated set · Test fixture")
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
            shown("No workout was stopped.")
            val reason = when (scenario) {
                PreviewScenario.POWER_LOSS -> "Power loss"
                PreviewScenario.SHORT_RANGE -> "Short range: 80% of reference"
                PreviewScenario.MISSING_POWER -> "Working rep cap: 4"
            }
            shown("Would stop: $reason")
            tap("View simulated summary")
            shown("Simulated summary")
            shown("No workout was stopped.")
            shown("Would stop: $reason")
            tap("Choose another example")
        }
        rule.waitForIdle()
        assertEquals("Host settings, history and exports must remain unchanged", before, snapshot())
    }
}
