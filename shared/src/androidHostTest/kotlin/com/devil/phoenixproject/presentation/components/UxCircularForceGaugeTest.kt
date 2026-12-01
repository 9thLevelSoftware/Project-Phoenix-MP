package com.devil.phoenixproject.presentation.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxCircularForceGaugeTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun liveForceStaysInsideASmallRingAtDoubleText() = assertTextInsideRing(140.dp, 2f, "smallring-fs2")

    @Test
    fun liveForceStaysInsideTheFullRingAtDoubleText() = assertTextInsideRing(200.dp, 2f, "fullring-fs2")

    @Test
    fun slowDriftBelowTheCableBarDeadbandReadsAsHolding() {
        var holdingColor = Color.Unspecified
        rule.setContent {
            MaterialTheme {
                holdingColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                CircularForceGauge(
                    currentForce = 40f,
                    maxForce = 100f,
                    velocity = 30.0,
                    label = "88",
                    subLabel = "lbs / cable",
                    modifier = Modifier.size(200.dp),
                )
            }
        }
        rule.waitForIdle()
        val subLabel = layouts().first { it.layoutInput.text.text == "lbs / cable" }
        assertEquals(
            "30 mm/s is inside the ±50 mm/s deadband the cable bars use",
            holdingColor,
            subLabel.layoutInput.style.color,
        )
    }

    private fun assertTextInsideRing(size: Dp, fontScale: Float, name: String) {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MaterialTheme {
                    Box(Modifier.size(size)) {
                        CircularForceGauge(
                            currentForce = 45f,
                            maxForce = 100f,
                            velocity = 0.0,
                            label = "100",
                            subLabel = "lbs / cable",
                            modifier = Modifier.size(size),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        val dir = File("build/reports/ux-fix").apply { mkdirs() }
        File(dir, "gauge-$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }

        val center = with(rule.density) { size.toPx() } / 2f
        val canvas = with(rule.density) { (size - 32.dp).toPx() }
        val innerRadius = canvas * 0.42f
        val problems = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .flatMap { node ->
                val text = layoutOf(node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action).layoutInput.text.text
                val lines = layoutOf(node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action).lineCount
                val b = node.boundsInRoot
                val halfWidth = maxOf(abs(b.left - center), abs(b.right - center))
                val halfHeight = maxOf(abs(b.top - center), abs(b.bottom - center))
                listOfNotNull(
                    "'$text' wraps to $lines lines".takeIf { lines != 1 },
                    "'$text' is ${2 * halfWidth}px wide in a ring with ${2 * innerRadius / sqrt(2f)}px of clear width"
                        .takeIf { halfWidth > innerRadius / sqrt(2f) },
                    "'$text' reaches ${halfHeight}px from the centre of a ${innerRadius}px ring".takeIf { halfHeight > innerRadius },
                )
            }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    private fun layoutOf(action: ((MutableList<TextLayoutResult>) -> Boolean)?): TextLayoutResult {
        val out = mutableListOf<TextLayoutResult>()
        action?.invoke(out)
        return out.first()
    }

    private fun layouts(): List<TextLayoutResult> =
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { layoutOf(it.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action) }
}
