package com.devil.phoenixproject.presentation.components.charts

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.devil.phoenixproject.domain.model.WeightUnit
import com.devil.phoenixproject.presentation.components.DashboardVolumeBucket
import com.devil.phoenixproject.presentation.components.DashboardVolumeCard
import com.devil.phoenixproject.presentation.components.DashboardVolumePeriod
import com.devil.phoenixproject.presentation.components.DashboardVolumeSeries
import com.devil.phoenixproject.presentation.components.DashboardVolumeState
import com.devil.phoenixproject.presentation.components.dashboardVolumeText
import com.devil.phoenixproject.presentation.components.formatDashboardBarLabel
import com.devil.phoenixproject.presentation.components.formatDashboardDate
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Issue #1527 merge-gate fixes, rendered at 402 dp (iPhone 17 Pro / common Android phone width).
 * Every bar of Week, Month and Year must be on screen, and a bar's value must be readable by tapping it.
 * PNGs are written only when PHOENIX_VISUAL_OUT is set; the assertions run regardless.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w402dp-h874dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DashboardVolume402dpRenderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val outDir: String? = System.getenv("PHOENIX_VISUAL_OUT")

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = outDir ?: return
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        FileOutputStream(File(dir, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun inUs(block: () -> Unit) {
        val original = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            block()
        } finally {
            Locale.setDefault(original)
        }
    }

    private val year = DashboardVolumeSeries(
        "2026-01-01", "2026-12-26", 40, 7800.0,
        (1..12).map { m -> DashboardVolumeBucket("2026-%02d-01".format(m), "2026-%02d-28".format(m), 100.0 * m) },
    )

    @Test fun yearShowsEveryMonthBarAt402dp() = inUs {
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(year), DashboardVolumePeriod.YEAR, {}, WeightUnit.KG, {}) }
        // Every month bar is on screen. Labels may thin to every Nth month when they would collide; the first always shows.
        for (m in 1..12) {
            val monthRange = "${formatDashboardDate("2026-%02d-01".format(m))} – ${formatDashboardDate("2026-%02d-28".format(m))}"
            rule.onNodeWithContentDescription("$monthRange: ${dashboardVolumeText(100.0 * m, WeightUnit.KG, "kg")}")
                .assertIsDisplayed()
        }
        rule.onNodeWithText(formatDashboardBarLabel("2026-01-01", DashboardVolumePeriod.YEAR)).assertIsDisplayed()
        // Grouped digits in the headline total, not "7800 kg".
        rule.onNodeWithText("7,800 kg").assertIsDisplayed()
        shot("issue-1527-402-year")
    }

    @Test fun tappingAMonthBarShowsItsValue() = inUs {
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(year), DashboardVolumePeriod.YEAR, {}, WeightUnit.KG, {}) }
        val march = "${formatDashboardDate("2026-03-01")} – ${formatDashboardDate("2026-03-28")}"
        rule.onNodeWithContentDescription("$march: 300 kg").performClick()
        rule.onNodeWithText("$march: 300 kg").assertIsDisplayed()
        shot("issue-1527-402-year-tapped-march")
    }

    @Test fun defaultReadoutIsTheCurrentBar() = inUs {
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(year), DashboardVolumePeriod.YEAR, {}, WeightUnit.KG, {}) }
        val december = "${formatDashboardDate("2026-12-01")} – ${formatDashboardDate("2026-12-28")}"
        rule.onNodeWithText("$december: 1,200 kg").assertIsDisplayed()
    }

    @Test fun weekShowsEverySevenDayBarAt402dp() = inUs {
        val week = DashboardVolumeSeries(
            "2026-12-20", "2026-12-26", 19, 19.0,
            (20..26).map { d -> DashboardVolumeBucket("2026-12-%02d".format(d), "2026-12-%02d".format(d), if (d == 22) 19.0 else 0.0) },
        )
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(week), DashboardVolumePeriod.WEEK, {}, WeightUnit.KG, {}) }
        for (d in 20..26) {
            rule.onNodeWithText(formatDashboardBarLabel("2026-12-%02d".format(d), DashboardVolumePeriod.WEEK)).assertIsDisplayed()
        }
        rule.onNodeWithText("19 kg").assertIsDisplayed()
        shot("issue-1527-402-week")
    }

    @Test fun monthShowsEverySixWeekBarAt402dp() = inUs {
        val month = DashboardVolumeSeries(
            "2026-12-01", "2026-12-26", 20, 22.0,
            listOf(
                DashboardVolumeBucket("2026-12-01", "2026-12-06", 3.0),
                DashboardVolumeBucket("2026-12-07", "2026-12-13", 0.0),
                DashboardVolumeBucket("2026-12-14", "2026-12-20", 0.0),
                DashboardVolumeBucket("2026-12-21", "2026-12-27", 19.0),
            ),
        )
        rule.setContent { DashboardVolumeCard(DashboardVolumeState.Ready(month), DashboardVolumePeriod.MONTH, {}, WeightUnit.KG, {}) }
        for (day in listOf("2026-12-01", "2026-12-07", "2026-12-14", "2026-12-21")) {
            rule.onNodeWithText(formatDashboardBarLabel(day, DashboardVolumePeriod.MONTH)).assertIsDisplayed()
        }
        shot("issue-1527-402-month")
    }
}
