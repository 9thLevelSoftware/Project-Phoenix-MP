package com.devil.phoenixproject

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.window.ComposeUIViewController
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import coil3.util.DebugLogger
import com.devil.phoenixproject.util.installIosDiagnostics
import kotlin.native.Platform as NativePlatform

/**
 * Creates the main UIViewController for iOS that hosts the Compose Multiplatform UI.
 * Swift supplies the per-launch debug preview opt-in; neither platform persists it.
 */
@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
fun MainViewController(partnerSetupEnabled: Boolean) = run {
    // Crash hook + release log level; idempotent, also called first in doInitKoin().
    installIosDiagnostics()
    ComposeUIViewController {
        ensureImageLoader()
        CompositionLocalProvider(LocalPartnerSetupDebugOptIn provides (NativePlatform.isDebugBinary && partnerSetupEnabled)) {
            IosAppHost()
        }
    }
}

/**
 * Mirrors the Android Application image loader setup so Coil uses Ktor and crossfade on iOS too.
 * setSafe prevents re-initialization if the controller is recreated.
 */
private fun ensureImageLoader() {
    SingletonImageLoader.setSafe { context ->
        ImageLoader.Builder(context)
            .components {
                add(KtorNetworkFetcherFactory())
            }
            .crossfade(true)
            // DebugLogger only in debug builds — iOS has no BuildConfig, use kotlin.native.Platform
            .apply {
                @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
                if (NativePlatform.isDebugBinary) logger(DebugLogger())
            }
            .build()
    }
}
