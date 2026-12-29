package com.devil.phoenixproject.di

import com.devil.phoenixproject.presentation.garmin.GarminSessionController
import com.devil.phoenixproject.presentation.viewmodel.AssessmentViewModel
import com.devil.phoenixproject.presentation.viewmodel.ConnectionLogsViewModel
import com.devil.phoenixproject.presentation.viewmodel.CycleEditorViewModel
import com.devil.phoenixproject.presentation.viewmodel.DiagnosticsViewModel
import com.devil.phoenixproject.presentation.viewmodel.EulaViewModel
import com.devil.phoenixproject.presentation.viewmodel.ExternalActivitiesViewModel
import com.devil.phoenixproject.presentation.viewmodel.ExternalMeasurementsViewModel
import com.devil.phoenixproject.presentation.viewmodel.ExternalProgramsViewModel
import com.devil.phoenixproject.presentation.viewmodel.ExternalRoutinesViewModel
import com.devil.phoenixproject.presentation.viewmodel.GamificationViewModel
import com.devil.phoenixproject.presentation.viewmodel.IntegrationsViewModel
import com.devil.phoenixproject.presentation.viewmodel.RoutineCsvViewModel
import com.devil.phoenixproject.presentation.viewmodel.ProfileViewModel
import com.devil.phoenixproject.presentation.viewmodel.ProfileSwitcherViewModel
import com.devil.phoenixproject.presentation.viewmodel.ThemeViewModel
import com.devil.phoenixproject.ui.sync.LinkAccountViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val presentationModule = module {
    // Garmin watch-button controls (issue #1391, packet B2). The controller itself is
    // composed by MainViewModel (which owns the single session manager) and published
    // through GarminSessionControllerHolder; these bindings let the phone UI resolve it
    // with koinInject() without a second session manager entering the graph.
    single {
        com.devil.phoenixproject.data.garmin.GarminControlPreferences(
            get(),
            wearAppId = getOrNull<String>(org.koin.core.qualifier.named("wearAppId")),
        )
    }
    single { com.devil.phoenixproject.presentation.garmin.GarminSessionControllerHolder() }
    factory<com.devil.phoenixproject.presentation.garmin.GarminSessionController> {
        get<com.devil.phoenixproject.presentation.garmin.GarminSessionControllerHolder>().requireController()
    }
    // ViewModels
    factory { ConnectionLogsViewModel() }
    factory { DiagnosticsViewModel(get()) }
    // AndroidX ViewModels. viewModel { } + koinViewModel() keeps the instance in the
    // nav back stack's ViewModelStore across configuration changes and runs onCleared()
    // when that entry leaves the back stack.
    viewModel { CycleEditorViewModel(get(), get()) }
    viewModel { GamificationViewModel(get(), get()) }
    factory { IntegrationsViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    factory { RoutineCsvViewModel(get(), get(), get()) }
    factory { ExternalActivitiesViewModel(get(), get()) }
    factory { ExternalRoutinesViewModel(get(), get()) }
    factory { ExternalProgramsViewModel(get(), get(), get()) }
    factory { ExternalMeasurementsViewModel(get(), get()) }
    factory { AssessmentViewModel(get(), get(), get(), get()) }
    factory {
        ProfileViewModel(
            profiles = get(),
            exercises = get(),
            workouts = get(),
            personalRecords = get(),
            resolveCurrentOneRepMax = get(),
            externalMeasurements = get(),
        )
    }
    factory { ProfileSwitcherViewModel(profiles = get()) }
    // ThemeViewModel as singleton - app-wide theme state that must persist
    single { ThemeViewModel(get()) }
    // EulaViewModel as singleton - tracks EULA acceptance across app lifecycle
    single { EulaViewModel(get()) }

    // Sync UI
    factory { LinkAccountViewModel(get(), get()) }
}
