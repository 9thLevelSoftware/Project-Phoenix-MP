package com.devil.phoenixproject.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

private const val WORKOUT_MAX_FONT_SCALE = 1.5f

/**
 * Caps the text scale of the workout HUD and the heart-rate strip above it at 1.5x, so the
 * counters, the gauge, both bars and the strip still fit a small phone at the largest
 * accessibility sizes.
 */
@Composable
fun CapWorkoutFontScale(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides if (density.fontScale > WORKOUT_MAX_FONT_SCALE) Density(density.density, WORKOUT_MAX_FONT_SCALE) else density,
        content = content,
    )
}
