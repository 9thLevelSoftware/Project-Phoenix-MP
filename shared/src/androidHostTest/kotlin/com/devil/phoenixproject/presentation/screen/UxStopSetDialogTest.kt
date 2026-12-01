package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.activity.ComponentDialog
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.ui.theme.PhoenixTheme
import com.devil.phoenixproject.ui.theme.ThemeMode
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * The dialog is its own window, so the text scale comes from the Robolectric configuration:
 * a LocalDensity override in the test content does not reach it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxStopSetDialogTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun landscapeStopSetIsTheLargePrimaryAction() = checkDialog(852, 393, 1f)

    @Test
    @Config(qualifiers = "w852dp-h393dp-land", fontScale = 1.5f)
    fun landscapeLargeTextKeepsEveryActionReachable() = checkDialog(852, 393, 1.5f)

    @Test
    @Config(qualifiers = "w852dp-h393dp-land", fontScale = 2f)
    fun landscapeDoubleTextKeepsEveryActionReachable() = checkDialog(852, 393, 2f)

    @Test
    @Config(qualifiers = "w667dp-h375dp-land")
    fun smallLandscapeKeepsEveryActionReachable() = checkDialog(667, 375, 1f)

    @Test
    @Config(qualifiers = "w375dp-h667dp-port", fontScale = 1.5f)
    fun smallPortraitLargeTextStopSetIsTheLargePrimaryAction() = checkDialog(375, 667, 1.5f)

    @Test
    @Config(qualifiers = "w852dp-h393dp-land", fontScale = 2f)
    fun eachActionCallsItsOwnHandler() {
        val calls = mutableListOf<String>()
        rule.setContent {
            PhoenixTheme(themeMode = ThemeMode.LIGHT) {
                RoutineStopSetDialog(
                    onStopSet = { calls += "stop" },
                    onSkipExercise = { calls += "skip" },
                    onEndWorkout = { calls += "end" },
                    onContinueSet = { calls += "continue" },
                )
            }
        }
        rule.waitForIdle()
        listOf("Stop Set" to "stop", "Skip Exercise" to "skip", "End Workout" to "end", "Continue Set" to "continue")
            .forEach { (label, call) ->
                reveal(label).performClick()
                rule.waitForIdle()
                assertEquals("$label called", listOf(call), calls)
                calls.clear()
            }

        rule.runOnUiThread { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals("Back dismissed the dialog with", listOf("continue"), calls)
    }

    private fun checkDialog(width: Int, height: Int, fontScale: Float) {
        var stopped = 0
        rule.setContent {
            PhoenixTheme(themeMode = ThemeMode.LIGHT) {
                RoutineStopSetDialog(
                    onStopSet = { stopped++ },
                    onSkipExercise = {},
                    onEndWorkout = {},
                    onContinueSet = {},
                )
            }
        }
        rule.waitForIdle()
        val dir = File("build/reports/ux-fix").apply { mkdirs() }
        File(dir, "stop-dialog-${width}x$height-fs$fontScale.png").outputStream().use {
            rule.onNode(isDialog()).captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }

        val problems = mutableListOf<String>()
        val renderedScale = titleLayout().layoutInput.density.fontScale
        if (abs(renderedScale - fontScale) > 0.01f) problems += "the dialog renders at text scale $renderedScale, not $fontScale"
        val dialog = rule.onNode(isDialog()).getUnclippedBoundsInRoot()
        if (dialog.h > height.dp) problems += "the dialog is ${dialog.h} tall on a ${height}dp screen"

        val actions = ACTIONS.associateWith { action(it).getUnclippedBoundsInRoot() }
        val stop = actions.getValue("Stop Set")
        if (stop.h < 56.dp) problems += "Stop Set is ${stop.h} tall"
        if (!fullyShown(action("Stop Set"))) problems += "Stop Set is not fully visible when the dialog opens"
        actions.filterKeys { it != "Stop Set" }.forEach { (label, b) ->
            if (b.top < stop.top) problems += "$label sits above Stop Set"
            if (b.h >= stop.h) problems += "$label is as large as Stop Set"
        }
        ACTIONS.forEach { label ->
            val node = reveal(label)
            val size = node.getUnclippedBoundsInRoot().h
            if (size < 40.dp - 0.5.dp) problems += "$label is squeezed to $size, under the 40 dp button height"
            if (labelIsCut(label)) problems += "the '$label' label is cut by its button"
            if (!fullyShown(node)) {
                problems += "$label shows ${visibleHeight(node)} of ${node.getUnclippedBoundsInRoot().h} even after scrolling"
            }
            if (!dialog.encloses(node.getUnclippedBoundsInRoot())) problems += "$label leaves the dialog window"
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())

        reveal("Stop Set").performClick()
        assertEquals(1, stopped)
    }

    private fun action(label: String) = rule.onNode(hasText(label) and hasClickAction())

    private fun reveal(label: String): SemanticsNodeInteraction {
        val scrollable = rule.onAllNodes(hasText(label) and hasClickAction() and hasAnyAncestor(hasScrollAction()))
            .fetchSemanticsNodes().isNotEmpty()
        return action(label).also { if (scrollable) it.performScrollTo() }
    }

    private fun visibleHeight(node: SemanticsNodeInteraction) =
        with(rule.density) { node.fetchSemanticsNode().boundsInRoot.height.toDp() }

    private fun fullyShown(node: SemanticsNodeInteraction) = visibleHeight(node) >= node.getUnclippedBoundsInRoot().h - 1.dp

    private fun titleLayout() = textLayout(textNode("Stop Current Set?"))

    private fun labelIsCut(label: String): Boolean {
        val node = textNode(label)
        return node.size.height < textLayout(node).multiParagraph.height - 1f
    }

    private fun textNode(text: String) = rule.onNode(
        hasText(text) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
        useUnmergedTree = true,
    ).fetchSemanticsNode()

    private fun textLayout(node: SemanticsNode): TextLayoutResult {
        val out = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.first()
    }

    private val DpRect.h get() = bottom - top

    private fun DpRect.encloses(o: DpRect) =
        o.left >= left - 0.5.dp && o.right <= right + 0.5.dp && o.top >= top - 0.5.dp && o.bottom <= bottom + 0.5.dp

    private companion object {
        val ACTIONS = listOf("Stop Set", "Skip Exercise", "End Workout", "Continue Set")
    }
}
