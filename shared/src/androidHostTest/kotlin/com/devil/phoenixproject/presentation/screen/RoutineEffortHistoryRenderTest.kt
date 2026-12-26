package com.devil.phoenixproject.presentation.screen

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.presentation.manager.GroupedRoutineHistoryItem
import com.devil.phoenixproject.testutil.FakeExerciseRepository
import com.devil.phoenixproject.testutil.FakeRepMetricRepository
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveScreen
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import com.devil.phoenixproject.util.UnitConverter
import com.devil.phoenixproject.presentation.util.WeightDisplayFormatter
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the REAL grouped history card ([GroupedRoutineCard]) for a recorded routine and saves
 * PNGs of the expanded rated and skipped states. The routine effort line must appear once above
 * the exercise detail for a saved score and be absent for a skipped rating.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoutineEffortHistoryRenderTest {

    @get:Rule
    val rule = createComposeRule()

    private val formatWeight: (Float, WeightUnit) -> String = { kg, unit ->
        UnitConverter.formatWeight(kg, useLb = unit == WeightUnit.LB)
    }

    private val kgToDisplay: (Float, WeightUnit) -> Float = { kg, unit ->
        WeightDisplayFormatter.toDisplayWeight(kg, unit)
    }

    private fun session(id: String, exerciseId: String, name: String, reps: Int) = WorkoutSession(
        id = id,
        timestamp = 1_700_000_000_000L,
        mode = "Old School",
        exerciseId = exerciseId,
        exerciseName = name,
        weightPerCableKg = 20f,
        heaviestLiftKg = 20f,
        peakForceEccentricA = 0f,
        totalReps = reps,
        workingReps = reps,
    )

    private fun routineGroup(routineEffort: Int?) = GroupedRoutineHistoryItem(
        routineSessionId = "routine-1514-${routineEffort ?: "skipped"}",
        routineName = "Leg Day",
        sessions = listOf(
            session("s-squat-1", "squat", "Squat", 10),
            session("s-squat-2", "squat", "Squat", 8),
            session("s-leg-press-1", "leg-press", "Leg Press", 12),
        ),
        totalDuration = 20 * 60_000L,
        totalReps = 30,
        exerciseCount = 2,
        timestamp = 1_700_000_000_000L,
        routineEffort = routineEffort,
    )

    private fun renderExpanded(group: GroupedRoutineHistoryItem, exercises: ExerciseRepository = FakeExerciseRepository()) {
        rule.setScreen(ThemeMode.DARK) {
            GroupedRoutineCard(
                groupedItem = group,
                weightUnit = WeightUnit.KG,
                formatWeight = formatWeight,
                kgToDisplay = kgToDisplay,
                exerciseRepository = exercises,
                repMetricRepository = FakeRepMetricRepository(),
                onDeleteRoutineGroup = { _, _ -> },
            )
        }
        rule.onNodeWithText("Leg Day").performClick()
        rule.waitForIdle()
    }

    @Test
    fun expandedRatedRoutine_showsWholeRoutineEffortOnce() {
        renderExpanded(routineGroup(routineEffort = 8))
        rule.onAllNodesWithText("Routine effort: 8 / 10").assertCountEquals(1)
        rule.saveScreen("history-routine-effort-rated.png")
    }

    @Test
    fun expandedSkippedRoutine_hasNoEffortRow() {
        renderExpanded(routineGroup(routineEffort = null))
        rule.onAllNodesWithText("Routine effort", substring = true).assertCountEquals(0)
        rule.saveScreen("history-routine-effort-skipped.png")
    }
}
