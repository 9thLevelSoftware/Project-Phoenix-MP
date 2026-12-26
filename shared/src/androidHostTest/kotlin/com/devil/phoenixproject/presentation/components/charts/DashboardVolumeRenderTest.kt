package com.devil.phoenixproject.presentation.components.charts

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.components.DashboardVolumeBucket
import com.devil.phoenixproject.presentation.components.DashboardVolumeCard
import com.devil.phoenixproject.presentation.components.DashboardVolumePeriod
import com.devil.phoenixproject.presentation.components.DashboardVolumeSeries
import com.devil.phoenixproject.presentation.components.DashboardVolumeState
import com.devil.phoenixproject.presentation.components.formatDashboardDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DashboardVolumeRenderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun readyShowsEveryBucketIncludingZeroAndSelectedPeriod() {
        val series = DashboardVolumeSeries("2025-03-01", "2025-03-10", 2, 10.0, listOf(
            DashboardVolumeBucket("2025-03-01", "2025-03-02", 10.0),
            DashboardVolumeBucket("2025-03-03", "2025-03-10", 0.0),
        ))
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(series), DashboardVolumePeriod.MONTH, {}, WeightUnit.KG, {}) }
        rule.onNodeWithText("Month").assertIsSelected()
        rule.onNodeWithText("10 kg").assertExists()
        rule.onNodeWithContentDescription("${formatDashboardDate("2025-03-03")} – ${formatDashboardDate("2025-03-10")}: 0 kg").assertExists()
    }

    @Test fun failureRetryRecoversToReadyTotal() {
        val recovered = DashboardVolumeSeries("2025-03-01", "2025-03-01", 1, 19.0, listOf(DashboardVolumeBucket("2025-03-01", "2025-03-01", 19.0)))
        var state by mutableStateOf<DashboardVolumeState>(DashboardVolumeState.Failed)
        var retries = 0
        rule.setContent {
            DashboardVolumeCard(state, DashboardVolumePeriod.WEEK, {}, WeightUnit.KG, {
                retries++
                state = DashboardVolumeState.Ready(recovered)
            })
        }
        rule.onNodeWithText("Retry").performClick()
        rule.waitForIdle()
        rule.runOnIdle { check(retries == 1) }
        rule.onNodeWithText("19 kg").assertExists()
        rule.onNodeWithText("Retry").assertDoesNotExist()
    }

    @Test fun zeroWorkoutsIsDifferentFromRecordedZero() {
        val empty = DashboardVolumeSeries("2025-03-01", "2025-03-01", 0, 0.0, emptyList())
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(empty), DashboardVolumePeriod.WEEK, {}, WeightUnit.KG, {}) }
        rule.onNodeWithText("No workouts in this period.").assertExists()
    }

    @Test fun recordedZeroIsNotEmpty() {
        val series = DashboardVolumeSeries("2025-03-01", "2025-03-01", 1, 0.0, listOf(DashboardVolumeBucket("2025-03-01", "2025-03-01", 0.0)))
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(series), DashboardVolumePeriod.WEEK, {}, WeightUnit.LB, {}) }
        rule.onNodeWithText("No workouts in this period.").assertDoesNotExist()
        rule.onNodeWithText("0 lbs").assertExists()
    }
}
