package org.example.simulatedset

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.activity.compose.setContent
import com.devil.phoenixproject.presentation.preview.SimulatedSetHost

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val background = if (androidx.compose.foundation.isSystemInDarkTheme()) Color.Black else Color.White
            Box(Modifier.background(background).safeDrawingPadding()) { SimulatedSetHost() }
        }
    }
}
