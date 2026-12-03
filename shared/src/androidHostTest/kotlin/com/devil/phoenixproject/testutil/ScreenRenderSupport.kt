package com.devil.phoenixproject.testutil

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.presentation.util.LocalWindowSizeClass
import com.devil.phoenixproject.presentation.util.calculateWindowSizeClass
import com.devil.phoenixproject.ui.theme.PhoenixTheme
import com.devil.phoenixproject.ui.theme.ThemeMode
import java.io.File

/** Robolectric qualifiers for a tall, wide-phone render and a narrow one. */
const val RENDER_PHONE = "w412dp-h1500dp-xhdpi"
const val RENDER_NARROW = "w360dp-h2600dp-xhdpi"

/** Hosts a screen with the theme, window size class and font scale the app shell would supply. */
fun ComposeContentTestRule.setScreen(themeMode: ThemeMode, fontScale: Float = 1f, content: @Composable () -> Unit) {
    setContent {
        val configuration = LocalConfiguration.current
        val density = LocalDensity.current.density
        CompositionLocalProvider(
            LocalDensity provides Density(density, fontScale),
            LocalWindowSizeClass provides calculateWindowSizeClass(
                configuration.screenWidthDp.dp,
                configuration.screenHeightDp.dp,
            ),
        ) {
            PhoenixTheme(themeMode = themeMode, content = content)
        }
    }
}

/** Writes the current screen to `build/reports/design-realignment/` for review by eye. */
fun ComposeContentTestRule.saveScreen(name: String) = onRoot().saveTo(name)

/** [saveScreen] for an open dialog, which is a root of its own. */
fun ComposeContentTestRule.saveDialog(name: String) = onNode(isDialog()).saveTo(name)

private fun SemanticsNodeInteraction.saveTo(name: String) {
    val dir = File("build/reports/design-realignment").apply { mkdirs() }
    File(dir, name).outputStream().use {
        captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
    }
}
