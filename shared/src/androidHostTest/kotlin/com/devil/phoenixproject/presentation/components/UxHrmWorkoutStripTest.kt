package com.devil.phoenixproject.presentation.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.devil.phoenixproject.data.ble.HrmBleManager
import com.devil.phoenixproject.data.ble.HrmCapabilities
import com.devil.phoenixproject.data.ble.HrmCapabilityState
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.HrMeasurement
import com.devil.phoenixproject.domain.model.RrBeat
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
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
class UxHrmWorkoutStripTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun polarStripIsReadableAndTareIsAGloveTarget() = checkStrip(852, 1f)

    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun landscapeLargeTextKeepsTheStripShort() = checkStrip(852, 1.5f)

    @Test
    @Config(qualifiers = "w375dp-h667dp-port")
    fun smallPortraitLargeTextKeepsTareOnScreen() = checkStrip(375, 1.5f)

    @Test
    @Config(qualifiers = "w375dp-h667dp-port")
    fun smallPortraitDoubleTextKeepsTareOnScreen() = checkStrip(375, 2f)

    private fun checkStrip(width: Int, fontScale: Float) {
        val now = System.currentTimeMillis()
        val beats = MutableSharedFlow<RrBeat>(replay = 6)
        listOf(812.0, 790.0, 835.0, 801.0, 828.0, 806.0).forEachIndexed { i, rr ->
            beats.tryEmit(RrBeat(rrIntervalMs = rr, timestampMs = now - 5_000L + i * 800L, hr = 142))
        }
        val manager = mockk<HrmBleManager>(relaxed = true)
        every { manager.connectionState } returns MutableStateFlow(ConnectionState.Connected("Polar H10", "AA:BB:CC:DD:EE:FF"))
        every { manager.hrMeasurement } returns MutableStateFlow(HrMeasurement(hr = 142, contactDetected = true))
        every { manager.isContactDetected } returns MutableStateFlow(true)
        every { manager.capabilities } returns MutableStateFlow(
            HrmCapabilities(rrIntervals = HrmCapabilityState.CONFIRMED, polarPmd = HrmCapabilityState.CONFIRMED),
        )
        every { manager.latestAcc } returns MutableStateFlow(null)
        every { manager.torsoPitchDeg } returns MutableStateFlow(-12.3)
        every { manager.torsoRollDeg } returns MutableStateFlow(-4.1)
        every { manager.dynamicAccMg } returns MutableStateFlow(185)
        every { manager.rrBeats } returns beats
        every { manager.ecgStream } returns MutableSharedFlow()

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MaterialTheme {
                    Column(Modifier.fillMaxWidth().testTag("strip")) { HrmWorkoutStrip(hrmBleManager = manager) }
                }
            }
        }
        rule.waitForIdle()
        val dir = File("build/reports/ux-fix").apply { mkdirs() }
        File(dir, "hrm-strip-$width-fs$fontScale.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }

        val problems = mutableListOf<String>()
        val strip = rule.onNodeWithTag("strip").getUnclippedBoundsInRoot()
        if (strip.h > 72.dp) problems += "the strip takes ${strip.h} of HUD height"

        val tareNode = rule.onNode(hasText("0° Tare") and hasClickAction())
        val tare = tareNode.getUnclippedBoundsInRoot()
        if (tare.h < 48.dp || tare.w < 48.dp) problems += "0° Tare is ${tare.w} x ${tare.h}"
        if (tare.left < 0.dp || tare.right > width.dp) problems += "0° Tare $tare leaves the ${width}dp screen"
        if (!tareNode.fetchSemanticsNode().boundsInRoot.toDp().sameAs(tare)) problems += "0° Tare is clipped"

        val texts = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .filter { it.layoutInfo.isPlaced }
        texts.forEach { node ->
            val layout = node.textLayout()
            val text = layout.layoutInput.text.text
            val full = node.fullDp()
            if (layout.layoutInput.style.fontSize < 11.sp) problems += "'$text' is ${layout.layoutInput.style.fontSize}"
            if (layout.lineCount != 1) problems += "'$text' wraps to ${layout.lineCount} lines"
            if (!node.boundsInRoot.toDp().sameAs(full)) problems += "'$text' is squeezed or clipped to ${node.boundsInRoot.toDp()} of $full"
            if (full.left < strip.left || full.right > strip.right) problems += "'$text' $full leaves the strip $strip"
        }
        val shown = texts.map { it.textLayout().layoutInput.text.text }
        if ("142" !in shown) problems += "the heart rate is not shown: $shown"
        if (width >= 600 && shown.none { it.matches(Regex("\\d+ ms")) }) problems += "a landscape strip hides RR and RMSSD: $shown"
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    private fun SemanticsNode.textLayout(): TextLayoutResult {
        val out = mutableListOf<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.first()
    }

    private fun SemanticsNode.fullDp(): DpRect = Rect(positionInRoot, size.toSize()).toDp()

    private fun Rect.toDp(): DpRect = with(rule.density) { DpRect(left.toDp(), top.toDp(), right.toDp(), bottom.toDp()) }

    private val DpRect.w get() = right - left
    private val DpRect.h get() = bottom - top

    private fun DpRect.sameAs(o: DpRect) =
        abs((left - o.left).value) < 1f && abs((top - o.top).value) < 1f &&
            abs((right - o.right).value) < 1f && abs((bottom - o.bottom).value) < 1f
}
