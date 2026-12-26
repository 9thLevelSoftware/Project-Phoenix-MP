package com.devil.phoenixproject.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.util.ExerciseHeadingText
import com.devil.phoenixproject.presentation.util.ExercisePickerFieldMetrics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/**
 * Issue #1529 rev 2 merge-gate regressions on the iOS simulator.
 *
 * - Correction C: the German set heading must stay on one line at 220 dp, Extra large and system text 2x.
 * - Spec 4.5: every set row and its picker share one measured grid per range, step, suffix and style.
 */
@OptIn(ExperimentalTestApi::class)
class ExerciseSetPickerIosRegressionTest {

    private fun assertHeadingStaysOnOneLine(fontScale: Float) = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 3f, fontScale = fontScale)) {
                Column(Modifier.width(172.dp)) {
                    ExerciseHeadingText(
                        text = "Wiederholungen",
                        style = MaterialTheme.typography.titleMedium,
                        unscaledFontSize = MaterialTheme.typography.titleMedium.fontSize,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        waitForIdle()
        val layouts = mutableListOf<TextLayoutResult>()
        onNodeWithText("Wiederholungen").fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        assertEquals(1, layouts.single().lineCount, "heading broke across lines at system font scale $fontScale")
    }

    @Test
    fun headingStaysOnOneLineAtStandardText() = assertHeadingStaysOnOneLine(1f)

    @Test
    fun headingStaysOnOneLineAtSystemTextTwoX() = assertHeadingStaysOnOneLine(2f)

    @Test
    fun separateSetRowsShareOneMeasuredGrid() = runComposeUiTest {
        val first = mutableListOf<ExercisePickerFieldMetrics?>()
        val second = mutableListOf<ExercisePickerFieldMetrics?>()
        setContent {
            Column {
                MetricsProbe(into = first)
                MetricsProbe(into = second)
            }
        }
        waitForIdle()
        val a = assertNotNull(first.lastOrNull())
        val b = assertNotNull(second.lastOrNull())
        assertSame(a, b, "the second picker re-measured the same grid instead of sharing it")
    }
}

@Composable
private fun MetricsProbe(into: MutableList<ExercisePickerFieldMetrics?>) {
    val metrics = rememberExercisePickerMetrics(1f..220f, 0.5f, "kg")
    SideEffect {
        into.add(metrics)
    }
}
