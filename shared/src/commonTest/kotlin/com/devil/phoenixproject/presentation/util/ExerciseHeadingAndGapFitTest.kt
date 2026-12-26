package com.devil.phoenixproject.presentation.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Issue #1529 rev 2 corrections B and C, pure policy only. */
class ExerciseHeadingAndGapFitTest {

    // Correction B: two closing gaps share the spare width; each rounds down to a whole pixel.
    @Test
    fun closing_gap_at_zero_spare_is_zero() {
        assertEquals(0, exerciseClosingGapPx(0, 24))
    }

    @Test
    fun closing_gap_at_one_pixel_spare_rounds_down_to_zero() {
        assertEquals(0, exerciseClosingGapPx(1, 24))
    }

    @Test
    fun closing_gap_at_two_and_three_pixel_spare_is_one_pixel_each() {
        assertEquals(1, exerciseClosingGapPx(2, 24))
        assertEquals(1, exerciseClosingGapPx(3, 24))
    }

    @Test
    fun two_closing_gaps_never_exceed_spare_width() {
        for (spare in 0..12) {
            val used = 2 * exerciseClosingGapPx(spare, 24)
            assertTrue(used <= spare, "spare $spare used $used")
        }
    }

    @Test
    fun closing_gap_is_capped_at_the_normal_spacing() {
        assertEquals(8, exerciseClosingGapPx(100, 8))
    }

    @Test
    fun wrapped_row_keeps_normal_spacing_when_bare_targets_do_not_fit() {
        assertEquals(8, exerciseClosingGapPx(-1, 8))
    }

    // Correction C: only a heading shrinks, only as far as needed, never below the unscaled size.
    @Test
    fun heading_that_fits_keeps_its_scaled_size() {
        assertEquals(20f, exerciseHeadingFontSizeSp(scaledSp = 20f, unscaledSp = 14f, longestWordPx = 100f, contentPx = 172f))
    }

    @Test
    fun heading_with_a_too_wide_word_shrinks_just_enough_to_fit() {
        val fitted = exerciseHeadingFontSizeSp(scaledSp = 20f, unscaledSp = 14f, longestWordPx = 200f, contentPx = 172f)
        assertTrue(fitted < 20f && fitted >= 14f, "fitted $fitted")
        // Just enough: the scaled word now equals the content width.
        assertEquals(172f, 200f * (fitted / 20f), 0.01f)
    }

    @Test
    fun heading_never_shrinks_below_its_unscaled_size() {
        val fitted = exerciseHeadingFontSizeSp(scaledSp = 40f, unscaledSp = 14f, longestWordPx = 900f, contentPx = 172f)
        assertEquals(14f, fitted)
    }

    @Test
    fun invalid_inputs_do_not_change_the_heading() {
        assertEquals(20f, exerciseHeadingFontSizeSp(20f, 14f, 0f, 172f))
        assertEquals(20f, exerciseHeadingFontSizeSp(20f, 14f, Float.NaN, 172f))
    }
}
