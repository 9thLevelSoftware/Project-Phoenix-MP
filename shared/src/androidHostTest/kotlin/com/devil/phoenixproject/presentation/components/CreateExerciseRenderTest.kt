package com.devil.phoenixproject.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.window.DialogProperties
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.media.AndroidExerciseMediaStore
import com.devil.phoenixproject.data.repository.ExerciseImageEntity
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveDialog
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import java.io.File
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CreateExerciseRenderTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val events = mutableListOf<String>()

    private val exercise = Exercise(
        id = "U_mine",
        name = "Landmine Press",
        muscleGroup = "Shoulders",
        muscleGroups = "Shoulders",
        equipment = "BAR",
        isCustom = true,
    )

    private fun show(
        existing: Exercise? = exercise,
        theme: ThemeMode = ThemeMode.DARK,
        fontScale: Float = 1f,
        photos: Int = 0,
    ) {
        val coordinator = ExerciseMediaSaveCoordinator(
            AndroidExerciseMediaStore(
                mediaRoot = File(folder.root, "media"),
                openPickedStream = { null },
            ),
        )
        rule.setScreen(theme, fontScale) {
            CreateExerciseDialog(
                existingExercise = existing,
                exerciseRepository = FakeExerciseRepository(),
                mediaCoordinator = coordinator,
                savedImages = (1..photos).map { image(it) },
                dialogProperties = DialogProperties(usePlatformDefaultWidth = false),
                onSave = { saved, _ -> events += "save:${saved.name}" },
                onDelete = if (existing != null) {
                    { events += "delete" }
                } else {
                    null
                },
                onViewHistory = { events += "history" },
                onDismiss = { events += "dismiss" },
            )
        }
        rule.waitForIdle()
    }

    private fun image(index: Int) = ExerciseImageEntity(
        id = index.toLong(),
        exerciseId = "U_mine",
        url = "/media/photo$index.jpg",
        sortOrder = index,
    )

    @Test
    fun editDark() {
        show(photos = 2)
        rule.saveDialog("exercise-edit-dark.png")
    }

    @Test
    fun createLight() {
        show(existing = null, theme = ThemeMode.LIGHT)
        rule.onNodeWithText("Delete").assertDoesNotExist()
        rule.onNodeWithText("Create").performClick()
        rule.waitForIdle()
        assertEquals(emptyList(), events)
        rule.saveDialog("exercise-create-error-light.png")
    }

    @Test
    @Config(qualifiers = "de-w360dp-h800dp-xhdpi")
    fun editGermanNarrowLargeText() {
        show(fontScale = 1.3f)
        rule.saveDialog("exercise-edit-narrow-de.png")
    }

    @Test
    fun editModeCanCancel() {
        show()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("dismiss"), events)
    }

    @Test
    fun deleteStillAsksFirst() {
        show()
        rule.onNodeWithText("Delete").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(emptyList(), events)
        rule.onNodeWithText("Delete Exercise?").assertExists()
        rule.saveDialog("exercise-delete-confirm.png")
    }

    @Test
    fun photoPreviewStepsAndAsksBeforeRemoving() {
        show(photos = 2)
        rule.onNodeWithContentDescription("Photo 1: photo1.jpg", substring = true).performScrollTo().performClick()
        rule.waitForIdle()
        rule.saveDialog("exercise-photo-preview.png")
        rule.onNodeWithText("Next").performClick()
        rule.onNodeWithText("Photo 2 of 2").assertExists()
        rule.onNodeWithText("Remove Photo", ignoreCase = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Remove this photo?", ignoreCase = true).assertExists()
        rule.saveDialog("exercise-photo-remove.png")
    }
}
