package com.devil.phoenixproject.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.testutil.FakeExerciseRepository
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
class ExercisePickerRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private val exercises = listOf(
        exercise("bench", "Bench Press", "Chest", favorite = true, performed = 12),
        exercise("split", "Bulgarian Split Squat With Rear Foot Elevated", "Legs"),
        exercise("curl", "Bicep Curl", "Arms"),
        exercise("mine", "Landmine Press", "Shoulders", custom = true),
        exercise("lat", "Lat Pulldown", "Back", favorite = true),
    )

    private val events = mutableListOf<String>()

    private fun show(
        theme: ThemeMode = ThemeMode.DARK,
        fontScale: Float = 1f,
        list: List<Exercise> = exercises,
        query: String = "",
        customOnly: Boolean = false,
        loading: Boolean = false,
        history: Boolean = true,
        smallNames: Boolean = false,
    ) {
        val repository = FakeExerciseRepository()
        list.forEach(repository::addExercise)
        rule.setScreen(theme, fontScale) {
            Surface(color = MaterialTheme.colorScheme.background) {
                ExercisePickerContent(
                    exercises = list,
                    searchQuery = query,
                    onSearchQueryChange = {},
                    showFavoritesOnly = query.isNotEmpty(),
                    onToggleFavorites = {},
                    showCustomOnly = customOnly,
                    onToggleCustom = {},
                    enableEssentialsFilter = true,
                    customExerciseCount = if (customOnly) 0 else 1,
                    selectedMuscles = setOf("Chest"),
                    onToggleMuscle = {},
                    selectedEquipment = emptySet(),
                    onToggleEquipment = {},
                    onClearAllFilters = { events += "clear" },
                    onExerciseSelected = { events += "select:${it.id}" },
                    onToggleFavorite = { events += "favorite:${it.id}" },
                    exerciseRepository = repository,
                    enableVideoPlayback = false,
                    onCreateExercise = { events += "create" },
                    onEditExercise = { events += "edit:${it.id}" },
                    onViewExerciseDetail = if (history) {
                        { events += "history:${it.id}" }
                    } else {
                        null
                    },
                    isLoading = loading,
                    fullScreen = true,
                    rowNameStyle = if (smallNames) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                )
            }
        }
    }

    @Test
    fun dark() {
        show()
        rule.saveScreen("picker-dark.png")
    }

    @Test
    @Config(qualifiers = "w412dp-h640dp-xhdpi")
    fun scrolledListKeepsItsLetterHeaderOpaque() {
        show(theme = ThemeMode.LIGHT, list = exercises + (1..12).map { exercise("s$it", "Seated Row $it", "Back") })
        rule.onNodeWithText("Bicep Curl").performTouchInput { swipeUp(endY = top) }
        rule.waitForIdle()
        rule.saveScreen("picker-scrolled-light.png")
    }

    @Test
    @Config(qualifiers = "de-w360dp-h740dp-xhdpi")
    fun germanNarrowLargeTextStillShowsRows() {
        show(fontScale = 1.3f)
        rule.onNodeWithText("Bench Press").assertExists()
        rule.saveScreen("picker-narrow-de.png")
    }

    private val busyRows = listOf(
        exercise("a", "Incline Dumbbell Bench Press", "Chest", favorite = true, performed = 128),
        exercise("b", "Single Arm Cable Lateral Raise", "Shoulders", performed = 4),
        exercise("c", "Bulgarian Split Squat", "Legs"),
    )

    @Test
    @Config(qualifiers = "w360dp-h740dp-xhdpi")
    fun narrowRowsWithEveryAccessory() {
        show(list = busyRows)
        rule.saveScreen("picker-narrow-busy.png")
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-xhdpi")
    fun narrowRowsJustBelowLargeTextWithSmallNames() {
        show(list = busyRows, fontScale = 1.14f, smallNames = true)
        rule.saveScreen("picker-narrow-busy-small.png")
    }

    private fun showHost(host: @androidx.compose.runtime.Composable (FakeExerciseRepository) -> Unit) {
        val repository = FakeExerciseRepository()
        exercises.forEach(repository::addExercise)
        rule.setScreen(ThemeMode.DARK, 1f) { host(repository) }
        rule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w412dp-h800dp-xhdpi")
    fun fullScreenHost() {
        showHost { ExercisePickerDialog(true, {}, {}, it, enableVideoPlayback = false, fullScreen = true) }
        rule.saveDialog("picker-host-full.png")
    }

    @Test
    @Config(qualifiers = "w412dp-h800dp-xhdpi")
    fun sheetHost() {
        showHost { ExercisePickerDialog(true, {}, {}, it, enableVideoPlayback = false) }
        rule.saveDialog("picker-host-sheet.png")
    }

    @Test
    @Config(qualifiers = "w412dp-h800dp-xhdpi")
    fun tagHost() {
        showHost { MiniExercisePickerDialog(it, {}, {}) }
        rule.saveDialog("picker-host-tag.png")
    }

    @Test
    fun noCustomExercises() {
        show(list = emptyList(), customOnly = true)
        rule.onNodeWithText("Create Exercise").performClick()
        assertEquals(listOf("create"), events)
        rule.saveScreen("picker-empty-custom.png")
    }

    @Test
    fun noResults() {
        show(list = emptyList(), query = "landmine")
        rule.onNodeWithText("Clear filters", ignoreCase = true).performClick()
        assertEquals(listOf("clear"), events)
        rule.saveScreen("picker-empty-results.png")
    }

    @Test
    fun loading() {
        show(list = emptyList(), loading = true)
        rule.saveScreen("picker-loading.png")
    }

    @Test
    fun rowButtonsMirrorFavoriteAndHistory() {
        show()
        rule.onAllNodesWithContentDescription("Remove from favorites").onFirst().performClick()
        rule.onAllNodesWithContentDescription("View exercise history and 1RM").onFirst().performClick()
        assertEquals(listOf("favorite:bench", "history:bench"), events)
        // The custom row edits on long press, so it has no history button.
        assertEquals(4, rule.onAllNodesWithContentDescription("View exercise history and 1RM").fetchSemanticsNodes().size)
    }

    @Test
    fun hostsWithoutHistoryShowNoHistoryButton() {
        show(history = false)
        assertEquals(0, rule.onAllNodesWithContentDescription("View exercise history and 1RM").fetchSemanticsNodes().size)
    }

    private fun exercise(
        id: String,
        name: String,
        group: String,
        favorite: Boolean = false,
        custom: Boolean = false,
        performed: Int = 0,
    ) = Exercise(
        id = id,
        name = name,
        muscleGroup = group,
        muscleGroups = group,
        equipment = "BAR",
        isFavorite = favorite,
        isCustom = custom,
        timesPerformed = performed,
    )
}
