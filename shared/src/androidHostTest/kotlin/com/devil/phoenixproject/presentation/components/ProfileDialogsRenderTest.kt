package com.devil.phoenixproject.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.maintenance.CompactionReport
import com.devil.phoenixproject.data.repository.PendingProfileRecoveryGroup
import com.devil.phoenixproject.data.repository.ProfileRecoveryCounts
import com.devil.phoenixproject.data.repository.ProfileRecoveryKind
import com.devil.phoenixproject.data.repository.UserProfile
import com.devil.phoenixproject.presentation.manager.TelemetryCleanupUiState
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveDialog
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
class ProfileDialogsRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val events = mutableListOf<String>()

    private fun profile(id: String, name: String, color: Int, active: Boolean = false) =
        UserProfile(id = id, name = name, colorIndex = color, createdAt = 0L, isActive = active)

    private val profiles = listOf(profile("default", "Alex", 0, active = true), profile("sam", "Sam", 1))

    private fun action(text: String) = rule.onNode(hasText(text) and hasClickAction())

    @Test
    fun addProfileTrimsTheName() {
        rule.setScreen(ThemeMode.DARK) {
            ProfileAddDialog(
                existingProfileCount = 1,
                isSubmitting = false,
                errorMessage = null,
                onConfirm = { name, color -> events += "$name/$color" },
                onDismiss = {},
            )
        }
        action("Add").assertIsNotEnabled()
        rule.onNodeWithText("Name").performTextInput(" Sam ")
        rule.saveDialog("profile-add-dark.png")
        action("Add").performClick()
        assertEquals(listOf("Sam/1"), events)
    }

    @Test
    fun deleteOffersMergeAndPermanentDelete() {
        rule.setScreen(ThemeMode.LIGHT) {
            ProfileDeleteDialog(
                profile = profile("sam", "Sam", 1, active = true),
                isSubmitting = false,
                onConfirm = { events += "merge" },
                onDeletePermanently = { events += "delete" },
                onDismiss = { events += "cancel" },
            )
        }
        rule.saveDialog("profile-delete-light.png")
        rule.onNode(hasText("Merge", substring = true) and hasClickAction()).performClick()
        rule.onNode(hasText("Delete permanently") and hasClickAction()).performClick()
        action("Cancel").performClick()
        assertEquals(listOf("merge", "delete", "cancel"), events)
    }

    @Test
    fun recoveryDialogOnlyRetries() {
        rule.setScreen(ThemeMode.DARK) {
            ProfileRecoveryDialog(isRetrying = false, errorMessage = "Still no profile.", onRetry = { events += "retry" })
        }
        rule.saveDialog("profile-recovery-dialog-dark.png")
        action("Retry").performClick()
        assertEquals(listOf("retry"), events)
    }

    @Test
    fun adultsOnlyDeclineIsNotDismiss() {
        rule.setScreen(ThemeMode.DARK) {
            AdultsOnlyConfirmDialog(
                isSubmitting = false,
                errorMessage = null,
                onConfirm = { events += "confirm" },
                onDecline = { events += "decline" },
                onDismiss = { events += "dismiss" },
            )
        }
        rule.saveDialog("profile-adults-dark.png")
        action("Keep It Clean").performClick()
        rule.onNode(hasText("18+", substring = true) and hasClickAction()).performClick()
        assertEquals(listOf("decline", "confirm"), events)
    }

    @Test
    fun discoUnlockCloses() {
        rule.mainClock.autoAdvance = false
        rule.setScreen(ThemeMode.DARK) { DiscoModeUnlockDialog(onDismiss = { events += "party" }) }
        rule.mainClock.advanceTimeBy(2_000)
        rule.saveDialog("profile-disco-dark.png")
        rule.onNode(hasText("party", substring = true) and hasClickAction()).performClick()
        assertEquals(listOf("party"), events)
    }

    private fun showSwitcher(theme: ThemeMode, inFlight: Boolean, fontScale: Float = 1f) {
        rule.setScreen(theme, fontScale) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                ProfileSwitcherContent(
                    profiles = profiles,
                    activeProfileId = "default",
                    switchingInFlight = inFlight,
                    switchingTargetProfileId = null,
                    errorMessage = null,
                    onSelectProfile = { events += it.id },
                    onAddProfile = { events += "add" },
                )
            }
        }
    }

    @Test
    fun switcherSelectsAndAdds() {
        showSwitcher(ThemeMode.LIGHT, inFlight = false)
        rule.saveScreen("profile-switcher-light.png")
        rule.onNodeWithText("Sam").performClick()
        rule.onNodeWithText("Add Profile").performClick()
        assertEquals(listOf("sam", "add"), events)
    }

    @Test
    fun switcherLocksWhileSwitching() {
        showSwitcher(ThemeMode.DARK, inFlight = true)
        rule.onNodeWithText("Sam").assertIsNotEnabled()
        rule.onNodeWithText("Add Profile").assertIsNotEnabled()
        rule.saveScreen("profile-switcher-busy-dark.png")
    }

    private val ready = TelemetryCleanupUiState.Ready(
        CompactionReport(
            setsScanned = 120,
            setsCleanable = 96,
            setsKept = 24,
            rowsReclaimable = 48_200,
            estimatedDatabaseBytesReclaimable = 44_000_000L,
            estimatedBackupBytesReclaimable = 40_000_000L,
            keepReasonCounts = emptyMap(),
        ),
    )

    @Test
    fun cleanupReadyExpandsAndStarts() {
        rule.setScreen(ThemeMode.LIGHT) {
            TelemetryCleanupSheet(ready, includeRawTelemetryInBackups = true, onCleanUp = { events += "clean" }, onStopAfterSet = {}, onClose = { events += "close" })
        }
        rule.onNode(hasText("Why", substring = true)).performClick()
        rule.saveDialog("profile-cleanup-ready-light.png")
        rule.onNode(hasText("Clean", substring = true) and hasClickAction() and !hasText("Why", substring = true)).performClick()
        action("Cancel").performClick()
        assertEquals(listOf("clean", "close"), events)
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun cleanupReadyGermanNarrowLargeText() {
        rule.setScreen(ThemeMode.DARK, 1.3f) {
            TelemetryCleanupSheet(ready, includeRawTelemetryInBackups = true, onCleanUp = {}, onStopAfterSet = {}, onClose = {})
        }
        rule.saveDialog("profile-cleanup-ready-narrow-de.png")
    }

    private fun showRecoveryCard(theme: ThemeMode, others: List<UserProfile>, fontScale: Float = 1f) {
        val group = PendingProfileRecoveryGroup(
            recoveryId = "r1",
            kind = ProfileRecoveryKind.entries.first(),
            sourceKey = "k",
            sourceProfileId = "old",
            sourceProfileName = "Old profile",
            ownerUserId = null,
            counts = ProfileRecoveryCounts(mapOf("WorkoutSession" to 12L, "Routine" to 3L), cloudOriginRowCount = 2),
            discoveredAt = 0L,
        )
        rule.setScreen(theme, fontScale) {
            Surface(color = MaterialTheme.colorScheme.background) {
                ProfileRecoveryCard(
                    pending = listOf(group),
                    profiles = others,
                    cloudPending = emptyList(),
                    operationInProgress = false,
                    resultMessage = "Recovery completed.",
                    onKeepDefault = { events += "keep:$it" },
                    onMove = { id, target -> events += "move:$id:$target" },
                )
            }
        }
    }

    @Test
    fun recoveryCardKeepsOrMoves() {
        showRecoveryCard(ThemeMode.DARK, profiles)
        rule.saveScreen("profile-recovery-card-dark.png")
        rule.onNodeWithText("Keep with Default", ignoreCase = true).performClick()
        rule.onNode(hasText("Sam", substring = true) and hasClickAction()).performClick()
        assertEquals(listOf("keep:r1", "move:r1:sam"), events)
    }

    @Test
    @Config(qualifiers = "de-$RENDER_NARROW")
    fun recoveryCardGermanNarrowLargeText() {
        showRecoveryCard(ThemeMode.LIGHT, profiles + profile("kim", "Kim", 2), 1.3f)
        rule.saveScreen("profile-recovery-card-narrow-de.png")
    }
}
