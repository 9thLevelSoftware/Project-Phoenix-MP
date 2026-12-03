package com.devil.phoenixproject.presentation.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import com.devil.phoenixproject.ui.theme.FlameOrange
import com.devil.phoenixproject.ui.theme.FlameRed
import com.devil.phoenixproject.ui.theme.FlameYellow

/** The flame wash behind the celebration dialogs, mixed into the theme's lowest surface tone. */
@Composable
internal fun celebrationBrush(): Brush {
    val base = MaterialTheme.colorScheme.surfaceContainerLowest
    return Brush.verticalGradient(
        listOf(
            base,
            FlameOrange.copy(alpha = 0.20f).compositeOver(base),
            FlameYellow.copy(alpha = 0.15f).compositeOver(base),
            FlameRed.copy(alpha = 0.15f).compositeOver(base),
            base,
        ),
    )
}
