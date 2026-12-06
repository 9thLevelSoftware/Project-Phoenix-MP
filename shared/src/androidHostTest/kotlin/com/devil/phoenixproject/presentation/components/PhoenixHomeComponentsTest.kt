package com.devil.phoenixproject.presentation.components

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.ui.theme.PhoenixTheme
import com.devil.phoenixproject.ui.theme.ThemeMode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h1100dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoenixHomeComponentsTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Test
    fun segmentsAndPillsKeepFullSizeTouchTargets() {
        var tab by mutableStateOf("Charts")
        var chip by mutableStateOf(false)
        rule.setContent {
            PhoenixTheme(themeMode = ThemeMode.DARK) {
                Column {
                    PhoenixSegmentedControl(listOf("Charts", "Table"), tab, { tab = it }, { it })
                    PhoenixFilterPill("Hevy", selected = chip, onClick = { chip = !chip })
                }
            }
        }

        listOf("Charts", "Table", "Hevy").forEach { label ->
            val bounds = rule.onNode(hasText(label) and hasClickAction()).getUnclippedBoundsInRoot()
            assertTrue("$label is ${bounds.bottom - bounds.top} tall", bounds.bottom - bounds.top >= 48.dp)
        }
        rule.onNodeWithText("Table").performClick()
        rule.onNodeWithText("Hevy").performClick()

        rule.onNodeWithText("Table").assertIsSelected()
        rule.onNodeWithText("Hevy").assertIsSelected()
    }

    @Test
    fun buttonIsDisabledWhileLoading() {
        var loading by mutableStateOf(true)
        var clicks = 0
        rule.setContent {
            PhoenixTheme(themeMode = ThemeMode.DARK) {
                PhoenixButton("Login", onClick = { clicks++ }, loading = loading)
            }
        }

        rule.onNodeWithText("Login").assertIsNotEnabled()
        loading = false
        rule.onNodeWithText("Login").assertIsEnabled().performClick()

        assertEquals(1, clicks)
    }

    @Test
    fun topBarShowsTheNewestScreenActionsUntilThatScreenLeaves() {
        var logsOpen by mutableStateOf(false)
        var detailOpen by mutableStateOf(false)
        rule.setContent {
            PhoenixTheme(themeMode = ThemeMode.DARK) {
                val state = remember { TopBarActionsState() }
                CompositionLocalProvider(LocalTopBarActions provides state) {
                    Column {
                        Row { state.current?.invoke(this) ?: Text("default actions") }
                        if (logsOpen) TopBarActions { Text("logs actions") }
                        if (detailOpen) TopBarActions { Text("detail actions") }
                    }
                }
            }
        }
        rule.onNodeWithText("default actions").assertExists()

        logsOpen = true
        rule.onNodeWithText("logs actions").assertExists()

        detailOpen = true
        rule.onNodeWithText("detail actions").assertExists()

        // The older screen leaves after the newer one arrived.
        logsOpen = false
        rule.onNodeWithText("detail actions").assertExists()

        detailOpen = false
        rule.onNodeWithText("default actions").assertExists()
    }

    @Test
    fun rendersInDarkTheme() = renderGallery(ThemeMode.DARK, "home-components-dark.png")

    @Test
    fun rendersInLightTheme() = renderGallery(ThemeMode.LIGHT, "home-components-light.png")

    private fun renderGallery(themeMode: ThemeMode, fileName: String) {
        rule.setContent {
            PhoenixTheme(themeMode = themeMode) {
                PhoenixScreenBackground {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(PhoenixScreenDefaults.ContentPadding),
                        verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
                    ) {
                        PhoenixMutedText("Manage local accessories and added load for workout sessions.")
                        Column {
                            PhoenixSectionTitle("Recent Activity")
                            PhoenixActivityRow("Bench Press", details = listOf("40 kg × 8 reps", "Nov 30 • 6:42 PM"), showChevron = true, onClick = {})
                        }
                        PhoenixNavRow("Force Full Resync", onClick = {}, leadingIcon = Icons.Default.Sync)
                        PhoenixNavRow("Unlink Account", onClick = {}, leadingIcon = Icons.Default.Share, destructive = true, endIcon = null)
                        PhoenixGroupCard { Text("Group card"); PhoenixMutedText("Connected • 42 workouts") }
                        PhoenixFlatCard { Text("Flat card"); PhoenixMutedText("Velocity profile") }
                        PhoenixSegmentedControl(listOf("Charts", "Table"), "Charts", {}, { it })
                        Row(horizontalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing)) {
                            PhoenixFilterPill("All", selected = true, onClick = {})
                            PhoenixFilterPill("Hevy", selected = false, onClick = {}, dotColor = androidx.compose.ui.graphics.Color.Gray)
                        }
                        OutlinedTextField(
                            value = "",
                            onValueChange = {},
                            placeholder = { Text("Search logs…") },
                            shape = PhoenixActionShape,
                            colors = phoenixTextFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        PhoenixButton("Sync Now", {}, Modifier.fillMaxWidth(), PhoenixButtonStyle.Primary, Icons.Default.Sync)
                        AnimatedActionButton("Sync Now", Icons.Default.Sync, onClick = {}, isPrimary = true)
                        AnimatedActionButton("Add Rack Item", Icons.Default.Add, onClick = {}, isPrimary = false)
                        PhoenixButton("Add Rack Item", {}, Modifier.fillMaxWidth(), icon = Icons.Default.Add)
                        PhoenixButton("Unlink", {}, Modifier.fillMaxWidth(), PhoenixButtonStyle.Destructive)
                    }
                }
            }
        }
        val dir = File("build/reports/design-realignment").apply { mkdirs() }
        File(dir, fileName).outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
