package com.devil.phoenixproject.di

import com.devil.phoenixproject.data.migration.MigrationManager
import com.devil.phoenixproject.data.migration.RequiredMigrationGate
import com.devil.phoenixproject.data.preferences.PreferencesManager
import com.devil.phoenixproject.data.preferences.SettingsPreferencesManager
import com.devil.phoenixproject.data.repository.CompletedSetRepository
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.data.repository.GamificationRepository
import com.devil.phoenixproject.data.repository.PersonalMvtRepository
import com.devil.phoenixproject.data.repository.ProfileMutationBarrier
import com.devil.phoenixproject.data.repository.UserProfileRepository
import com.devil.phoenixproject.data.repository.VelocityOneRepMaxRepository
import com.devil.phoenixproject.data.repository.WorkoutRepository
import com.devil.phoenixproject.domain.assessment.AssessmentEngine
import com.devil.phoenixproject.domain.model.DropSetFeatureGate
import com.devil.phoenixproject.domain.model.EnabledDropSetFeatureGate
import com.devil.phoenixproject.domain.onerepmax.MvtProvider
import com.devil.phoenixproject.domain.onerepmax.VelocityOneRepMaxEstimator
import com.devil.phoenixproject.domain.usecase.ApplyEquipmentRackLoadUseCase
import com.devil.phoenixproject.domain.usecase.ApplyRoutineModifierUseCase
import com.devil.phoenixproject.domain.usecase.BackfillVelocityOneRepMaxUseCase
import com.devil.phoenixproject.domain.usecase.ComputeVelocityOneRepMaxUseCase
import com.devil.phoenixproject.domain.usecase.CountVelocityOneRepMaxImprovementsUseCase
import com.devil.phoenixproject.domain.usecase.DropSetCandidateResolver
import com.devil.phoenixproject.domain.usecase.DropSetEligibilityPolicy
import com.devil.phoenixproject.domain.usecase.MvtExerciseView
import com.devil.phoenixproject.domain.usecase.RecommendWeightAdjustmentUseCase
import com.devil.phoenixproject.domain.usecase.RecordPersonalMvtSampleUseCase
import com.devil.phoenixproject.domain.usecase.RepCounterFromMachine
import com.devil.phoenixproject.domain.usecase.ResolveCurrentOneRepMaxUseCase
import com.devil.phoenixproject.domain.usecase.ResolveRoutineScalingBaselineUseCase
import com.devil.phoenixproject.domain.usecase.ResolveRoutineWeightsUseCase
import com.devil.phoenixproject.domain.usecase.RoutineTimeEstimator
import com.devil.phoenixproject.domain.usecase.TemplateConverter
import com.devil.phoenixproject.domain.voice.SafeWordDetectionManager
import org.koin.dsl.module

val domainModule = module {
    // Preferences
    // Settings is provided by platformModule
    single { SettingsPreferencesManager(get()) }
    single<PreferencesManager> { get<SettingsPreferencesManager>() }

    // Use Cases
    single { RepCounterFromMachine() }
    single { RecommendWeightAdjustmentUseCase() }
    single { ApplyEquipmentRackLoadUseCase() }
    single<DropSetFeatureGate> { EnabledDropSetFeatureGate }
    single { DropSetCandidateResolver() }
    single { DropSetEligibilityPolicy(get(), get()) }
    factory { ResolveRoutineScalingBaselineUseCase(get(), get(), get(), get(), computeVelocityOneRepMax = get()) }
    factory { ResolveRoutineWeightsUseCase(get(), get(), get(), get(), get()) }
    factory { ApplyRoutineModifierUseCase(get(), get(), get(), get(), get()) }
    factory { RoutineTimeEstimator(get()) }
    single { TemplateConverter(get(), get()) }

    // Assessment
    single { AssessmentEngine() }
    single { ResolveCurrentOneRepMaxUseCase(get(), get(), get()) }

    // Velocity-based 1RM (issue #517)
    single { MvtProvider() }
    single { VelocityOneRepMaxEstimator(get()) } // get() = AssessmentEngine
    single {
        val workoutRepo = get<WorkoutRepository>()
        val exerciseRepo = get<ExerciseRepository>()
        val personalRepo = get<PersonalMvtRepository>()
        val velRepo = get<VelocityOneRepMaxRepository>()
        ComputeVelocityOneRepMaxUseCase(
            workoutPoints = { id, profile, since -> workoutRepo.getVelocityPointsForExercise(id, profile, since) },
            exerciseLookup = { id ->
                exerciseRepo.getExerciseById(id)?.let { ex ->
                    object : MvtExerciseView {
                        override val name = ex.name
                        override val muscleGroups = ex.muscleGroups
                        override val mvtOverrideMs = ex.mvtOverrideMs
                    }
                }
            },
            personalMvtLookup = { id, profile -> personalRepo.get(id, profile)?.let { it.personalMvtMs to it.sampleCount } },
            mvtProvider = get(),
            estimator = get(),
            persist = { result, id, computedAt, profile -> velRepo.insert(result, id, computedAt, profile) },
        )
    }
    single { RecordPersonalMvtSampleUseCase(get()) }
    single { CountVelocityOneRepMaxImprovementsUseCase() }
    single {
        val workoutRepo = get<WorkoutRepository>()
        val velRepo = get<VelocityOneRepMaxRepository>()
        val compute = get<ComputeVelocityOneRepMaxUseCase>()
        BackfillVelocityOneRepMaxUseCase(
            exerciseIds = { profile -> workoutRepo.getExerciseIdsWithVelocityData(profile) },
            hasEstimates = { id, profile -> velRepo.hasEstimates(id, profile) },
            computeAllTime = { id, profile, now -> compute(id, profile, now, windowDays = 3650) },
        )
    }

    // Required profile preference copy runs before the existing non-critical repair passes.
    single {
        MigrationManager(
            database = get(),
            userProfileRepository = get(),
            gamificationRepository = get(),
            settings = get(),
            profilePreferencesRepository = get(),
            profileLocalSafetyStore = get(),
            legacyProfilePreferencesReader = get(),
            profileScopedDataMerger = get(),
            driver = get(),
            legacyBaselineRepair = get(),
            profileRecoveryDiscovery = get(),
            profileMutationBarrier = get<ProfileMutationBarrier>(),
        )
    }
    single<RequiredMigrationGate> { get<MigrationManager>() }

    // Voice / Safe Word (Issue #141)
    // SafeWordListenerFactory is provided by platformModule
    single { SafeWordDetectionManager(get<UserProfileRepository>(), get()) }
}
