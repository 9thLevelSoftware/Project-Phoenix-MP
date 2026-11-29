package com.devil.phoenixproject.presentation.screen

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation.compose.rememberNavController
import com.devil.phoenixproject.data.repository.BleRepository
import com.devil.phoenixproject.data.repository.TrainingCycleRepository
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.presentation.navigation.NavGraph
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import projectphoenix.shared.generated.resources.*
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w402dp-h874dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PartnerPreviewCommandBoundaryTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var fixture: RoutineCompleteRuntimeFixture

    @Before
    fun setup() {
        fixture = RoutineCompleteRuntimeFixture()
        runBlocking { fixture.fakeUserProfileRepository.createProfile("Avery", 1) }
        stopKoin()
        startKoin {
            modules(module {
                single<UserProfileRepository> { fixture.fakeUserProfileRepository }
                single<TrainingCycleRepository> { fixture.fakeTrainingCycleRepository }
                single<BleRepository> { fixture.fakeBleRepository }
            })
        }
    }

    @After
    fun tearDown() {
        fixture.close()
        stopKoin()
    }

    @Test
    fun homePreviewAndDelayedDemoActionsNeverSendWorkoutFrames() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MaterialTheme {
                NavGraph(
                    navController = rememberNavController(), viewModel = fixture.viewModel,
                    exerciseRepository = fixture.fakeExerciseRepository, themeMode = ThemeMode.SYSTEM,
                    onThemeModeChange = {}, dynamicColorAvailable = false, dynamicColorEnabled = false,
                    onDynamicColorEnabledChange = {}, onOpenProfileSwitcher = {}, onProfileRecoveryRequired = {},
                    partnerSetupEnabled = true,
                )
            }
        }
        rule.mainClock.advanceTimeBy(640)
        val entry = label(Res.string.partner_entry)
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(entry))
        click(entry)
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText(label(Res.string.partner_review)).assertIsNotEnabled()
        // Connecting the fake makes an accidental start observable even if the engine gates it offline.
        rule.runOnIdle { fixture.fakeBleRepository.simulateConnect("Vee_Test") }
        click("Avery")
        click(Res.string.partner_reverse)
        click(Res.string.partner_review)
        click(Res.string.partner_demos)

        click(Res.string.partner_repeat)
        click(Res.string.partner_repeat)
        click(Res.string.partner_skip)
        click(Res.string.partner_demos)
        click(Res.string.partner_timer)
        rule.mainClock.advanceTimeBy(4_000)
        // The automatic deadline moved the review to Avery and collapsed its demo controls.
        rule.onNodeWithText(label(Res.string.partner_second_named, "Avery")).assertExists()
        click(Res.string.partner_edit)
        click(Res.string.partner_guest)
        click(Res.string.partner_manual)
        click(Res.string.partner_review)
        click(label(Res.string.partner_review_named, label(Res.string.partner_guest)))
        rule.onNodeWithText(label(Res.string.partner_no_save)).assertExists()
        click(Res.string.partner_demos)
        click(Res.string.partner_timer)
        rule.mainClock.advanceTimeBy(4_000)
        rule.onNodeWithText(label(Res.string.partner_timer_manual)).assertExists()
        val connectionLabel = label(Res.string.partner_connected, "Vee_Test")
        rule.runOnIdle { fixture.fakeBleRepository.simulateDisconnect() }
        rule.onNodeWithText(connectionLabel).assertDoesNotExist()
        rule.runOnIdle { fixture.fakeBleRepository.simulateConnect("Vee_Test") }
        rule.onNodeWithText(connectionLabel).assertExists()
        assertNoWrites("reconnect during guest review")
        click(Res.string.partner_timer)
        click(Res.string.partner_dropout)
        rule.onNodeWithText(label(Res.string.partner_review)).assertIsNotEnabled()
        rule.mainClock.autoAdvance = false
        click(Res.string.partner_exit)
        rule.mainClock.advanceTimeBy(4_000)
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(entry))
        assertNoWrites("return to Home after pending timer")
    }

    private fun label(res: StringResource, vararg args: Any) = runBlocking { getString(res, *args) }
    private fun click(res: StringResource) = click(label(res))
    private fun click(text: String) {
        rule.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(640)
        assertNoWrites(text)
    }

    // Cumulative: never clear the real ViewModel's transport recorder between events.
    private fun assertNoWrites(step: String) = rule.runOnIdle {
        val frames = fixture.fakeBleRepository.commandsReceived
        assertTrue(frames.isEmpty(), "$step sent workout frames: ${frames.map { it.firstOrNull()?.toUByte() }}")
        println("Partner preview [$step]: ${frames.size} cumulative workout frames")
    }
}
