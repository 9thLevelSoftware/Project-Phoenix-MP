package com.devil.phoenixproject

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import coil3.util.DebugLogger
import com.devil.phoenixproject.data.integration.fitnesshub.FitnessHubConfig
import com.devil.phoenixproject.data.integration.fitnesshub.FitnessHubConfigProvider
import com.devil.phoenixproject.data.integration.routinefeed.RoutineFeedConfig
import com.devil.phoenixproject.data.integration.routinefeed.RoutineFeedConfigProvider
import com.devil.phoenixproject.data.sync.SupabaseConfig
import com.devil.phoenixproject.di.initKoin
import com.devil.phoenixproject.ui.theme.applyPersistedApplicationNightMode
import com.devil.phoenixproject.util.ActivityHolder
import com.devil.phoenixproject.util.AndroidCrashLog
import com.devil.phoenixproject.util.DeviceInfo
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.dsl.module

open class PhoenixApp :
    Application(),
    SingletonImageLoader.Factory {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        applyPersistedApplicationNightMode(this)
    }

    override fun onCreate() {
        super.onCreate()

        // Write uncaught crashes to filesDir/crash-last.txt, then delegate to the previous handler.
        AndroidCrashLog.install(this, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)

        // Configure Kermit log level for release builds — suppress Debug/Verbose/Info
        if (!BuildConfig.DEBUG) {
            Logger.mutableConfig.minSeverity = Severity.Warn
        }

        // Initialize DeviceInfo with BuildConfig values
        DeviceInfo.initialize(
            isDebug = BuildConfig.DEBUG,
        )

        initKoin {
            androidLogger()
            androidContext(this@PhoenixApp)
            modules(
                module {
                    single {
                        RoutineFeedConfigProvider(
                            RoutineFeedConfig.from(
                                repo = BuildConfig.ROUTINE_FEED_REPO,
                                path = BuildConfig.ROUTINE_FEED_PATH,
                                token = BuildConfig.ROUTINE_FEED_TOKEN,
                            ),
                        )
                    }
                    single {
                        FitnessHubConfigProvider(
                            FitnessHubConfig.from(
                                host = BuildConfig.FITNESS_HUB_HOST,
                                token = BuildConfig.FITNESS_HUB_TOKEN,
                            ),
                        )
                    }
                    single {
                        SupabaseConfig(
                            url = BuildConfig.SUPABASE_URL,
                            anonKey = BuildConfig.SUPABASE_ANON_KEY,
                        )
                    }
                },
            )
        }

        // H11: Register ActivityHolder via lifecycle callbacks instead of manual
        // calls in each Activity. Ensures the reference is always current across
        // config changes and multi-activity scenarios.
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                ActivityHolder.registerActivity(activity)
            }
            override fun onActivityPaused(activity: Activity) {
                // Don't clear — paused activity is still valid for context operations
            }
            override fun onActivityDestroyed(activity: Activity) {
                // Only clear if the destroyed activity is the one we're holding
                if (ActivityHolder.getActivity() === activity) {
                    ActivityHolder.clear()
                }
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        })

        Logger.d(tag = "PhoenixApp") { "Application initialized" }
    }

    override fun newImageLoader(context: coil3.PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(KtorNetworkFetcherFactory())
        }
        .crossfade(true)
        .apply { if (BuildConfig.DEBUG) logger(DebugLogger()) }
        .build()
}
