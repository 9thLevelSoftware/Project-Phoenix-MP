package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.presentation.navigation.NavigationRoutes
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

/** UX-36: the five bottom-nav tabs carry visible labels that fit a 375dp phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxUnitsBottomNavTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @Test
    @Config(qualifiers = "w375dp-h812dp-xxhdpi", fontScale = 1.0f)
    fun labelsFitAt375dpDefaultFontScale() = assertLabelsFit("bottom-nav-375dp-fs1.0.png")

    @Test
    @Config(qualifiers = "w375dp-h812dp-xxhdpi", fontScale = 1.5f)
    fun labelsFitAt375dpFontScale150() = assertLabelsFit("bottom-nav-375dp-fs1.5.png")

    @Test
    @Config(qualifiers = "w375dp-h812dp-xxhdpi", fontScale = 1.5f)
    fun labelsFitInCompactBarAt375dpFontScale150() = assertLabelsFit("bottom-nav-compact-375dp-fs1.5.png", compact = true)

    @Test
    @Config(qualifiers = "w375dp-h812dp-xxhdpi", fontScale = 2.0f)
    fun labelsFitInCompactBarAt375dpFontScale200() = assertLabelsFit("bottom-nav-compact-375dp-fs2.0.png", compact = true)

    private fun assertLabelsFit(screenshot: String, compact: Boolean = false) {
        val layouts = mutableMapOf<String, TextLayoutResult>()
        rule.setContent {
            PhoenixTheme(themeMode = ThemeMode.LIGHT) {
                PhoenixBottomNavigationBar(
                    currentRoute = NavigationRoutes.Analytics.route,
                    isHomeRoute = false,
                    isCompactHeight = compact,
                    analyticsContentDescription = "Analytics",
                    homeContentDescription = "Home",
                    insightsContentDescription = "Insights",
                    profileContentDescription = "Profile",
                    openProfileSwitcherDescription = "Switch profile",
                    settingsContentDescription = "Settings",
                    onAnalyticsClick = {},
                    onHomeClick = {},
                    onInsightsClick = {},
                    onProfileClick = {},
                    onProfileLongClick = {},
                    onSettingsClick = {},
                    onLabelLayout = { layouts[it.layoutInput.text.text] = it },
                )
            }
        }
        rule.waitForIdle()
        saveScreenshot(screenshot)

        val labels = listOf("Analytics", "Insights", "Home", "Profile", "Settings")
        assertEquals(labels.toSet(), layouts.keys)
        val tabs = labels.map { rule.onNodeWithContentDescription(it).getUnclippedBoundsInRoot() }
        val density = rule.density
        labels.zip(tabs).forEach { (label, tab) ->
            val layout = layouts.getValue(label)
            assertEquals("$label wraps", 1, layout.lineCount)
            assertTrue("$label is cut off", !layout.hasVisualOverflow)
            val textSize = with(density) { layout.layoutInput.style.fontSize.toDp() }
            assertTrue("$label shrank below 10dp ($textSize)", textSize >= 9.99.dp)
            val contentHeight = with(density) { 2.dp + 24.dp + layout.size.height.toDp() + 2.dp }
            assertTrue("$label: icon + label ($contentHeight) overflow the ${tab.bottom - tab.top} tab", contentHeight <= tab.bottom - tab.top + 0.5.dp)
            assertTrue("$label tab ($tab) leaves the 375dp screen", tab.left >= 0.dp && tab.right <= 375.dp)
        }
        tabs.zipWithNext().forEach { (a, b) -> assertTrue("tabs overlap: $a / $b", a.right <= b.left) }
    }

    private fun saveScreenshot(name: String) {
        val dir = File("build/reports/ux-fix").apply { mkdirs() }
        File(dir, name).outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
