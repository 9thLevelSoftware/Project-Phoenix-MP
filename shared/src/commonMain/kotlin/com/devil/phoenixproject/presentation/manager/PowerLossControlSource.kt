package com.devil.phoenixproject.presentation.manager

import com.devil.phoenixproject.data.repository.BleRepository
import com.devil.phoenixproject.domain.powerloss.ValidatedPairedSample

/** Session-scoped control input, independent of UI configuration and display telemetry. */
interface PowerLossControlSource {
    fun authorizedForLease(): Boolean
    fun samplesForRep(executionId: Long, repNumber: Int): List<ValidatedPairedSample>
}

internal class RepositoryPowerLossControlSource(private val repository: BleRepository) : PowerLossControlSource {
    override fun authorizedForLease(): Boolean =
        repository.powerMonitorSnapshot().pairedSamplesValidated && POWER_RELEASE_AUTHORIZED

    // No released parser can supply certified execution-bound raw pairs.
    override fun samplesForRep(executionId: Long, repNumber: Int): List<ValidatedPairedSample> = emptyList()

    private companion object {
        const val POWER_RELEASE_AUTHORIZED = false
    }
}