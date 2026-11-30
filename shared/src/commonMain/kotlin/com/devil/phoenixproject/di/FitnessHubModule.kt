package com.devil.phoenixproject.di

import com.devil.phoenixproject.data.integration.fitnesshub.FitnessHubClient
import com.devil.phoenixproject.data.integration.fitnesshub.FitnessHubConfigProvider
import com.devil.phoenixproject.data.integration.fitnesshub.FitnessHubSync
import org.koin.dsl.module
import org.koin.dsl.onClose

val fitnessHubModule = module {
    single { FitnessHubClient() } onClose { it?.close() }
    single {
        FitnessHubSync(
            config = getOrNull<FitnessHubConfigProvider>()?.config,
            client = get(),
            workoutRepository = get(),
            userProfileRepository = get(),
            settings = get(),
        )
    }
}
