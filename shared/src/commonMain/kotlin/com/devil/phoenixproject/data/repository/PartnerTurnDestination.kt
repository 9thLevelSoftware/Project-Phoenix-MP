package com.devil.phoenixproject.data.repository

import com.devil.phoenixproject.domain.model.CompletedSet
import com.devil.phoenixproject.domain.model.WorkoutMetric
import com.devil.phoenixproject.domain.model.WorkoutSession

/** Selected at turn creation, never derived from the current global profile. */
internal sealed interface PartnerTurnDestination {
    data object Guest : PartnerTurnDestination
    data class Profile(val profileId: String, val sessionId: String, val setId: String) : PartnerTurnDestination {
        init { require(profileId.isNotBlank() && sessionId.isNotBlank() && setId.isNotBlank()) }
    }
}

/** Only standalone core history rows. No routine/cycle or post-save processing is implied. */
internal data class PartnerSetRows(val session: WorkoutSession, val set: CompletedSet, val metrics: List<WorkoutMetric>)
internal enum class PartnerRowsResult { TransientGuest, Inserted, AlreadyInserted }
