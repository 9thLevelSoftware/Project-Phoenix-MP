package com.devil.phoenixproject.data.integration.fitnesshub

data class FitnessHubConfig(val baseUrl: String, val token: String) {
    companion object {
        fun from(host: String, token: String): FitnessHubConfig? {
            val trimmed = host.trim().trimEnd('/')
            if (trimmed.isEmpty() || token.isBlank()) return null
            return FitnessHubConfig(if ("://" in trimmed) trimmed else "https://$trimmed", token.trim())
        }
    }
}

// Koin singleton definitions cannot return null.
data class FitnessHubConfigProvider(val config: FitnessHubConfig?)
