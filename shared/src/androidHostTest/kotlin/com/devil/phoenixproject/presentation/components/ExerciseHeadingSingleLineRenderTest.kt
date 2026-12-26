package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.util.ExerciseHeadingText
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Issue #1529 rev 2, correction C (merge-gate fix): the German set heading must not break inside a word.
 * Renders the real [ExerciseHeadingText] in a 172 dp content box (a 220 dp window less the sheet inset
 * and card padding) and asserts the heading is one text line.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExerciseHeadingSingleLineRenderTest {

    @get:Rule
    val rule = createComposeRule()

    private fun assertHeadingStaysOnOneLine(fontScale: Float) {
        rule.setScreen(ThemeMode.LIGHT, fontScale) {
            Column(Modifier.width(172.dp)) {
                ExerciseHeadingText(
                    text = "Wiederholungen",
                    style = MaterialTheme.typography.titleMedium,
                    unscaledFontSize = MaterialTheme.typography.titleMedium.fontSize,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        rule.waitForIdle()
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText("Wiederholungen").fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        assertEquals(1, layouts.single().lineCount, "heading broke across lines at system font scale $fontScale")
    }

    @Test
    fun headingStaysOnOneLineAtStandardText() = assertHeadingStaysOnOneLine(1f)

    @Test
    fun headingStaysOnOneLineAtSystemTextTwoX() = assertHeadingStaysOnOneLine(2f)
}
