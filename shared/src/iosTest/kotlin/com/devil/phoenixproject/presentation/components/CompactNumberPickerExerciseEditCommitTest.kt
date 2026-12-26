package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Issue #1529 focus/commit contract for the Configure Exercise iOS editor
 * (`exerciseLayout != null`). Runs the real [CompactNumberPicker] actual on the
 * iOS simulator; the sibling field is a plain BasicTextField used as the focus target.
 */
@OptIn(ExperimentalTestApi::class)
class CompactNumberPickerExerciseEditCommitTest {

    private val layout = ExercisePickerLayout(
        detachActions = true,
        splitUnit = false,
        fieldName = "Weight",
    )

    @Test
    fun fieldToFieldCommitsOnceAndKeepsFocusOnSecondField() = runComposeUiTest {
        val commits = mutableListOf<Float>()
        var repsFocused = false
        val repsRequester = FocusRequester()
        setContent {
            Column {
                CompactNumberPicker(
                    value = 40f,
                    onValueChange = { commits += it },
                    range = 0f..250f,
                    modifier = Modifier,
                    label = "Weight",
                    suffix = "kg",
                    step = 0.5f,
                    compactWheel = false,
                    applySelectorScale = false,
                    exerciseLayout = layout,
                )
                BasicTextField(
                    value = "10",
                    onValueChange = {},
                    modifier = Modifier
                        .semantics { contentDescription = "Reps" }
                        .focusRequester(repsRequester)
                        .onFocusChanged { repsFocused = it.isFocused },
                )
            }
        }
        onNodeWithContentDescription("Edit Weight").performClick()
        // Let the edit session's focus retry loop (150 ms + 100 ms delays) settle before typing.
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        onNodeWithContentDescription("Weight").performTextReplacement("41.5")
        waitForIdle()
        runOnIdle { repsRequester.requestFocus() }
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        assertEquals(listOf(41.5f), commits, "typed value must commit exactly once on focus loss")
        assertTrue(repsFocused, "committing must not clear focus from the newly focused field")
    }

    @Test
    fun doneCommitsOnceAndFocusLossAfterDoneDoesNotCommitAgain() = runComposeUiTest {
        val commits = mutableListOf<Float>()
        setContent {
            CompactNumberPicker(
                value = 40f,
                onValueChange = { commits += it },
                range = 0f..250f,
                modifier = Modifier,
                label = "Weight",
                suffix = "kg",
                step = 0.5f,
                compactWheel = false,
                applySelectorScale = false,
                exerciseLayout = layout,
            )
        }
        onNodeWithContentDescription("Edit Weight").performClick()
        waitForIdle()
        onNodeWithContentDescription("Weight").performTextReplacement("42")
        waitForIdle()
        onNodeWithContentDescription("Done Weight").performClick()
        waitForIdle()
        assertEquals(listOf(42f), commits, "Done must commit once; the focus loss it triggers must not commit again")
    }

    @Test
    fun cancelDiscardsTypedValue() = runComposeUiTest {
        val commits = mutableListOf<Float>()
        setContent {
            CompactNumberPicker(
                value = 40f,
                onValueChange = { commits += it },
                range = 0f..250f,
                modifier = Modifier,
                label = "Weight",
                suffix = "kg",
                step = 0.5f,
                compactWheel = false,
                applySelectorScale = false,
                exerciseLayout = layout,
            )
        }
        onNodeWithContentDescription("Edit Weight").performClick()
        waitForIdle()
        onNodeWithContentDescription("Weight").performTextReplacement("99")
        waitForIdle()
        onNodeWithContentDescription("Cancel Weight").performClick()
        waitForIdle()
        assertEquals(emptyList(), commits, "Cancel must discard the draft and write nothing")
    }

    @Test
    fun widthChangeWhileEditingDoesNotCommitOrDropDraft() = runComposeUiTest {
        val commits = mutableListOf<Float>()
        var widthDp by mutableStateOf(360)
        setContent {
            Box(modifier = Modifier.width(widthDp.dp)) {
                CompactNumberPicker(
                    value = 40f,
                    onValueChange = { commits += it },
                    range = 0f..250f,
                    modifier = Modifier,
                    label = "Weight",
                    suffix = "kg",
                    step = 0.5f,
                    compactWheel = false,
                    applySelectorScale = false,
                    exerciseLayout = layout,
                )
            }
        }
        onNodeWithContentDescription("Edit Weight").performClick()
        waitForIdle()
        onNodeWithContentDescription("Weight").performTextReplacement("43")
        waitForIdle()
        runOnIdle { widthDp = 300 }
        waitForIdle()
        assertEquals(emptyList(), commits, "reflow alone must not commit the draft")
        onNodeWithContentDescription("Done Weight").performClick()
        waitForIdle()
        assertEquals(listOf(43f), commits, "draft typed before reflow must survive and commit once")
    }
}
