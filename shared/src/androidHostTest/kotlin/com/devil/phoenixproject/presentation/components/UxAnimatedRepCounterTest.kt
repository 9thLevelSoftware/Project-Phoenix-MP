package com.devil.phoenixproject.presentation.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devil.phoenixproject.domain.model.RepPhase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UxAnimatedRepCounterTest {

    @get:Rule
    val rule = createComposeRule()

    private val fontScale = mutableFloatStateOf(1f)

    /**
     * iOS scales text linearly. Android's non-linear curve leaves 120 sp almost unscaled, which
     * would hide a counter whose outline thins as the text scale grows.
     */
    @Test
    fun aFixedSizeCounterKeepsItsOutlineWeightUnderLinearTextScaling() {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides LinearDensity(LocalDensity.current.density, fontScale.floatValue)) {
                MaterialTheme {
                    val fixedSizeStyle = with(LocalDensity.current) { TextStyle(fontSize = 120.dp.toSp()) }
                    AnimatedRepCounter(
                        nextRepNumber = 8,
                        phase = RepPhase.CONCENTRIC,
                        phaseProgress = 1f,
                        confirmedReps = 7,
                        targetReps = 10,
                        style = fixedSizeStyle,
                    )
                }
            }
        }
        val atDefaultText = outlineWidth()
        rule.runOnIdle { fontScale.floatValue = 1.5f }
        val atLargeText = outlineWidth()
        assertEquals("outline width of a 120 dp counter at 1.5x text", atDefaultText, atLargeText, 0.01f)
    }

    private class LinearDensity(override val density: Float, override val fontScale: Float) : Density {
        override fun Dp.toSp(): TextUnit = (value / fontScale).sp
        override fun TextUnit.toDp(): Dp = (value * fontScale).dp
    }

    private fun outlineWidth(): Float {
        rule.waitForIdle()
        return rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .firstNotNullOf { node ->
                val out = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
                (out.firstOrNull()?.layoutInput?.style?.drawStyle as? Stroke)?.width
            }
    }
}
