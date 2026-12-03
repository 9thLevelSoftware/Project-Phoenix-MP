package com.devil.phoenixproject.presentation.screen

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.preferences.CustomEquipmentContract
import com.devil.phoenixproject.domain.model.CustomEquipmentItem
import com.devil.phoenixproject.domain.model.CustomEquipmentPreferences
import com.devil.phoenixproject.domain.model.RackItem
import com.devil.phoenixproject.domain.model.RackItemBehavior
import com.devil.phoenixproject.domain.model.RackItemCategory
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.testutil.RENDER_NARROW
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EquipmentScreensRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val toggled = mutableListOf<Pair<String, Boolean>>()

    private val items = listOf(
        RackItem("vest", "Weighted Vest", RackItemCategory.WEIGHTED_VEST, 10f, RackItemBehavior.ADDED_RESISTANCE, true, 0, 0L, 0L),
        RackItem(
            "band",
            "Assistance Band With A Longer Name",
            RackItemCategory.ASSISTANCE,
            15f,
            RackItemBehavior.COUNTERWEIGHT,
            false,
            1,
            0L,
            0L,
        ),
    )

    @Test
    fun rackRowsToggleTheirOwnItem() {
        rack(ThemeMode.DARK, "rack-dark.png")
        rule.onNodeWithContentDescription("Enabled: Weighted Vest").assertIsOn().performClick()
        assertEquals(listOf("vest" to false), toggled)
    }

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun rackWrapsControlsOnNarrowLargeText() {
        rack(ThemeMode.LIGHT, "rack-narrow.png", fontScale = 1.3f)
        rule.onNodeWithText("Weighted Vest").assertExists()
    }

    @Test
    fun emptyRack() = rack(ThemeMode.LIGHT, "rack-empty.png", shown = emptyList())

    @Test
    fun customEquipmentDark() {
        custom(ThemeMode.DARK, "custom-dark.png", newName = "Trap Bar", labels = listOf("EZ Bar", "Safety Squat Bar"))
        rule.onNodeWithText("2/24 • ", substring = true).assertExists()
        rule.onNodeWithText("Add").performClick()
        assertEquals(listOf("add" to true), toggled)
    }

    @Test
    @Config(qualifiers = RENDER_NARROW)
    fun customEquipmentDuplicateNarrow() =
        custom(ThemeMode.LIGHT, "custom-narrow.png", newName = "EZ Bar", labels = listOf("EZ Bar"), fontScale = 1.3f)

    @Test
    fun customEquipmentEmpty() = custom(ThemeMode.LIGHT, "custom-empty.png", newName = "", labels = emptyList())

    private fun custom(themeMode: ThemeMode, name: String, newName: String, labels: List<String>, fontScale: Float = 1f) {
        val preferences = CustomEquipmentPreferences(
            items = labels.map { CustomEquipmentItem(requireNotNull(CustomEquipmentContract.tokenFor(it)), it, 0L) },
        )
        rule.setScreen(themeMode, fontScale) {
            CustomEquipmentContent(
                customEquipment = preferences,
                newName = newName,
                onNewNameChange = {},
                writeFailed = false,
                onAdd = { _, _ -> toggled += "add" to true },
                onRename = {},
                onRemove = {},
            )
        }
        rule.saveScreen(name)
    }

    private fun rack(themeMode: ThemeMode, name: String, fontScale: Float = 1f, shown: List<RackItem> = items) {
        rule.setScreen(themeMode, fontScale) {
            EquipmentRackContent(
                items = shown,
                weightUnit = WeightUnit.KG,
                formatWeight = { value, _ -> "${value.toInt()} kg" },
                onAdd = {},
                onEdit = {},
                onDelete = {},
                onEnabledChange = { item, enabled -> toggled += item.id to enabled },
            )
        }
        rule.saveScreen(name)
    }
}
