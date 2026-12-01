package com.devil.phoenixproject.presentation.screen

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.devil.phoenixproject.data.repository.AutoStopUiState
import com.devil.phoenixproject.domain.model.ConnectionState
import com.devil.phoenixproject.domain.model.EccentricLoad
import com.devil.phoenixproject.domain.model.EchoLevel
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.domain.model.PhoenixModel
import com.devil.phoenixproject.domain.model.ProgramMode
import com.devil.phoenixproject.domain.model.RepCount
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.domain.model.RoutineExercise
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutParameters
import com.devil.phoenixproject.domain.model.WorkoutState
import com.devil.phoenixproject.presentation.components.AUTO_STOP_OVERLAY_TAG
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import com.devil.phoenixproject.presentation.util.calculateWindowSizeClass
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.ui.theme.PhoenixTheme
import com.devil.phoenixproject.ui.theme.ThemeMode
import com.devil.phoenixproject.util.format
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

/**
 * Renders the connected, active WorkoutTab (the production path into WorkoutHud) at the
 * phone sizes and text scales from the UX backlog and asserts every visible text stays
 * whole, inside its bar or the content area, and clear of its neighbours.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxWorkoutHudTest {

    @get:Rule
    val rule: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
        createAndroidComposeRule()

    private enum class Scenario(val slug: String) {
        OLD_SCHOOL("oldschool"),
        ECHO("echo"),
        TIMED("timed"),
        JUST_LIFT_IDLE("justlift-idle"),
        AUTO_STOP("autostop"),
        WARMUP("warmup"),
    }

    @Test
    @Config(qualifiers = "w375dp-h667dp-port")
    fun smallPortrait() = checkHud(375, 667, 1.5f, 2f)

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun portrait() = checkHud(393, 852, 2f)

    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun landscape() = checkHud(852, 393, 1f, 1.5f)

    @Test
    @Config(qualifiers = "w932dp-h430dp-land")
    fun largeLandscape() = checkHud(932, 430, 1f, 1.5f)

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun pagesChangeByTabNotBySwipe() {
        show(393, 852, Scenario.OLD_SCHOOL, 1f)
        rule.onRoot().performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertTrue("A swipe mid-set left the rep page", textNodes().any { it.text == "REP" })

        val tabs = rule.onAllNodes(isTab())
        tabs[2].performClick()
        rule.waitForIdle()
        assertTrue("The third tab did not open Live Stats", textNodes().any { it.text == "Live Stats" })
        tabs[0].performClick()
        rule.waitForIdle()
        assertTrue("The first tab did not return to the rep page", textNodes().any { it.text == "REP" })
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun landscapeTimedSetFitsUnderTheHeartRateStrip() {
        val content = showUnderHeartRateStrip()
        val v = mutableListOf<String>()
        for (reps in listOf(7, 10)) {
            rule.runOnIdle { timedReps.intValue = reps }
            rule.waitForIdle()
            save("hud-timed-$reps-of-10-under-strip-852x393-fs1.5")
            val repText = "$reps / 10"
            val texts = textNodes()
            listOf(EXERCISE_NAME, "Set 2 / 3", "Working Set", "120s", repText).forEach { label ->
                val t = texts.firstOrNull { it.text == label }
                when {
                    t == null -> v += "'$label' is not shown"
                    !content.encloses(t.full) -> v += "'$label' ${t.full} leaves the content area $content"
                    !t.full.sameAs(t.visible) -> v += "'$label' is clipped to ${t.visible} of ${t.full}"
                    label != EXERCISE_NAME && t.lines > 1 -> v += "'$label' wraps onto ${t.lines} lines"
                }
            }
            val time = texts.firstOrNull { it.text == "120s" }?.full
            val counted = texts.firstOrNull { it.text == repText }?.full
            if (time != null && counted != null && (counted.top >= time.bottom || time.top >= counted.bottom)) {
                v += "'120s' $time and '$repText' $counted are not on one row"
            }
            val controls = listOf("Resume Timer", "Reset Timer").associateWith { description ->
                rule.onNode(hasContentDescription(description) and hasClickAction()).fetchSemanticsNode()
            }
            controls.forEach { (description, node) ->
                val full = node.fullDp()
                val visible = node.boundsInRoot.toDp()
                if (full.h < 48.dp || full.w < 48.dp) v += "$description $full is smaller than 48 dp"
                if (!content.encloses(full)) v += "$description $full leaves the content area $content"
                if (!full.sameAs(visible)) v += "$description is clipped to $visible of $full"
            }
            val (resume, reset) = controls.values.map { it.fullDp() }
            if (abs((resume.top - reset.top).value) >= 1f) v += "Resume $resume and Reset $reset are not on one row"
        }
        assertTrue(v.joinToString("\n"), v.isEmpty())
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun landscapeNameTakesTheSetLineWhenThereIsNoSetCount() {
        val content = showUnderHeartRateStrip()
        rule.runOnIdle { setCount.intValue = 0 }
        rule.waitForIdle()
        save("hud-no-set-count-under-strip-852x393-fs1.5")
        val name = textNodes().first { it.text == EXERCISE_NAME }
        assertEquals("'$EXERCISE_NAME' lines with no 'Set X / Y' line above 'Working Set'", 3, name.lines)
        assertTrue("'$EXERCISE_NAME' ${name.full} leaves the content area $content", content.encloses(name.full))
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-land")
    fun pausingTheTimerKeepsItsButtonLabels() {
        show(852, 393, Scenario.TIMED, 1.5f)
        val v = mutableListOf<String>()
        for (side in 0..80 step 2) {
            val (paused, running) = listOf(true, false).map { isPaused ->
                rule.runOnIdle {
                    inset.value = side.dp
                    timerPaused.value = isPaused
                }
                rule.waitForIdle()
                rule.onNode(hasContentDescription("Reset Timer") and hasClickAction()).fetchSemanticsNode().fullDp()
            }
            if (abs((paused.w - running.w).value) >= 1f) v += "with $side dp insets, Reset is ${running.w} wide running and ${paused.w} paused"
        }
        assertTrue(v.joinToString("\n"), v.isEmpty())
    }

    private fun showUnderHeartRateStrip(): DpRect {
        show(852, 393, Scenario.TIMED, 1.5f, sideInset = DYNAMIC_ISLAND_SIDE_INSET)
        val withoutStrip = contentHeight()
        rule.runOnIdle { reservedTop.value = withoutStrip - STRIP_CONTENT_HEIGHT }
        rule.waitForIdle()
        val content = DpRect(
            DYNAMIC_ISLAND_SIDE_INSET,
            rule.onNodeWithTag(HUD_TOP_BAR_TAG).getUnclippedBoundsInRoot().bottom,
            852.dp - DYNAMIC_ISLAND_SIDE_INSET,
            rule.onNodeWithTag(HUD_BOTTOM_BAR_TAG).getUnclippedBoundsInRoot().top,
        )
        assertTrue("the HUD content is ${content.h} tall, not $STRIP_CONTENT_HEIGHT", abs((content.h - STRIP_CONTENT_HEIGHT).value) <= 0.5f)
        return content
    }

    @Test
    @Config(qualifiers = "w393dp-h852dp-port")
    fun oneMovingCableColorsTheGaugeAsLifting() {
        show(393, 852, Scenario.OLD_SCHOOL, 1f)
        rule.runOnIdle { velocities.value = 80.0 to 0.0 }
        rule.waitForIdle()
        val subLabel = textNodes().first { it.text == "lbs / cable" }
        assertEquals("80 mm/s on one cable and 0 on the other is a lift", primaryColor, subLabel.color)
    }

    private val scenario = mutableStateOf(Scenario.OLD_SCHOOL)
    private val fontScale = mutableFloatStateOf(1f)
    private val reservedTop = mutableStateOf(0.dp)
    private val inset = mutableStateOf(0.dp)
    private val timerPaused = mutableStateOf(true)
    private val timedReps = mutableIntStateOf(7)
    private val setCount = mutableIntStateOf(3)
    private val velocities = mutableStateOf(10.0 to 10.0)
    private var primaryColor = Color.Unspecified

    private fun show(
        width: Int,
        height: Int,
        initial: Scenario,
        scale: Float,
        sideInset: Dp = 0.dp,
    ) {
        scenario.value = initial
        fontScale.floatValue = scale
        inset.value = sideInset
        rule.setContent {
            CompositionLocalProvider(
                LocalWindowSizeClass provides calculateWindowSizeClass(width.dp, height.dp),
                LocalDensity provides Density(LocalDensity.current.density, fontScale.floatValue),
            ) {
                PhoenixTheme(themeMode = ThemeMode.LIGHT) {
                    primaryColor = MaterialTheme.colorScheme.primary
                    Column(Modifier.fillMaxSize().padding(horizontal = inset.value)) {
                        Spacer(Modifier.height(reservedTop.value))
                        WorkoutTab(
                            state = uiState(scenario.value),
                            actions = actions,
                            exerciseRepository = FakeExerciseRepository(),
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun checkHud(width: Int, height: Int, vararg scales: Float) {
        show(width, height, Scenario.OLD_SCHOOL, scales.first())
        val violations = mutableListOf<String>()
        for (s in Scenario.entries) {
            for (scale in scales) {
                rule.runOnIdle {
                    scenario.value = s
                    fontScale.floatValue = scale
                }
                rule.waitForIdle()
                val name = "hud-${s.slug}-${width}x$height-fs$scale"
                save(name)
                violations += inspect(s, width.dp, height.dp).map { "$name: $it" }
            }
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    private fun inspect(s: Scenario, width: Dp, height: Dp): List<String> {
        val v = mutableListOf<String>()
        val topBar = rule.onNodeWithTag(HUD_TOP_BAR_TAG).getUnclippedBoundsInRoot()
        val bottomBar = rule.onNodeWithTag(HUD_BOTTOM_BAR_TAG).getUnclippedBoundsInRoot()
        val topRegion = DpRect(0.dp, 0.dp, width, topBar.bottom)
        val bottomRegion = DpRect(0.dp, bottomBar.top, width, height)
        val content = DpRect(0.dp, topBar.bottom, width, bottomBar.top)
        val texts = textNodes()

        texts.forEach { t ->
            val region = when {
                t.full.centerY < topBar.bottom -> topRegion
                t.full.centerY > bottomBar.top -> bottomRegion
                else -> content
            }
            if (!region.encloses(t.full)) v += "'${t.text}' ${t.full} leaves its region $region"
            if (!t.full.sameAs(t.visible)) v += "'${t.text}' is clipped to ${t.visible} of ${t.full}"
            if (t.truncated && t.text != EXERCISE_NAME) v += "'${t.text}' is cut off (${t.lines} lines)"
        }

        val autoStopTexts = setOf("AUTO-STOP", "4", "Lift to continue set")
        val contentTexts = texts.filter { content.encloses(it.full) }
            .filter { s != Scenario.AUTO_STOP || it.text in autoStopTexts }
        for (i in contentTexts.indices) {
            for (j in i + 1 until contentTexts.size) {
                val a = contentTexts[i]
                val b = contentTexts[j]
                if (a.full.overlaps(b.full)) v += "'${a.text}' ${a.full} overlaps '${b.text}' ${b.full}"
            }
        }

        val stop = rule.onNode(hasText("STOP") and hasClickAction()).getUnclippedBoundsInRoot()
        if (stop.h < 56.dp) v += "STOP is ${stop.h} tall"

        val tabs = rule.onAllNodes(isTab()).fetchSemanticsNodes()
        if (tabs.size != 3) v += "expected 3 page tabs, found ${tabs.size}"
        if (tabs.count { it.config.getOrNull(SemanticsProperties.Selected) == true } != 1) v += "not exactly one page tab is selected"
        if (tabs.any { it.parent?.config?.contains(SemanticsProperties.SelectableGroup) != true }) v += "the page tabs are not a selectable group"
        tabs.map { it.fullDp() }.forEach { tab ->
            if (tab.h < 48.dp || tab.w < 48.dp) v += "page tab $tab is smaller than 48 dp"
            if (!bottomRegion.encloses(tab)) v += "page tab $tab sits outside the bottom bar $bottomRegion"
        }

        if (s == Scenario.AUTO_STOP) {
            if (texts.none { it.text == "AUTO-STOP" }) v += "the auto-stop warning is not shown"
            val card = rule.onAllNodes(hasTestTag(AUTO_STOP_OVERLAY_TAG)).fetchSemanticsNodes().firstOrNull()?.fullDp()
            if (card == null) {
                v += "the auto-stop card is not shown"
            } else if (!content.encloses(card)) {
                v += "the auto-stop card $card leaves the content area $content"
            }
            return v
        }

        val repCounter = texts.firstOrNull { it.text == "7" }
        if (s in setOf(Scenario.OLD_SCHOOL, Scenario.ECHO, Scenario.JUST_LIFT_IDLE)) {
            if (repCounter == null) {
                v += "the idle rep counter shows no confirmed count"
            } else if (repCounter.full.h < 80.dp) {
                v += "the idle rep count is only ${repCounter.full.h} tall"
            }
        }
        if (s == Scenario.TIMED && texts.none { it.text == "7 / 10" }) v += "the timed set hides its rep count"
        if (s == Scenario.ECHO) {
            val echo = texts.filter { bottomRegion.encloses(it.full) }.map { it.text }
            if (echo.none { "Hardest" in it } || echo.none { "120%" in it }) {
                v += "the bottom bar hides the Echo level and eccentric load: $echo"
            }
        }
        if (s == Scenario.WARMUP) {
            texts.filter { "Calibration" in it.text }.forEach { v += "warmup reps are called '${it.text}'" }
            if (texts.none { it.text == "Warmup Reps" }) v += "the header does not name the warmup reps"
        }

        val gauge = rule.onAllNodes(hasTestTag(HUD_FORCE_GAUGE_TAG)).fetchSemanticsNodes().firstOrNull()
        if (gauge == null) {
            v += "the force gauge is missing"
        } else {
            v += inspectGauge(s, gauge, texts)
        }
        return v
    }

    private fun inspectGauge(s: Scenario, gauge: SemanticsNode, texts: List<TextNode>): List<String> {
        val v = mutableListOf<String>()
        val ring = gauge.fullDp()
        val progress = gauge.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.current
        if (s == Scenario.ECHO && (progress == null || progress !in 0.3f..0.6f)) {
            v += "Echo gauge progress is $progress for 45 kg on a 100 kg/cable trainer"
        }
        val canvas = ring.w - 32.dp
        val innerHalfSide = canvas * 0.42f / sqrt(2f)
        val cx = (ring.left + ring.right) / 2
        val cy = (ring.top + ring.bottom) / 2
        val inside = texts.filter { ring.encloses(it.full) }
        if (inside.isEmpty()) v += "the gauge shows no text"
        inside.forEach { t ->
            if (t.lines != 1) v += "gauge text '${t.text}' wraps to ${t.lines} lines"
            val dx = maxOf(abs((t.full.left - cx).value), abs((t.full.right - cx).value))
            if (dx > innerHalfSide.value) v += "gauge text '${t.text}' ${t.full} runs into the ring (half-width ${dx}dp > ${innerHalfSide.value}dp)"
            val dy = maxOf(abs((t.full.top - cy).value), abs((t.full.bottom - cy).value))
            if (dy > (canvas * 0.42f).value) v += "gauge text '${t.text}' ${t.full} runs outside the ring vertically"
        }
        val label = inside.minByOrNull { it.full.top }
        if (label != null && !label.text.matches(Regex("\\d+|—"))) v += "gauge label '${label.text}' is not a whole number"
        return v
    }

    private fun isTab() = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private data class TextNode(
        val text: String,
        val visible: DpRect,
        val full: DpRect,
        val truncated: Boolean,
        val lines: Int,
        val color: Color,
    )

    private fun textNodes(): List<TextNode> = rule.onAllNodes(
        SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
        useUnmergedTree = true,
    ).fetchSemanticsNodes().mapNotNull { node ->
        val layouts = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        val layout = layouts.firstOrNull() ?: return@mapNotNull null
        TextNode(
            text = layout.layoutInput.text.text,
            visible = node.boundsInRoot.toDp(),
            full = node.fullDp(),
            truncated = layout.multiParagraph.didExceedMaxLines ||
                layout.getLineEnd(layout.lineCount - 1, visibleEnd = true) < layout.layoutInput.text.text.trimEnd().length,
            lines = layout.lineCount,
            color = layout.layoutInput.style.color,
        )
    }

    private fun contentHeight(): Dp =
        rule.onNodeWithTag(HUD_BOTTOM_BAR_TAG).getUnclippedBoundsInRoot().top - rule.onNodeWithTag(HUD_TOP_BAR_TAG).getUnclippedBoundsInRoot().bottom

    private fun SemanticsNode.fullDp(): DpRect = Rect(positionInRoot, size.toSize()).toDp()

    private fun Rect.toDp(): DpRect = with(rule.density) {
        DpRect(left.toDp(), top.toDp(), right.toDp(), bottom.toDp())
    }

    private val DpRect.centerY: Dp get() = (top + bottom) / 2
    private val DpRect.w: Dp get() = right - left
    private val DpRect.h: Dp get() = bottom - top

    private fun DpRect.encloses(o: DpRect) =
        o.left >= left - 0.5.dp && o.right <= right + 0.5.dp && o.top >= top - 0.5.dp && o.bottom <= bottom + 0.5.dp

    private fun DpRect.overlaps(o: DpRect) = left < o.right && o.left < right && top < o.bottom && o.top < bottom

    private fun DpRect.sameAs(o: DpRect) =
        abs((left - o.left).value) < 1f && abs((top - o.top).value) < 1f &&
            abs((right - o.right).value) < 1f && abs((bottom - o.bottom).value) < 1f

    private fun save(name: String) {
        val dir = File("build/reports/ux-fix").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun uiState(s: Scenario): WorkoutUiState {
        val exercise = Exercise(name = EXERCISE_NAME, muscleGroup = "Back")
        val routine = Routine(
            id = "ux-routine",
            name = "Back",
            exercises = listOf(
                RoutineExercise(
                    id = "ux-exercise",
                    exercise = exercise,
                    orderIndex = 0,
                    setReps = List(setCount.intValue) { 10 },
                    weightPerCableKg = LOAD_KG,
                ),
            ),
        )
        val oldSchool = WorkoutParameters(programMode = ProgramMode.OldSchool, reps = 12, weightPerCableKg = LOAD_KG, warmupReps = 3)
        val base = WorkoutUiState(
            connectionState = ConnectionState.Connected("Vee_ux", "00:00:00:00:00:01", PhoenixModel.VFormTrainer),
            workoutState = WorkoutState.Active,
            currentMetric = WorkoutMetric(
                loadA = LOAD_KG,
                loadB = LOAD_KG - 1f,
                positionA = 300f,
                positionB = 280f,
                velocityA = velocities.value.first,
                velocityB = velocities.value.second,
            ),
            workoutParameters = oldSchool,
            repCount = RepCount(warmupReps = 3, workingReps = 7, isWarmupComplete = true),
            weightUnit = WeightUnit.LB,
            enableVideoPlayback = false,
            loadedRoutine = routine,
            currentSetIndex = 1,
        )
        return when (s) {
            Scenario.OLD_SCHOOL -> base
            Scenario.ECHO -> base.copy(
                workoutParameters = WorkoutParameters(
                    programMode = ProgramMode.Echo,
                    reps = 12,
                    echoLevel = EchoLevel.HARDEST,
                    eccentricLoad = EccentricLoad.LOAD_120,
                ),
                currentHeuristicKgMax = LOAD_KG,
            )
            Scenario.TIMED -> base.copy(
                workoutParameters = oldSchool.copy(reps = 10),
                repCount = RepCount(warmupReps = 3, workingReps = timedReps.intValue, isWarmupComplete = true),
                timedExerciseRemainingSeconds = 120,
                isExerciseTimerPaused = timerPaused.value,
            )
            Scenario.JUST_LIFT_IDLE -> base.copy(
                workoutParameters = oldSchool.copy(reps = 0, isJustLift = true, useAutoStart = true),
                loadedRoutine = null,
            )
            Scenario.AUTO_STOP -> base.copy(
                autoStopState = AutoStopUiState(isActive = true, secondsRemaining = 4, progress = 0.5f),
            )
            Scenario.WARMUP -> base.copy(repCount = RepCount(warmupReps = 1, isWarmupComplete = false))
        }
    }

    private val actions = workoutActions(
        onScan = {},
        onStopWorkout = {},
        onSkipRest = {},
        onSkipCountdown = {},
        onProceedFromSummary = {},
        onRpeLogged = {},
        onResetForNewWorkout = {},
        onStartNextExercise = {},
        onJumpToExercise = {},
        onUpdateParameters = {},
        kgToDisplay = WeightDisplayFormatter::toDisplayWeight,
        displayToKg = { weight, _ -> weight },
        formatWeight = { kg, unit ->
            "${WeightDisplayFormatter.toDisplayWeight(kg, unit).format(2).trimEnd('0').trimEnd('.')} ${unit.name.lowercase()}"
        },
    )

    private companion object {
        const val EXERCISE_NAME = "Single-Arm Standing Cable Row"
        const val LOAD_KG = 45.4f
        val STRIP_CONTENT_HEIGHT = 155.dp
        /** The HUD root pads the landscape safe area; a Dynamic Island iPhone insets about 59 dp per side. */
        val DYNAMIC_ISLAND_SIDE_INSET = 59.dp
    }
}
