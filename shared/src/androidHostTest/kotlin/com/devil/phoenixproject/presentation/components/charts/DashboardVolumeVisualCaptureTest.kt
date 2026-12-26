package com.devil.phoenixproject.presentation.components.charts

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.components.DashboardVolumeBucket
import com.devil.phoenixproject.presentation.components.DashboardVolumeCard
import com.devil.phoenixproject.presentation.components.DashboardVolumePeriod
import com.devil.phoenixproject.presentation.components.DashboardVolumeSeries
import com.devil.phoenixproject.presentation.components.DashboardVolumeState
import com.devil.phoenixproject.presentation.components.formatDashboardDate
import java.io.File
import java.io.FileOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Host-rendered visual evidence for the Total Volume History card (issue #1527).
 *
 * Renders the real DashboardVolumeCard composable with a fixed fixture that matches the
 * seeded Android/iOS dataset used in PR #1533 (21 sessions: 100 kg on Feb 1 2026, 3 kg on
 * Dec 1 2026, 19 x 1 kg on Dec 22 2026; "today" = Dec 26 2026).
 * Hand-derived expectations: Week 19 kg = 41.9 lbs; Month 22 kg = 48.5 lbs with buckets
 * 3 / 0 / 0 / 19 kg; Year 122 kg = 269 lbs.
 *
 * PNGs are written only when PHOENIX_VISUAL_OUT is set; the assertions run regardless.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DashboardVolumeVisualCaptureTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val outDir: String? = System.getenv("PHOENIX_VISUAL_OUT")

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = outDir ?: return
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        FileOutputStream(File(dir, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun month(year: Int, m: Int, last: Int, kg: Double) =
        DashboardVolumeBucket("%d-%02d-01".format(year, m), "%d-%02d-%02d".format(year, m, last), kg)

    private val weekKg = DashboardVolumeSeries(
        "2026-12-20", "2026-12-26", 19, 19.0,
        (20..26).map { d -> DashboardVolumeBucket("2026-12-%02d".format(d), "2026-12-%02d".format(d), if (d == 22) 19.0 else 0.0) },
    )

    private val monthLb = DashboardVolumeSeries(
        "2026-12-01", "2026-12-26", 20, 22.0,
        listOf(
            DashboardVolumeBucket("2026-12-01", "2026-12-06", 3.0),
            DashboardVolumeBucket("2026-12-07", "2026-12-13", 0.0),
            DashboardVolumeBucket("2026-12-14", "2026-12-20", 0.0),
            DashboardVolumeBucket("2026-12-21", "2026-12-26", 19.0),
        ),
    )

    private val yearLb = DashboardVolumeSeries(
        "2026-01-01", "2026-12-26", 21, 122.0,
        listOf(
            month(2026, 1, 31, 0.0), month(2026, 2, 28, 100.0), month(2026, 3, 31, 0.0), month(2026, 4, 30, 0.0),
            month(2026, 5, 31, 0.0), month(2026, 6, 30, 0.0), month(2026, 7, 31, 0.0), month(2026, 8, 31, 0.0),
            month(2026, 9, 30, 0.0), month(2026, 10, 31, 0.0), month(2026, 11, 30, 0.0), month(2026, 12, 31, 22.0),
        ),
    )

    private val emptyWeek = DashboardVolumeSeries(
        "2026-12-20", "2026-12-26", 0, 0.0,
        (20..26).map { d -> DashboardVolumeBucket("2026-12-%02d".format(d), "2026-12-%02d".format(d), 0.0) },
    )

    private val recordedZeroWeek = DashboardVolumeSeries(
        "2026-12-20", "2026-12-26", 1, 0.0,
        (20..26).map { d -> DashboardVolumeBucket("2026-12-%02d".format(d), "2026-12-%02d".format(d), 0.0) },
    )

    @Test fun weekReadyKilograms() {
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(weekKg), DashboardVolumePeriod.WEEK, {}, WeightUnit.KG, {}) }
        rule.onNodeWithText("19 kg").assertExists()
        shot("week-ready-kg")
    }

    @Test fun monthReadyPoundsWithZeroGaps() {
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(monthLb), DashboardVolumePeriod.MONTH, {}, WeightUnit.LB, {}) }
        rule.onNodeWithText("48.5 lbs").assertExists()
        rule.onNodeWithContentDescription(formatDashboardDate("2026-12-21"), substring = true).assertExists()
        rule.onNodeWithContentDescription("41.9 lbs", substring = true).assertExists()
        shot("month-ready-lb")
        // Offscreen bucket reachable by scrolling the horizontal bar row; value stays in its accessibility description.
        rule.onNodeWithContentDescription(formatDashboardDate("2026-12-21"), substring = true).performScrollTo()
        rule.onNodeWithContentDescription("41.9 lbs", substring = true).assertExists()
        shot("month-ready-lb-scrolled-to-last-bucket")
    }

    @Test fun yearReadyPoundsReconcilesMonths() {
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(yearLb), DashboardVolumePeriod.YEAR, {}, WeightUnit.LB, {}) }
        rule.onNodeWithText("269 lbs").assertExists()
        shot("year-ready-lb")
    }

    @Test fun emptyPeriodShowsNoWorkoutsCopy() {
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(emptyWeek), DashboardVolumePeriod.WEEK, {}, WeightUnit.KG, {}) }
        rule.onNodeWithText("No workouts in this period.").assertExists()
        shot("week-empty")
    }

    @Test fun recordedZeroPeriodShowsZeroTotalWithoutEmptyCopy() {
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(recordedZeroWeek), DashboardVolumePeriod.WEEK, {}, WeightUnit.KG, {}) }
        rule.onNodeWithText("0 kg").assertExists()
        shot("week-recorded-zero")
    }

    @Test fun loadingState() {
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Loading, DashboardVolumePeriod.MONTH, {}, WeightUnit.LB, {}) }
        shot("month-loading")
    }

    @Test fun failedStateShowsReachableRetry() {
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Failed, DashboardVolumePeriod.MONTH, {}, WeightUnit.LB, {}) }
        rule.onNodeWithText("Retry").assertExists()
        shot("month-failed-retry")
    }

    @Test fun retryRecoveryRendersTotal() {
        var state by mutableStateOf<DashboardVolumeState>(DashboardVolumeState.Failed)
        rule.setContent {
            DashboardVolumeCard(state, DashboardVolumePeriod.MONTH, {}, WeightUnit.LB, { state = DashboardVolumeState.Ready(monthLb) })
        }
        shot("month-failed-before-retry")
        rule.onNodeWithText("Retry").performClick()
        rule.onNodeWithText("48.5 lbs").assertExists()
        shot("month-after-retry-recovery")
    }

    @Test fun largeTextMonthKeepsValuesReachable() {
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density = base.density, fontScale = 2f)) {
                DashboardVolumeCard(DashboardVolumeState.Ready(monthLb), DashboardVolumePeriod.MONTH, {}, WeightUnit.LB, {})
            }
        }
        rule.onNodeWithText("48.5 lbs").assertExists()
        shot("month-large-text-2x")
    }
}
