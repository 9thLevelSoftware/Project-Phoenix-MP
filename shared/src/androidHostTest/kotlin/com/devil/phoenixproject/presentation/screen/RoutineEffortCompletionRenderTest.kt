package com.devil.phoenixproject.presentation.screen

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.presentation.manager.RoutineEffortCompletion
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveScreen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the REAL [RoutineCompleteScreen] (via the completion-reachability harness) with the
 * optional whole-routine effort prompt and saves a PNG of each prompt state for PR evidence.
 *
 * States: unselected (no implicit save on open), saving, saved, write error with Retry, large text.
 * Saves are gated by [CompletableDeferred] so each intermediate state is observed before it moves on.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoutineEffortCompletionRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private var fixture: RoutineCompleteRuntimeFixture? = null
    private val saveCalls = mutableListOf<Triple<String, String, Int>>()
    private val pendingSaves = mutableListOf<CompletableDeferred<Boolean>>()

    @After
    fun tearDown() {
        fixture?.close()
        fixture = null
    }

    private fun renderPrompt(fontScale: Float = 1f): RoutineEffortCompletion {
        val effort = RoutineEffortCompletion(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            eligible = { _, _ -> true },
            save = { owner, run, score ->
                saveCalls += Triple(owner, run, score)
                val gate = CompletableDeferred<Boolean>()
                pendingSaves += gate
                gate.await()
            },
        )
        val fx = RoutineCompleteRuntimeFixture(effort).also { fixture = it }
        fx.driveToComplete(
            routineName = "beginner",
            exerciseCount = 5,
            setsPerExercise = 3,
            completedSetKeys = 12,
            durationMs = 20 * 60_000L + 14_000L,
        )
        effort.open(OWNER, RUN)
        val baseDensity = rule.density
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale),
            ) {
                RuntimeRoutineCompleteNavHost(fx)
            }
        }
        rule.waitForIdle()
        return effort
    }

    @Test
    fun promptUnselected_noImplicitSave() {
        renderPrompt()
        rule.onNodeWithText("How hard was the whole routine?").assertIsDisplayed()
        rule.onNodeWithText("8 / 10").assertIsDisplayed()
        rule.saveScreen("routine-effort-completion-unselected.png")
        assertTrue("opening or viewing the completion must not save", saveCalls.isEmpty())
    }

    @Test
    fun promptSelectedSaving_thenSaved() {
        renderPrompt()
        rule.onNodeWithText("8 / 10").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Saving…").assertIsDisplayed()
        rule.saveScreen("routine-effort-completion-saving.png")

        pendingSaves.single().complete(true)
        flushMainLooper()
        rule.onNodeWithText("Routine effort saved.").assertIsDisplayed()
        rule.saveScreen("routine-effort-completion-saved.png")
        assertEquals(listOf(Triple(OWNER, RUN, 8)), saveCalls)
    }

    @Test
    fun promptWriteError_retryRecoversOnce() {
        renderPrompt()
        rule.onNodeWithText("9 / 10").performClick()
        rule.waitForIdle()

        pendingSaves.single().complete(false)
        flushMainLooper()
        rule.onNodeWithText("Could not save routine effort.").assertIsDisplayed()
        rule.onNodeWithText("Retry").assertIsDisplayed()
        rule.saveScreen("routine-effort-completion-error-retry.png")

        rule.onNodeWithText("Retry").performClick()
        rule.waitForIdle()
        pendingSaves.last().complete(true)
        flushMainLooper()
        rule.onNodeWithText("Routine effort saved.").assertIsDisplayed()
        assertEquals(listOf(Triple(OWNER, RUN, 9), Triple(OWNER, RUN, 9)), saveCalls)
    }

    @Test
    fun promptLargeText_unselected() {
        renderPrompt(fontScale = 1.3f)
        rule.onNodeWithText("How hard was the whole routine?").assertIsDisplayed()
        rule.saveScreen("routine-effort-completion-large-text.png")
    }

    private fun flushMainLooper() {
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }

    private companion object {
        const val OWNER = "default"
        const val RUN = "routine-run-1514"
    }
}
