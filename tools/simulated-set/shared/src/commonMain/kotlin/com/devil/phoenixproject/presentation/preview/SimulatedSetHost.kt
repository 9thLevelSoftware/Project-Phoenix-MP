package com.devil.phoenixproject.presentation.preview

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember

/** Standalone sample root. Intentionally has no saved/restored run or application bindings. */
@Composable
fun SimulatedSetHost() {
    val presenter = remember { SimulatedSetPresenter() }
    DisposableEffect(presenter) { onDispose { presenter.dispose() } }
    val frame by presenter.frames.collectAsState()
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        frame?.let { SimulatedSetScreen(presenter, it) }
    }
}
