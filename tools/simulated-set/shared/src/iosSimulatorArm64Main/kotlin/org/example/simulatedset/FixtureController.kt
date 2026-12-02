package org.example.simulatedset

import androidx.compose.ui.window.ComposeUIViewController
import com.devil.phoenixproject.presentation.preview.SimulatedSetHost
import platform.UIKit.UIViewController

fun fixtureController(): UIViewController = ComposeUIViewController { SimulatedSetHost() }
