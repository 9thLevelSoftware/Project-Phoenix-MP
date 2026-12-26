package com.devil.phoenixproject.presentation.components

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import com.devil.phoenixproject.domain.model.WorkoutExportIndex
import com.devil.phoenixproject.domain.model.WorkoutSession
import com.devil.phoenixproject.testutil.RENDER_PHONE
import com.devil.phoenixproject.testutil.saveDialog
import com.devil.phoenixproject.testutil.setScreen
import com.devil.phoenixproject.ui.theme.ThemeMode
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the REAL WorkoutExportPicker1534 composable with deterministic sample rows
 * (no database, no file written, no export performed) to produce final visual evidence
 * for issue #1534. Sample data only; these PNGs are not export-validation output.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = RENDER_PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkoutExportRender1534Test {

    @get:Rule
    val rule = createComposeRule()

    private val utc = TimeZone.UTC

    private fun ms(date: String, hour: Int, minute: Int): Long =
        LocalDate.parse(date).atTime(hour, minute).toInstant(utc).toEpochMilliseconds()

    private fun row(id: String, at: Long, routineSessionId: String?, routineName: String?, exercise: String) =
        WorkoutSession(
            id = id,
            timestamp = at,
            profileId = "p1",
            routineSessionId = routineSessionId,
            routineName = routineName,
            exerciseId = exercise.lowercase().replace(' ', '-'),
            exerciseName = exercise,
            totalReps = 30,
            workingReps = 30,
        )

    /** Two same-name routine executions the same day, one standalone session, one cross-midnight-style row. */
    private fun sampleIndex(): WorkoutExportIndex = WorkoutExportIndex(
        profileId = "p1",
        zone = utc,
        liveRows = listOf(
            row("a1", ms("2026-12-20", 8, 0), "run-am", "Push Day", "Bench Press"),
            row("a2", ms("2026-12-20", 8, 20), "run-am", "Push Day", "Overhead Press"),
            row("b1", ms("2026-12-20", 18, 0), "run-pm", "Push Day", "Bench Press"),
            row("c1", ms("2026-12-22", 7, 30), null, null, "Squat"),
            row("c2", ms("2026-12-22", 7, 45), null, null, "Squat"),
        ),
    )

    private fun render(index: WorkoutExportIndex, fontScale: Float = 1f, themeMode: ThemeMode = ThemeMode.LIGHT, loading: Boolean = false) {
        rule.setScreen(themeMode, fontScale) {
            WorkoutExportPicker1534(
                index = index,
                formatLabel = "Phoenix history CSV",
                busy = loading,
                changed = false,
                loading = loading,
                onConfirm = { _, _ -> },
                onDismiss = {},
            )
        }
    }

    @Test
    fun customDatesFromPickerTitle() {
        render(sampleIndex())
        rule.onNodeWithText("Custom dates").performClick()
        rule.onNodeWithText("From: Not set").performClick()
        rule.onNodeWithText("From").assertIsDisplayed()
        rule.saveDialog("workout-export-1534-date-from.png")
    }

    @Test
    fun customDatesThroughPickerTitle() {
        render(sampleIndex())
        rule.onNodeWithText("Custom dates").performClick()
        rule.onNodeWithText("Through: Not set").performClick()
        rule.onNodeWithText("Through").assertIsDisplayed()
        rule.saveDialog("workout-export-1534-date-through.png")
    }

    @Test
    fun strongLoadingDoesNotClaimNoHistory() {
        render(WorkoutExportIndex(profileId = "p1", zone = utc, liveRows = emptyList()), loading = true)
        rule.onAllNodesWithText("No workouts are available to export.").assertCountEquals(0)
        rule.saveDialog("workout-export-1534-strong-loading.png")
    }

    @Test
    fun oneWorkoutInitialList() {
        render(sampleIndex())
        rule.onNodeWithText("Select a workout to export.").assertIsDisplayed()
        rule.saveDialog("workout-export-1534-one-initial.png")
    }

    @Test
    fun oneWorkoutSelectedPreview() {
        render(sampleIndex())
        rule.onNodeWithText("2026-12-20 18:00", substring = true).performClick()
        rule.onNodeWithText("Selected workouts: 1", substring = true).assertIsDisplayed()
        rule.saveDialog("workout-export-1534-one-selected.png")
    }

    @Test
    fun customDatesMissingDates() {
        render(sampleIndex())
        rule.onNodeWithText("Custom dates").performClick()
        rule.onNodeWithText("Choose both dates.").assertIsDisplayed()
        rule.saveDialog("workout-export-1534-dates-missing.png")
    }

    @Test
    fun noHistoryState() {
        render(WorkoutExportIndex(profileId = "p1", zone = utc, liveRows = emptyList()))
        rule.onNodeWithText("No workouts are available to export.").assertIsDisplayed()
        rule.saveDialog("workout-export-1534-no-history.png")
    }

    // Large-text capture intentionally omitted: the sheet window did not inherit the
    // fontScale override in Robolectric (render was byte-identical to default), so it is NOT RUN.
}
